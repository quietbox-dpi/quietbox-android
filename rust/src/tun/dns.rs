use crate::tun::packet::{FlowAddr, build_udp_packet};
use dns_resolver::Server;
use hickory_proto::op::{Message, ResponseCode};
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

/// Resolves a raw wire-format DNS query against `upstream`, returning SERVFAIL on upstream error.
pub async fn resolve_query(upstream: &Server, query: &[u8], udp: bool) -> Option<Vec<u8>> {
    let q = Message::from_vec(query).ok()?;
    match upstream.exchange(query).await {
        Ok(a) if udp && a.len() > q.max_payload() as usize => {
            Message::from_vec(&a).ok()?.truncate().to_vec().ok()
        }
        Ok(a) => Some(a),
        Err(_) => {
            let mut m = Message::error_msg(q.metadata.id, q.metadata.op_code, ResponseCode::ServFail);
            m.metadata.recursion_desired = q.metadata.recursion_desired;
            m.add_queries(q.queries);
            m.to_vec().ok()
        }
    }
}
