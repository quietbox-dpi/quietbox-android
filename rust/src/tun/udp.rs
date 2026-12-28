use crate::tun::packet::{FlowAddr, build_udp_packet};
use core_engine::{net, proto};
use std::{
    collections::{HashMap, HashSet},
    net::{IpAddr, SocketAddr},
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::{net::UdpSocket, sync::mpsc};

const MAX_UDP_SESSIONS: usize = 128;
/// Per session, so that an app with very many peers does not fill the memory; later ones get no decoys.
const MAX_DECOYED: usize = 1024;
const UDP_IDLE_TIMEOUT: Duration = Duration::from_secs(60);

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
struct NatKey {
    client_ip: IpAddr,
    client_port: u16,
}

struct NatEntry {
    socket: Arc<UdpSocket>,
    /// Peers that decoys were sent to.
    decoyed: HashSet<SocketAddr>,
    last_seen: Instant,
    abort: tokio::task::AbortHandle,
}

pub struct UdpRelay {
    sessions: HashMap<NatKey, NatEntry>,
    last_purge: Instant,
}

impl UdpRelay {
    pub fn new() -> Self {
        Self { sessions: HashMap::new(), last_purge: Instant::now() }
    }

    pub async fn handle(
        &mut self,
        flow: FlowAddr,
        payload: &[u8],
        block_quic: bool,
        decoy_ttl: u8,
        tun_tx: &mpsc::Sender<Vec<u8>>,
    ) {
        if should_drop_quic(flow.dst_port, payload, block_quic) {
            return;
        }
        let now = Instant::now();
        if now.duration_since(self.last_purge) >= Duration::from_secs(15) {
            self.purge(now);
            self.last_purge = now;
        }

        let key = NatKey { client_ip: flow.src_ip, client_port: flow.src_port };
        if !self.sessions.contains_key(&key) {
            if self.sessions.len() >= MAX_UDP_SESSIONS {
                self.evict_oldest();
            }
            let bind_addr: SocketAddr = match flow.dst_ip {
                IpAddr::V4(_) => "0.0.0.0:0".parse().expect("valid v4 bind"),
                IpAddr::V6(_) => "[::]:0".parse().expect("valid v6 bind"),
            };
            let Ok(sock) = UdpSocket::bind(bind_addr).await else { return };
            let sock = Arc::new(sock);
            let recv_sock = sock.clone();
            let tx = tun_tx.clone();
            let src_ip = flow.src_ip;
            let src_port = flow.src_port;
            let task = tokio::spawn(async move {
                let mut buf = vec![0u8; 4096];
                loop {
                    let Ok((n, peer)) = recv_sock.recv_from(&mut buf).await else { break };
                    if let Some(pkt) = build_udp_packet(peer.ip(), src_ip, peer.port(), src_port, &buf[..n])
                        && tx.send(pkt).await.is_err()
                    {
                        break;
                    }
                }
            });
            self.sessions.insert(
                key,
                NatEntry { socket: sock, decoyed: HashSet::new(), last_seen: now, abort: task.abort_handle() },
            );
        }
        let Some(entry) = self.sessions.get_mut(&key) else { return };
        entry.last_seen = now;
        let to = SocketAddr::new(flow.dst_ip, flow.dst_port);
        if net::is_remote(to.ip())
            && entry.decoyed.len() < MAX_DECOYED
            && entry.decoyed.insert(to)
            && net::send_decoys(&entry.socket, to, payload, decoy_ttl).await.is_err()
        {
            // the TTL may still be low, so the next packet needs a new socket
            if let Some(entry) = self.sessions.remove(&key) {
                entry.abort.abort();
            }
            return;
        }
        let _ = entry.socket.send_to(payload, to).await;
    }

    pub fn shutdown(&mut self) {
        for (_, entry) in self.sessions.drain() {
            entry.abort.abort();
        }
    }

    fn purge(&mut self, now: Instant) {
        self.sessions.retain(|_, entry| {
            let alive = now.duration_since(entry.last_seen) < UDP_IDLE_TIMEOUT;
            if !alive {
                entry.abort.abort();
            }
            alive
        });
    }

    fn evict_oldest(&mut self) {
        if let Some(oldest) = self
            .sessions
            .iter()
            .min_by_key(|(_, e)| e.last_seen)
            .map(|(k, _)| *k)
            && let Some(entry) = self.sessions.remove(&oldest)
        {
            entry.abort.abort();
        }
    }
}

impl Drop for UdpRelay {
    fn drop(&mut self) {
        self.shutdown();
    }
}

/// Drops QUIC Initial datagrams on UDP/443 when enabled so clients fall back to TCP+TLS.
pub fn should_drop_quic(dst_port: u16, payload: &[u8], block_quic: bool) -> bool {
    block_quic && dst_port == 443 && proto::is_quic_initial(payload)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn relays_both_ways() {
        let server = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let to = server.local_addr().unwrap();
        let flow = FlowAddr { src_ip: "10.10.10.1".parse().unwrap(), dst_ip: to.ip(), src_port: 40000, dst_port: to.port() };
        let (tx, mut rx) = mpsc::channel(4);
        let mut relay = UdpRelay::new();
        let mut buf = [0; 100];
        for data in [b"one", b"two"] {
            relay.handle(flow, data, true, 5, &tx).await;
            // no decoys to a near address
            let (n, from) = server.recv_from(&mut buf).await.unwrap();
            assert_eq!(&buf[..n], data);
            server.send_to(data, from).await.unwrap();
            assert!(rx.recv().await.unwrap().ends_with(data));
        }
        assert_eq!(relay.sessions.len(), 1);
    }

    #[test]
    fn drops_only_quic_initial_on_443() {
        let mut quic = vec![0xC3];
        quic.extend(1u32.to_be_bytes());
        quic.extend([8, 1, 2, 3, 4, 5, 6, 7, 8, 0, 3, 9, 9, 9]);
        quic.extend((0x4000 | (1200 - 21u16)).to_be_bytes());
        quic.resize(1200, 0xAB);

        assert!(should_drop_quic(443, &quic, true));
        assert!(!should_drop_quic(443, &quic, false));
        assert!(!should_drop_quic(50000, &quic, true));
        assert!(!should_drop_quic(443, b"not quic", true));
    }
}
