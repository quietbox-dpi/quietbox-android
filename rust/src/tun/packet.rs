use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

pub const PROTO_TCP: u8 = 6;
pub const PROTO_UDP: u8 = 17;

pub const TCP_SYN: u8 = 0x02;
pub const TCP_ACK: u8 = 0x10;

pub const VIRTUAL_DNS_V4: Ipv4Addr = Ipv4Addr::new(10, 10, 10, 2);
pub const VIRTUAL_DNS_V6: Ipv6Addr = Ipv6Addr::new(0xfd00, 0x0010, 0x0010, 0, 0, 0, 0, 2);

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FlowAddr {
    pub src_ip: IpAddr,
    pub dst_ip: IpAddr,
    pub src_port: u16,
    pub dst_port: u16,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Transport<'a> {
    Tcp {
        flow: FlowAddr,
        flags: u8,
    },
    Udp {
        flow: FlowAddr,
        payload: &'a [u8],
    },
}

/// Parses the IPv4/IPv6 header and L4 transport header from a raw TUN IP packet.
pub fn parse_ip_packet(raw: &[u8]) -> Option<Transport<'_>> {
    let version = raw.first()? >> 4;
    let (src_ip, dst_ip, proto, l4) = match version {
        4 => {
            if raw.len() < 20 {
                return None;
            }
            let ihl = ((raw[0] & 0x0f) as usize) * 4;
            if ihl < 20 || raw.len() < ihl {
                return None;
            }
            let total_len = u16::from_be_bytes([raw[2], raw[3]]) as usize;
            let end = total_len.min(raw.len());
            if end < ihl {
                return None;
            }
            // Ignore non-first IPv4 fragments at L4 inspection.
            let frag_off = u16::from_be_bytes([raw[6], raw[7]]) & 0x1fff;
            if frag_off != 0 {
                return None;
            }
            let src = IpAddr::V4(Ipv4Addr::new(raw[12], raw[13], raw[14], raw[15]));
            let dst = IpAddr::V4(Ipv4Addr::new(raw[16], raw[17], raw[18], raw[19]));
            (src, dst, raw[9], &raw[ihl..end])
        }
        6 => {
            if raw.len() < 40 {
                return None;
            }
            let payload_len = u16::from_be_bytes([raw[4], raw[5]]) as usize;
            let end = (40 + payload_len).min(raw.len());
            let mut src = [0u8; 16];
            let mut dst = [0u8; 16];
            src.copy_from_slice(&raw[8..24]);
            dst.copy_from_slice(&raw[24..40]);
            (IpAddr::V6(Ipv6Addr::from(src)), IpAddr::V6(Ipv6Addr::from(dst)), raw[6], &raw[40..end])
        }
        _ => return None,
    };

    match proto {
        PROTO_TCP => {
            if l4.len() < 20 {
                return None;
            }
            let src_port = u16::from_be_bytes([l4[0], l4[1]]);
            let dst_port = u16::from_be_bytes([l4[2], l4[3]]);
            let flags = l4[13];
            Some(Transport::Tcp {
                flow: FlowAddr { src_ip, dst_ip, src_port, dst_port },
                flags,
            })
        }
        PROTO_UDP => {
            if l4.len() < 8 {
                return None;
            }
            let src_port = u16::from_be_bytes([l4[0], l4[1]]);
            let dst_port = u16::from_be_bytes([l4[2], l4[3]]);
            let udp_len = u16::from_be_bytes([l4[4], l4[5]]) as usize;
            if udp_len < 8 || udp_len > l4.len() {
                return None;
            }
            Some(Transport::Udp {
                flow: FlowAddr { src_ip, dst_ip, src_port, dst_port },
                payload: &l4[8..udp_len],
            })
        }
        _ => None,
    }
}

pub fn is_virtual_dns(ip: IpAddr, port: u16) -> bool {
    port == 53 || ip == IpAddr::V4(VIRTUAL_DNS_V4) || ip == IpAddr::V6(VIRTUAL_DNS_V6)
}

/// Builds a complete IPv4 or IPv6 UDP packet with valid header and transport checksums.
pub fn build_udp_packet(
    src_ip: IpAddr,
    dst_ip: IpAddr,
    src_port: u16,
    dst_port: u16,
    payload: &[u8],
) -> Option<Vec<u8>> {
    let udp_len = 8usize.checked_add(payload.len())?;
    if udp_len > u16::MAX as usize {
        return None;
    }

    match (src_ip, dst_ip) {
        (IpAddr::V4(src), IpAddr::V4(dst)) => {
            let total_len = 20usize.checked_add(udp_len)?;
            if total_len > u16::MAX as usize {
                return None;
            }
            let mut pkt = vec![0u8; total_len];
            pkt[0] = 0x45;
            pkt[2..4].copy_from_slice(&(total_len as u16).to_be_bytes());
            pkt[6] = 0x40; // DF
            pkt[8] = 64;   // TTL
            pkt[9] = PROTO_UDP;
            pkt[12..16].copy_from_slice(&src.octets());
            pkt[16..20].copy_from_slice(&dst.octets());
            let ip_sum = internet_checksum(&pkt[..20]);
            pkt[10..12].copy_from_slice(&ip_sum.to_be_bytes());

            let udp = &mut pkt[20..];
            udp[0..2].copy_from_slice(&src_port.to_be_bytes());
            udp[2..4].copy_from_slice(&dst_port.to_be_bytes());
            udp[4..6].copy_from_slice(&(udp_len as u16).to_be_bytes());
            udp[8..].copy_from_slice(payload);
            let sum = udp_checksum_v4(src, dst, udp);
            udp[6..8].copy_from_slice(&sum.to_be_bytes());
            Some(pkt)
        }
        (IpAddr::V6(src), IpAddr::V6(dst)) => {
            let mut pkt = vec![0u8; 40 + udp_len];
            pkt[0] = 0x60;
            pkt[4..6].copy_from_slice(&(udp_len as u16).to_be_bytes());
            pkt[6] = PROTO_UDP;
            pkt[7] = 64; // Hop Limit
            pkt[8..24].copy_from_slice(&src.octets());
            pkt[24..40].copy_from_slice(&dst.octets());

            let udp = &mut pkt[40..];
            udp[0..2].copy_from_slice(&src_port.to_be_bytes());
            udp[2..4].copy_from_slice(&dst_port.to_be_bytes());
            udp[4..6].copy_from_slice(&(udp_len as u16).to_be_bytes());
            udp[8..].copy_from_slice(payload);
            let sum = udp_checksum_v6(src, dst, udp);
            udp[6..8].copy_from_slice(&sum.to_be_bytes());
            Some(pkt)
        }
        _ => None,
    }
}

fn sum_bytes(mut acc: u32, data: &[u8]) -> u32 {
    let (chunks, remainder) = data.as_chunks::<2>();
    for &c in chunks {
        acc += u16::from_be_bytes(c) as u32;
    }
    if let Some(&rem) = remainder.first() {
        acc += (rem as u32) << 8;
    }
    acc
}

fn finish_checksum(mut acc: u32) -> u16 {
    while (acc >> 16) != 0 {
        acc = (acc & 0xffff) + (acc >> 16);
    }
    !(acc as u16)
}

fn internet_checksum(data: &[u8]) -> u16 {
    finish_checksum(sum_bytes(0, data))
}

fn udp_checksum_v4(src: Ipv4Addr, dst: Ipv4Addr, udp: &[u8]) -> u16 {
    let mut acc = 0u32;
    acc = sum_bytes(acc, &src.octets());
    acc = sum_bytes(acc, &dst.octets());
    acc += PROTO_UDP as u32;
    acc += udp.len() as u32;
    acc = sum_bytes(acc, udp);
    let c = finish_checksum(acc);
    if c == 0 { 0xffff } else { c }
}

fn udp_checksum_v6(src: Ipv6Addr, dst: Ipv6Addr, udp: &[u8]) -> u16 {
    let mut acc = 0u32;
    acc = sum_bytes(acc, &src.octets());
    acc = sum_bytes(acc, &dst.octets());
    acc += udp.len() as u32;
    acc += PROTO_UDP as u32;
    acc = sum_bytes(acc, udp);
    let c = finish_checksum(acc);
    if c == 0 { 0xffff } else { c }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_udp_v4_and_v6() {
        let payload = b"hello dns";
        let v4 = build_udp_packet(
            IpAddr::V4(VIRTUAL_DNS_V4),
            IpAddr::V4(Ipv4Addr::new(10, 10, 10, 1)),
            53,
            51234,
            payload,
        )
        .unwrap();
        assert_eq!(internet_checksum(&v4[..20]), 0);
        match parse_ip_packet(&v4).unwrap() {
            Transport::Udp { flow, payload: got } => {
                assert_eq!(flow.src_ip, IpAddr::V4(VIRTUAL_DNS_V4));
                assert_eq!(flow.dst_ip, IpAddr::V4(Ipv4Addr::new(10, 10, 10, 1)));
                assert_eq!((flow.src_port, flow.dst_port), (53, 51234));
                assert_eq!(got, payload);
            }
            _ => panic!("expected UDP"),
        }

        let v6 = build_udp_packet(
            IpAddr::V6(VIRTUAL_DNS_V6),
            IpAddr::V6(Ipv6Addr::new(0xfd00, 0x0010, 0x0010, 0, 0, 0, 0, 1)),
            53,
            40000,
            payload,
        )
        .unwrap();
        match parse_ip_packet(&v6).unwrap() {
            Transport::Udp { flow, payload: got } => {
                assert_eq!(flow.src_ip, IpAddr::V6(VIRTUAL_DNS_V6));
                assert_eq!(flow.dst_ip, IpAddr::V6(Ipv6Addr::new(0xfd00, 0x0010, 0x0010, 0, 0, 0, 0, 1)));
                assert_eq!((flow.src_port, flow.dst_port), (53, 40000));
                assert_eq!(got, payload);
            }
            _ => panic!("expected UDP"),
        }
    }
}
