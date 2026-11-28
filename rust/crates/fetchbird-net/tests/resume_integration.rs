//! Deterministic integration tests for FB-006: Crash recovery and interrupted download resumption.
#![allow(clippy::field_reassign_with_default)]

use fetchbird_net::{
    CancellationToken, ConcurrencyLimits, DownloadOptions, NetworkDestinationPolicy,
    RangeOrchestrator,
};
use fetchbird_storage::{
    journal_path_for, staging_path_for, DurableStagingJournal, RandomAccessStaging,
};
use ring::digest::{digest, SHA256};
use std::net::SocketAddr;
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(7000);

fn parse_range_header(req: &str) -> Option<(u64, u64)> {
    for line in req.lines() {
        let lower = line.to_ascii_lowercase();
        if lower.starts_with("range:") {
            let parts: Vec<&str> = lower.split('=').collect();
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

struct MockRangeServer {
    addr: SocketAddr,
    shutdown_tx: Option<tokio::sync::oneshot::Sender<()>>,
}

impl MockRangeServer {
    fn url(&self, path: &str) -> String {
        format!("http://127.0.0.1:{}{}", self.addr.port(), path)
    }
}

impl Drop for MockRangeServer {
    fn drop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

fn test_dir(prefix: &str) -> (PathBuf, PathBuf) {
    let count = TEST_COUNTER.fetch_add(1, Ordering::SeqCst);
    let dir = std::env::temp_dir().join(format!("fetchbird_resume_test_{prefix}_{count}"));
    let target = dir.join("payload.bin");
    (dir, target)
}

#[tokio::test]
async fn test_resume_from_interrupted_parallel_download() {
    let (dir, target) = test_dir("interrupted_resume");
    let total_size: usize = 120_000;
    let data: Vec<u8> = (0..total_size).map(|i| (i % 251) as u8).collect();
    let expected_hash = digest(&SHA256, &data);

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let (shutdown_tx, mut shutdown_rx) = tokio::sync::oneshot::channel::<()>();
    let server_data = Arc::new(data);
    let srv_data = Arc::clone(&server_data);

    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = &mut shutdown_rx => break,
                res = listener.accept() => {
                    let Ok((mut socket, _)) = res else { break };
                    let data_clone = Arc::clone(&srv_data);
                    tokio::spawn(async move {
                        let mut buf = [0u8; 2048];
                        let n = socket.read(&mut buf).await.unwrap_or(0);
                        if n == 0 { return; }
                        let req = String::from_utf8_lossy(&buf[..n]);

                        if req.starts_with("HEAD") {
                            let resp = format!(
                                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"etag-strong-resume\"\r\n\r\n",
                                data_clone.len()
                            );
                            let _ = socket.write_all(resp.as_bytes()).await;
                            return;
                        }

                        if let Some((start, end)) = parse_range_header(&req) {
                            let start = start as usize;
                            let end = (end as usize).min(data_clone.len() - 1);
                            if start <= end && end < data_clone.len() {
                                let slice = &data_clone[start..=end];
                                let resp = format!(
                                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: \"etag-strong-resume\"\r\n\r\n",
                                    start, end, data_clone.len(), slice.len()
                                );
                                let _ = socket.write_all(resp.as_bytes()).await;
                                let _ = socket.write_all(slice).await;
                            }
                        }
                    });
                }
            }
        }
    });

    let server = MockRangeServer {
        addr,
        shutdown_tx: Some(shutdown_tx),
    };

    // Pre-create an interrupted staging and journal state:
    // Suppose Worker 0 finished [0, 60_000) and committed it to the journal!
    let staging = RandomAccessStaging::create(&target, total_size as u64)
        .await
        .unwrap();
    let mut writer0 = staging
        .open_writer_from(
            fetchbird_core::SegmentAssignment::new(0, 60_000, 0).unwrap(),
            0,
        )
        .await
        .unwrap();
    writer0.write_chunk(&server_data[0..60_000]).await.unwrap();
    writer0.flush_and_sync().await.unwrap();
    drop(writer0);

    let journal = DurableStagingJournal::create(
        &target,
        [1; 16],
        staging.staging_nonce(),
        total_size as u64,
        Some("\"etag-strong-resume\""),
    )
    .await
    .unwrap();

    let (j_handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));
    j_handle.record_checkpoint(0, 0, 60_000).await.unwrap();
    drop(j_handle);
    actor_task.await.unwrap().unwrap();

    // Verify journal and staging exist
    assert!(staging_path_for(&target).exists());
    assert!(journal_path_for(&target).exists());

    // Now resume download via RangeOrchestrator
    let mut limits = ConcurrencyLimits::default();
    limits.max_workers_per_task = 2;
    limits.min_segment_bytes = 10_000;

    let mut options = DownloadOptions::default();
    options.destination_policy = NetworkDestinationPolicy::AllowAll;

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/resume"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, total_size as u64);
    assert!(
        target.exists(),
        "Target file must exist after resume completes"
    );
    assert!(
        !journal_path_for(&target).exists(),
        "Journal must be cleaned up after commit"
    );

    // Verify byte-perfect SHA-256
    let committed_bytes = tokio::fs::read(&target).await.unwrap();
    let actual_hash = digest(&SHA256, &committed_bytes);
    assert_eq!(
        actual_hash.as_ref(),
        expected_hash.as_ref(),
        "Resumed file must be byte-perfect"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_resume_with_worker_count_change() {
    let (dir, target) = test_dir("worker_count_change");
    let total_size: usize = 100_000;
    let data: Vec<u8> = (0..total_size).map(|i| ((i * 3) % 256) as u8).collect();
    let expected_hash = digest(&SHA256, &data);

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let (shutdown_tx, mut shutdown_rx) = tokio::sync::oneshot::channel::<()>();
    let server_data = Arc::new(data);
    let srv_data = Arc::clone(&server_data);

    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = &mut shutdown_rx => break,
                res = listener.accept() => {
                    let Ok((mut socket, _)) = res else { break };
                    let data_clone = Arc::clone(&srv_data);
                    tokio::spawn(async move {
                        let mut buf = [0u8; 2048];
                        let n = socket.read(&mut buf).await.unwrap_or(0);
                        if n == 0 { return; }
                        let req = String::from_utf8_lossy(&buf[..n]);

                        if req.starts_with("HEAD") {
                            let resp = format!(
                                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"etag-repartition\"\r\n\r\n",
                                data_clone.len()
                            );
                            let _ = socket.write_all(resp.as_bytes()).await;
                            return;
                        }

                        if let Some((start, end)) = parse_range_header(&req) {
                            let start = start as usize;
                            let end = (end as usize).min(data_clone.len() - 1);
                            if start <= end && end < data_clone.len() {
                                let slice = &data_clone[start..=end];
                                let resp = format!(
                                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: \"etag-repartition\"\r\n\r\n",
                                    start, end, data_clone.len(), slice.len()
                                );
                                let _ = socket.write_all(resp.as_bytes()).await;
                                let _ = socket.write_all(slice).await;
                            }
                        }
                    });
                }
            }
        }
    });

    let server = MockRangeServer {
        addr,
        shutdown_tx: Some(shutdown_tx),
    };

    // Pre-create journal with 2 disjoint intervals [0, 20_000) and [50_000, 70_000)
    let staging = RandomAccessStaging::create(&target, total_size as u64)
        .await
        .unwrap();

    let mut w1 = staging
        .open_writer_from(
            fetchbird_core::SegmentAssignment::new(0, 20_000, 0).unwrap(),
            0,
        )
        .await
        .unwrap();
    w1.write_chunk(&server_data[0..20_000]).await.unwrap();
    w1.flush_and_sync().await.unwrap();

    let mut w2 = staging
        .open_writer_from(
            fetchbird_core::SegmentAssignment::new(50_000, 70_000, 1).unwrap(),
            50_000,
        )
        .await
        .unwrap();
    w2.write_chunk(&server_data[50_000..70_000]).await.unwrap();
    w2.flush_and_sync().await.unwrap();

    let journal = DurableStagingJournal::create(
        &target,
        [2; 16],
        staging.staging_nonce(),
        total_size as u64,
        Some("\"etag-repartition\""),
    )
    .await
    .unwrap();

    let (j_handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));
    j_handle.record_checkpoint(0, 0, 20_000).await.unwrap();
    j_handle.record_checkpoint(1, 50_000, 70_000).await.unwrap();
    drop(j_handle);
    actor_task.await.unwrap().unwrap();

    // Resume using 3 workers (worker count changed!)
    let mut limits = ConcurrencyLimits::default();
    limits.max_workers_per_task = 3;
    limits.min_segment_bytes = 5_000;

    let mut options = DownloadOptions::default();
    options.destination_policy = NetworkDestinationPolicy::AllowAll;

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/repartition"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, total_size as u64);
    assert!(target.exists());

    let committed_bytes = tokio::fs::read(&target).await.unwrap();
    let actual_hash = digest(&SHA256, &committed_bytes);
    assert_eq!(
        actual_hash.as_ref(),
        expected_hash.as_ref(),
        "Repartitioned resume must be byte-perfect"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_resume_discards_corrupted_journal_and_restarts() {
    let (dir, target) = test_dir("corrupt_restart");
    let total_size: usize = 30_000;
    let data: Vec<u8> = (0..total_size).map(|i| (i % 255) as u8).collect();
    let expected_hash = digest(&SHA256, &data);

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let (shutdown_tx, mut shutdown_rx) = tokio::sync::oneshot::channel::<()>();
    let server_data = Arc::new(data);
    let srv_data = Arc::clone(&server_data);

    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = &mut shutdown_rx => break,
                res = listener.accept() => {
                    let Ok((mut socket, _)) = res else { break };
                    let data_clone = Arc::clone(&srv_data);
                    tokio::spawn(async move {
                        let mut buf = [0u8; 2048];
                        let n = socket.read(&mut buf).await.unwrap_or(0);
                        if n == 0 { return; }
                        let req = String::from_utf8_lossy(&buf[..n]);

                        if req.starts_with("HEAD") {
                            let resp = format!(
                                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"etag-fresh\"\r\n\r\n",
                                data_clone.len()
                            );
                            let _ = socket.write_all(resp.as_bytes()).await;
                            return;
                        }

                        if let Some((start, end)) = parse_range_header(&req) {
                            let start = start as usize;
                            let end = (end as usize).min(data_clone.len() - 1);
                            if start <= end && end < data_clone.len() {
                                let slice = &data_clone[start..=end];
                                let resp = format!(
                                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: \"etag-fresh\"\r\n\r\n",
                                    start, end, data_clone.len(), slice.len()
                                );
                                let _ = socket.write_all(resp.as_bytes()).await;
                                let _ = socket.write_all(slice).await;
                            }
                        }
                    });
                }
            }
        }
    });

    let server = MockRangeServer {
        addr,
        shutdown_tx: Some(shutdown_tx),
    };

    // Create an invalid / garbage journal
    let parent = target.parent().unwrap();
    tokio::fs::create_dir_all(parent).await.unwrap();
    let journal_path = journal_path_for(&target);
    tokio::fs::write(&journal_path, b"NOT_A_VALID_JOURNAL_GARBAGE_BYTES")
        .await
        .unwrap();
    let staging_path = staging_path_for(&target);
    tokio::fs::write(&staging_path, b"SOME_CORRUPT_STAGING")
        .await
        .unwrap();

    let mut limits = ConcurrencyLimits::default();
    limits.max_workers_per_task = 2;
    limits.min_segment_bytes = 10_000;

    let mut options = DownloadOptions::default();
    options.destination_policy = NetworkDestinationPolicy::AllowAll;

    let orchestrator = RangeOrchestrator::new(options, limits);
    let summary = orchestrator
        .download(
            &server.url("/fresh"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, total_size as u64);
    assert!(target.exists());

    let committed_bytes = tokio::fs::read(&target).await.unwrap();
    let actual_hash = digest(&SHA256, &committed_bytes);
    assert_eq!(
        actual_hash.as_ref(),
        expected_hash.as_ref(),
        "Cleanly restarted file must match SHA-256"
    );

    let _ = tokio::fs::remove_dir_all(&dir).await;
}
