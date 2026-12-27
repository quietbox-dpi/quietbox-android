use crate::tun::{
    RuntimeState,
    dns::resolve_query,
    packet::{FlowAddr, TCP_ACK, TCP_SYN, is_virtual_dns},
};
use arc_swap::ArcSwap;
use core_engine::{config::Profile, proto::{self, L7}, stream};
use dns_resolver::Server;
use smoltcp::{
    iface::{Config as IfaceConfig, Interface, SocketHandle, SocketSet},
    phy::{ChecksumCapabilities, Device, DeviceCapabilities, Medium, RxToken, TxToken},
    socket::tcp::{self, SocketBuffer, State},
    time::{Duration as SmolDuration, Instant as SmolInstant},
    wire::{HardwareAddress, IpAddress, IpCidr, IpListenEndpoint, Ipv4Address, Ipv6Address},
};
use std::{
    collections::{HashMap, VecDeque},
    io,
    net::{IpAddr, SocketAddr},
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
    sync::{Notify, mpsc, oneshot},
    time::timeout,
};

const MAX_TCP_SESSIONS: usize = 1024;
const TCP_BUF_SIZE: usize = 32 * 1024;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(6);
const FIRST_MSG_TIMEOUT: Duration = Duration::from_secs(1);
const MAX_FIRST_MSG: usize = 16 * 1024;
const ANSWER_TIMEOUT: Duration = Duration::from_secs(3);
/// Tried in this order on sites the chosen strategy does not open. DPI that reassembles TCP only misses
/// the first two. Some servers accept just one of them, and some neither, which is what the plain split is for.
const FALLBACKS: [&str; 3] = ["--tlsrec=sniext+1 --split-pos=1,midsld", "--split-pos=midsld --oob", "--split-pos=1,midsld"];

/// The chosen profile, the fallbacks for sites it fails on, and which one each of those sites needed.
pub struct Bypass {
    attempts: Vec<Profile>,
    learned: Mutex<HashMap<String, usize>>,
}

impl Bypass {
    pub fn new(profile: Profile) -> Self {
        let fallbacks: Vec<Profile> = FALLBACKS
            .iter()
            .map(|f| Profile { strategy: f.parse().expect("built-in strategies are valid"), ..profile.clone() })
            .filter(|p| p.strategy != profile.strategy)
            .collect();
        Self { attempts: [vec![profile], fallbacks].concat(), learned: Mutex::default() }
    }

    /// The host if `first` is a ClientHello to desync that the server can answer without further data.
    fn retryable_host(&self, first: &[u8]) -> Option<String> {
        if !proto::is_client_hello(first) || first.len() < 9 || proto::tls_record_len(first) > first.len() {
            return None;
        }
        let hello_end = 9 + u32::from_be_bytes([0, first[6], first[7], first[8]]) as usize;
        proto::hostname(first, L7::Tls)
            .filter(|h| hello_end <= proto::tls_record_len(first) && self.attempts[0].matches(h))
    }

    /// Sends the ClientHello on `remote`, reconnecting with the next strategy until the server answers it.
    async fn open(&self, addr: SocketAddr, mut remote: TcpStream, hello: &[u8], host: String) -> io::Result<TcpStream> {
        let count = self.attempts.len();
        let start = self.learned.lock().unwrap().get(&host).copied().unwrap_or(0);
        for i in 0..count {
            let (at, last) = ((start + i) % count, i + 1 == count);
            if i > 0 {
                remote = match dial(addr).await {
                    Ok(r) => r,
                    Err(e) if last => return Err(e),
                    Err(_) => continue,
                };
            }
            match stream::send_first(&remote, hello.to_vec(), &self.attempts[at]).await {
                Err(e) if last => return Err(e),
                Err(_) => continue,
                Ok(()) => {}
            }
            if answers_tls(&remote).await {
                if i > 0 {
                    self.learned.lock().unwrap().insert(host, at);
                }
                break;
            }
        }
        // Unanswered to the end: the client gets to see whatever the last attempt brings.
        Ok(remote)
    }
}

/// An alert means that the server got a mangled hello, so only a handshake record counts.
async fn answers_tls(remote: &TcpStream) -> bool {
    let mut kind = [0];
    matches!(timeout(ANSWER_TIMEOUT, remote.peek(&mut kind)).await, Ok(Ok(1))) && kind[0] == 0x16
}

async fn dial(addr: SocketAddr) -> io::Result<TcpStream> {
    let s = timeout(CONNECT_TIMEOUT, TcpStream::connect(addr)).await??;
    s.set_nodelay(true)?;
    Ok(s)
}

type FlowKey = (IpAddr, u16, IpAddr, u16);

struct VirtualRxToken(Vec<u8>);

impl RxToken for VirtualRxToken {
    fn consume<R, F>(self, f: F) -> R
    where
        F: FnOnce(&[u8]) -> R,
    {
        f(&self.0)
    }
}

struct VirtualTxToken<'a>(&'a mut VecDeque<Vec<u8>>);

impl<'a> TxToken for VirtualTxToken<'a> {
    fn consume<R, F>(self, len: usize, f: F) -> R
    where
        F: FnOnce(&mut [u8]) -> R,
    {
        let mut buf = vec![0u8; len];
        let r = f(&mut buf);
        self.0.push_back(buf);
        r
    }
}

struct VirtualIpDevice {
    mtu: usize,
    rx: VecDeque<Vec<u8>>,
    tx: VecDeque<Vec<u8>>,
}

impl VirtualIpDevice {
    fn new(mtu: usize) -> Self {
        Self { mtu, rx: VecDeque::new(), tx: VecDeque::new() }
    }
}

impl Device for VirtualIpDevice {
    type RxToken<'a> = VirtualRxToken where Self: 'a;
    type TxToken<'a> = VirtualTxToken<'a> where Self: 'a;

    fn receive(&mut self, _timestamp: SmolInstant) -> Option<(Self::RxToken<'_>, Self::TxToken<'_>)> {
        let pkt = self.rx.pop_front()?;
        Some((VirtualRxToken(pkt), VirtualTxToken(&mut self.tx)))
    }

    fn transmit(&mut self, _timestamp: SmolInstant) -> Option<Self::TxToken<'_>> {
        Some(VirtualTxToken(&mut self.tx))
    }

    fn capabilities(&self) -> DeviceCapabilities {
        let mut caps = DeviceCapabilities::default();
        caps.medium = Medium::Ip;
        caps.max_transmission_unit = self.mtu;
        caps.checksum = ChecksumCapabilities::default();
        caps
    }
}

struct TcpSession {
    handle: SocketHandle,
    /// The client's SYN, held until the remote is connected so that a failed connection is refused
    /// and the app moves on to its next address.
    pending: Option<(Vec<u8>, oneshot::Receiver<()>)>,
    to_remote: Option<mpsc::Sender<Vec<u8>>>,
    from_remote: mpsc::Receiver<Vec<u8>>,
    pending_down: Vec<u8>,
    pending_offset: usize,
    remote_eof: bool,
    abort: tokio::task::AbortHandle,
}

pub struct TcpStack {
    device: VirtualIpDevice,
    iface: Interface,
    sockets: SocketSet<'static>,
    sessions: HashMap<FlowKey, TcpSession>,
    epoch: Instant,
    wake: Arc<Notify>,
}

impl TcpStack {
    pub fn new(mtu: usize, wake: Arc<Notify>) -> Self {
        let mut device = VirtualIpDevice::new(mtu);
        let config = IfaceConfig::new(HardwareAddress::Ip);
        let mut iface = Interface::new(config, &mut device, SmolInstant::ZERO);
        iface.set_any_ip(true);
        iface.update_ip_addrs(|addrs| {
            let _ = addrs.push(IpCidr::new(IpAddress::v4(10, 10, 10, 1), 24));
            let _ = addrs.push(IpCidr::new(IpAddress::v6(0xfd00, 0x0010, 0x0010, 0, 0, 0, 0, 1), 64));
        });
        let _ = iface.routes_mut().add_default_ipv4_route(Ipv4Address::new(10, 10, 10, 1));
        let _ = iface
            .routes_mut()
            .add_default_ipv6_route(Ipv6Address::new(0xfd00, 0x0010, 0x0010, 0, 0, 0, 0, 1));

        Self {
            device,
            iface,
            sockets: SocketSet::new(vec![]),
            sessions: HashMap::new(),
            epoch: Instant::now(),
            wake,
        }
    }

    fn now(&self) -> SmolInstant {
        SmolInstant::from_millis(self.epoch.elapsed().as_millis() as i64)
    }

    pub fn ingest(
        &mut self,
        raw: Vec<u8>,
        flow: FlowAddr,
        flags: u8,
        runtime: &Arc<ArcSwap<RuntimeState>>,
    ) {
        let key = (flow.src_ip, flow.src_port, flow.dst_ip, flow.dst_port);
        let is_syn = (flags & TCP_SYN) != 0 && (flags & TCP_ACK) == 0;
        match self.sessions.get(&key) {
            // a repeated SYN
            Some(s) if s.pending.is_some() => {}
            None if is_syn && self.sessions.len() < MAX_TCP_SESSIONS => self.spawn_session(key, raw, runtime),
            // smoltcp resets what no socket wants
            _ => self.device.rx.push_back(raw),
        }
    }

    fn spawn_session(&mut self, key: FlowKey, syn: Vec<u8>, runtime: &Arc<ArcSwap<RuntimeState>>) {
        let (_, _, dst_ip, dst_port) = key;
        let rx_buf = SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
        let tx_buf = SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
        let mut socket = tcp::Socket::new(rx_buf, tx_buf);
        socket.set_nagle_enabled(false);
        socket.set_ack_delay(None);
        socket.set_timeout(Some(SmolDuration::from_secs(60)));
        let handle = self.sockets.add(socket);

        let (to_remote_tx, to_remote_rx) = mpsc::channel::<Vec<u8>>(32);
        let (from_remote_tx, from_remote_rx) = mpsc::channel::<Vec<u8>>(32);
        let wake = self.wake.clone();
        let state = runtime.load_full();
        let (ready_tx, ready_rx) = oneshot::channel();

        let task = if is_virtual_dns(dst_ip, dst_port) {
            let upstream = state.dns.clone();
            let _ = ready_tx.send(());
            tokio::spawn(async move {
                let _ = serve_tcp_dns(to_remote_rx, from_remote_tx, wake, upstream).await;
            })
        } else {
            let remote_addr = SocketAddr::new(dst_ip, dst_port);
            let bypass = state.bypass.clone();
            tokio::spawn(async move {
                let _ = relay_tcp_remote(remote_addr, bypass, ready_tx, to_remote_rx, from_remote_tx, &wake).await;
                wake.notify_one();
            })
        };

        self.sessions.insert(
            key,
            TcpSession {
                handle,
                pending: Some((syn, ready_rx)),
                to_remote: Some(to_remote_tx),
                from_remote: from_remote_rx,
                pending_down: Vec::new(),
                pending_offset: 0,
                remote_eof: false,
                abort: task.abort_handle(),
            },
        );
    }

    /// Drives `smoltcp`, exchanges buffers with async tasks, and drains outbound IP packets.
    pub fn poll(&mut self, out: &mut Vec<Vec<u8>>) -> Option<Duration> {
        let now = self.now();
        let _ = self.iface.poll(now, &mut self.device, &mut self.sockets);

        let mut closed = Vec::new();
        for (&key, sess) in &mut self.sessions {
            if let Some((syn, ready)) = &mut sess.pending {
                let connected = ready.try_recv();
                if connected == Err(oneshot::error::TryRecvError::Empty) {
                    continue;
                }
                if connected.is_ok() {
                    let listen_ep = IpListenEndpoint { addr: Some(to_smol_ip(key.2)), port: key.3 };
                    let _ = self.sockets.get_mut::<tcp::Socket>(sess.handle).listen(listen_ep);
                }
                // One at a time, so the SYN cannot reach another session's socket. Without a listener it is reset.
                self.device.rx.push_back(std::mem::take(syn));
                sess.pending = None;
                let _ = self.iface.poll(now, &mut self.device, &mut self.sockets);
            }
            let sock = self.sockets.get_mut::<tcp::Socket>(sess.handle);
            // The client gave up during the handshake.
            if sock.state() == State::Listen {
                closed.push(key);
                continue;
            }

            // Client -> Remote (respect channel capacity for TCP window backpressure).
            if let Some(tx) = &sess.to_remote {
                while sock.can_recv() {
                    let Ok(permit) = tx.try_reserve() else { break };
                    let Ok(chunk) = sock.recv(|data| (data.len(), data.to_vec())) else { break };
                    if chunk.is_empty() {
                        break;
                    }
                    permit.send(chunk);
                }
                if !sock.may_recv() && sock.state() != State::SynReceived {
                    sess.to_remote = None;
                }
            }

            // Remote -> Client.
            while sock.can_send() {
                if sess.pending_offset < sess.pending_down.len() {
                    let remaining = &sess.pending_down[sess.pending_offset..];
                    match sock.send_slice(remaining) {
                        Ok(0) | Err(_) => break,
                        Ok(n) => {
                            sess.pending_offset += n;
                            if sess.pending_offset >= sess.pending_down.len() {
                                sess.pending_down.clear();
                                sess.pending_offset = 0;
                            }
                        }
                    }
                } else if !sess.remote_eof {
                    match sess.from_remote.try_recv() {
                        Ok(chunk) if !chunk.is_empty() => {
                            sess.pending_down = chunk;
                            sess.pending_offset = 0;
                        }
                        Ok(_) => {}
                        Err(mpsc::error::TryRecvError::Empty) => break,
                        Err(mpsc::error::TryRecvError::Disconnected) => {
                            sess.remote_eof = true;
                            sock.close();
                            break;
                        }
                    }
                } else {
                    break;
                }
            }

            if sock.state() == State::Closed || (sess.remote_eof && sess.to_remote.is_none() && !sock.is_active()) {
                closed.push(key);
            }
        }

        for key in closed {
            if let Some(sess) = self.sessions.remove(&key) {
                sess.abort.abort();
                self.sockets.remove(sess.handle);
            }
        }

        let _ = self.iface.poll(self.now(), &mut self.device, &mut self.sockets);
        out.extend(self.device.tx.drain(..));

        self.iface
            .poll_delay(self.now(), &self.sockets)
            .map(|d| Duration::from_millis(d.total_millis().max(1)))
    }

    pub fn shutdown(&mut self) {
        for (_, sess) in self.sessions.drain() {
            sess.abort.abort();
            self.sockets.remove(sess.handle);
        }
    }
}

impl Drop for TcpStack {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn to_smol_ip(ip: IpAddr) -> IpAddress {
    match ip {
        IpAddr::V4(v4) => IpAddress::Ipv4(v4),
        IpAddr::V6(v6) => IpAddress::Ipv6(v6),
    }
}

async fn relay_tcp_remote(
    remote_addr: SocketAddr,
    bypass: Option<Arc<Bypass>>,
    ready: oneshot::Sender<()>,
    mut client_rx: mpsc::Receiver<Vec<u8>>,
    remote_tx: mpsc::Sender<Vec<u8>>,
    wake: &Notify,
) -> io::Result<()> {
    let mut remote = dial(remote_addr).await?;
    let _ = ready.send(());
    wake.notify_one();

    let mut first = Vec::new();
    tokio::select! {
        _ = read_first_message(&mut client_rx, &mut first) => {}
        // the server speaks first
        _ = remote.readable() => {}
    }
    let mut opened = false;
    if let Some(b) = &bypass
        && let Some(host) = b.retryable_host(&first)
    {
        remote = b.open(remote_addr, remote, &first, host).await?;
        opened = true;
    }
    let (mut rr, mut rw) = remote.into_split();

    let up = async {
        if !opened {
            if first.is_empty() {
                read_first_message(&mut client_rx, &mut first).await;
            }
            match &bypass {
                Some(b) => stream::send_first(rw.as_ref(), first, &b.attempts[0]).await?,
                None => rw.write_all(&first).await?,
            }
        }
        while let Some(chunk) = client_rx.recv().await {
            // the stack may be waiting for room in the channel
            wake.notify_one();
            rw.write_all(&chunk).await?;
        }
        let _ = rw.shutdown().await;
        Ok::<(), io::Error>(())
    };

    let down = async {
        let mut buf = vec![0u8; 16 * 1024];
        loop {
            let n = rr.read(&mut buf).await?;
            if n == 0 {
                break;
            }
            if remote_tx.send(buf[..n].to_vec()).await.is_err() {
                break;
            }
            wake.notify_one();
        }
        Ok::<(), io::Error>(())
    };

    tokio::try_join!(up, down).map(|_| ())
}

/// Buffers a fragmented TLS ClientHello so `core_engine::stream` can locate SNI offsets accurately.
async fn read_first_message(rx: &mut mpsc::Receiver<Vec<u8>>, buf: &mut Vec<u8>) {
    let Some(data) = rx.recv().await else { return };
    buf.extend(data);
    while proto::is_client_hello(buf) && buf.len() < proto::tls_record_len(buf) && buf.len() < MAX_FIRST_MSG {
        match timeout(FIRST_MSG_TIMEOUT, rx.recv()).await {
            Ok(Some(more)) => buf.extend_from_slice(&more),
            _ => break,
        }
    }
}

async fn serve_tcp_dns(
    mut client_rx: mpsc::Receiver<Vec<u8>>,
    remote_tx: mpsc::Sender<Vec<u8>>,
    wake: Arc<Notify>,
    upstream: Arc<Server>,
) -> io::Result<()> {
    let mut buf = Vec::new();
    while let Some(chunk) = client_rx.recv().await {
        buf.extend_from_slice(&chunk);
        while buf.len() >= 2 {
            let len = u16::from_be_bytes([buf[0], buf[1]]) as usize;
            if buf.len() < 2 + len {
                break;
            }
            let query = buf[2..2 + len].to_vec();
            buf.drain(..2 + len);
            if let Some(reply) = resolve_query(&upstream, &query, false).await {
                let mut framed = Vec::with_capacity(2 + reply.len());
                framed.extend_from_slice(&(reply.len() as u16).to_be_bytes());
                framed.extend_from_slice(&reply);
                if remote_tx.send(framed).await.is_err() {
                    break;
                }
                wake.notify_one();
            }
        }
    }
    drop(remote_tx);
    wake.notify_one();
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tun::packet::{Transport, parse_ip_packet};
    use smoltcp::wire::{IpProtocol, Ipv4Packet, Ipv4Repr, TcpControl, TcpPacket, TcpRepr, TcpSeqNumber};
    use std::net::Ipv4Addr;
    use tokio::net::TcpListener;

    fn hello(host: &str) -> Vec<u8> {
        let name = [&[0, 0, 0, host.len() as u8 + 5, 0, host.len() as u8 + 3, 0, 0, host.len() as u8], host.as_bytes()].concat();
        let body = [&[3, 3][..], &[7; 32], &[0, 0, 2, 0x13, 1, 1, 0, 0, name.len() as u8], &name].concat();
        let handshake = [&[1, 0, 0, body.len() as u8][..], &body].concat();
        [&[0x16, 3, 1, 0, handshake.len() as u8][..], &handshake].concat()
    }

    fn bypass() -> Arc<Bypass> {
        let strategy = "--split-pos=2 --oob".parse().unwrap();
        Arc::new(Bypass::new(Profile { name: String::new(), strategy, domains: vec!["blocked.com".into()] }))
    }

    /// Answers the ClientHello of each connection with the next of `replies` and returns what the client got.
    async fn relay(bypass: Arc<Bypass>, host: &str, replies: Vec<&'static [u8]>) -> Vec<u8> {
        let server = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = server.local_addr().unwrap();
        let accept = tokio::spawn(async move {
            for reply in replies {
                let (mut c, _) = server.accept().await.unwrap();
                c.read_exact(&mut [0; 40]).await.unwrap();
                c.write_all(reply).await.unwrap();
                c.shutdown().await.unwrap();
                // closing with unread data would reset the connection
                let _ = c.read_to_end(&mut vec![]).await;
            }
        });
        let (up_tx, up_rx) = mpsc::channel(4);
        let (down_tx, mut down_rx) = mpsc::channel(4);
        up_tx.send(hello(host)).await.unwrap();
        drop(up_tx);
        let (ready, _connected) = oneshot::channel();
        let _ = relay_tcp_remote(addr, Some(bypass), ready, up_rx, down_tx, &Notify::new()).await;
        accept.abort();
        down_rx.recv().await.unwrap_or_default()
    }

    #[tokio::test]
    async fn moves_on_to_a_strategy_the_site_accepts() {
        let b = bypass();
        // dropped, then a TLS alert, then a handshake
        assert_eq!(relay(b.clone(), "www.blocked.com", vec![b"", b"\x15bad", b"\x16ok"]).await, b"\x16ok");
        assert_eq!(b.learned.lock().unwrap()["www.blocked.com"], 2);
        // remembered: works at once
        assert_eq!(relay(b, "www.blocked.com", vec![b"\x16again"]).await, b"\x16again");
    }

    #[tokio::test]
    async fn leaves_other_sites_alone() {
        assert_eq!(relay(bypass(), "other.com", vec![b"\x15bad", b"\x16ok"]).await, b"\x15bad");
    }

    /// The TCP flags that answer a SYN to `port` on this machine.
    async fn answer_to_syn(port: u16) -> u8 {
        let runtime = Arc::new(ArcSwap::from_pointee(RuntimeState {
            dns: Arc::new("127.0.0.1:1".parse().unwrap()),
            bypass: None,
            block_quic: true,
        }));
        let (src, dst) = (Ipv4Addr::new(10, 10, 10, 1), Ipv4Addr::LOCALHOST);
        let tcp = TcpRepr {
            src_port: 40000,
            dst_port: port,
            control: TcpControl::Syn,
            seq_number: TcpSeqNumber(1),
            ack_number: None,
            window_len: 65535,
            window_scale: None,
            max_seg_size: Some(1460),
            sack_permitted: false,
            sack_ranges: [None; 3],
            timestamp: None,
            payload: &[],
        };
        let ip = Ipv4Repr { src_addr: src, dst_addr: dst, next_header: IpProtocol::Tcp, payload_len: tcp.buffer_len(), hop_limit: 64 };
        let mut raw = vec![0; ip.buffer_len() + tcp.buffer_len()];
        let caps = ChecksumCapabilities::default();
        ip.emit(&mut Ipv4Packet::new_unchecked(&mut raw), &caps);
        tcp.emit(&mut TcpPacket::new_unchecked(&mut raw[20..]), &src.into(), &dst.into(), &caps);

        let wake = Arc::new(Notify::new());
        let mut stack = TcpStack::new(1500, wake.clone());
        let flow = FlowAddr { src_ip: src.into(), dst_ip: dst.into(), src_port: 40000, dst_port: port };
        let mut out = vec![];
        for _ in 0..2 {
            stack.ingest(raw.clone(), flow, TCP_SYN, &runtime);
        }
        stack.poll(&mut out);
        assert!(out.is_empty(), "answered before the remote did");
        while out.is_empty() {
            timeout(Duration::from_secs(10), wake.notified()).await.unwrap();
            stack.poll(&mut out);
        }
        assert_eq!(out.len(), 1);
        let Some(Transport::Tcp { flags, .. }) = parse_ip_packet(&out[0]) else { panic!() };
        flags
    }

    #[tokio::test]
    async fn accepts_only_what_the_remote_accepts() {
        let server = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = server.local_addr().unwrap().port();
        assert_eq!(answer_to_syn(port).await, TCP_SYN | TCP_ACK);
        drop(server);
        assert_eq!(answer_to_syn(port).await, 0x04 | TCP_ACK);
    }
}
