mod config;
mod scan;
mod tun;

pub use config::{UiCategory, UiConfig, UiProbe, UiProfile};
pub use scan::{ScanCallback, UiBenchResult, UiDnsProtocol, UiHealthResult, UiScanReport, UiSiteReport, UiSiteStatus};

use arc_swap::ArcSwap;
use core_engine::strategy::Kind;
use dns_resolver::Server;
use quietbox_common::Config;
use scan::RuntimeHandle;
use std::{
    path::Path,
    sync::{
        Arc, LazyLock, Mutex, Once,
        atomic::{AtomicBool, Ordering},
    },
};
use tokio::task::AbortHandle;
use tun::RuntimeState;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum QuietboxError {
    #[error("{reason}")]
    InvalidInput { reason: String },
    #[error("{reason}")]
    Io { reason: String },
    #[error("{reason}")]
    Tunnel { reason: String },
}

static INIT_LOG: Once = Once::new();

static RUNTIME: LazyLock<Arc<RuntimeHandle>> = LazyLock::new(|| {
    let rt = tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .thread_name("quietbox-rt")
        .build()
        .expect("failed to build tokio runtime");
    Arc::new(RuntimeHandle { rt })
});

struct ActiveTunnel {
    stop: Arc<AtomicBool>,
    runtime: Arc<ArcSwap<RuntimeState>>,
    abort: AbortHandle,
}

static TUNNEL: LazyLock<Mutex<Option<ActiveTunnel>>> = LazyLock::new(|| Mutex::new(None));
static SCAN: LazyLock<Arc<Mutex<Option<AbortHandle>>>> = LazyLock::new(|| Arc::new(Mutex::new(None)));

fn init_logging() {
    INIT_LOG.call_once(|| {
        #[cfg(target_os = "android")]
        android_logger::init_once(
            android_logger::Config::default()
                .with_max_level(log::LevelFilter::Info)
                .with_tag("quietbox-core"),
        );
    });
}

fn load_runtime_state(config_path: &str, block_quic: bool) -> Result<RuntimeState, QuietboxError> {
    let cfg = Config::load(Path::new(config_path))
        .map_err(|e| QuietboxError::Io { reason: e.to_string() })?;
    let dns: Server = cfg
        .dns_server
        .parse()
        .or_else(|_| Config::default().dns_server.parse())
        .map_err(|e: String| QuietboxError::InvalidInput { reason: e })?;
    let profile = cfg
        .active_profile()
        .filter(|p| matches!(p.strategy.kind, Kind::Stream(_)))
        .cloned()
        .map(Arc::new);
    Ok(RuntimeState { dns: Arc::new(dns), profile, block_quic, udp_ttl: cfg.udp_ttl })
}

#[uniffi::export]
pub fn preset_dns_specs() -> Vec<String> {
    dns_resolver::preset_specs()
}

#[uniffi::export]
pub fn load_config(path: String) -> Result<UiConfig, QuietboxError> {
    init_logging();
    config::load(&path)
}

#[uniffi::export]
pub fn save_config(path: String, config: UiConfig) -> Result<(), QuietboxError> {
    init_logging();
    config::save(&path, config)
}

#[uniffi::export]
pub fn validate_stream_strategy(flags: String) -> Result<String, QuietboxError> {
    config::validate_stream_strategy(&flags)
}

#[uniffi::export]
pub fn validate_dns_server(spec: String) -> Result<String, QuietboxError> {
    config::validate_dns(&spec)
}

#[uniffi::export]
pub fn clean_domain_name(input: String) -> Option<String> {
    config::normalize_domain(&input)
}

#[uniffi::export]
pub fn describe_stream_mode(flags: String) -> String {
    config::describe_stream_mode(&flags)
}

#[uniffi::export]
pub fn start_tunnel(tun_fd: i32, config_path: String, block_quic: bool) -> Result<(), QuietboxError> {
    init_logging();
    stop_tunnel();

    let state = load_runtime_state(&config_path, block_quic)?;
    let runtime = Arc::new(ArcSwap::from_pointee(state));
    let stop = Arc::new(AtomicBool::new(false));
    let task_runtime = runtime.clone();
    let task_stop = stop.clone();

    let task = RUNTIME.rt.spawn(async move {
        if let Err(e) = tun::run_unix_tun(tun_fd, task_runtime, task_stop).await {
            log::error!("TUN loop ended with error: {e}");
        }
    });

    if let Ok(mut slot) = TUNNEL.lock() {
        *slot = Some(ActiveTunnel { stop, runtime, abort: task.abort_handle() });
    }
    Ok(())
}

#[uniffi::export]
pub fn reload_tunnel(config_path: String, block_quic: bool) -> Result<(), QuietboxError> {
    let state = load_runtime_state(&config_path, block_quic)?;
    if let Ok(slot) = TUNNEL.lock()
        && let Some(active) = slot.as_ref()
    {
        active.runtime.store(Arc::new(state));
    }
    Ok(())
}

#[uniffi::export]
pub fn stop_tunnel() {
    if let Ok(mut slot) = TUNNEL.lock()
        && let Some(active) = slot.take()
    {
        active.stop.store(true, Ordering::Relaxed);
        active.abort.abort();
    }
}

#[uniffi::export]
pub fn is_tunnel_running() -> bool {
    TUNNEL
        .lock()
        .ok()
        .is_some_and(|slot| slot.as_ref().is_some_and(|t| !t.stop.load(Ordering::Relaxed)))
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn benchmark_dns(specs: Vec<String>, domains: Vec<String>) -> Vec<UiBenchResult> {
    init_logging();
    scan::run_dns_benchmark(specs, domains).await
}

#[uniffi::export]
pub fn recommend_dns(results: Vec<UiBenchResult>) -> Option<String> {
    scan::recommend_dns_spec(&results)
}

#[uniffi::export]
pub fn start_blockcheck_scan(
    domains: Vec<String>,
    dns_specs: Vec<String>,
    udp_ttl: u8,
    callback: Box<dyn ScanCallback>,
) {
    init_logging();
    scan::spawn_scan(&RUNTIME, &SCAN, domains, dns_specs, udp_ttl, callback);
}

#[uniffi::export]
pub fn cancel_blockcheck_scan() {
    scan::cancel_scan(&SCAN);
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn check_health(
    dns_spec: String,
    site: Option<String>,
    strategy_flags: Option<String>,
) -> UiHealthResult {
    init_logging();
    scan::run_health_check(dns_spec, site, strategy_flags).await
}
