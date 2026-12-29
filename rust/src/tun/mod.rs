#![cfg_attr(not(unix), allow(dead_code))]

pub mod dns;
pub mod packet;
pub mod tcp;
pub mod udp;

use arc_swap::ArcSwap;
use core_engine::config::Profile;
use dns_resolver::Server;
use packet::{Transport, is_virtual_dns, parse_ip_packet};
use std::{
    io,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    time::Duration,
};
use tcp::TcpStack;
use tokio::{
    sync::{Notify, mpsc},
    time::sleep,
};
use udp::UdpRelay;

/// The same as in QuietboxVpnService.kt. TCP ends in the tunnel, so this may exceed the MTU of the network.
pub const TUN_MTU: usize = 9000;

pub struct RuntimeState {
    pub dns: Arc<Server>,
    pub profile: Option<Arc<Profile>>,
    pub block_quic: bool,
    pub udp_ttl: u8,
}

pub async fn run_packet_loop(
    mut tun_rx: mpsc::Receiver<Vec<u8>>,
    tun_tx: mpsc::Sender<Vec<u8>>,
    runtime: Arc<ArcSwap<RuntimeState>>,
    stop: Arc<AtomicBool>,
) {
    let wake = Arc::new(Notify::new());
    let mut tcp_stack = TcpStack::new(TUN_MTU, wake.clone());
    let mut udp_relay = UdpRelay::new();
    let dns_interceptor = dns::DnsInterceptor::new();
    let mut out_packets = Vec::with_capacity(64);
    let mut next_poll = Duration::from_millis(250);

    while !stop.load(Ordering::Relaxed) {
        tokio::select! {
            maybe_pkt = tun_rx.recv() => {
                let Some(raw) = maybe_pkt else { break };
                dispatch_packet(raw, &mut tcp_stack, &mut udp_relay, &dns_interceptor, &runtime, &tun_tx).await;
                // Drain any immediately queued packets before polling smoltcp to amortize overhead.
                for _ in 0..32 {
                    match tun_rx.try_recv() {
                        Ok(raw) => dispatch_packet(raw, &mut tcp_stack, &mut udp_relay, &dns_interceptor, &runtime, &tun_tx).await,
                        Err(_) => break,
                    }
                }
            }
            _ = wake.notified() => {}
            _ = sleep(next_poll) => {}
        }

        out_packets.clear();
        next_poll = tcp_stack.poll(&mut out_packets).unwrap_or(Duration::from_millis(250));
        for pkt in out_packets.drain(..) {
            if tun_tx.send(pkt).await.is_err() {
                stop.store(true, Ordering::Relaxed);
                break;
            }
        }
    }

    tcp_stack.shutdown();
    udp_relay.shutdown();
}

async fn dispatch_packet(
    raw: Vec<u8>,
    tcp_stack: &mut TcpStack,
    udp_relay: &mut UdpRelay,
    dns_interceptor: &dns::DnsInterceptor,
    runtime: &Arc<ArcSwap<RuntimeState>>,
    tun_tx: &mpsc::Sender<Vec<u8>>,
) {
    let Some(parsed) = parse_ip_packet(&raw) else { return };
    match parsed {
        Transport::Tcp { flow, flags } => {
            tcp_stack.ingest(raw, flow, flags, runtime);
        }
        Transport::Udp { flow, payload } => {
            let state = runtime.load();
            if is_virtual_dns(flow.dst_ip, flow.dst_port) {
                dns_interceptor.handle_udp(state.dns.clone(), flow, payload.to_vec(), tun_tx.clone());
            } else {
                udp_relay.handle(flow, payload, state.block_quic, state.udp_ttl, tun_tx).await;
            }
        }
    }
}

#[cfg(unix)]
pub async fn run_unix_tun(
    tun_fd: i32,
    runtime: Arc<ArcSwap<RuntimeState>>,
    stop: Arc<AtomicBool>,
) -> io::Result<()> {
    use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
    use tokio::io::unix::AsyncFd;

    // SAFETY: Android VpnService.establish().detachFd() transfers sole ownership of `tun_fd` to Rust.
    let owned = unsafe { OwnedFd::from_raw_fd(tun_fd) };
    set_nonblocking(owned.as_raw_fd())?;
    // SAFETY: `owned` is a valid, open non-blocking TUN descriptor owned exclusively by `AsyncFd`.
    let async_fd = Arc::new(unsafe { AsyncFd::register(owned)? });

    let (in_tx, in_rx) = mpsc::channel::<Vec<u8>>(256);
    let (out_tx, mut out_rx) = mpsc::channel::<Vec<u8>>(256);

    let read_fd = async_fd.clone();
    let read_stop = stop.clone();
    // Aborted on drop, which closes the TUN: stopping must not wait for one more packet.
    let mut io_tasks = tokio::task::JoinSet::new();
    io_tasks.spawn(async move {
        let mut buf = vec![0u8; TUN_MTU + 64];
        while !read_stop.load(Ordering::Relaxed) {
            let Ok(mut guard) = read_fd.readable().await else { break };
            let res = guard.try_io(|inner| {
                // SAFETY: `buf` is a valid writable slice and `inner` is an open TUN file descriptor.
                let n = unsafe { libc::read(inner.as_raw_fd(), buf.as_mut_ptr().cast(), buf.len()) };
                if n < 0 { Err(io::Error::last_os_error()) } else { Ok(n as usize) }
            });
            match res {
                Ok(Ok(0)) => break,
                Ok(Ok(n)) => {
                    if in_tx.send(buf[..n].to_vec()).await.is_err() {
                        break;
                    }
                }
                Ok(Err(e)) if e.kind() == io::ErrorKind::Interrupted => {}
                Ok(Err(_)) => break,
                Err(_) => {}
            }
        }
    });

    let write_fd = async_fd;
    let write_stop = stop.clone();
    io_tasks.spawn(async move {
        while !write_stop.load(Ordering::Relaxed) {
            let Some(pkt) = out_rx.recv().await else { break };
            loop {
                let Ok(mut guard) = write_fd.writable().await else { return };
                let res = guard.try_io(|inner| {
                    // SAFETY: `pkt` is a valid readable slice and `inner` is an open TUN file descriptor.
                    let n = unsafe { libc::write(inner.as_raw_fd(), pkt.as_ptr().cast(), pkt.len()) };
                    if n < 0 { Err(io::Error::last_os_error()) } else { Ok(n as usize) }
                });
                match res {
                    Ok(Ok(_)) => break,
                    Ok(Err(e)) if e.kind() == io::ErrorKind::Interrupted => {}
                    Ok(Err(_)) => return,
                    Err(_) => {}
                }
            }
        }
    });

    run_packet_loop(in_rx, out_tx, runtime, stop.clone()).await;
    stop.store(true, Ordering::Relaxed);
    Ok(())
}

#[cfg(unix)]
fn set_nonblocking(fd: i32) -> io::Result<()> {
    // SAFETY: Standard POSIX fcntl call on a valid file descriptor.
    let flags = unsafe { libc::fcntl(fd, libc::F_GETFL) };
    if flags < 0 {
        return Err(io::Error::last_os_error());
    }
    // SAFETY: Sets O_NONBLOCK without clearing existing descriptor flags.
    if unsafe { libc::fcntl(fd, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
        return Err(io::Error::last_os_error());
    }
    Ok(())
}

#[cfg(not(unix))]
pub async fn run_unix_tun(
    _tun_fd: i32,
    _runtime: Arc<ArcSwap<RuntimeState>>,
    _stop: Arc<AtomicBool>,
) -> io::Result<()> {
    Err(io::Error::new(io::ErrorKind::Unsupported, "TUN file descriptors require Unix/Android"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use hickory_proto::{
        op::{Message, MessageType, Query},
        rr::{Name, RData, Record, RecordType, rdata::A},
    };
    use packet::{VIRTUAL_DNS_V4, build_udp_packet};
    use std::net::{IpAddr, Ipv4Addr};
    use tokio::net::UdpSocket;

    #[tokio::test]
    async fn intercepts_virtual_dns_over_tun() {
        let mock_dns = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let mock_addr = mock_dns.local_addr().unwrap();
        let dns_task = tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            let (n, peer) = mock_dns.recv_from(&mut buf).await.unwrap();
            let mut m = Message::from_vec(&buf[..n]).unwrap();
            m.metadata.message_type = MessageType::Response;
            let name = m.queries[0].name.clone();
            m.add_answer(Record::from_rdata(name, 60, RData::A(A::new(203, 0, 113, 42))));
            mock_dns.send_to(&m.to_vec().unwrap(), peer).await.unwrap();
        });

        let upstream: Server = mock_addr.to_string().parse().unwrap();
        let runtime = Arc::new(ArcSwap::from_pointee(RuntimeState {
            dns: Arc::new(upstream),
            profile: None,
            block_quic: true,
            udp_ttl: 5,
        }));
        let stop = Arc::new(AtomicBool::new(false));
        let (in_tx, in_rx) = mpsc::channel(16);
        let (out_tx, mut out_rx) = mpsc::channel(16);

        let loop_stop = stop.clone();
        let loop_task = tokio::spawn(run_packet_loop(in_rx, out_tx, runtime, loop_stop));

        let mut q = Message::query();
        q.metadata.id = 0x1234;
        q.metadata.recursion_desired = true;
        q.add_query(Query::query(Name::from_utf8("discord.com.").unwrap(), RecordType::A));
        let pkt = build_udp_packet(
            IpAddr::V4(Ipv4Addr::new(10, 10, 10, 1)),
            IpAddr::V4(VIRTUAL_DNS_V4),
            54321,
            53,
            &q.to_vec().unwrap(),
        )
        .unwrap();
        in_tx.send(pkt).await.unwrap();

        let reply_pkt = tokio::time::timeout(Duration::from_secs(3), out_rx.recv())
            .await
            .unwrap()
            .unwrap();
        match parse_ip_packet(&reply_pkt).unwrap() {
            Transport::Udp { flow, payload } => {
                assert_eq!(flow.src_ip, IpAddr::V4(VIRTUAL_DNS_V4));
                assert_eq!(flow.dst_ip, IpAddr::V4(Ipv4Addr::new(10, 10, 10, 1)));
                assert_eq!((flow.src_port, flow.dst_port), (53, 54321));
                let msg = Message::from_vec(payload).unwrap();
                assert_eq!(msg.metadata.id, 0x1234);
                assert_eq!(msg.answers[0].data.ip_addr(), Some(IpAddr::V4(Ipv4Addr::new(203, 0, 113, 42))));
            }
            _ => panic!("expected UDP DNS response"),
        }

        stop.store(true, Ordering::Relaxed);
        drop(in_tx);
        let _ = loop_task.await;
        dns_task.abort();
    }
}
