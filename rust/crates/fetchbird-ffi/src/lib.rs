#![allow(clippy::empty_line_after_doc_comments)]
uniffi::include_scaffolding!("fetchbird");

use std::sync::OnceLock;
use std::time::Duration;
use thiserror::Error;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RustProxyScheme {
    Http,
    Https,
    Socks5,
}

#[derive(Debug, Clone)]
pub struct RustProxyOptions {
    pub scheme: RustProxyScheme,
    pub host: String,
    pub port: u16,
    pub username: Option<String>,
    pub password: Option<String>,
}

#[derive(Debug, Clone)]
pub struct RustProbeSummary {
    pub final_url: String,
    pub status_code: u16,
    pub content_length: Option<u64>,
    pub supports_ranges: bool,
    pub suggested_filename: Option<String>,
    pub content_type: Option<String>,
    pub etag: Option<String>,
}

#[derive(Debug, Error)]
pub enum RustNetError {
    #[error("Invalid proxy configuration: {msg}")]
    InvalidProxy { msg: String },
    #[error("Network probe failed: {msg}")]
    ProbeFailed { msg: String },
}

fn shared_runtime() -> &'static tokio::runtime::Runtime {
    static RT: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("Failed to initialize FetchBird Tokio runtime")
    })
}

fn to_net_proxy(proxy: &RustProxyOptions) -> fetchbird_net::ProxyConfig {
    let scheme = match proxy.scheme {
        RustProxyScheme::Http => fetchbird_net::ProxyScheme::Http,
        RustProxyScheme::Https => fetchbird_net::ProxyScheme::Https,
        RustProxyScheme::Socks5 => fetchbird_net::ProxyScheme::Socks5,
    };
    fetchbird_net::ProxyConfig {
        scheme,
        host: proxy.host.clone(),
        port: proxy.port,
        username: proxy.username.clone(),
        password: proxy.password.clone(),
    }
}

pub fn get_engine_version() -> String {
    "FetchBird Rust Engine v0.1.7".to_string()
}

pub fn check_storage_capacity(path: String, required_bytes: u64) -> bool {
    fetchbird_storage::StorageManager::verify_capacity(std::path::Path::new(&path), required_bytes)
        .unwrap_or(false)
}

pub fn validate_proxy_config(proxy: RustProxyOptions) -> Result<String, RustNetError> {
    let cfg = to_net_proxy(&proxy);
    cfg.validate()
        .map_err(|msg| RustNetError::InvalidProxy { msg })?;
    cfg.to_reqwest_proxy()
        .map_err(|msg| RustNetError::InvalidProxy { msg })?;
    Ok(cfg.redacted_display())
}

pub fn probe_url_with_proxy(
    url: String,
    proxy: Option<RustProxyOptions>,
    timeout_ms: u64,
) -> Result<RustProbeSummary, RustNetError> {
    let clamped_ms = timeout_ms.clamp(1_000, 120_000);
    let mut opts = fetchbird_net::ProbeOptions::default()
        .with_request_timeout(Duration::from_millis(clamped_ms));

    if let Some(ref proxy_opts) = proxy {
        let cfg = to_net_proxy(proxy_opts);
        cfg.validate()
            .map_err(|msg| RustNetError::InvalidProxy { msg })?;
        opts = opts.with_proxy(cfg);
    }

    let meta = shared_runtime()
        .block_on(fetchbird_net::probe_url_with_options(&url, opts))
        .map_err(|err| RustNetError::ProbeFailed {
            msg: fetchbird_net::redact_url_or_text(&err.to_string()),
        })?;

    let supports_ranges = meta.supports_ranges();
    Ok(RustProbeSummary {
        final_url: meta.final_url,
        status_code: meta.status_code,
        content_length: meta.content_length,
        supports_ranges,
        suggested_filename: meta.suggested_filename,
        content_type: meta.content_type,
        etag: meta.etag.map(|e| e.raw),
    })
}
