//! Production-quality, asynchronous single-stream HTTP/HTTPS download worker.
//!
//! Powered by Tokio, Reqwest, and Rustls. Implements incremental staging file writes,
//! bounded memory chunking, idle read timeouts, cooperative cancellation, Content-Length
//! verification, and leak-proof URL secret redaction.

use reqwest::header::{
    HeaderMap, HeaderValue, ACCEPT_ENCODING, CONTENT_DISPOSITION, CONTENT_ENCODING, CONTENT_LENGTH,
    CONTENT_TYPE, ETAG, LAST_MODIFIED,
};
use reqwest::redirect::Policy;
use reqwest::{Client, Method, Url};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use thiserror::Error;
use tokio::sync::mpsc;
use tracing::debug;

use crate::validator::{ResumeDecision, ResumeResponseAction, ResumeValidator};
use fetchbird_storage::{staging_path_for, StagingFile};

use crate::adaptive::AdaptiveConfig;
use crate::error::ProbeError;
use crate::filename::extract_suggested_filename;
use crate::probe::{check_destination_policy, probe_url_with_options};
use crate::proxy::ProxyConfig;
use crate::rate_limit::TokenBucketRateLimiter;
use crate::redact::{redact_url, redact_url_or_text};
use crate::resolver::PolicyAwareResolver;
use crate::types::{EtagInfo, HttpMetadata, NetworkDestinationPolicy, ProbeOptions};

/// Explicit lifecycle states for the download worker.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum WorkerState {
    /// Download initialized, pre-flight and connection pending.
    #[default]
    Pending,
    /// Active bytes streaming from network to staging file.
    Downloading,
    /// Stream finished successfully, exact byte count verified, and file flushed/synced.
    Completed,
    /// Cancelled cooperatively by the caller; partial staging file preserved.
    Cancelled,
    /// Transfer failed due to network, protocol, storage, or verification error.
    Failed,
}

/// Race-safe cooperative cancellation token powered by tokio_util.
pub use tokio_util::sync::CancellationToken;

/// Progress snapshot emitted periodically during streaming.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DownloadProgress {
    /// Cumulative bytes successfully received and written to the staging file.
    pub bytes_downloaded: u64,
    /// Total expected entity bytes, if known from Content-Length or pre-flight probe.
    pub total_bytes: Option<u64>,
    /// Current worker state.
    pub state: WorkerState,
}

impl DownloadProgress {
    /// Calculate download progress as a fraction between 0.0 and 1.0, if total is known.
    pub fn fraction(&self) -> Option<f64> {
        self.total_bytes.map(|total| {
            if total > 0 {
                (self.bytes_downloaded as f64 / total as f64).min(1.0)
            } else {
                1.0
            }
        })
    }
}

/// Comprehensive summary produced upon successful transfer completion.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DownloadSummary {
    /// Final resolved URL after following redirects.
    pub final_url: String,
    /// Finalized destination file path on disk.
    pub file_path: PathBuf,
    /// Total bytes written to the finalized file.
    pub bytes_written: u64,
    /// Expected content length, if advertised by the remote server.
    pub expected_length: Option<u64>,
    /// ETag validator captured from server response, if present.
    pub etag: Option<EtagInfo>,
    /// Last-Modified timestamp captured from server response, if present.
    pub last_modified: Option<String>,
    /// Content MIME type from the response header.
    pub content_type: Option<String>,
    /// Sanitized suggested filename extracted from Content-Disposition or URL.
    pub suggested_filename: Option<String>,
    /// Final state (always `WorkerState::Completed` on success).
    pub state: WorkerState,
}

/// Typed errors produced during single-stream downloading.
#[derive(Error, Debug)]
pub enum DownloadError {
    #[error("Invalid URL: {0}")]
    InvalidUrl(String),

    #[error("Network error: {0}")]
    Network(String),

    #[error("Operation timed out")]
    Timeout,

    #[error("Transfer cancelled")]
    Cancelled,

    #[error("Destination rejected by network policy: {url} ({reason})")]
    RestrictedDestination { url: String, reason: String },

    #[error("HTTP error status {status}: {message}")]
    HttpStatus { status: u16, message: String },

    #[error("Too many redirects (exceeded limit of {limit})")]
    TooManyRedirects { limit: usize },

    #[error("Unexpected Content-Encoding '{encoding}', expected identity")]
    UnexpectedEncoding { encoding: String },

    #[error("Content-Length mismatch: expected {expected} bytes, received {received} bytes")]
    ContentLengthMismatch { expected: u64, received: u64 },

    #[error("Remote entity changed during download: expected {expected:?}, got {actual:?}")]
    EntityChanged {
        expected: Option<String>,
        actual: Option<String>,
    },

    #[error("Storage error: {0}")]
    Storage(String),

    #[error("Probe error: {0}")]
    Probe(#[from] ProbeError),

    #[error("Content-Range mismatch: expected {expected_start}-{expected_end}/{expected_total:?}, actual {actual_start}-{actual_end}/{actual_total:?}")]
    ContentRangeMismatch {
        expected_start: u64,
        actual_start: u64,
        expected_end: u64,
        actual_end: u64,
        expected_total: Option<u64>,
        actual_total: Option<u64>,
    },

    #[error("Missing Content-Range header in 206 response")]
    MissingContentRange,

    #[error("Range not satisfiable (HTTP 416)")]
    RangeNotSatisfiable,

    #[error("Server returned HTTP 200 OK to ranged request (ranges ignored)")]
    ServerIgnoredRange,

    #[error("Stream truncated: expected {expected} bytes, stream ended after {actual} bytes")]
    StreamTruncated { expected: u64, actual: u64 },

    #[error("Oversized response: stream wrote past segment boundary")]
    OversizedResponse,

    #[error("Validation error: {0}")]
    Validation(String),
}

impl From<fetchbird_storage::StorageError> for DownloadError {
    fn from(err: fetchbird_storage::StorageError) -> Self {
        Self::Storage(err.to_string())
    }
}

impl DownloadError {
    pub(crate) fn from_reqwest(err: reqwest::Error) -> Self {
        if err.is_timeout() {
            return Self::Timeout;
        }
        if err.is_redirect() {
            return Self::TooManyRedirects { limit: 10 };
        }
        if err.is_builder() {
            return Self::InvalidUrl(redact_url_or_text(&err.to_string()));
        }
        if let Some(status) = err.status() {
            return Self::HttpStatus {
                status: status.as_u16(),
                message: status.canonical_reason().unwrap_or("Unknown").to_string(),
            };
        }
        Self::Network(redact_url_or_text(&err.to_string()))
    }
}

/// Options controlling single-stream download execution.
#[derive(Debug, Clone)]
pub struct DownloadOptions {
    /// In-memory chunk buffer capacity in bytes. Default: 64 KB.
    pub buffer_size: usize,
    /// TCP connection timeout. Default: 10 seconds.
    pub connect_timeout: Duration,
    /// Optional overall transfer timeout. Default: None (unbounded for large files).
    pub request_timeout: Option<Duration>,
    /// Idle read timeout between received stream chunks. Default: 15 seconds.
    pub read_timeout: Duration,
    /// Destination policy governing permissible network IP ranges and hosts. Default: `AllowAll`.
    pub destination_policy: NetworkDestinationPolicy,
    /// Maximum number of HTTP redirects to follow before failing. Default: 10.
    pub max_redirects: usize,
    /// User-Agent string sent with requests.
    pub user_agent: String,
    /// Additional custom HTTP headers.
    pub custom_headers: HeaderMap,
    /// If true, asserts received bytes exactly match Content-Length when known. Default: true.
    pub verify_content_length: bool,
    /// Optional bandwidth rate limit in bytes per second. Default: None (unlimited).
    pub rate_limit_bps: Option<u64>,
    /// Optional shared token bucket rate limiter.
    pub rate_limiter: Option<Arc<TokenBucketRateLimiter>>,
    /// Adaptive scheduler configuration.
    pub adaptive_config: AdaptiveConfig,
    /// Optional HTTP / HTTPS / SOCKS5 proxy configuration. Default: None (direct).
    pub proxy: Option<ProxyConfig>,
}

impl Default for DownloadOptions {
    fn default() -> Self {
        Self {
            buffer_size: 64 * 1024,
            connect_timeout: Duration::from_secs(10),
            request_timeout: None,
            read_timeout: Duration::from_secs(15),
            destination_policy: NetworkDestinationPolicy::default(),
            max_redirects: 10,
            user_agent: "FetchBird/0.1.0 (Android; Rust)".to_string(),
            custom_headers: HeaderMap::new(),
            verify_content_length: true,
            rate_limit_bps: None,
            rate_limiter: None,
            adaptive_config: AdaptiveConfig::default(),
            proxy: None,
        }
    }
}

impl DownloadOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_buffer_size(mut self, size: usize) -> Self {
        self.buffer_size = size;
        self
    }

    pub fn with_connect_timeout(mut self, timeout: Duration) -> Self {
        self.connect_timeout = timeout;
        self
    }

    pub fn with_request_timeout(mut self, timeout: Option<Duration>) -> Self {
        self.request_timeout = timeout;
        self
    }

    pub fn with_read_timeout(mut self, timeout: Duration) -> Self {
        self.read_timeout = timeout;
        self
    }

    pub fn with_destination_policy(mut self, policy: NetworkDestinationPolicy) -> Self {
        self.destination_policy = policy;
        self
    }

    pub fn with_max_redirects(mut self, max: usize) -> Self {
        self.max_redirects = max;
        self
    }

    pub fn with_user_agent(mut self, ua: impl Into<String>) -> Self {
        self.user_agent = ua.into();
        self
    }

    pub fn with_verify_content_length(mut self, verify: bool) -> Self {
        self.verify_content_length = verify;
        self
    }

    pub fn with_header(
        mut self,
        name: reqwest::header::HeaderName,
        value: reqwest::header::HeaderValue,
    ) -> Self {
        self.custom_headers.insert(name, value);
        self
    }

    pub fn with_rate_limit_bps(mut self, bps: u64) -> Self {
        self.rate_limit_bps = Some(bps);
        self
    }

    pub fn with_rate_limiter(mut self, limiter: Arc<TokenBucketRateLimiter>) -> Self {
        self.rate_limiter = Some(limiter);
        self
    }

    pub fn with_adaptive_config(mut self, config: AdaptiveConfig) -> Self {
        self.adaptive_config = config;
        self
    }

    pub fn with_proxy(mut self, proxy: ProxyConfig) -> Self {
        self.proxy = Some(proxy);
        self
    }
}

/// Asynchronous streaming download worker.
pub struct DownloadWorker {
    client: Client,
    options: DownloadOptions,
    redirect_counter: Arc<AtomicUsize>,
}

impl DownloadWorker {
    /// Create a new DownloadWorker with the specified options.
    pub fn new(options: DownloadOptions) -> Result<Self, DownloadError> {
        let redirect_counter = Arc::new(AtomicUsize::new(0));
        let counter_clone = Arc::clone(&redirect_counter);
        let max_redirects = options.max_redirects;
        let dest_policy = options.destination_policy;

        let redirect_policy = Policy::custom(move |attempt| {
            if attempt.previous().len() >= max_redirects {
                attempt.error(DownloadError::TooManyRedirects {
                    limit: max_redirects,
                })
            } else if let Err(err) = check_destination_policy(attempt.url(), dest_policy) {
                let target_url = redact_url(attempt.url().as_str());
                attempt.error(DownloadError::RestrictedDestination {
                    url: target_url,
                    reason: err.to_string(),
                })
            } else {
                counter_clone.fetch_add(1, Ordering::Relaxed);
                attempt.follow()
            }
        });

        let mut headers = options.custom_headers.clone();
        headers.insert(ACCEPT_ENCODING, HeaderValue::from_static("identity"));

        let mut builder = Client::builder()
            .use_rustls_tls()
            .no_gzip()
            .no_brotli()
            .no_deflate()
            .no_zstd()
            .dns_resolver(Arc::new(PolicyAwareResolver::new(
                options.destination_policy,
            )))
            .connect_timeout(options.connect_timeout)
            .redirect(redirect_policy)
            .user_agent(&options.user_agent)
            .default_headers(headers);

        if let Some(req_to) = options.request_timeout {
            builder = builder.timeout(req_to);
        }

        if let Some(ref proxy_cfg) = options.proxy {
            let proxy = proxy_cfg
                .to_reqwest_proxy()
                .map_err(DownloadError::Network)?;
            builder = builder.proxy(proxy);
        }

        let client = builder
            .build()
            .map_err(|e| DownloadError::Network(format!("Failed to build download client: {e}")))?;

        Ok(Self {
            client,
            options,
            redirect_counter,
        })
    }

    /// Perform pre-flight probe and stream the remote file to `target_path`.
    pub async fn download(
        &self,
        url: &str,
        target_path: &Path,
        cancel_token: CancellationToken,
        progress_tx: Option<mpsc::UnboundedSender<DownloadProgress>>,
    ) -> Result<DownloadSummary, DownloadError> {
        debug!("Starting download workflow for: {}", redact_url(url));

        // Step 1: Pre-flight probe to detect expected size, filename, and validators
        let mut probe_options = ProbeOptions::default()
            .with_connect_timeout(self.options.connect_timeout)
            .with_request_timeout(self.options.connect_timeout + Duration::from_secs(5))
            .with_max_redirects(self.options.max_redirects)
            .with_user_agent(&self.options.user_agent)
            .with_destination_policy(self.options.destination_policy)
            .with_verify_ranges(false);
        probe_options.custom_headers = self.options.custom_headers.clone();
        probe_options.proxy = self.options.proxy.clone();

        let probe_meta: Option<HttpMetadata> = tokio::select! {
            biased;
            _ = cancel_token.cancelled() => {
                emit_progress(&progress_tx, 0, None, WorkerState::Cancelled);
                return Err(DownloadError::Cancelled);
            }
            res = probe_url_with_options(url, probe_options) => {
                res.ok()
            }
        };

        self.download_with_metadata(
            url,
            target_path,
            probe_meta.as_ref(),
            cancel_token,
            progress_tx,
        )
        .await
    }

    /// Stream remote file to `target_path` using previously collected metadata.
    pub async fn download_with_metadata(
        &self,
        url: &str,
        target_path: &Path,
        probe_meta: Option<&HttpMetadata>,
        cancel_token: CancellationToken,
        progress_tx: Option<mpsc::UnboundedSender<DownloadProgress>>,
    ) -> Result<DownloadSummary, DownloadError> {
        self.redirect_counter.store(0, Ordering::Relaxed);

        if cancel_token.is_cancelled() {
            emit_progress(&progress_tx, 0, None, WorkerState::Cancelled);
            return Err(DownloadError::Cancelled);
        }

        let parsed_url = Url::parse(url).map_err(|e| {
            DownloadError::InvalidUrl(redact_url(&format!("Invalid download URL '{url}': {e}")))
        })?;

        // Enforce destination policy and DNS resolution checks
        resolve_and_check_destination(&parsed_url, self.options.destination_policy).await?;

        // Emit initial Pending progress
        let initial_expected = probe_meta.and_then(|m| m.content_length);
        emit_progress(&progress_tx, 0, initial_expected, WorkerState::Pending);

        let staging_path = staging_path_for(target_path);
        let existing_bytes = if staging_path.exists() {
            tokio::fs::metadata(&staging_path)
                .await
                .map(|m| m.len())
                .unwrap_or(0)
        } else {
            0
        };

        // Check if staging file is already completely downloaded
        if let Some(meta) = probe_meta {
            if let Some(total_len) = meta.content_length {
                if existing_bytes == total_len && total_len > 0 {
                    let decision = ResumeValidator::evaluate(meta, meta, existing_bytes);
                    if decision.is_safe() {
                        let staging = StagingFile::open_append(target_path, Some(total_len))
                            .await
                            .map_err(|e| DownloadError::Storage(e.to_string()))?;
                        let committed_path = staging
                            .commit()
                            .await
                            .map_err(|e| DownloadError::Storage(e.to_string()))?;
                        emit_progress(
                            &progress_tx,
                            total_len,
                            Some(total_len),
                            WorkerState::Completed,
                        );
                        return Ok(DownloadSummary {
                            final_url: meta.final_url.clone(),
                            file_path: committed_path,
                            bytes_written: total_len,
                            expected_length: Some(total_len),
                            etag: meta.etag.clone(),
                            last_modified: meta.last_modified.clone(),
                            content_type: meta.content_type.clone(),
                            suggested_filename: meta.suggested_filename.clone(),
                            state: WorkerState::Completed,
                        });
                    }
                }
            }
        }

        // Evaluate conditional resume if partial staging bytes exist
        let mut cond_headers = None;
        let mut is_conditional_resume = false;

        if existing_bytes > 0 {
            if let Some(meta) = probe_meta {
                let decision = ResumeValidator::evaluate(meta, meta, existing_bytes);
                if decision.is_safe() {
                    cond_headers = ResumeValidator::build_conditional_headers(&decision);
                    is_conditional_resume = cond_headers.is_some();
                } else if matches!(decision, ResumeDecision::EntityChanged { .. }) {
                    // Outdated partial download; discard to start fresh
                    let _ = tokio::fs::remove_file(&staging_path).await;
                }
            }
        }

        // Build GET request with identity encoding and optional conditional resume headers
        let mut req_builder = self
            .client
            .request(Method::GET, url)
            .header(ACCEPT_ENCODING, HeaderValue::from_static("identity"));

        if let Some(ref headers) = cond_headers {
            for (key, val) in headers.iter() {
                req_builder = req_builder.header(key, val);
            }
        }

        let mut resp = req_builder
            .send()
            .await
            .map_err(DownloadError::from_reqwest)?;
        let status = resp.status();
        let final_url = resp.url().to_string();

        let headers = resp.headers().clone();

        // Guard: Reject unexpected Content-Encoding transformations
        if let Some(enc_val) = headers.get(CONTENT_ENCODING).and_then(|v| v.to_str().ok()) {
            let enc_trimmed = enc_val.trim();
            if !enc_trimmed.is_empty() && !enc_trimmed.eq_ignore_ascii_case("identity") {
                emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                return Err(DownloadError::UnexpectedEncoding {
                    encoding: enc_trimmed.to_string(),
                });
            }
        }

        // Header extraction
        let resp_length = headers
            .get(CONTENT_LENGTH)
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.trim().parse::<u64>().ok());
        let resp_type = headers
            .get(CONTENT_TYPE)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.split(';').next().unwrap_or(s).trim().to_string());
        let resp_etag = headers
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .and_then(EtagInfo::parse);
        let resp_last_modified = headers
            .get(LAST_MODIFIED)
            .and_then(|v| v.to_str().ok())
            .map(String::from);
        let resp_filename = extract_suggested_filename(
            headers
                .get(CONTENT_DISPOSITION)
                .and_then(|v| v.to_str().ok()),
            &final_url,
        );

        // Guard: Verify remote entity did not change between pre-flight probe and GET
        // For conditional resume requests, a 200 OK response indicates the entity changed
        // and per RFC 9110 Section 13.1.2 the server is serving the new representation from byte 0.
        // In that case, we do not abort with EntityChanged; instead, classify_response handles RestartFullStream.
        if !is_conditional_resume {
            if let (Some(probe_etag), Some(ref get_etag)) =
                (probe_meta.and_then(|m| m.etag.as_ref()), &resp_etag)
            {
                if !probe_etag.is_weak && !get_etag.is_weak && probe_etag.value != get_etag.value {
                    emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                    return Err(DownloadError::EntityChanged {
                        expected: Some(probe_etag.value.clone()),
                        actual: Some(get_etag.value.clone()),
                    });
                }
            }
        }

        // Handle response action and staging initialization
        let (mut staging, mut bytes_downloaded, expected_length) = if is_conditional_resume {
            let action = ResumeValidator::classify_response(status, &headers, existing_bytes)?;
            match action {
                ResumeResponseAction::AppendFromOffset {
                    start: _,
                    end: _,
                    total,
                } => {
                    let exp = total.or(initial_expected);
                    let staging =
                        StagingFile::open_append(target_path, exp)
                            .await
                            .map_err(|e| {
                                emit_progress(&progress_tx, 0, exp, WorkerState::Failed);
                                DownloadError::Storage(e.to_string())
                            })?;
                    (staging, existing_bytes, exp)
                }
                ResumeResponseAction::RestartFullStream => {
                    let _ = tokio::fs::remove_file(&staging_path).await;
                    let exp = resp_length.or(initial_expected);
                    let staging = StagingFile::create(target_path, exp).await.map_err(|e| {
                        emit_progress(&progress_tx, 0, exp, WorkerState::Failed);
                        DownloadError::Storage(e.to_string())
                    })?;
                    (staging, 0, exp)
                }
                ResumeResponseAction::PreconditionFailed => {
                    let _ = tokio::fs::remove_file(&staging_path).await;
                    emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                    return Err(DownloadError::HttpStatus {
                        status: 412,
                        message: "Precondition Failed".to_string(),
                    });
                }
                ResumeResponseAction::RangeNotSatisfiable => {
                    let _ = tokio::fs::remove_file(&staging_path).await;
                    emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                    return Err(DownloadError::RangeNotSatisfiable);
                }
                ResumeResponseAction::UnexpectedStatus(code) => {
                    emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                    return Err(DownloadError::HttpStatus {
                        status: code,
                        message: status.canonical_reason().unwrap_or("Error").to_string(),
                    });
                }
            }
        } else {
            if !status.is_success() {
                emit_progress(&progress_tx, 0, initial_expected, WorkerState::Failed);
                return Err(DownloadError::HttpStatus {
                    status: status.as_u16(),
                    message: status.canonical_reason().unwrap_or("Error").to_string(),
                });
            }
            let exp = resp_length.or(initial_expected);
            let staging = StagingFile::create(target_path, exp).await.map_err(|e| {
                emit_progress(&progress_tx, 0, exp, WorkerState::Failed);
                DownloadError::Storage(e.to_string())
            })?;
            (staging, 0, exp)
        };

        let rate_limiter: Option<Arc<TokenBucketRateLimiter>> =
            self.options.rate_limiter.clone().or_else(|| {
                self.options
                    .rate_limit_bps
                    .map(|r| Arc::new(TokenBucketRateLimiter::new(r)))
            });

        emit_progress(
            &progress_tx,
            bytes_downloaded,
            expected_length,
            WorkerState::Downloading,
        );

        loop {
            // Check cooperative cancellation before reading next chunk
            if cancel_token.is_cancelled() {
                let _ = staging.cancel().await;
                emit_progress(
                    &progress_tx,
                    bytes_downloaded,
                    expected_length,
                    WorkerState::Cancelled,
                );
                return Err(DownloadError::Cancelled);
            }

            // Prompt cooperative cancellation: interrupts stalled reads without waiting for read_timeout
            let chunk_opt = tokio::select! {
                biased;

                _ = cancel_token.cancelled() => {
                    let _ = staging.cancel().await;
                    emit_progress(
                        &progress_tx,
                        bytes_downloaded,
                        expected_length,
                        WorkerState::Cancelled,
                    );
                    return Err(DownloadError::Cancelled);
                }

                chunk_res = tokio::time::timeout(self.options.read_timeout, resp.chunk()) => {
                    match chunk_res {
                        Ok(Ok(opt)) => opt,
                        Ok(Err(err)) => {
                            let _ = staging.cancel().await;
                            emit_progress(
                                &progress_tx,
                                bytes_downloaded,
                                expected_length,
                                WorkerState::Failed,
                            );
                            return Err(DownloadError::from_reqwest(err));
                        }
                        Err(_) => {
                            let _ = staging.cancel().await;
                            emit_progress(
                                &progress_tx,
                                bytes_downloaded,
                                expected_length,
                                WorkerState::Failed,
                            );
                            return Err(DownloadError::Timeout);
                        }
                    }
                }
            };
            match chunk_opt {
                Some(chunk) => {
                    if let Some(ref limiter) = rate_limiter {
                        if let Err(e) = limiter
                            .acquire_with_cancel(chunk.len(), &cancel_token)
                            .await
                        {
                            let _ = staging.cancel().await;
                            emit_progress(
                                &progress_tx,
                                bytes_downloaded,
                                expected_length,
                                WorkerState::Cancelled,
                            );
                            return Err(e);
                        }
                    }

                    if let Err(e) = staging.write_chunk(&chunk).await {
                        let _ = staging.cancel().await;
                        emit_progress(
                            &progress_tx,
                            bytes_downloaded,
                            expected_length,
                            WorkerState::Failed,
                        );
                        return Err(DownloadError::Storage(e.to_string()));
                    }

                    bytes_downloaded += chunk.len() as u64;
                    emit_progress(
                        &progress_tx,
                        bytes_downloaded,
                        expected_length,
                        WorkerState::Downloading,
                    );
                }
                None => {
                    // Stream reached EOF
                    break;
                }
            }
        }

        // Post-transfer byte count verification
        if self.options.verify_content_length {
            if let Some(exp) = expected_length {
                if bytes_downloaded != exp {
                    let _ = staging.cancel().await;
                    emit_progress(
                        &progress_tx,
                        bytes_downloaded,
                        expected_length,
                        WorkerState::Failed,
                    );
                    return Err(DownloadError::ContentLengthMismatch {
                        expected: exp,
                        received: bytes_downloaded,
                    });
                }
            }
        }

        // Flush user buffers and synchronize physically to disk
        staging.flush_and_sync().await.map_err(|e| {
            emit_progress(
                &progress_tx,
                bytes_downloaded,
                expected_length,
                WorkerState::Failed,
            );
            DownloadError::Storage(e.to_string())
        })?;

        // Atomically commit staging file to destination path
        let committed_path = staging.commit().await.map_err(|e| {
            emit_progress(
                &progress_tx,
                bytes_downloaded,
                expected_length,
                WorkerState::Failed,
            );
            DownloadError::Storage(e.to_string())
        })?;

        // Completed is emitted ONLY after successful flush, verification, and atomic commit
        let total_final = expected_length.or(Some(bytes_downloaded));
        emit_progress(
            &progress_tx,
            bytes_downloaded,
            total_final,
            WorkerState::Completed,
        );

        Ok(DownloadSummary {
            final_url,
            file_path: committed_path,
            bytes_written: bytes_downloaded,
            expected_length,
            etag: resp_etag.or_else(|| probe_meta.and_then(|m| m.etag.clone())),
            last_modified: resp_last_modified
                .or_else(|| probe_meta.and_then(|m| m.last_modified.clone())),
            content_type: resp_type.or_else(|| probe_meta.and_then(|m| m.content_type.clone())),
            suggested_filename: resp_filename
                .or_else(|| probe_meta.and_then(|m| m.suggested_filename.clone())),
            state: WorkerState::Completed,
        })
    }
}

/// Helper to emit progress notifications without panicking if channel is dropped.
fn emit_progress(
    tx_opt: &Option<mpsc::UnboundedSender<DownloadProgress>>,
    bytes_downloaded: u64,
    total_bytes: Option<u64>,
    state: WorkerState,
) {
    if let Some(ref tx) = tx_opt {
        let _ = tx.send(DownloadProgress {
            bytes_downloaded,
            total_bytes,
            state,
        });
    }
}

/// Validate destination policy against both URL and asynchronously resolved IP addresses.
pub async fn resolve_and_check_destination(
    url: &Url,
    policy: NetworkDestinationPolicy,
) -> Result<(), DownloadError> {
    match policy {
        NetworkDestinationPolicy::AllowAll => Ok(()),
        NetworkDestinationPolicy::RestrictPrivateNetworks => {
            // First verify literal hostname or IP
            check_destination_policy(url, policy).map_err(|e| {
                DownloadError::RestrictedDestination {
                    url: redact_url(url.as_str()),
                    reason: e.to_string(),
                }
            })?;

            let Some(host_str) = url.host_str() else {
                return Err(DownloadError::InvalidUrl(redact_url(url.as_str())));
            };

            // If hostname is already a literal IP, check_destination_policy already verified it.
            if host_str.parse::<std::net::IpAddr>().is_ok() {
                return Ok(());
            }

            // Asynchronously resolve DNS to verify all A/AAAA records
            let port = url.port_or_known_default().unwrap_or(80);
            let addr_str = format!("{host_str}:{port}");

            let addrs: Vec<std::net::SocketAddr> = match tokio::net::lookup_host(&addr_str).await {
                Ok(iter) => iter.collect(),
                Err(e) => {
                    return Err(DownloadError::Network(redact_url_or_text(&format!(
                        "DNS lookup failed for '{host_str}': {e}"
                    ))));
                }
            };

            for socket_addr in addrs {
                let ip = socket_addr.ip();
                if crate::probe::is_restricted_ip(&ip) {
                    return Err(DownloadError::RestrictedDestination {
                        url: redact_url(url.as_str()),
                        reason: format!(
                            "Resolved IP address '{ip}' is blocked by RestrictPrivateNetworks policy"
                        ),
                    });
                }
            }

            Ok(())
        }
    }
}
