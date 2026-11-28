//! Integration tests for FB-012: Adaptive Scheduler & Token-Bucket Rate Limiter.
//!
//! Validates:
//! 1. Single-stream bandwidth capping via TokenBucketRateLimiter
//! 2. Parallel range worker bandwidth capping via shared TokenBucketRateLimiter
//! 3. Dynamic work-stealing & straggler mitigation under non-uniform worker latency
//! 4. Byte-perfect data integrity and SHA-256 verification across dynamically split segments

use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use tokio_util::sync::CancellationToken;

use fetchbird_net::{
    ConcurrencyLimits, DownloadOptions, DownloadWorker, NetworkDestinationPolicy,
    RangeOrchestrator, TokenBucketRateLimiter,
};

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(0);

fn temp_file(name: &str) -> (PathBuf, PathBuf) {
    let count = TEST_COUNTER.fetch_add(1, Ordering::Relaxed);
    let dir = std::env::temp_dir().join(format!(
        "fetchbird_adaptive_test_{}_{}",
        std::process::id(),
        count
    ));
    let _ = std::fs::create_dir_all(&dir);
    let target = dir.join(name);
    (dir, target)
}

/// Deterministic payload byte generator
fn generate_byte(offset: usize) -> u8 {
    ((offset.wrapping_mul(31).wrapping_add(17)) % 251) as u8
}

fn generate_payload(size: usize) -> Vec<u8> {
    (0..size).map(generate_byte).collect()
}

fn sha256_digest(data: &[u8]) -> String {
    use ring::digest::{Context, SHA256};
    let mut context = Context::new(&SHA256);
    context.update(data);
    let digest = context.finish();
    hex::encode(digest.as_ref())
}

mod hex {
    pub fn encode(data: &[u8]) -> String {
        data.iter().map(|b| format!("{:02x}", b)).collect()
    }
}

/// Helper to parse HTTP byte ranges from incoming raw request
fn parse_range(req: &str) -> Option<(usize, usize)> {
    for line in req.lines() {
        let line_lower = line.to_ascii_lowercase();
        if let Some(val) = line_lower.strip_prefix("range:") {
            let trimmed = val.trim();
            if let Some(bytes_range) = trimmed.strip_prefix("bytes=") {
                let parts: Vec<&str> = bytes_range.split('-').collect();
                if parts.len() == 2 {
                    let s = parts[0].parse::<usize>().ok()?;
                    let e = parts[1].parse::<usize>().ok()?;
                    return Some((s, e));
                }
            }
        }
    }
    None
}

/// Mock HTTP server for adaptive testing.
struct AdaptiveMockServer {
    addr: std::net::SocketAddr,
    _handle: tokio::task::JoinHandle<()>,
}

impl AdaptiveMockServer {
    async fn spawn(
        payload: Vec<u8>,
        etag: &'static str,
        straggler_worker_id: Option<usize>,
    ) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let payload = Arc::new(payload);
        let request_counter = Arc::new(AtomicUsize::new(0));

        let payload_clone = Arc::clone(&payload);
        let handle = tokio::spawn(async move {
            loop {
                let (mut socket, _) = match listener.accept().await {
                    Ok(conn) => conn,
                    Err(_) => break,
                };

                let p = Arc::clone(&payload_clone);
                let counter = Arc::clone(&request_counter);
                tokio::spawn(async move {
                    let mut buf = vec![0u8; 2048];
                    let n = match socket.read(&mut buf).await {
                        Ok(n) if n > 0 => n,
                        _ => return,
                    };
                    let req = String::from_utf8_lossy(&buf[..n]);

                    if req.starts_with("HEAD") {
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"{etag}\"\r\n\r\n",
                            p.len()
                        );
                        let _ = socket.write_all(resp.as_bytes()).await;
                        return;
                    }

                    if let Some((start, end)) = parse_range(&req) {
                        let req_idx = counter.fetch_add(1, Ordering::SeqCst);
                        let valid_end = end.min(p.len().saturating_sub(1));
                        let content_len = if valid_end >= start {
                            valid_end - start + 1
                        } else {
                            0
                        };

                        let headers = format!(
                            "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {start}-{valid_end}/{}\r\nContent-Length: {content_len}\r\nETag: \"{etag}\"\r\n\r\n",
                            p.len()
                        );
                        if socket.write_all(headers.as_bytes()).await.is_err() {
                            return;
                        }

                        // Check if this request corresponds to the artificial straggler
                        let is_straggler = straggler_worker_id.is_some_and(|id| req_idx == id);

                        let mut curr = start;
                        let chunk_size = 64 * 1024;
                        while curr <= valid_end {
                            let send_len = (valid_end - curr + 1).min(chunk_size);
                            if socket.write_all(&p[curr..curr + send_len]).await.is_err() {
                                return;
                            }
                            curr += send_len;

                            if is_straggler && curr < valid_end {
                                // Add artificial latency for the straggler
                                tokio::time::sleep(Duration::from_millis(60)).await;
                            }
                        }
                    } else {
                        // Full GET
                        let headers = format!(
                            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"{etag}\"\r\n\r\n",
                            p.len()
                        );
                        if socket.write_all(headers.as_bytes()).await.is_err() {
                            return;
                        }
                        let _ = socket.write_all(&p).await;
                    }
                });
            }
        });

        Self {
            addr,
            _handle: handle,
        }
    }

    fn url(&self, path: &str) -> String {
        format!("http://{}:{}{path}", self.addr.ip(), self.addr.port())
    }
}

#[tokio::test]
async fn test_adaptive_rate_limiting_single_stream() {
    // 512 KiB payload: with 256 KiB default burst capacity and 256 KiB/s rate,
    // the remaining 256 KiB requires 1.0s of refill time.
    let size = 512 * 1024; // 512 KiB
    let payload = generate_payload(size);
    let expected_hash = sha256_digest(&payload);
    let server = AdaptiveMockServer::spawn(payload, "rate-test-1", None).await;

    let (_dir, target) = temp_file("rate_single.bin");

    let rate_bps = 256 * 1024;
    let options = DownloadOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::AllowAll)
        .with_rate_limit_bps(rate_bps);

    let worker = DownloadWorker::new(options).unwrap();
    let token = CancellationToken::new();

    let start = Instant::now();
    let summary = worker
        .download(&server.url("/single"), &target, token, None)
        .await
        .unwrap();
    let elapsed = start.elapsed();

    assert_eq!(summary.bytes_written, size as u64);
    let data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(sha256_digest(&data), expected_hash);

    // Should take approximately 700ms - 1800ms
    assert!(
        elapsed >= Duration::from_millis(600),
        "Transfer finished too fast: {:?}",
        elapsed
    );
}

#[tokio::test]
async fn test_adaptive_rate_limiting_parallel_workers() {
    let size = 1024 * 1024; // 1 MiB
    let payload = generate_payload(size);
    let expected_hash = sha256_digest(&payload);
    let server = AdaptiveMockServer::spawn(payload, "rate-test-parallel", None).await;

    let (_dir, target) = temp_file("rate_parallel.bin");

    // Rate limit: 1 MB/s across 4 workers
    let rate_bps = 1024 * 1024;
    let shared_limiter = Arc::new(TokenBucketRateLimiter::with_capacity(rate_bps, 64 * 1024));

    let options = DownloadOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::AllowAll)
        .with_rate_limiter(shared_limiter);

    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 256 * 1024,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let token = CancellationToken::new();

    let start = Instant::now();
    let summary = orchestrator
        .download(&server.url("/parallel"), &target, token, None)
        .await
        .unwrap();
    let elapsed = start.elapsed();

    assert_eq!(summary.bytes_written, size as u64);
    let data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(sha256_digest(&data), expected_hash);

    // 1 MiB at 1 MiB/s takes ~600ms - 1800ms
    assert!(
        elapsed >= Duration::from_millis(500),
        "Parallel transfer too fast: {:?}",
        elapsed
    );
}

#[tokio::test]
async fn test_adaptive_straggler_work_stealing_mitigation() {
    // 2 MiB file: 2 workers of 1 MiB each.
    // Request index 2 is Worker 1 (after HEAD and 1-1 probe).
    // Worker 1 is throttled; Worker 0 finishes quickly.
    // The adaptive scheduler reallocates the remaining tail of Worker 1 to an idle worker.
    let size = 2 * 1024 * 1024;
    let payload = generate_payload(size);
    let expected_hash = sha256_digest(&payload);
    let server = AdaptiveMockServer::spawn(payload, "straggler-etag", Some(2)).await;

    let (_dir, target) = temp_file("adaptive_straggler.bin");

    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 256 * 1024,
        ..Default::default()
    };

    let options =
        DownloadOptions::default().with_destination_policy(NetworkDestinationPolicy::AllowAll);

    let orchestrator = RangeOrchestrator::new(options, limits);
    let token = CancellationToken::new();

    let summary = orchestrator
        .download(&server.url("/straggler"), &target, token, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, size as u64);
    let data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(sha256_digest(&data), expected_hash);
}

#[tokio::test]
async fn test_adaptive_cancellation_during_straggler_split() {
    let size = 2 * 1024 * 1024;
    let payload = generate_payload(size);
    let server = AdaptiveMockServer::spawn(payload, "cancel-straggler-etag", Some(2)).await;

    let (_dir, target) = temp_file("cancel_straggler.bin");

    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 256 * 1024,
        ..Default::default()
    };

    let options =
        DownloadOptions::default().with_destination_policy(NetworkDestinationPolicy::AllowAll);

    let orchestrator = RangeOrchestrator::new(options, limits);
    let token = CancellationToken::new();

    let token_clone = token.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(150)).await;
        token_clone.cancel();
    });

    let res = orchestrator
        .download(&server.url("/cancel_straggler"), &target, token, None)
        .await;

    assert!(res.is_err());
    match res.unwrap_err() {
        fetchbird_net::DownloadError::Cancelled => {}
        other => panic!("Expected DownloadError::Cancelled, got: {other:?}"),
    }
}
