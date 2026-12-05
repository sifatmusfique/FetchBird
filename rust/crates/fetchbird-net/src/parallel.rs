//! Parallel Range Worker and Segment Parser orchestrator.
//!
//! Implements FB-005: Bounded concurrent range workers, strict HTTP 206 validation,
//! runtime write boundary enforcement, race-safe cancellation, and safe sequential fallback.

use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::{mpsc, Mutex, Semaphore};
use tracing::{debug, warn};

use crate::adaptive::{
    calculate_adaptive_worker_count, ActiveWorkerMetrics, AdaptiveConfig, RangeReallocator,
};
use crate::rate_limit::TokenBucketRateLimiter;

use fetchbird_core::{
    partition_gaps, partition_segments, IntervalSet, SegmentAssignment, TransferStrategy,
};
use fetchbird_storage::{
    journal_path_for, staging_path_for, DurableStagingJournal, JournalHandle,
    JournalRecoveryStatus, RandomAccessStaging, SegmentWriter,
};

use crate::content_range::ContentRange;
use crate::download::{
    CancellationToken, DownloadError, DownloadOptions, DownloadProgress, DownloadSummary,
    DownloadWorker, WorkerState,
};
use crate::probe::probe_url_with_options;
use crate::redact::redact_url_or_text;
use crate::resolver::PolicyAwareResolver;
use crate::types::{EtagInfo, HttpMetadata, ProbeOptions};
use reqwest::header::{
    ACCEPT_ENCODING, CONTENT_ENCODING, CONTENT_LENGTH, CONTENT_RANGE, ETAG, IF_RANGE, USER_AGENT,
};
use reqwest::redirect::Policy;
use reqwest::{Client, Method, StatusCode, Url};

/// Limits governing parallel range workers.
#[derive(Debug, Clone)]
pub struct ConcurrencyLimits {
    /// Maximum workers per download task. Range: 1..=16. Default: 4.
    pub max_workers_per_task: u16,
    /// Maximum total concurrent HTTP connections across all tasks. Default: 24.
    pub global_connection_cap: u16,
    /// Per-worker read buffer size in bytes. Default: 64 KiB.
    pub worker_buffer_bytes: u32,
    /// Minimum segment size in bytes to justify parallel workers. Default: 256 KiB.
    pub min_segment_bytes: u64,
    /// Adaptive scheduler configuration.
    pub adaptive_config: AdaptiveConfig,
}

impl Default for ConcurrencyLimits {
    fn default() -> Self {
        Self {
            max_workers_per_task: 4,
            global_connection_cap: 24,
            worker_buffer_bytes: 64 * 1024,
            min_segment_bytes: 256 * 1024,
            adaptive_config: AdaptiveConfig::default(),
        }
    }
}

/// Select download strategy based on resource metadata and concurrency limits.
///
/// Under Mandatory Correction 8:
/// Parallel assembly strictly requires verified range support, known content length,
/// and strong entity identity (strong ETag). Weak ETags or absent strong ETags fallback
/// to sequential transfer.
pub fn select_strategy(metadata: &HttpMetadata, limits: &ConcurrencyLimits) -> TransferStrategy {
    if !metadata.supports_ranges() {
        return TransferStrategy::Sequential;
    }
    let Some(total_bytes) = metadata.content_length else {
        return TransferStrategy::Sequential;
    };
    if total_bytes < limits.min_segment_bytes {
        return TransferStrategy::Sequential;
    }

    // Require strong entity identity
    let has_strong_etag = metadata.etag.as_ref().is_some_and(|e| !e.is_weak);
    if !has_strong_etag {
        return TransferStrategy::Sequential;
    }

    let worker_count = if limits.adaptive_config.dynamic_worker_scaling {
        calculate_adaptive_worker_count(total_bytes, None, limits)
    } else {
        let min_seg = limits.min_segment_bytes.max(1);
        ((total_bytes / min_seg).min(limits.max_workers_per_task as u64) as u16)
            .clamp(1, limits.max_workers_per_task)
    };

    if worker_count <= 1 {
        TransferStrategy::Sequential
    } else {
        TransferStrategy::Parallel { worker_count }
    }
}

/// Individual progress update emitted by a single range worker.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WorkerProgress {
    pub worker_id: u16,
    pub cursor: u64,
    pub bytes_written: u64,
}

/// Aggregated progress update emitted across all parallel range workers.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AggregatedProgress {
    /// Total bytes downloaded and written across all workers.
    pub bytes_downloaded: u64,
    /// Total expected entity bytes.
    pub total_bytes: u64,
    /// Number of actively streaming workers.
    pub active_workers: u16,
    /// Current worker state.
    pub state: WorkerState,
}

impl AggregatedProgress {
    /// Calculate download progress as a fraction between 0.0 and 1.0.
    pub fn fraction(&self) -> f64 {
        if self.total_bytes > 0 {
            (self.bytes_downloaded as f64 / self.total_bytes as f64).min(1.0)
        } else {
            1.0
        }
    }
}

/// Range worker responsible for downloading a single byte-range segment.
pub struct RangeWorker;

impl RangeWorker {
    /// Download an assigned segment into the provided `SegmentWriter`.
    #[allow(clippy::too_many_arguments)]
    pub async fn download_segment(
        url: &str,
        assignment: SegmentAssignment,
        expected_total_size: u64,
        expected_strong_etag: Option<&EtagInfo>,
        writer: SegmentWriter,
        options: &DownloadOptions,
        cancel_token: &CancellationToken,
        semaphore: Arc<Semaphore>,
        progress_tx: Option<mpsc::Sender<WorkerProgress>>,
        journal_handle: Option<Arc<JournalHandle>>,
        max_retries: u32,
    ) -> Result<SegmentAssignment, DownloadError> {
        Self::download_segment_adaptive(
            url,
            assignment,
            expected_total_size,
            expected_strong_etag,
            writer,
            options,
            cancel_token,
            semaphore,
            progress_tx,
            journal_handle,
            max_retries,
            None,
            None,
            None,
        )
        .await
    }

    /// Download an assigned segment with support for dynamic end offset and token-bucket rate limiting.
    #[allow(clippy::too_many_arguments)]
    pub async fn download_segment_adaptive(
        url: &str,
        assignment: SegmentAssignment,
        expected_total_size: u64,
        expected_strong_etag: Option<&EtagInfo>,
        mut writer: SegmentWriter,
        options: &DownloadOptions,
        cancel_token: &CancellationToken,
        semaphore: Arc<Semaphore>,
        progress_tx: Option<mpsc::Sender<WorkerProgress>>,
        journal_handle: Option<Arc<JournalHandle>>,
        max_retries: u32,
        dynamic_end_offset: Option<Arc<AtomicU64>>,
        cursor_tracker: Option<Arc<AtomicU64>>,
        rate_limiter: Option<Arc<TokenBucketRateLimiter>>,
    ) -> Result<SegmentAssignment, DownloadError> {
        let parsed_url = Url::parse(url)
            .map_err(|e| DownloadError::InvalidUrl(redact_url_or_text(&e.to_string())))?;

        let mut attempts: u32 = 0;

        loop {
            if cancel_token.is_cancelled() {
                return Err(DownloadError::Cancelled);
            }

            if writer.is_complete() {
                return Ok(assignment);
            }

            let current_target_end = match &dynamic_end_offset {
                Some(end_atom) => end_atom.load(Ordering::SeqCst),
                None => assignment.end_offset,
            };

            // Safe offset from explicitly known disk cursor
            let safe_offset = writer.cursor();
            if safe_offset >= current_target_end {
                return Ok(assignment);
            }

            let range_header = match assignment.to_range_header_from(safe_offset) {
                Some(h) => h,
                None => {
                    return Err(DownloadError::Validation(format!(
                        "Worker {}: invalid safe offset {} for segment [{}, {})",
                        assignment.worker_id,
                        safe_offset,
                        assignment.start_offset,
                        current_target_end
                    )))
                }
            };

            // Acquire global connection semaphore permit
            let _permit = tokio::select! {
                _ = cancel_token.cancelled() => return Err(DownloadError::Cancelled),
                permit_res = semaphore.acquire() => {
                    permit_res.map_err(|_| DownloadError::Cancelled)?
                }
            };

            // Configure HTTP client with decompression disabled and destination policy
            let mut client_builder = Client::builder()
                .no_gzip()
                .no_brotli()
                .no_deflate()
                .no_zstd()
                .connect_timeout(options.connect_timeout)
                .redirect(Policy::limited(options.max_redirects));

            if let Some(req_timeout) = options.request_timeout {
                client_builder = client_builder.timeout(req_timeout);
            }

            let resolver = Arc::new(PolicyAwareResolver::new(options.destination_policy));
            client_builder = client_builder.dns_resolver(resolver);

            if let Some(ref proxy_cfg) = options.proxy {
                let proxy = proxy_cfg
                    .to_reqwest_proxy()
                    .map_err(DownloadError::Network)?;
                client_builder = client_builder.proxy(proxy);
            }

            let client = client_builder
                .build()
                .map_err(DownloadError::from_reqwest)?;

            let mut headers = options.custom_headers.clone();
            headers.insert(
                reqwest::header::RANGE,
                reqwest::header::HeaderValue::from_str(&range_header)
                    .map_err(|e| DownloadError::Network(format!("Invalid Range header: {e}")))?,
            );
            headers.insert(
                ACCEPT_ENCODING,
                reqwest::header::HeaderValue::from_static("identity"),
            );
            headers.insert(
                USER_AGENT,
                reqwest::header::HeaderValue::from_str(&options.user_agent)
                    .unwrap_or_else(|_| reqwest::header::HeaderValue::from_static("FetchBird")),
            );

            if let Some(etag) = expected_strong_etag {
                if !etag.is_weak {
                    if let Ok(val) =
                        reqwest::header::HeaderValue::from_str(&format!("\"{}\"", etag.value))
                    {
                        headers.insert(IF_RANGE, val);
                    }
                }
            }

            let send_res = tokio::select! {
                _ = cancel_token.cancelled() => return Err(DownloadError::Cancelled),
                res = client.request(Method::GET, parsed_url.clone()).headers(headers).send() => res,
            };

            let response = match send_res {
                Ok(r) => r,
                Err(err) => {
                    attempts += 1;
                    if attempts <= max_retries && !cancel_token.is_cancelled() {
                        tokio::time::sleep(Duration::from_millis(50 * (1 << attempts.min(5))))
                            .await;
                        continue;
                    }
                    return Err(DownloadError::from_reqwest(err));
                }
            };

            let status = response.status();

            // Status code validation
            if status == StatusCode::OK {
                // Server ignored range header
                return Err(DownloadError::ServerIgnoredRange);
            }
            if status == StatusCode::RANGE_NOT_SATISFIABLE {
                return Err(DownloadError::RangeNotSatisfiable);
            }
            if status == StatusCode::TOO_MANY_REQUESTS || status.is_server_error() {
                attempts += 1;
                if attempts <= max_retries && !cancel_token.is_cancelled() {
                    let backoff = Duration::from_millis(100 * (1 << attempts.min(5)));
                    tokio::time::sleep(backoff).await;
                    continue;
                }
                return Err(DownloadError::HttpStatus {
                    status: status.as_u16(),
                    message: status
                        .canonical_reason()
                        .unwrap_or("Server Error")
                        .to_string(),
                });
            }
            if status != StatusCode::PARTIAL_CONTENT {
                return Err(DownloadError::HttpStatus {
                    status: status.as_u16(),
                    message: status
                        .canonical_reason()
                        .unwrap_or("Unexpected HTTP Status")
                        .to_string(),
                });
            }

            // Reject transparent decompression or non-identity encoding
            if let Some(enc_hdr) = response.headers().get(CONTENT_ENCODING) {
                let enc_str = enc_hdr.to_str().unwrap_or("").trim();
                if !enc_str.is_empty() && !enc_str.eq_ignore_ascii_case("identity") {
                    return Err(DownloadError::UnexpectedEncoding {
                        encoding: enc_str.to_string(),
                    });
                }
            }

            // Representation identity verification
            if let Some(etag_hdr) = response.headers().get(ETAG) {
                if let Some(resp_etag) = EtagInfo::parse(etag_hdr.to_str().unwrap_or("")) {
                    if let Some(expected) = expected_strong_etag {
                        if resp_etag.is_weak || resp_etag.value != expected.value {
                            return Err(DownloadError::EntityChanged {
                                expected: Some(expected.value.clone()),
                                actual: Some(resp_etag.value),
                            });
                        }
                    }
                }
            }

            // Strict Content-Range header parsing and validation
            let cr_hdr = response
                .headers()
                .get(CONTENT_RANGE)
                .ok_or(DownloadError::MissingContentRange)?;

            let cr_str = cr_hdr.to_str().map_err(|e| {
                DownloadError::Network(format!("Malformed Content-Range header: {e}"))
            })?;

            let parsed_cr = ContentRange::parse(cr_str).map_err(|e| {
                DownloadError::Network(format!("Invalid Content-Range header: {e}"))
            })?;

            let cr_start = parsed_cr.start.ok_or_else(|| {
                DownloadError::Network("Missing start in Content-Range".to_string())
            })?;
            let cr_end = parsed_cr.end.ok_or_else(|| {
                DownloadError::Network("Missing end in Content-Range".to_string())
            })?;

            let expected_end = assignment.end_offset.saturating_sub(1);
            if cr_start != safe_offset || cr_end != expected_end {
                return Err(DownloadError::ContentRangeMismatch {
                    expected_start: safe_offset,
                    actual_start: cr_start,
                    expected_end,
                    actual_end: cr_end,
                    expected_total: Some(expected_total_size),
                    actual_total: parsed_cr.total,
                });
            }

            if let Some(actual_total) = parsed_cr.total {
                if actual_total != expected_total_size {
                    return Err(DownloadError::ContentRangeMismatch {
                        expected_start: safe_offset,
                        actual_start: cr_start,
                        expected_end,
                        actual_end: cr_end,
                        expected_total: Some(expected_total_size),
                        actual_total: Some(actual_total),
                    });
                }
            }

            // Content-Length header verification
            let expected_chunk_len = assignment.end_offset.saturating_sub(safe_offset);
            if let Some(cl_hdr) = response.headers().get(CONTENT_LENGTH) {
                if let Ok(cl_val) = cl_hdr.to_str().unwrap_or("").parse::<u64>() {
                    if cl_val != expected_chunk_len {
                        return Err(DownloadError::ContentLengthMismatch {
                            expected: expected_chunk_len,
                            received: cl_val,
                        });
                    }
                }
            }

            // Stream bounded chunks with idle read timeout
            let mut resp = response;
            let mut stream_interrupted = false;

            loop {
                if cancel_token.is_cancelled() {
                    return Err(DownloadError::Cancelled);
                }

                let current_target_end = match &dynamic_end_offset {
                    Some(end_atom) => end_atom.load(Ordering::SeqCst),
                    None => assignment.end_offset,
                };

                if writer.cursor() >= current_target_end {
                    break;
                }

                let chunk_opt = tokio::select! {
                    biased;
                    _ = cancel_token.cancelled() => {
                        return Err(DownloadError::Cancelled);
                    }
                    res = tokio::time::timeout(options.read_timeout, resp.chunk()) => {
                        match res {
                            Ok(Ok(opt)) => opt,
                            Ok(Err(err)) => {
                                attempts += 1;
                                if attempts <= max_retries && !cancel_token.is_cancelled() {
                                    stream_interrupted = true;
                                    break;
                                }
                                return Err(DownloadError::from_reqwest(err));
                            }
                            Err(_) => {
                                attempts += 1;
                                if attempts <= max_retries && !cancel_token.is_cancelled() {
                                    stream_interrupted = true;
                                    break;
                                }
                                return Err(DownloadError::Timeout);
                            }
                        }
                    }
                };

                match chunk_opt {
                    Some(chunk) => {
                        let remaining_in_target =
                            current_target_end.saturating_sub(writer.cursor());
                        let write_len = (chunk.len() as u64).min(remaining_in_target) as usize;

                        if write_len > 0 {
                            if let Some(ref limiter) = rate_limiter {
                                limiter.acquire_with_cancel(write_len, cancel_token).await?;
                            }

                            if let Err(e) = writer.write_chunk(&chunk[..write_len]).await {
                                return Err(DownloadError::Storage(e.to_string()));
                            }

                            if let Some(ref cur) = cursor_tracker {
                                cur.store(writer.cursor(), Ordering::SeqCst);
                            }

                            // Checkpoint dual-trigger (1 MiB or 2s)
                            if let Err(e) = writer
                                .record_checkpoint_if_needed(journal_handle.as_deref(), false)
                                .await
                            {
                                return Err(DownloadError::Storage(e.to_string()));
                            }

                            if let Some(ref tx) = progress_tx {
                                let _ = tx.try_send(WorkerProgress {
                                    worker_id: assignment.worker_id,
                                    cursor: writer.cursor(),
                                    bytes_written: writer.bytes_written(),
                                });
                            }
                        }

                        if writer.cursor() >= current_target_end {
                            break;
                        }
                    }
                    None => {
                        // EOF reached: force final segment checkpoint
                        if let Err(e) = writer
                            .record_checkpoint_if_needed(journal_handle.as_deref(), true)
                            .await
                        {
                            return Err(DownloadError::Storage(e.to_string()));
                        }
                        break;
                    }
                }
            }

            if let Err(e) = writer.flush().await {
                return Err(DownloadError::Storage(e.to_string()));
            }

            if stream_interrupted {
                tokio::time::sleep(Duration::from_millis(50 * (1 << attempts.min(5)))).await;
                continue;
            }

            let final_target_end = match &dynamic_end_offset {
                Some(end_atom) => end_atom.load(Ordering::SeqCst),
                None => assignment.end_offset,
            };

            // Truncation check against final target end
            if writer.cursor() < final_target_end {
                attempts += 1;
                if attempts <= max_retries && !cancel_token.is_cancelled() {
                    tokio::time::sleep(Duration::from_millis(50 * (1 << attempts.min(5)))).await;
                    continue;
                }
                return Err(DownloadError::StreamTruncated {
                    expected: final_target_end.saturating_sub(assignment.start_offset),
                    actual: writer.bytes_written(),
                });
            }

            if writer.cursor() > final_target_end {
                return Err(DownloadError::OversizedResponse);
            }

            if let Err(e) = writer.flush_and_sync().await {
                return Err(DownloadError::Storage(e.to_string()));
            }

            let final_assignment = SegmentAssignment::new(
                assignment.start_offset,
                writer.cursor(),
                assignment.worker_id,
            )
            .map_err(|e| DownloadError::Validation(e.to_string()))?;

            return Ok(final_assignment);
        }
    }
}

/// Orchestrates parallel range workers for segmented file downloads.
pub struct RangeOrchestrator {
    limits: ConcurrencyLimits,
    options: DownloadOptions,
    global_semaphore: Arc<Semaphore>,
}

impl Default for RangeOrchestrator {
    fn default() -> Self {
        let limits = ConcurrencyLimits::default();
        let semaphore = Arc::new(Semaphore::new(limits.global_connection_cap as usize));
        Self {
            options: DownloadOptions::default(),
            limits,
            global_semaphore: semaphore,
        }
    }
}

impl RangeOrchestrator {
    /// Create orchestrator with explicit options and concurrency limits.
    pub fn new(options: DownloadOptions, limits: ConcurrencyLimits) -> Self {
        let semaphore = Arc::new(Semaphore::new(limits.global_connection_cap as usize));
        Self {
            options,
            limits,
            global_semaphore: semaphore,
        }
    }

    /// Create orchestrator sharing an existing global connection semaphore.
    pub fn with_semaphore(
        options: DownloadOptions,
        limits: ConcurrencyLimits,
        semaphore: Arc<Semaphore>,
    ) -> Self {
        Self {
            options,
            limits,
            global_semaphore: semaphore,
        }
    }

    pub fn limits(&self) -> &ConcurrencyLimits {
        &self.limits
    }

    pub fn options(&self) -> &DownloadOptions {
        &self.options
    }

    pub fn global_semaphore(&self) -> &Arc<Semaphore> {
        &self.global_semaphore
    }

    /// Execute download, automatically selecting parallel or sequential strategy.
    pub async fn download(
        &self,
        url: &str,
        target_path: &Path,
        cancel_token: CancellationToken,
        progress_tx: Option<mpsc::Sender<AggregatedProgress>>,
    ) -> Result<DownloadSummary, DownloadError> {
        self.download_with_metadata(url, target_path, None, cancel_token, progress_tx)
            .await
    }

    /// Execute download with pre-fetched metadata, or probe if None.
    pub async fn download_with_metadata(
        &self,
        url: &str,
        target_path: &Path,
        probe_meta: Option<&HttpMetadata>,
        cancel_token: CancellationToken,
        progress_tx: Option<mpsc::Sender<AggregatedProgress>>,
    ) -> Result<DownloadSummary, DownloadError> {
        if cancel_token.is_cancelled() {
            return Err(DownloadError::Cancelled);
        }

        let owned_meta: HttpMetadata;
        let meta: &HttpMetadata = match probe_meta {
            Some(m) => m,
            None => {
                let probe_opts = ProbeOptions {
                    connect_timeout: self.options.connect_timeout,
                    request_timeout: self
                        .options
                        .request_timeout
                        .unwrap_or(Duration::from_secs(15)),
                    destination_policy: self.options.destination_policy,
                    max_redirects: self.options.max_redirects,
                    user_agent: self.options.user_agent.clone(),
                    custom_headers: self.options.custom_headers.clone(),
                    verify_ranges: true,
                    proxy: self.options.proxy.clone(),
                };
                owned_meta = probe_url_with_options(url, probe_opts).await?;
                &owned_meta
            }
        };

        let strategy = select_strategy(meta, &self.limits);

        match strategy {
            TransferStrategy::Sequential => {
                debug!("Selected sequential strategy for URL: {}", url);
                let sequential_worker = DownloadWorker::new(self.options.clone())?;
                let seq_tx = progress_tx.as_ref().map(|tx| {
                    let (s_tx, mut s_rx) = mpsc::unbounded_channel::<DownloadProgress>();
                    let caller_tx = tx.clone();
                    tokio::spawn(async move {
                        while let Some(p) = s_rx.recv().await {
                            let _ = caller_tx
                                .send(AggregatedProgress {
                                    bytes_downloaded: p.bytes_downloaded,
                                    total_bytes: p.total_bytes.unwrap_or(p.bytes_downloaded),
                                    active_workers: 1,
                                    state: p.state,
                                })
                                .await;
                        }
                    });
                    s_tx
                });
                sequential_worker
                    .download_with_metadata(url, target_path, Some(meta), cancel_token, seq_tx)
                    .await
            }
            TransferStrategy::Parallel { worker_count } => {
                let total_size = meta.content_length.unwrap_or(0);
                if total_size == 0 {
                    tokio::fs::write(target_path, b"")
                        .await
                        .map_err(|e| DownloadError::Storage(e.to_string()))?;
                    return Ok(DownloadSummary {
                        final_url: url.to_string(),
                        file_path: target_path.to_path_buf(),
                        bytes_written: 0,
                        expected_length: Some(0),
                        etag: meta.etag.clone(),
                        last_modified: meta.last_modified.clone(),
                        content_type: meta.content_type.clone(),
                        suggested_filename: meta.suggested_filename.clone(),
                        state: WorkerState::Completed,
                    });
                }

                // Check if existing .fbjournal and .fbstaging can be recovered
                let journal_path = journal_path_for(target_path);
                let staging_path = staging_path_for(target_path);
                let etag_str = meta
                    .etag
                    .as_ref()
                    .filter(|e| !e.is_weak)
                    .map(|e| e.raw.as_str());

                let mut recovery_status = None;
                if journal_path.exists() && staging_path.exists() {
                    if let Ok(status) =
                        DurableStagingJournal::recover(target_path, total_size, etag_str).await
                    {
                        recovery_status = Some(status);
                    }
                }

                if let Some(JournalRecoveryStatus::Completed {
                    total_size: s,
                    staging_nonce,
                }) = recovery_status
                {
                    let staging =
                        RandomAccessStaging::open_existing(target_path, s, staging_nonce).await?;
                    let mut full_set = IntervalSet::new();
                    full_set.insert(0, s);
                    let committed_path = staging.commit(&full_set).await?;
                    if let Some(ref tx) = progress_tx {
                        let _ = tx.try_send(AggregatedProgress {
                            bytes_downloaded: s,
                            total_bytes: s,
                            active_workers: 0,
                            state: WorkerState::Completed,
                        });
                    }
                    return Ok(DownloadSummary {
                        final_url: url.to_string(),
                        file_path: committed_path,
                        bytes_written: s,
                        expected_length: Some(s),
                        etag: meta.etag.clone(),
                        last_modified: meta.last_modified.clone(),
                        content_type: meta.content_type.clone(),
                        suggested_filename: meta.suggested_filename.clone(),
                        state: WorkerState::Completed,
                    });
                }

                let (staging, journal, initial_intervals, segments) = match recovery_status {
                    Some(JournalRecoveryStatus::Completed { .. }) => unreachable!(),
                    Some(JournalRecoveryStatus::Recoverable {
                        total_size: rec_size,
                        completed_intervals,
                        staging_nonce,
                        ..
                    }) => {
                        let gaps = completed_intervals.gaps(rec_size);
                        if gaps.is_empty() {
                            let staging = RandomAccessStaging::open_existing(
                                target_path,
                                rec_size,
                                staging_nonce,
                            )
                            .await?;
                            let committed_path = staging.commit(&completed_intervals).await?;
                            return Ok(DownloadSummary {
                                final_url: url.to_string(),
                                file_path: committed_path,
                                bytes_written: rec_size,
                                expected_length: Some(rec_size),
                                etag: meta.etag.clone(),
                                last_modified: meta.last_modified.clone(),
                                content_type: meta.content_type.clone(),
                                suggested_filename: meta.suggested_filename.clone(),
                                state: WorkerState::Completed,
                            });
                        }
                        let segs = partition_gaps(&gaps, worker_count);
                        let stg = RandomAccessStaging::open_existing(
                            target_path,
                            rec_size,
                            staging_nonce,
                        )
                        .await?;
                        let jrnl = DurableStagingJournal::create(
                            target_path,
                            [0u8; 16],
                            staging_nonce,
                            rec_size,
                            etag_str,
                        )
                        .await?;
                        (stg, jrnl, completed_intervals, segs)
                    }
                    Some(JournalRecoveryStatus::Corrupt { reason }) => {
                        warn!("Discarding corrupted staging and journal files: {reason}");
                        let _ = tokio::fs::remove_file(&staging_path).await;
                        let _ = tokio::fs::remove_file(&journal_path).await;
                        let stg = RandomAccessStaging::create(target_path, total_size).await?;
                        let jrnl = DurableStagingJournal::create(
                            target_path,
                            [0u8; 16],
                            stg.staging_nonce(),
                            total_size,
                            etag_str,
                        )
                        .await?;
                        let segs = partition_segments(total_size, worker_count);
                        (stg, jrnl, IntervalSet::new(), segs)
                    }
                    None => {
                        let stg = RandomAccessStaging::create(target_path, total_size).await?;
                        let jrnl = DurableStagingJournal::create(
                            target_path,
                            [0u8; 16],
                            stg.staging_nonce(),
                            total_size,
                            etag_str,
                        )
                        .await?;
                        let segs = partition_segments(total_size, worker_count);
                        (stg, jrnl, IntervalSet::new(), segs)
                    }
                };

                if segments.is_empty() {
                    return Err(DownloadError::Validation(
                        "Partition produced 0 segments".to_string(),
                    ));
                }

                let (j_handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));
                let journal_handle = Arc::new(j_handle);

                let interval_set = Arc::new(Mutex::new(initial_intervals));
                let task_token = cancel_token.child_token();
                let (worker_tx, mut worker_rx) = mpsc::channel::<WorkerProgress>(128);

                let agg_progress_tx = progress_tx.clone();
                let initial_num_workers = segments.len();
                let agg_task = tokio::spawn(async move {
                    if let Some(tx) = agg_progress_tx {
                        let mut worker_bytes: HashMap<u16, u64> = HashMap::new();
                        while let Some(wp) = worker_rx.recv().await {
                            worker_bytes.insert(wp.worker_id, wp.bytes_written);
                            let total_downloaded: u64 = worker_bytes.values().sum();
                            let _ = tx.try_send(AggregatedProgress {
                                bytes_downloaded: total_downloaded,
                                total_bytes: total_size,
                                active_workers: worker_bytes.len().max(initial_num_workers) as u16,
                                state: WorkerState::Downloading,
                            });
                        }
                    }
                });

                let shared_rate_limiter = self.options.rate_limiter.clone().or_else(|| {
                    self.options
                        .rate_limit_bps
                        .map(|r| Arc::new(TokenBucketRateLimiter::new(r)))
                });

                let adaptive_cfg = self.limits.adaptive_config.clone();
                let staging_arc = Arc::new(staging);
                let active_workers = Arc::new(Mutex::new(Vec::<Arc<ActiveWorkerMetrics>>::new()));
                let mut join_set = tokio::task::JoinSet::new();

                for seg in &segments {
                    let writer = staging_arc.open_writer(*seg).await?;
                    let metrics = Arc::new(ActiveWorkerMetrics::new(
                        seg.worker_id,
                        seg.worker_id as usize,
                        seg.start_offset,
                        seg.end_offset,
                    ));
                    active_workers.lock().await.push(Arc::clone(&metrics));

                    let worker_url = url.to_string();
                    let worker_opts = self.options.clone();
                    let worker_token = task_token.clone();
                    let sem = Arc::clone(&self.global_semaphore);
                    let w_tx = worker_tx.clone();
                    let expected_etag = meta.etag.clone();
                    let assignment = *seg;
                    let j_clone = Arc::clone(&journal_handle);
                    let end_atomic = Arc::clone(&metrics.target_end);
                    let cursor_atomic = Arc::clone(&metrics.current_cursor);
                    let limiter = shared_rate_limiter.clone();

                    join_set.spawn(async move {
                        RangeWorker::download_segment_adaptive(
                            &worker_url,
                            assignment,
                            total_size,
                            expected_etag.as_ref(),
                            writer,
                            &worker_opts,
                            &worker_token,
                            sem,
                            Some(w_tx),
                            Some(j_clone),
                            3,
                            Some(end_atomic),
                            Some(cursor_atomic),
                            limiter,
                        )
                        .await
                    });
                }

                let mut worker_errors = Vec::new();
                let mut eval_interval = tokio::time::interval(adaptive_cfg.evaluation_interval);
                let mut next_worker_id = segments.len() as u16;

                loop {
                    tokio::select! {
                        biased;

                        _ = cancel_token.cancelled() => {
                            task_token.cancel();
                            join_set.abort_all();
                            break;
                        }

                        res = join_set.join_next(), if !join_set.is_empty() => {
                            match res {
                                Some(Ok(Ok(completed_assignment))) => {
                                    let mut set = interval_set.lock().await;
                                    set.insert(
                                        completed_assignment.start_offset,
                                        completed_assignment.end_offset,
                                    );
                                    drop(set);

                                    // Mark finished in metrics
                                    {
                                        let list = active_workers.lock().await;
                                        if let Some(m) = list.iter().find(|w| w.worker_id == completed_assignment.worker_id) {
                                            m.mark_finished();
                                        }
                                    }

                                    // A worker slot has become available! Attempt dynamic work-stealing from remaining stragglers
                                    if adaptive_cfg.enabled && !cancel_token.is_cancelled() {
                                        let list = active_workers.lock().await.clone();
                                        let total_speed: f64 = list.iter().map(|w| w.current_speed_bps()).sum();
                                        let active_count = list.iter().filter(|w| !w.is_finished.load(Ordering::Relaxed)).count();
                                        let avg_speed = if active_count > 0 { total_speed / active_count as f64 } else { 0.0 };

                                        if let Some(split) = RangeReallocator::find_best_split_candidate(&list, avg_speed, next_worker_id, &adaptive_cfg) {
                                            next_worker_id = next_worker_id.wrapping_add(1);
                                            let stolen = split.stolen_assignment;
                                            match staging_arc.open_writer(stolen).await {
                                                Ok(writer) => {
                                                    let new_metrics = Arc::new(ActiveWorkerMetrics::new(
                                                        stolen.worker_id,
                                                        stolen.worker_id as usize,
                                                        stolen.start_offset,
                                                        stolen.end_offset,
                                                    ));
                                                    active_workers.lock().await.push(Arc::clone(&new_metrics));

                                                    let worker_url = url.to_string();
                                                    let worker_opts = self.options.clone();
                                                    let worker_token = task_token.clone();
                                                    let sem = Arc::clone(&self.global_semaphore);
                                                    let expected_etag = meta.etag.clone();
                                                    let j_clone = Arc::clone(&journal_handle);
                                                    let end_atomic = Arc::clone(&new_metrics.target_end);
                                                    let cursor_atomic = Arc::clone(&new_metrics.current_cursor);
                                                    let limiter = shared_rate_limiter.clone();
                                                    let w_tx = worker_tx.clone();

                                                    join_set.spawn(async move {
                                                        RangeWorker::download_segment_adaptive(
                                                            &worker_url,
                                                            stolen,
                                                            total_size,
                                                            expected_etag.as_ref(),
                                                            writer,
                                                            &worker_opts,
                                                            &worker_token,
                                                            sem,
                                                            Some(w_tx),
                                                            Some(j_clone),
                                                            3,
                                                            Some(end_atomic),
                                                            Some(cursor_atomic),
                                                            limiter,
                                                        )
                                                        .await
                                                    });
                                                }
                                                Err(e) => {
                                                    warn!("Adaptive scheduler failed to open writer for stolen range: {:?}", e);
                                                }
                                            }
                                        }
                                    }
                                }
                                Some(Ok(Err(err))) => {
                                    task_token.cancel();
                                    join_set.abort_all();
                                    worker_errors.push(err);
                                    break;
                                }
                                Some(Err(join_err)) => {
                                    task_token.cancel();
                                    join_set.abort_all();
                                    worker_errors.push(DownloadError::Network(join_err.to_string()));
                                    break;
                                }
                                None => break,
                            }
                        }

                        _ = eval_interval.tick(), if adaptive_cfg.enabled && !cancel_token.is_cancelled() => {
                            let list = active_workers.lock().await.clone();
                            let active_count = list.iter().filter(|w| !w.is_finished.load(Ordering::Relaxed)).count();
                            if active_count > 0 && active_count < self.limits.max_workers_per_task as usize {
                                let total_speed: f64 = list.iter().map(|w| w.current_speed_bps()).sum();
                                let avg_speed = total_speed / active_count as f64;

                                if let Some(split) = RangeReallocator::find_best_split_candidate(&list, avg_speed, next_worker_id, &adaptive_cfg) {
                                    next_worker_id = next_worker_id.wrapping_add(1);
                                    let stolen = split.stolen_assignment;
                                    match staging_arc.open_writer(stolen).await {
                                        Ok(writer) => {
                                            let new_metrics = Arc::new(ActiveWorkerMetrics::new(
                                                stolen.worker_id,
                                                stolen.worker_id as usize,
                                                stolen.start_offset,
                                                stolen.end_offset,
                                            ));
                                            active_workers.lock().await.push(Arc::clone(&new_metrics));

                                            let worker_url = url.to_string();
                                            let worker_opts = self.options.clone();
                                            let worker_token = task_token.clone();
                                            let sem = Arc::clone(&self.global_semaphore);
                                            let expected_etag = meta.etag.clone();
                                            let j_clone = Arc::clone(&journal_handle);
                                            let end_atomic = Arc::clone(&new_metrics.target_end);
                                            let cursor_atomic = Arc::clone(&new_metrics.current_cursor);
                                            let limiter = shared_rate_limiter.clone();
                                            let w_tx = worker_tx.clone();

                                            join_set.spawn(async move {
                                                RangeWorker::download_segment_adaptive(
                                                    &worker_url,
                                                    stolen,
                                                    total_size,
                                                    expected_etag.as_ref(),
                                                    writer,
                                                    &worker_opts,
                                                    &worker_token,
                                                    sem,
                                                    Some(w_tx),
                                                    Some(j_clone),
                                                    3,
                                                    Some(end_atomic),
                                                    Some(cursor_atomic),
                                                    limiter,
                                                )
                                                .await
                                            });
                                        }
                                        Err(e) => {
                                            warn!("Adaptive scheduler failed to open writer for stolen range: {:?}", e);
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if join_set.is_empty() {
                        break;
                    }
                }

                // Drain remaining tasks if aborted
                while let Some(res) = join_set.join_next().await {
                    if let Ok(Ok(completed_assignment)) = res {
                        let mut set = interval_set.lock().await;
                        set.insert(
                            completed_assignment.start_offset,
                            completed_assignment.end_offset,
                        );
                    }
                }

                drop(worker_tx);
                let _ = agg_task.await;
                drop(journal_handle);
                let _ = actor_task.await;

                let staging = Arc::try_unwrap(staging_arc).map_err(|_| {
                    DownloadError::Storage(
                        "Failed to unwrap staging handle: lingering worker references".to_string(),
                    )
                })?;

                // Handle cancellation
                if cancel_token.is_cancelled() {
                    let _ = staging.cancel().await;
                    if let Some(ref tx) = progress_tx {
                        let _ = tx.try_send(AggregatedProgress {
                            bytes_downloaded: interval_set.lock().await.total_bytes(),
                            total_bytes: total_size,
                            active_workers: 0,
                            state: WorkerState::Cancelled,
                        });
                    }
                    return Err(DownloadError::Cancelled);
                }

                // Handle worker errors and potential sequential fallback
                if !worker_errors.is_empty() {
                    let root_idx = worker_errors
                        .iter()
                        .position(|e| {
                            matches!(
                                e,
                                DownloadError::EntityChanged { .. }
                                    | DownloadError::ServerIgnoredRange
                                    | DownloadError::RangeNotSatisfiable
                                    | DownloadError::UnexpectedEncoding { .. }
                                    | DownloadError::ContentRangeMismatch { .. }
                                    | DownloadError::MissingContentRange
                                    | DownloadError::StreamTruncated { .. }
                                    | DownloadError::OversizedResponse
                            )
                        })
                        .unwrap_or(0);

                    let primary_err = worker_errors.remove(root_idx);

                    let should_fallback = matches!(
                        primary_err,
                        DownloadError::ServerIgnoredRange
                            | DownloadError::RangeNotSatisfiable
                            | DownloadError::UnexpectedEncoding { .. }
                    );

                    if should_fallback {
                        warn!(
                            "Parallel download encountered {:?}. Safely falling back to sequential download.",
                            primary_err
                        );
                        let _ = staging.discard().await;

                        let sequential_worker = DownloadWorker::new(self.options.clone())?;
                        let seq_tx = progress_tx.as_ref().map(|tx| {
                            let (s_tx, mut s_rx) = mpsc::unbounded_channel::<DownloadProgress>();
                            let caller_tx = tx.clone();
                            tokio::spawn(async move {
                                while let Some(p) = s_rx.recv().await {
                                    let _ = caller_tx
                                        .send(AggregatedProgress {
                                            bytes_downloaded: p.bytes_downloaded,
                                            total_bytes: p
                                                .total_bytes
                                                .unwrap_or(p.bytes_downloaded),
                                            active_workers: 1,
                                            state: p.state,
                                        })
                                        .await;
                                }
                            });
                            s_tx
                        });
                        return sequential_worker
                            .download_with_metadata(
                                url,
                                target_path,
                                Some(meta),
                                cancel_token,
                                seq_tx,
                            )
                            .await;
                    } else {
                        let _ = staging.discard().await;
                        return Err(primary_err);
                    }
                }

                // Verify completed interval coverage (Mandatory Correction 10)
                let set = interval_set.lock().await;
                if !set.is_complete(total_size) {
                    let _ = staging.discard().await;
                    return Err(DownloadError::Validation(format!(
                        "Completed output has gaps or missing bytes: gaps={:?}",
                        set.gaps(total_size)
                    )));
                }

                // Commit staging file
                let committed_path = staging.commit(&set).await?;

                if let Some(ref tx) = progress_tx {
                    let _ = tx.try_send(AggregatedProgress {
                        bytes_downloaded: total_size,
                        total_bytes: total_size,
                        active_workers: 0,
                        state: WorkerState::Completed,
                    });
                }

                Ok(DownloadSummary {
                    final_url: url.to_string(),
                    file_path: committed_path,
                    bytes_written: total_size,
                    expected_length: Some(total_size),
                    etag: meta.etag.clone(),
                    last_modified: meta.last_modified.clone(),
                    content_type: meta.content_type.clone(),
                    suggested_filename: meta.suggested_filename.clone(),
                    state: WorkerState::Completed,
                })
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_select_strategy_requires_strong_etag() {
        let limits = ConcurrencyLimits {
            max_workers_per_task: 4,
            min_segment_bytes: 100,
            ..Default::default()
        };

        let mut meta = HttpMetadata {
            range_support: crate::types::RangeSupport::Verified,
            content_length: Some(1000),
            etag: Some(EtagInfo {
                raw: "W/\"weak-tag\"".to_string(),
                value: "weak-tag".to_string(),
                is_weak: true,
            }),
            ..Default::default()
        };

        // Weak ETag falls back to Sequential
        let strat = select_strategy(&meta, &limits);
        assert_eq!(strat, TransferStrategy::Sequential);

        // Strong ETag enables Parallel
        meta.etag = Some(EtagInfo {
            raw: "\"strong-tag\"".to_string(),
            value: "strong-tag".to_string(),
            is_weak: false,
        });
        let strat = select_strategy(&meta, &limits);
        assert_eq!(strat, TransferStrategy::Parallel { worker_count: 4 });
    }

    #[test]
    fn test_select_strategy_small_file_sequential() {
        let limits = ConcurrencyLimits {
            max_workers_per_task: 4,
            min_segment_bytes: 256 * 1024,
            ..Default::default()
        };

        let meta = HttpMetadata {
            range_support: crate::types::RangeSupport::Verified,
            content_length: Some(100 * 1024), // smaller than 256 KiB
            etag: Some(EtagInfo {
                raw: "\"strong\"".to_string(),
                value: "strong".to_string(),
                is_weak: false,
            }),
            ..Default::default()
        };

        assert_eq!(
            select_strategy(&meta, &limits),
            TransferStrategy::Sequential
        );
    }
}
