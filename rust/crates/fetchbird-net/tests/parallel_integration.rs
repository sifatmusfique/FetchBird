//! Deterministic offline integration tests for FB-005: Parallel Range Worker and Segment Parser.
#![allow(clippy::field_reassign_with_default)]

use fetchbird_core::{partition_segments, SegmentAssignment};
use fetchbird_net::{
    CancellationToken, ConcurrencyLimits, DownloadError, DownloadOptions, NetworkDestinationPolicy,
    RangeOrchestrator, WorkerState,
};
use fetchbird_storage::{RandomAccessStaging, StorageError};
use ring::digest::{digest, SHA256};
use std::net::SocketAddr;
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{mpsc, oneshot};

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(2000);

/// Lightweight deterministic mock HTTP server for parallel download tests.
struct MockServer {
    addr: SocketAddr,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl MockServer {
    pub async fn spawn<F, Fut>(handler: F) -> Self
    where
        F: Fn(String, String, String, Arc<AtomicUsize>) -> Fut + Send + Sync + 'static,
        Fut: std::future::Future<Output = Option<Vec<u8>>> + Send + 'static,
    {
        let handler = Arc::new(handler);
        Self::spawn_raw(move |mut socket, count| {
            let handler = Arc::clone(&handler);
            async move {
                let mut buf = vec![0u8; 4096];
                let n = match socket.read(&mut buf).await {
                    Ok(n) if n > 0 => n,
                    _ => return,
                };

                let req_str = String::from_utf8_lossy(&buf[..n]).to_string();
                let first_line = req_str.lines().next().unwrap_or("").to_string();
                let parts: Vec<&str> = first_line.split_whitespace().collect();
                let method = parts.first().unwrap_or(&"GET").to_string();
                let path = parts.get(1).unwrap_or(&"/").to_string();

                count.fetch_add(1, Ordering::Relaxed);

                if let Some(resp_bytes) = handler(method, path, req_str, count).await {
                    let _ = socket.write_all(&resp_bytes).await;
                    let _ = socket.flush().await;
                }
            }
        })
        .await
    }

    pub async fn spawn_raw<F, Fut>(handler: F) -> Self
    where
        F: Fn(TcpStream, Arc<AtomicUsize>) -> Fut + Send + Sync + 'static,
        Fut: std::future::Future<Output = ()> + Send + 'static,
    {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();
        let handler = Arc::new(handler);
        let request_count = Arc::new(AtomicUsize::new(0));

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => break,
                    accept_res = listener.accept() => {
                        if let Ok((socket, _)) = accept_res {
                            let handler_clone = Arc::clone(&handler);
                            let count_clone = Arc::clone(&request_count);
                            tokio::spawn(async move {
                                handler_clone(socket, count_clone).await;
                            });
                        }
                    }
                }
            }
        });

        Self {
            addr,
            shutdown_tx: Some(shutdown_tx),
        }
    }

    pub fn url(&self, path: &str) -> String {
        format!("http://{}:{}{}", self.addr.ip(), self.addr.port(), path)
    }
}

impl Drop for MockServer {
    fn drop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

fn temp_file(name: &str) -> (PathBuf, PathBuf) {
    let count = TEST_COUNTER.fetch_add(1, Ordering::Relaxed);
    let dir = std::env::temp_dir().join(format!(
        "fetchbird_parallel_test_{}_{}",
        std::process::id(),
        count
    ));
    let _ = std::fs::create_dir_all(&dir);
    let target = dir.join(name);
    (dir, target)
}

fn sha256_hex(data: &[u8]) -> String {
    let d = digest(&SHA256, data);
    d.as_ref()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect::<Vec<_>>()
        .join("")
}

fn parse_range_header(req: &str) -> Option<(u64, u64)> {
    for line in req.lines() {
        if line.to_lowercase().starts_with("range:") {
            let parts: Vec<&str> = line.split('=').collect();
            if parts.len() == 2 {
                let range_parts: Vec<&str> = parts[1].trim().split('-').collect();
                if range_parts.len() == 2 {
                    let start = range_parts[0].parse::<u64>().ok()?;
                    let end = range_parts[1].parse::<u64>().ok()?;
                    return Some((start, end));
                }
            }
        }
    }
    None
}

// -------------------------------------------------------------------------------------------------
// 1. Partition coverage and disjointness
// -------------------------------------------------------------------------------------------------
#[test]
fn test_partition_coverage_and_disjointness_property() {
    let test_cases = [
        (0u64, 4u16),
        (1, 1),
        (1, 16),
        (2, 4),
        (7, 4),
        (100, 1),
        (100, 8),
        (1024 * 1024, 4),
        (10_000_007, 16),
    ];

    for (size, max_workers) in test_cases {
        let segs = partition_segments(size, max_workers);
        if size == 0 {
            assert!(segs.is_empty());
            continue;
        }

        let expected_workers = (max_workers as u64).min(size) as usize;
        assert_eq!(segs.len(), expected_workers);

        let mut expected_start = 0;
        let mut total_len = 0;
        for (i, seg) in segs.iter().enumerate() {
            assert_eq!(seg.worker_id, i as u16);
            assert_eq!(
                seg.start_offset, expected_start,
                "No gaps or overlaps permitted"
            );
            assert!(
                seg.end_offset > seg.start_offset,
                "Segments must be non-empty"
            );
            expected_start = seg.end_offset;
            total_len += seg.length();
        }
        assert_eq!(expected_start, size);
        assert_eq!(total_len, size);
    }
}

// -------------------------------------------------------------------------------------------------
// 2. Boundary violations in release-safe code
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_boundary_violations_in_release_safe_code() {
    let (dir, target) = temp_file("boundary_test.bin");
    let staging = RandomAccessStaging::create(&target, 100).await.unwrap();

    let seg = SegmentAssignment::new(0, 10, 0).unwrap();
    let mut writer = staging.open_writer(seg).await.unwrap();

    // 8 bytes -> ok
    writer.write_chunk(&[1; 8]).await.unwrap();
    assert_eq!(writer.cursor(), 8);

    // Attempting 3 bytes when only 2 remain -> SegmentBoundaryViolation
    let err = writer.write_chunk(&[2; 3]).await.unwrap_err();
    match err {
        StorageError::SegmentBoundaryViolation {
            worker_id,
            attempted_end,
            segment_end,
        } => {
            assert_eq!(worker_id, 0);
            assert_eq!(attempted_end, 11);
            assert_eq!(segment_end, 10);
        }
        other => panic!("Expected SegmentBoundaryViolation, got: {other:?}"),
    }

    let _ = staging.discard().await;
    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 3. Four-worker byte-perfect download verified by SHA-256
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_four_worker_byte_perfect_download_sha256() {
    let size = 256 * 1024; // 256 KiB
    let payload: Vec<u8> = (0..size).map(|i| (i % 251) as u8).collect();
    let payload_arc = Arc::new(payload.clone());
    let expected_hash = sha256_hex(&payload);

    let server_data = Arc::clone(&payload_arc);
    let server = MockServer::spawn(move |method, _path, req, _| {
        let data = Arc::clone(&server_data);
        async move {
            if method == "HEAD" {
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"etag-sha256\"\r\n\r\n",
                    data.len()
                );
                return Some(resp.into_bytes());
            }

            if let Some((start, end)) = parse_range_header(&req) {
                let slice = &data[start as usize..=end as usize];
                let resp = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: \"etag-sha256\"\r\n\r\n",
                    start, end, data.len(), slice.len()
                );
                let mut full = resp.into_bytes();
                full.extend_from_slice(slice);
                Some(full)
            } else {
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"etag-sha256\"\r\n\r\n",
                    data.len()
                );
                let mut full = resp.into_bytes();
                full.extend_from_slice(&data);
                Some(full)
            }
        }
    })
    .await;

    let (dir, target) = temp_file("four_worker.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 1024,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let (tx, _rx) = mpsc::channel(64);

    let summary = orchestrator
        .download(
            &server.url("/file"),
            &target,
            CancellationToken::new(),
            Some(tx),
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, size as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let downloaded_bytes = tokio::fs::read(&target).await.unwrap();
    assert_eq!(sha256_hex(&downloaded_bytes), expected_hash);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 4. Wrong Content-Range and total size
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_wrong_content_range_and_total_size() {
    let server = MockServer::spawn(move |method, _, req, _| async move {
        if method == "HEAD" {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nAccept-Ranges: bytes\r\nETag: \"valid-etag\"\r\n\r\n";
            return Some(resp.as_bytes().to_vec());
        }

        if let Some((start, _)) = parse_range_header(&req) {
            // Mismatch: returns total 9999 instead of expected 1000
            let resp = format!(
                "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-999/9999\r\nContent-Length: 500\r\nETag: \"valid-etag\"\r\n\r\n",
                start
            );
            let mut full = resp.into_bytes();
            full.extend_from_slice(&vec![0u8; 500]);
            Some(full)
        } else {
            None
        }
    })
    .await;

    let (dir, target) = temp_file("wrong_cr.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 100,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let res = orchestrator
        .download(
            &server.url("/bad_cr"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await;

    assert!(res.is_err());
    assert!(!target.exists(), "Target file must not be created on error");

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 5. HTTP 200 and 416 responses
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_http_200_server_ignores_range_sequential_fallback() {
    let payload = b"Hello, this server completely ignores Range headers and sends 200 OK!";
    let server = MockServer::spawn(move |method, _, _, _| async move {
        if method == "HEAD" {
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"strong-tag\"\r\n\r\n",
                payload.len()
            );
            return Some(resp.into_bytes());
        }
        // Always return 200 OK regardless of Range header
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"strong-tag\"\r\n\r\n",
            payload.len()
        );
        let mut full = resp.into_bytes();
        full.extend_from_slice(payload);
        Some(full)
    })
    .await;

    let (dir, target) = temp_file("fallback_200.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 10,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/ignore_range"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let content = tokio::fs::read(&target).await.unwrap();
    assert_eq!(content, payload);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_http_416_range_not_satisfiable_sequential_fallback() {
    let payload = b"Data downloaded via sequential fallback after 416";
    let server = MockServer::spawn(move |method, _, req, _count| async move {
        if method == "HEAD" {
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"strong-tag\"\r\n\r\n",
                payload.len()
            );
            return Some(resp.into_bytes());
        }

        if req.to_lowercase().contains("range: bytes=") {
            // First time responding to range request, return 416
            let resp = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */49\r\n\r\n";
            return Some(resp.as_bytes().to_vec());
        }

        // Sequential fallback request (without Range)
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"strong-tag\"\r\n\r\n",
            payload.len()
        );
        let mut full = resp.into_bytes();
        full.extend_from_slice(payload);
        Some(full)
    })
    .await;

    let (dir, target) = temp_file("fallback_416.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 10,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/range_416"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let content = tokio::fs::read(&target).await.unwrap();
    assert_eq!(content, payload);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 6. ETag changes
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_etag_changes_mid_transfer() {
    let server = MockServer::spawn(move |method, _, req, _count| async move {
        if method == "HEAD" {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nAccept-Ranges: bytes\r\nETag: \"original-tag\"\r\n\r\n";
            return Some(resp.as_bytes().to_vec());
        }

        if let Some((start, end)) = parse_range_header(&req) {
            // Probe request 1-1 returns original-tag
            if start == 1 && end == 1 {
                let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/1000\r\nContent-Length: 1\r\nETag: \"original-tag\"\r\n\r\nX";
                return Some(resp.as_bytes().to_vec());
            }

            // Range workers encounter changed entity! Return different ETag
            let resp = format!(
                "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/1000\r\nContent-Length: {}\r\nETag: \"changed-tag\"\r\n\r\n",
                start, end, end - start + 1
            );
            let mut full = resp.into_bytes();
            full.extend_from_slice(&vec![0u8; (end - start + 1) as usize]);
            Some(full)
        } else {
            None
        }
    })
    .await;

    let (dir, target) = temp_file("etag_change.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 100,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let res = orchestrator
        .download(
            &server.url("/etag_change"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await;

    assert!(res.is_err());
    match res.unwrap_err() {
        DownloadError::EntityChanged { .. } => {}
        other => panic!("Expected EntityChanged, got: {other:?}"),
    }
    assert!(
        !target.exists(),
        "Target file must not exist on entity change failure"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 7. Weak ETag fallback
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_weak_etag_fallback_to_sequential() {
    let payload = b"File downloaded with weak ETag via sequential worker";
    let server = MockServer::spawn(move |_method, _, _, _| async move {
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: W/\"weak-etag-123\"\r\n\r\n",
            payload.len()
        );
        let mut full = resp.into_bytes();
        full.extend_from_slice(payload);
        Some(full)
    })
    .await;

    let (dir, target) = temp_file("weak_etag.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 10,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/weak_etag"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let content = tokio::fs::read(&target).await.unwrap();
    assert_eq!(content, payload);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 8. Truncated and oversized responses
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_truncated_stream_detected() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let n = socket.read(&mut buf).await.unwrap_or(0);
        let req = String::from_utf8_lossy(&buf[..n]);

        if req.starts_with("HEAD") {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nAccept-Ranges: bytes\r\nETag: \"etag-trunc\"\r\n\r\n";
            let _ = socket.write_all(resp.as_bytes()).await;
            return;
        }

        if let Some((start, end)) = parse_range_header(&req) {
            if start == 1 && end == 1 {
                let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/1000\r\nContent-Length: 1\r\nETag: \"etag-trunc\"\r\n\r\nX";
                let _ = socket.write_all(resp.as_bytes()).await;
                return;
            }
        }

        // Return header promising 500 bytes, but close socket after 100 bytes
        let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-499/1000\r\nContent-Length: 500\r\nETag: \"etag-trunc\"\r\n\r\n";
        let _ = socket.write_all(resp.as_bytes()).await;
        let _ = socket.write_all(&[0u8; 100]).await;
        // Truncate connection abruptly
    })
    .await;

    let (dir, target) = temp_file("trunc.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 100,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let res = orchestrator
        .download(
            &server.url("/trunc"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await;

    assert!(res.is_err());
    assert!(
        !target.exists(),
        "Target file must not be committed on truncated stream"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 9. Worker retries and timeouts
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_worker_retries_after_transient_reset() {
    let total_size = 1000;
    let data: Vec<u8> = (0..total_size).map(|i| (i % 255) as u8).collect();
    let data_arc = Arc::new(data);

    let worker_attempts = Arc::new(AtomicUsize::new(0));
    let server_data = Arc::clone(&data_arc);

    let server = MockServer::spawn(move |method, _, req, _| {
        let attempts = Arc::clone(&worker_attempts);
        let d = Arc::clone(&server_data);
        async move {
            if method == "HEAD" {
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"etag-retry\"\r\n\r\n",
                    d.len()
                );
                return Some(resp.into_bytes());
            }

            if let Some((start, end)) = parse_range_header(&req) {
                // Pre-flight probe 1-1
                if start == 1 && end == 1 {
                    let resp = format!(
                        "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/{}\r\nContent-Length: 1\r\nETag: \"etag-retry\"\r\n\r\nX",
                        d.len()
                    );
                    return Some(resp.into_bytes());
                }

                let cur = attempts.fetch_add(1, Ordering::SeqCst);
                // Drop the first range attempt for worker 0
                if cur == 0 {
                    return None; // Connection closes with no bytes
                }

                let slice = &d[start as usize..=end as usize];
                let resp = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: \"etag-retry\"\r\n\r\n",
                    start, end, d.len(), slice.len()
                );
                let mut full = resp.into_bytes();
                full.extend_from_slice(slice);
                Some(full)
            } else {
                None
            }
        }
    })
    .await;

    let (dir, target) = temp_file("retry_test.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 100,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/retry"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, total_size);
    assert_eq!(summary.state, WorkerState::Completed);

    let downloaded = tokio::fs::read(&target).await.unwrap();
    assert_eq!(downloaded, *data_arc);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 10. Cancellation races and stalled reads
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_cancellation_latency_and_stalled_reads() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let n = socket.read(&mut buf).await.unwrap_or(0);
        let req = String::from_utf8_lossy(&buf[..n]);

        if req.starts_with("HEAD") {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\nAccept-Ranges: bytes\r\nETag: \"etag-stall\"\r\n\r\n";
            let _ = socket.write_all(resp.as_bytes()).await;
            return;
        }

        // Handle probe request 1-1
        if let Some((start, end)) = parse_range_header(&req) {
            if start == 1 && end == 1 {
                let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/10000\r\nContent-Length: 1\r\nETag: \"etag-stall\"\r\n\r\nX";
                let _ = socket.write_all(resp.as_bytes()).await;
                return;
            }
        }

        // On worker range request: send headers and stall
        let (s, e) = parse_range_header(&req).unwrap_or((0, 4999));
        let resp = format!(
            "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {s}-{e}/10000\r\nContent-Length: {}\r\nETag: \"etag-stall\"\r\n\r\n",
            e - s + 1
        );
        let _ = socket.write_all(resp.as_bytes()).await;
        // Never send chunks, stall for 30s
        tokio::time::sleep(Duration::from_secs(30)).await;
    })
    .await;

    let (dir, target) = temp_file("cancel_stall.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 1000,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        read_timeout: Duration::from_secs(10), // long read timeout
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let token = CancellationToken::new();

    let token_clone = token.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(150)).await;
        token_clone.cancel();
    });

    let start = Instant::now();
    let res = orchestrator
        .download(&server.url("/stall"), &target, token, None)
        .await;
    let elapsed = start.elapsed();

    assert!(res.is_err());
    match res.unwrap_err() {
        DownloadError::Cancelled => {}
        other => panic!("Expected DownloadError::Cancelled, got: {other:?}"),
    }

    // Must be interrupted promptly without waiting for the 10s idle timeout
    assert!(
        elapsed < Duration::from_millis(1500),
        "Cancellation took too long: {:?}",
        elapsed
    );
    assert!(
        !target.exists(),
        "Target file must not exist on cancellation"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 11. Sequential fallback without file races
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_sequential_fallback_without_file_races() {
    let payload = b"Strict verification that workers are joined before sequential fallback begins";
    let server = MockServer::spawn(move |method, _, _, _| async move {
        if method == "HEAD" {
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"race-safe\"\r\n\r\n",
                payload.len()
            );
            return Some(resp.into_bytes());
        }

        // Return 200 OK to ranged request -> triggers fallback
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"race-safe\"\r\n\r\n",
            payload.len()
        );
        let mut full = resp.into_bytes();
        full.extend_from_slice(payload);
        Some(full)
    })
    .await;

    let (dir, target) = temp_file("no_race_fallback.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 4,
        min_segment_bytes: 10,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/no_race"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let content = tokio::fs::read(&target).await.unwrap();
    assert_eq!(content, payload);

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

// -------------------------------------------------------------------------------------------------
// 12. Disk write failures
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_disk_write_failure_to_invalid_path() {
    let server = MockServer::spawn(|method, _, req, _| async move {
        if method == "HEAD" {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nAccept-Ranges: bytes\r\nETag: \"etag-fail\"\r\n\r\n";
            return Some(resp.as_bytes().to_vec());
        }
        if let Some((start, end)) = parse_range_header(&req) {
            if start == 1 && end == 1 {
                let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/1000\r\nContent-Length: 1\r\nETag: \"etag-fail\"\r\n\r\nX";
                return Some(resp.as_bytes().to_vec());
            }
        }
        None
    })
    .await;

    // Point inside a regular file so directory/file creation fails across both Windows and POSIX
    let dir = std::env::temp_dir().join(format!("fetchbird_parallel_invalid_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&dir);
    let blocker = dir.join("blocker_file");
    std::fs::write(&blocker, b"x").unwrap();
    let invalid_target = blocker.join("forbidden").join("file.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 100,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let res = orchestrator
        .download(
            &server.url("/fail"),
            &invalid_target,
            CancellationToken::new(),
            None,
        )
        .await;

    let _ = tokio::fs::remove_dir_all(&dir).await;
    assert!(res.is_err());
    match res.unwrap_err() {
        DownloadError::Storage(_) => {}
        other => panic!("Expected DownloadError::Storage, got: {other:?}"),
    }
}

// -------------------------------------------------------------------------------------------------
// 13. No false Completed state
// -------------------------------------------------------------------------------------------------
#[tokio::test]
async fn test_no_false_completed_state_on_cancellation() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let n = socket.read(&mut buf).await.unwrap_or(0);
        let req = String::from_utf8_lossy(&buf[..n]);

        if req.starts_with("HEAD") {
            let resp = "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\nAccept-Ranges: bytes\r\nETag: \"etag-nocmpl\"\r\n\r\n";
            let _ = socket.write_all(resp.as_bytes()).await;
            return;
        }

        if let Some((start, end)) = parse_range_header(&req) {
            if start == 1 && end == 1 {
                let resp = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 1-1/10000\r\nContent-Length: 1\r\nETag: \"etag-nocmpl\"\r\n\r\nX";
                let _ = socket.write_all(resp.as_bytes()).await;
                return;
            }
        }

        tokio::time::sleep(Duration::from_secs(10)).await;
    })
    .await;

    let (dir, target) = temp_file("no_false_completed.bin");
    let limits = ConcurrencyLimits {
        max_workers_per_task: 2,
        min_segment_bytes: 1000,
        ..Default::default()
    };

    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let orchestrator = RangeOrchestrator::new(options, limits);
    let token = CancellationToken::new();

    let (tx, mut rx) = mpsc::channel(64);
    let token_clone = token.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(150)).await;
        token_clone.cancel();
    });

    let res = orchestrator
        .download(&server.url("/no_false"), &target, token, Some(tx))
        .await;
    assert!(res.is_err());

    // Inspect all received progress updates to verify no false Completed state was ever emitted
    while let Ok(progress) = rx.try_recv() {
        assert_ne!(
            progress.state,
            WorkerState::Completed,
            "Must never emit WorkerState::Completed on failure/cancellation"
        );
    }

    let _ = tokio::fs::remove_dir_all(&dir).await;
}
