use crate::tun::packet::{FlowAddr, build_udp_packet};
use dns_resolver::Server;
use hickory_proto::{op::{Message, ResponseCode}, rr::RecordType};
use std::sync::Arc;
use tokio::sync::{Semaphore, mpsc};

const MAX_IN_FLIGHT_DNS: usize = 256;

pub struct DnsInterceptor {
    limit: Arc<Semaphore>,
}

impl DnsInterceptor {
    pub fn new() -> Self {
        Self { limit: Arc::new(Semaphore::new(MAX_IN_FLIGHT_DNS)) }
    }

    pub fn handle_udp(
        &self,
        upstream: Arc<Server>,
        flow: FlowAddr,
        query: Vec<u8>,
        tun_tx: mpsc::Sender<Vec<u8>>,
    ) {
        let Ok(permit) = self.limit.clone().try_acquire_owned() else {
            return;
        };
        tokio::spawn(async move {
            let _permit = permit;
            if let Some(reply) = resolve_query(&upstream, &query, true).await
                && let Some(pkt) =
                    build_udp_packet(flow.dst_ip, flow.src_ip, flow.dst_port, flow.src_port, &reply)
            {
                let _ = tun_tx.send(pkt).await;
            }
        });
    }
}

pub async fn resolve_query(upstream: &Server, query: &[u8], udp: bool) -> Option<Vec<u8>> {
    let q = Message::from_vec(query).ok()?;
    // The tunnel accepts every connection before it reaches the server, so apps would not fall back to IPv4 by themselves.
    if q.queries.iter().any(|q| q.query_type() == RecordType::AAAA) && !has_ipv6() {
        return empty_reply(q, ResponseCode::NoError);
    }
    match upstream.exchange(query).await {
        Ok(a) if udp && a.len() > q.max_payload() as usize => {
            Message::from_vec(&a).ok()?.truncate().to_vec().ok()
        }
        Ok(a) => Some(a),
        Err(_) => empty_reply(q, ResponseCode::ServFail),
    }
}

fn empty_reply(q: Message, code: ResponseCode) -> Option<Vec<u8>> {
    let mut m = Message::error_msg(q.metadata.id, q.metadata.op_code, code);
    m.metadata.recursion_desired = q.metadata.recursion_desired;
    m.metadata.recursion_available = true;
    m.add_queries(q.queries);
    m.to_vec().ok()
}

/// Whether the network under the VPN has a route to the IPv6 internet. Connecting a UDP socket sends nothing.
fn has_ipv6() -> bool {
    std::net::UdpSocket::bind("[::]:0").and_then(|s| s.connect("[2606:4700:4700::1111]:53")).is_ok()
}
