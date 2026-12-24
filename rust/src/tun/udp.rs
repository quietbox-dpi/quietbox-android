use crate::tun::packet::{FlowAddr, build_udp_packet};
use core_engine::proto;
use std::{
    collections::HashMap,
    net::{IpAddr, SocketAddr},
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::{net::UdpSocket, sync::mpsc};

const MAX_UDP_SESSIONS: usize = 128;
const UDP_IDLE_TIMEOUT: Duration = Duration::from_secs(60);

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
struct NatKey {
    client_ip: IpAddr,
    client_port: u16,
}

struct NatEntry {
    socket: Arc<UdpSocket>,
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
        let socket = if let Some(entry) = self.sessions.get_mut(&key) {
            entry.last_seen = now;
            entry.socket.clone()
        } else {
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
                NatEntry { socket: sock.clone(), last_seen: now, abort: task.abort_handle() },
            );
            sock
        };

        let _ = socket
            .send_to(payload, SocketAddr::new(flow.dst_ip, flow.dst_port))
            .await;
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
