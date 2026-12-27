use blockcheck::{Event, ProxyRunner, Route, Runner, Status};
use core_engine::strategy::{Kind, Strategy};
use dns_resolver::{BenchResult, Protocol, Server};
use std::{
    sync::{Arc, Mutex},
    time::Instant,
};
use tokio::task::AbortHandle;

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum UiDnsProtocol {
    DoH,
    DoT,
    Plain,
}

impl From<Protocol> for UiDnsProtocol {
    fn from(p: Protocol) -> Self {
        match p {
            Protocol::DoH => UiDnsProtocol::DoH,
            Protocol::DoT => UiDnsProtocol::DoT,
            Protocol::Plain => UiDnsProtocol::Plain,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiBenchResult {
    pub spec: String,
    pub name: String,
    pub protocol: UiDnsProtocol,
    pub latency_ms: Option<i64>,
    pub poisoned: bool,
}

impl From<BenchResult> for UiBenchResult {
    fn from(r: BenchResult) -> Self {
        Self {
            spec: r.spec,
            name: r.name,
            protocol: r.protocol.into(),
            latency_ms: r.latency.map(|d| d.as_millis().max(1) as i64),
            poisoned: r.poisoned,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum UiSiteStatus {
    Ok,
    DnsFailed,
    ConnectFailed,
    Reset,
    Timeout,
    BadCertificate,
    TlsFailed,
}

impl From<Status> for UiSiteStatus {
    fn from(s: Status) -> Self {
        match s {
            Status::Ok => UiSiteStatus::Ok,
            Status::DnsFailed => UiSiteStatus::DnsFailed,
            Status::ConnectFailed => UiSiteStatus::ConnectFailed,
            Status::Reset => UiSiteStatus::Reset,
            Status::Timeout => UiSiteStatus::Timeout,
            Status::BadCertificate => UiSiteStatus::BadCertificate,
            Status::TlsFailed => UiSiteStatus::TlsFailed,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiSiteReport {
    pub domain: String,
    pub status: UiSiteStatus,
    pub is_dpi_blocked: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiScanReport {
    pub baseline: Vec<UiSiteReport>,
    pub blocked_count: i32,
    pub winner_strategy: Option<String>,
    pub opened_domains: Vec<String>,
    pub recommended_dns: String,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiHealthResult {
    pub dns_latency_ms: Option<i64>,
    pub bypass_open: bool,
}

#[uniffi::export(callback_interface)]
pub trait ScanCallback: Send + Sync {
    fn on_dns_results(&self, results: Vec<UiBenchResult>, recommended_spec: Option<String>);
    fn on_baseline(&self, domain: String, status: UiSiteStatus, is_dpi_blocked: bool);
    fn on_trying(&self, index: i32, total: i32, strategy: String);
    fn on_probe(&self, domain: String, status: UiSiteStatus, is_dpi_blocked: bool);
    fn on_complete(&self, report: UiScanReport);
    fn on_error(&self, message: String);
}

pub async fn run_dns_benchmark(specs: Vec<String>, domains: Vec<String>) -> Vec<UiBenchResult> {
    let servers: Vec<Arc<Server>> = specs
        .into_iter()
        .filter_map(|s| s.parse::<Server>().ok().map(Arc::new))
        .collect();
    let test_domains = if domains.is_empty() { vec!["example.com".into()] } else { domains };
    dns_resolver::benchmark(servers, &test_domains)
        .await
        .into_iter()
        .map(UiBenchResult::from)
        .collect()
}

pub fn recommend_dns_spec(results: &[UiBenchResult]) -> Option<String> {
    results
        .iter()
        .filter(|r| r.latency_ms.is_some() && !r.poisoned)
        .min_by_key(|r| (protocol_rank(r.protocol), r.latency_ms.unwrap_or(i64::MAX)))
        .map(|r| r.spec.clone())
}

fn protocol_rank(p: UiDnsProtocol) -> u8 {
    match p {
        UiDnsProtocol::DoH => 0,
        UiDnsProtocol::DoT => 1,
        UiDnsProtocol::Plain => 2,
    }
}

pub fn spawn_scan(
    handle: &Arc<RuntimeHandle>,
    active_scan: &Arc<Mutex<Option<AbortHandle>>>,
    domains: Vec<String>,
    dns_specs: Vec<String>,
    callback: Box<dyn ScanCallback>,
) {
    cancel_scan(active_scan);
    let task = handle.rt.spawn(async move {
        let servers: Vec<Arc<Server>> = dns_specs
            .into_iter()
            .filter_map(|s| s.parse::<Server>().ok().map(Arc::new))
            .collect();
        let results = dns_resolver::benchmark(servers, &domains).await;
        let recommended = dns_resolver::recommend(&results).map(|r| r.spec.clone());
        let ui_results: Vec<UiBenchResult> = results.into_iter().map(UiBenchResult::from).collect();
        callback.on_dns_results(ui_results, recommended.clone());

        let Some(best_dns) = recommended else {
            callback.on_error("no usable DNS server answered".into());
            return;
        };
        let Ok(resolver) = best_dns.parse::<Server>().map(Arc::new) else {
            callback.on_error("invalid recommended DNS server".into());
            return;
        };

        let mut runner = ProxyRunner::default();
        let mut candidates = blockcheck::stream_candidates();
        // The first one to open every probed site wins, but many other servers never answer after urgent data.
        candidates.sort_by_key(|s| matches!(&s.kind, Kind::Stream(t) if t.oob));
        let cb_ref = &*callback;
        match blockcheck::scan(&domains, resolver, &candidates, &mut runner, |ev| match ev {
            Event::Baseline(d, st) => cb_ref.on_baseline(d, st.into(), st.is_dpi()),
            Event::Trying { index, total, strategy } => {
                cb_ref.on_trying(index as i32, total as i32, strategy);
            }
            Event::Probe(d, st) => cb_ref.on_probe(d, st.into(), st.is_dpi()),
        })
        .await
        {
            Ok(report) => {
                let blocked_count = report.blocked() as i32;
                let (winner_strategy, opened_domains) = match report.winner {
                    Some((strat, opened)) => (Some(strat.to_string()), opened),
                    None => (None, Vec::new()),
                };
                let baseline = report
                    .baseline
                    .into_iter()
                    .map(|(domain, st)| UiSiteReport {
                        domain,
                        status: st.into(),
                        is_dpi_blocked: st.is_dpi(),
                    })
                    .collect();
                callback.on_complete(UiScanReport {
                    baseline,
                    blocked_count,
                    winner_strategy,
                    opened_domains,
                    recommended_dns: best_dns,
                });
            }
            Err(e) => callback.on_error(e.to_string()),
        }
    });

    if let Ok(mut slot) = active_scan.lock() {
        *slot = Some(task.abort_handle());
    }
}

pub fn cancel_scan(active_scan: &Arc<Mutex<Option<AbortHandle>>>) {
    if let Ok(mut slot) = active_scan.lock()
        && let Some(h) = slot.take()
    {
        h.abort();
    }
}

/// Measures DNS latency and tests whether `site` opens through the active stream strategy.
pub async fn run_health_check(
    dns_spec: String,
    site: Option<String>,
    strategy_flags: Option<String>,
) -> UiHealthResult {
    let Ok(server) = dns_spec.parse::<Server>() else {
        return UiHealthResult { dns_latency_ms: None, bypass_open: false };
    };
    let _ = server.lookup("example.com").await;
    let t = Instant::now();
    let dns_latency_ms = server
        .lookup("example.com")
        .await
        .ok()
        .map(|_| t.elapsed().as_millis().max(1) as i64);

    let mut bypass_open = false;
    if let Some(site) = site.filter(|s| !s.is_empty())
        && let Ok(ips) = server.lookup(&site).await
    {
        let mut runner = ProxyRunner::default();
        let route = match strategy_flags
            .as_deref()
            .and_then(|f| f.parse::<Strategy>().ok())
            .filter(|s| matches!(s.kind, Kind::Stream(_)))
        {
            Some(s) => runner.start(&s).await.unwrap_or(Route::Direct),
            None => Route::Direct,
        };
        bypass_open = blockcheck::probe(&site, &ips, route).await == Status::Ok;
    }

    UiHealthResult { dns_latency_ms, bypass_open }
}

pub struct RuntimeHandle {
    pub rt: tokio::runtime::Runtime,
}
