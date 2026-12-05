//! FetchBird Net - Production-Quality HTTP Metadata Probing & Network Stack.
//!
//! Powered by Tokio, Reqwest, and Rustls. Implements high-performance byte-range
//! inspection, validator parsing, safe redirect limits, destination policies, timeouts,
//! single-stream streaming download workers, and parallel range worker orchestration.

pub mod adaptive;
pub mod content_range;
pub mod download;
pub mod error;
pub mod filename;
pub mod parallel;
pub mod probe;
pub mod proxy;
pub mod rate_limit;
pub mod redact;
pub mod resolver;
pub mod types;
pub mod validator;

pub use adaptive::{
    calculate_adaptive_worker_count, ActiveWorkerMetrics, AdaptiveConfig, RangeReallocator,
    SplitResult,
};
pub use content_range::ContentRange;
pub use download::{
    resolve_and_check_destination, CancellationToken, DownloadError, DownloadOptions,
    DownloadProgress, DownloadSummary, DownloadWorker, WorkerState,
};
pub use error::{ProbeError, Result};
pub use filename::{extract_suggested_filename, sanitize_filename};
pub use parallel::{
    select_strategy, AggregatedProgress, ConcurrencyLimits, RangeOrchestrator, RangeWorker,
    WorkerProgress,
};
pub use probe::{probe_url, probe_url_with_options, HttpProbe};
pub use proxy::{ProxyConfig, ProxyScheme};
pub use rate_limit::TokenBucketRateLimiter;
pub use redact::{redact_url, redact_url_or_text};
pub use resolver::PolicyAwareResolver;
pub use types::{
    EtagInfo, HttpMetadata, NetworkDestinationPolicy, ProbeOptions, ProbeResult, RangeSupport,
};
pub use validator::{ResumeDecision, ResumeResponseAction, ResumeValidator};

pub use fetchbird_core::{partition_segments, IntervalSet, SegmentAssignment, TransferStrategy};
pub use fetchbird_storage::{RandomAccessStaging, SegmentWriter};

use fetchbird_core::ByteRange;

/// Format an HTTP ByteRange into a standard Range header string, e.g. `bytes=0-1023`.
pub fn format_range_header(range: ByteRange) -> String {
    format!("bytes={}-{}", range.start, range.end)
}
