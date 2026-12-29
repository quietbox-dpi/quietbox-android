use crate::{QuietboxError, init_logging};
use core_engine::{
    config::{Category, Config, Probe, Profile, clean_domain},
    strategy::{Kind, Strategy},
};
use dns_resolver::Server;
use std::path::Path;

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiProbe {
    pub domain: String,
    pub enabled: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiCategory {
    pub name: String,
    pub enabled: bool,
    pub probes: Vec<UiProbe>,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiProfile {
    pub name: String,
    pub strategy: String,
    pub domains: Vec<String>,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UiConfig {
    pub enabled: bool,
    pub dns_server: String,
    pub dns_custom: Vec<String>,
    pub health_site: String,
    pub udp_ttl: u8,
    pub accent: String,
    pub active: String,
    pub categories: Vec<UiCategory>,
    pub profiles: Vec<UiProfile>,
}

impl From<Config> for UiConfig {
    fn from(c: Config) -> Self {
        Self {
            enabled: c.enabled,
            dns_server: c.dns_server,
            dns_custom: c.dns_custom,
            health_site: c.health_site,
            udp_ttl: c.udp_ttl,
            accent: c.accent,
            active: c.active,
            categories: c
                .categories
                .into_iter()
                .map(|cat| UiCategory {
                    name: cat.name,
                    enabled: cat.enabled,
                    probes: cat
                        .probes
                        .into_iter()
                        .map(|p| UiProbe { domain: p.domain, enabled: p.enabled })
                        .collect(),
                })
                .collect(),
            profiles: c
                .profiles
                .into_iter()
                .map(|p| UiProfile {
                    name: p.name,
                    strategy: p.strategy.to_string(),
                    domains: p.domains,
                })
                .collect(),
        }
    }
}

impl TryFrom<UiConfig> for Config {
    type Error = QuietboxError;

    fn try_from(c: UiConfig) -> Result<Self, Self::Error> {
        let mut profiles = Vec::with_capacity(c.profiles.len());
        for p in c.profiles {
            let strategy: Strategy = p
                .strategy
                .parse()
                .map_err(|e: String| QuietboxError::InvalidInput { reason: e })?;
            profiles.push(Profile { name: p.name, strategy, domains: p.domains });
        }
        Ok(Config {
            enabled: c.enabled,
            dns_server: c.dns_server,
            dns_custom: c.dns_custom,
            health_site: c.health_site,
            udp_ttl: c.udp_ttl,
            accent: c.accent,
            theme: Config::default().theme, // the app keeps its own
            active: c.active,
            categories: c
                .categories
                .into_iter()
                .map(|cat| Category {
                    name: cat.name,
                    enabled: cat.enabled,
                    probes: cat
                        .probes
                        .into_iter()
                        .map(|p| Probe { domain: p.domain, enabled: p.enabled })
                        .collect(),
                })
                .collect(),
            profiles,
        })
    }
}

#[uniffi::export]
pub fn load_config(path: String) -> Result<UiConfig, QuietboxError> {
    init_logging();
    Config::load(Path::new(&path))
        .map(UiConfig::from)
        .map_err(|e| QuietboxError::Io { reason: e.to_string() })
}

#[uniffi::export]
pub fn save_config(path: String, config: UiConfig) -> Result<(), QuietboxError> {
    let cfg = Config::try_from(config)?;
    cfg.save(Path::new(&path))
        .map_err(|e| QuietboxError::Io { reason: e.to_string() })
}

#[uniffi::export]
pub fn validate_stream_strategy(flags: String) -> Result<String, QuietboxError> {
    let strategy: Strategy = flags
        .trim()
        .parse()
        .map_err(|e: String| QuietboxError::InvalidInput { reason: e })?;
    if !matches!(strategy.kind, Kind::Stream(_)) {
        return Err(QuietboxError::InvalidInput {
            reason: "android requires stream options (--split-pos or --tlsrec)".into(),
        });
    }
    Ok(strategy.to_string())
}

#[uniffi::export]
pub fn validate_dns_server(spec: String) -> Result<String, QuietboxError> {
    let server: Server = spec
        .trim()
        .parse()
        .map_err(|e: String| QuietboxError::InvalidInput { reason: e })?;
    Ok(server.spec().to_string())
}

#[uniffi::export]
pub fn clean_domain_name(input: String) -> Option<String> {
    clean_domain(&input)
}

#[uniffi::export]
pub fn describe_stream_mode(flags: String) -> String {
    let Ok(strategy) = flags.parse::<Strategy>() else { return String::new() };
    let Kind::Stream(s) = strategy.kind else { return String::new() };
    let mut parts = Vec::new();
    if s.tlsrec.is_some() {
        parts.push("TLSRec");
    }
    if !s.cuts.is_empty() {
        parts.push("Split");
    }
    if s.disorder {
        parts.push("Disorder");
    }
    if s.oob {
        parts.push("OOB");
    }
    parts.join(" + ")
}
