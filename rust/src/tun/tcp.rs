use crate::tun::{
    RuntimeState,
    dns::resolve_query,
    packet::{FlowAddr, TCP_ACK, TCP_SYN, is_virtual_dns},
};
use arc_swap::ArcSwap;
use core_engine::{config::Profile, proto, stream};
use dns_resolver::Server;
use smoltcp::{
    iface::{Config as IfaceConfig, Interface, SocketHandle, SocketSet},
    phy::{Checksum, ChecksumCapabilities, Device, DeviceCapabilities, Medium, RxToken, TxToken},
    socket::tcp::{self, SocketBuffer, State},
    time::{Duration as SmolDuration, Instant as SmolInstant},
    wire::{HardwareAddress, IpAddress, IpCidr, IpListenEndpoint, Ipv4Address, Ipv6Address},
};
use std::{
    collections::{HashMap, VecDeque},
    io,
    net::{IpAddr, SocketAddr},
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
    sync::{Notify, mpsc},
    time::timeout,
};

const MAX_TCP_SESSIONS: usize = 256;
const TCP_BUF_SIZE: usize = 128 * 1024;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(6);
const FIRST_MSG_TIMEOUT: Duration = Duration::from_secs(1);
const MAX_FIRST_MSG: usize = 16 * 1024;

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
        // the packets come from this device's memory, so checking them is wasted time
        caps.checksum = ChecksumCapabilities::default();
        caps.checksum.ipv4 = Checksum::Tx;
        caps.checksum.tcp = Checksum::Tx;
        caps
    }
}

struct TcpSession {
    handle: SocketHandle,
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
        if is_syn && !self.sessions.contains_key(&key) {
            if self.sessions.len() >= MAX_TCP_SESSIONS {
                return;
            }
            self.spawn_session(key, runtime);
        }
        self.device.rx.push_back(raw);
    }

    fn spawn_session(&mut self, key: FlowKey, runtime: &Arc<ArcSwap<RuntimeState>>) {
        let (_, _, dst_ip, dst_port) = key;
        let rx_buf = SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
        let tx_buf = SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
        let mut socket = tcp::Socket::new(rx_buf, tx_buf);
        socket.set_nagle_enabled(false);
        socket.set_ack_delay(None);
        socket.set_timeout(Some(SmolDuration::from_secs(60)));
        let listen_ep = IpListenEndpoint { addr: Some(to_smol_ip(dst_ip)), port: dst_port };
        if socket.listen(listen_ep).is_err() {
            return;
        }
        let handle = self.sockets.add(socket);

        let (to_remote_tx, to_remote_rx) = mpsc::channel::<Vec<u8>>(32);
        let (from_remote_tx, from_remote_rx) = mpsc::channel::<Vec<u8>>(32);
        let wake = self.wake.clone();
        let state = runtime.load_full();

        let task = if is_virtual_dns(dst_ip, dst_port) {
            let upstream = state.dns.clone();
            tokio::spawn(async move {
                let _ = serve_tcp_dns(to_remote_rx, from_remote_tx, wake, upstream).await;
            })
        } else {
            let remote_addr = SocketAddr::new(dst_ip, dst_port);
            let profile = state.profile.clone();
            tokio::spawn(async move {
                let _ = relay_tcp_remote(remote_addr, profile, to_remote_rx, from_remote_tx, wake).await;
            })
        };

        self.sessions.insert(
            key,
            TcpSession {
                handle,
                to_remote: Some(to_remote_tx),
                from_remote: from_remote_rx,
                pending_down: Vec::new(),
                pending_offset: 0,
                remote_eof: false,
                abort: task.abort_handle(),
            },
        );
    }

    pub fn poll(&mut self, out: &mut Vec<Vec<u8>>) -> Option<Duration> {
        let now = self.now();
        let _ = self.iface.poll(now, &mut self.device, &mut self.sockets);

        let mut closed = Vec::new();
        for (&key, sess) in &mut self.sessions {
            let sock = self.sockets.get_mut::<tcp::Socket>(sess.handle);

            if let Some(tx) = &sess.to_remote {
                while sock.can_recv() {
                    let Ok(permit) = tx.try_reserve() else { break };
                    let Ok(chunk) = sock.recv(|data| (data.len(), data.to_vec())) else { break };
                    if chunk.is_empty() {
                        break;
                    }
                    permit.send(chunk);
                }
                if !sock.may_recv() && sock.state() != State::Listen && sock.state() != State::SynReceived {
                    sess.to_remote = None;
                }
            }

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
    profile: Option<Arc<Profile>>,
    mut client_rx: mpsc::Receiver<Vec<u8>>,
    remote_tx: mpsc::Sender<Vec<u8>>,
    wake: Arc<Notify>,
) -> io::Result<()> {
    let mut remote = timeout(CONNECT_TIMEOUT, TcpStream::connect(remote_addr)).await??;
    remote.set_nodelay(true)?;
    // some servers, e.g. for mail, speak first
    let first = tokio::select! {
        biased;
        chunk = client_rx.recv() => chunk,
        _ = remote.readable() => None,
    };
    if let Some(first) = first {
        let first = complete_first_message(first, &mut client_rx).await;
        match &profile {
            Some(p) => remote = stream::send_until_answered(remote, first, p).await?,
            None => remote.write_all(&first).await?,
        }
    }
    let (mut rr, mut rw) = remote.into_split();

    let up = async {
        while let Some(chunk) = client_rx.recv().await {
            rw.write_all(&chunk).await?;
            if client_rx.is_empty() {
                wake.notify_one(); // the stack stops reading while this channel is full
            }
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

    let res = tokio::try_join!(up, down).map(|_| ());
    drop(remote_tx);
    wake.notify_one();
    res
}

/// Buffers a fragmented TLS ClientHello so `core_engine::stream` can locate SNI offsets accurately.
async fn complete_first_message(mut buf: Vec<u8>, rx: &mut mpsc::Receiver<Vec<u8>>) -> Vec<u8> {
    while proto::is_client_hello(&buf) && buf.len() < proto::tls_record_len(&buf) && buf.len() < MAX_FIRST_MSG {
        match timeout(FIRST_MSG_TIMEOUT, rx.recv()).await {
            Ok(Some(more)) => buf.extend_from_slice(&more),
            _ => break,
        }
    }
    buf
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
