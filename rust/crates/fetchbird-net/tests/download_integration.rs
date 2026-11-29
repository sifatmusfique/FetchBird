use fetchbird_net::{
    CancellationToken, DownloadError, DownloadOptions, DownloadWorker, NetworkDestinationPolicy,
    WorkerState,
};
use ring::digest::{digest, SHA256};
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{mpsc, oneshot};

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(0);

/// Deterministic mock HTTP server for download worker integration tests.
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
        "fetchbird_dl_test_{}_{}",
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

#[tokio::test]
async fn test_download_successful_known_size_sha256() {
    let fixture: Vec<u8> = (0..65536).map(|i| (i % 256) as u8).collect();
    let expected_hash = sha256_hex(&fixture);
    let fixture_clone = fixture.clone();

    let server = MockServer::spawn(move |method, path, _, _| {
        let fixture_clone = fixture_clone.clone();
        async move {
            if method == "HEAD" {
                Some(
                    format!(
                        "HTTP/1.1 200 OK\r\n\
                        Content-Length: {}\r\n\
                        Content-Type: application/octet-stream\r\n\
                        ETag: \"strong-fixture-hash\"\r\n\
                        Connection: close\r\n\r\n",
                        fixture_clone.len()
                    )
                    .into_bytes(),
                )
            } else if method == "GET" && path == "/data.bin" {
                let mut resp = format!(
                    "HTTP/1.1 200 OK\r\n\
                    Content-Length: {}\r\n\
                    Content-Type: application/octet-stream\r\n\
                    ETag: \"strong-fixture-hash\"\r\n\
                    Connection: close\r\n\r\n",
                    fixture_clone.len()
                )
                .into_bytes();
                resp.extend_from_slice(&fixture_clone);
                Some(resp)
            } else {
                None
            }
        }
    })
    .await;

    let (dir, target) = temp_file("known_size.bin");
    let cancel = CancellationToken::new();
    let (tx, mut rx) = mpsc::unbounded_channel();

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(&server.url("/data.bin"), &target, cancel, Some(tx))
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 65536);
    assert_eq!(summary.expected_length, Some(65536));
    assert_eq!(summary.state, WorkerState::Completed);
    assert!(target.exists());

    // Verify staging file is deleted upon successful commit
    let staging = Path::new(&format!("{}.fbstaging", target.display())).to_path_buf();
    assert!(!staging.exists());

    // Verify byte-for-byte integrity and cryptographic SHA-256
    let on_disk = std::fs::read(&target).unwrap();
    assert_eq!(on_disk, fixture);
    assert_eq!(sha256_hex(&on_disk), expected_hash);

    // Verify progress snapshots: Pending -> Downloading -> Completed
    let mut progress_states = Vec::new();
    while let Ok(prog) = rx.try_recv() {
        progress_states.push(prog.state);
    }
    assert!(progress_states.contains(&WorkerState::Downloading));
    assert_eq!(progress_states.last(), Some(&WorkerState::Completed));

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_successful_unknown_size() {
    let fixture: Vec<u8> = (0..32768).map(|i| (i % 251) as u8).collect();
    let expected_hash = sha256_hex(&fixture);
    let fixture_clone = fixture.clone();

    let server = MockServer::spawn(move |method, _, _, _| {
        let fixture_clone = fixture_clone.clone();
        async move {
            if method == "HEAD" {
                // Unknown length: no Content-Length header
                Some(
                    b"HTTP/1.1 200 OK\r\n\
                    Content-Type: text/plain\r\n\
                    Connection: close\r\n\r\n"
                        .to_vec(),
                )
            } else if method == "GET" {
                let mut resp = b"HTTP/1.1 200 OK\r\n\
                    Content-Type: text/plain\r\n\
                    Connection: close\r\n\r\n"
                    .to_vec();
                resp.extend_from_slice(&fixture_clone);
                Some(resp)
            } else {
                None
            }
        }
    })
    .await;

    let (dir, target) = temp_file("unknown_size.bin");
    let cancel = CancellationToken::new();

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(&server.url("/stream"), &target, cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 32768);
    assert_eq!(summary.expected_length, None);
    assert_eq!(summary.state, WorkerState::Completed);

    let on_disk = std::fs::read(&target).unwrap();
    assert_eq!(on_disk, fixture);
    assert_eq!(sha256_hex(&on_disk), expected_hash);

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_empty_file() {
    let server = MockServer::spawn(|method, _, _, _| async move {
        if method == "HEAD" || method == "GET" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 0\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let (dir, target) = temp_file("empty.bin");
    let cancel = CancellationToken::new();

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(&server.url("/empty"), &target, cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 0);
    assert_eq!(summary.expected_length, Some(0));
    assert_eq!(summary.state, WorkerState::Completed);

    let on_disk = std::fs::read(&target).unwrap();
    assert!(on_disk.is_empty());
    assert_eq!(
        sha256_hex(&on_disk),
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    );

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_small_and_large_streamed_files() {
    // 1 MB streamed in bounded chunks
    let size = 1024 * 1024;
    let fixture: Vec<u8> = (0..size).map(|i| (i % 127) as u8).collect();
    let expected_hash = sha256_hex(&fixture);
    let fixture_clone = fixture.clone();

    let server = MockServer::spawn(move |_method, _, _, _| {
        let fixture_clone = fixture_clone.clone();
        async move {
            let mut resp = format!(
                "HTTP/1.1 200 OK\r\n\
                Content-Length: {}\r\n\
                Connection: close\r\n\r\n",
                fixture_clone.len()
            )
            .into_bytes();
            resp.extend_from_slice(&fixture_clone);
            Some(resp)
        }
    })
    .await;

    let (dir, target) = temp_file("large.bin");
    let cancel = CancellationToken::new();

    let options = DownloadOptions::default().with_buffer_size(16 * 1024);
    let worker = DownloadWorker::new(options).unwrap();
    let summary = worker
        .download(&server.url("/large"), &target, cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, size as u64);
    let on_disk = std::fs::read(&target).unwrap();
    assert_eq!(sha256_hex(&on_disk), expected_hash);

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_cancellation_during_transfer() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let _ = socket.read(&mut buf).await;

        let headers = "HTTP/1.1 200 OK\r\nContent-Length: 1048576\r\n\r\n";
        let _ = socket.write_all(headers.as_bytes()).await;
        let _ = socket.flush().await;

        // Send chunks slowly so cancellation catches it mid-stream
        let chunk = vec![65u8; 8192];
        for _ in 0..10 {
            if socket.write_all(&chunk).await.is_err() {
                break;
            }
            let _ = socket.flush().await;
            tokio::time::sleep(Duration::from_millis(50)).await;
        }
    })
    .await;

    let (dir, target) = temp_file("cancel_target.bin");
    let cancel = CancellationToken::new();
    let cancel_trigger = cancel.clone();
    let (tx, mut rx) = mpsc::unbounded_channel();

    let worker = Arc::new(DownloadWorker::new(DownloadOptions::default()).unwrap());
    let worker_clone = Arc::clone(&worker);
    let target_clone = target.clone();
    let url = server.url("/stream");

    let download_handle = tokio::spawn(async move {
        worker_clone
            .download_with_metadata(&url, &target_clone, None, cancel, Some(tx))
            .await
    });

    // Monitor progress until at least one chunk is received, then cancel
    while let Some(prog) = rx.recv().await {
        if prog.bytes_downloaded > 0 {
            cancel_trigger.cancel();
            break;
        }
    }

    let result = download_handle.await.unwrap();
    assert!(matches!(result, Err(DownloadError::Cancelled)));

    // Invariant: Target file MUST NOT exist upon cancellation!
    assert!(
        !target.exists(),
        "Target file must not exist after cancellation"
    );

    // Invariant: Staging file is preserved with partial bytes
    let staging = Path::new(&format!("{}.fbstaging", target.display())).to_path_buf();
    assert!(
        staging.exists(),
        "Staging file should be preserved on cancel"
    );
    let partial_bytes = std::fs::read(&staging).unwrap();
    assert!(
        !partial_bytes.is_empty(),
        "Staging file should contain partial bytes"
    );

    // Invariant: Completed is NEVER emitted
    let mut saw_completed = false;
    let mut saw_cancelled = false;
    while let Ok(prog) = rx.try_recv() {
        if prog.state == WorkerState::Completed {
            saw_completed = true;
        }
        if prog.state == WorkerState::Cancelled {
            saw_cancelled = true;
        }
    }
    assert!(!saw_completed, "Must never emit Completed on cancellation");
    assert!(saw_cancelled, "Must emit Cancelled progress state");

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_connection_terminated_mid_download() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let _ = socket.read(&mut buf).await;

        let headers = "HTTP/1.1 200 OK\r\nContent-Length: 100000\r\n\r\n";
        let _ = socket.write_all(headers.as_bytes()).await;
        let _ = socket.flush().await;

        // Send 1024 bytes and immediately drop TCP connection
        let chunk = vec![42u8; 1024];
        let _ = socket.write_all(&chunk).await;
        let _ = socket.flush().await;
        drop(socket);
    })
    .await;

    let (dir, target) = temp_file("abrupt_drop.bin");
    let cancel = CancellationToken::new();
    let (tx, mut rx) = mpsc::unbounded_channel();

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let result = worker
        .download(&server.url("/drop"), &target, cancel, Some(tx))
        .await;

    assert!(result.is_err());
    assert!(
        !target.exists(),
        "Target file must not exist on connection drop"
    );

    // Invariant: Completed state never emitted
    while let Ok(prog) = rx.try_recv() {
        assert_ne!(prog.state, WorkerState::Completed);
    }

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_content_length_mismatch() {
    let server = MockServer::spawn(|method, _, _, _| async move {
        if method == "HEAD" {
            Some(b"HTTP/1.1 200 OK\r\nContent-Length: 5000\r\nConnection: close\r\n\r\n".to_vec())
        } else {
            // Chunked transfer sending only 2500 bytes then terminating cleanly
            let mut resp = b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n9c4\r\n".to_vec();
            resp.extend_from_slice(&vec![1u8; 2500]);
            resp.extend_from_slice(b"\r\n0\r\n\r\n");
            Some(resp)
        }
    })
    .await;

    let (dir, target) = temp_file("mismatch.bin");
    let cancel = CancellationToken::new();

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let result = worker
        .download(&server.url("/short"), &target, cancel, None)
        .await;

    match result {
        Err(DownloadError::ContentLengthMismatch { expected, received }) => {
            assert_eq!(expected, 5000);
            assert_eq!(received, 2500);
        }
        other => panic!("Expected ContentLengthMismatch, got: {other:?}"),
    }

    assert!(
        !target.exists(),
        "Target file must not be committed on length mismatch"
    );

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_http_404_and_500_errors() {
    let server = MockServer::spawn(|_method, path, _, _| async move {
        if path == "/not_found" {
            Some(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec())
        } else if path == "/server_error" {
            Some(b"HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec())
        } else {
            None
        }
    })
    .await;

    let (dir, target) = temp_file("error.bin");
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();

    let err_404 = worker
        .download(
            &server.url("/not_found"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();
    match err_404 {
        DownloadError::HttpStatus { status, .. } => assert_eq!(status, 404),
        other => panic!("Expected 404, got: {other:?}"),
    }
    assert!(!target.exists());

    let err_500 = worker
        .download(
            &server.url("/server_error"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();
    match err_500 {
        DownloadError::HttpStatus { status, .. } => assert_eq!(status, 500),
        other => panic!("Expected 500, got: {other:?}"),
    }
    assert!(!target.exists());

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_redirect_followed() {
    let payload = b"Redirect destination payload successfully downloaded";
    let payload_len = payload.len();

    let server = MockServer::spawn(move |_method, path, _, _| async move {
        if path == "/start" {
            Some(b"HTTP/1.1 302 Found\r\nLocation: /destination/final.bin\r\nConnection: close\r\n\r\n".to_vec())
        } else if path == "/destination/final.bin" {
            let mut resp = format!(
                "HTTP/1.1 200 OK\r\n\
                Content-Length: {payload_len}\r\n\
                Content-Type: application/octet-stream\r\n\
                Connection: close\r\n\r\n"
            )
            .into_bytes();
            resp.extend_from_slice(payload);
            Some(resp)
        } else {
            None
        }
    })
    .await;

    let (dir, target) = temp_file("redirected.bin");
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(
            &server.url("/start"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert!(summary.final_url.contains("/destination/final.bin"));
    assert_eq!(summary.bytes_written, payload_len as u64);
    assert_eq!(std::fs::read(&target).unwrap(), payload);

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_stalled_stream_read_timeout() {
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let _ = socket.read(&mut buf).await;

        let headers = "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n\r\n";
        let _ = socket.write_all(headers.as_bytes()).await;
        let _ = socket.flush().await;

        // Send 10 bytes then stall indefinitely
        let _ = socket.write_all(b"1234567890").await;
        let _ = socket.flush().await;

        tokio::time::sleep(Duration::from_secs(5)).await;
    })
    .await;

    let (dir, target) = temp_file("stalled.bin");
    let options = DownloadOptions::default().with_read_timeout(Duration::from_millis(200));
    let worker = DownloadWorker::new(options).unwrap();

    let err = worker
        .download(
            &server.url("/stall"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();

    assert!(matches!(err, DownloadError::Timeout));
    assert!(!target.exists(), "Target file must not exist on timeout");

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_unexpected_encoding_rejected() {
    let server = MockServer::spawn(|_method, _, _, _| async move {
        Some(
            b"HTTP/1.1 200 OK\r\n\
            Content-Encoding: gzip\r\n\
            Content-Length: 100\r\n\
            Connection: close\r\n\r\n"
                .to_vec(),
        )
    })
    .await;

    let (dir, target) = temp_file("encoding.bin");
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();

    let err = worker
        .download(
            &server.url("/gzip"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();

    match err {
        DownloadError::UnexpectedEncoding { encoding } => assert_eq!(encoding, "gzip"),
        other => panic!("Expected UnexpectedEncoding, got: {other:?}"),
    }
    assert!(!target.exists());

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_file_write_failure_to_invalid_path() {
    let server = MockServer::spawn(|_method, _, _, _| async move {
        Some(b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\n0123456789".to_vec())
    })
    .await;

    // Point inside a regular file so directory/file creation fails across both Windows and POSIX
    let (dir, blocker) = temp_file("blocker_file");
    std::fs::write(&blocker, b"x").unwrap();
    let invalid_path = blocker.join("forbidden").join("file.bin");
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();

    let err = worker
        .download(
            &server.url("/data"),
            &invalid_path,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();

    let _ = std::fs::remove_dir_all(dir);
    assert!(matches!(err, DownloadError::Storage(_)));
}

#[tokio::test]
async fn test_download_metadata_and_validator_preservation() {
    let server = MockServer::spawn(|_method, _, _, _| async move {
        Some(
            b"HTTP/1.1 200 OK\r\n\
            Content-Length: 12\r\n\
            Content-Type: text/plain; charset=utf-8\r\n\
            Content-Disposition: attachment; filename=\"readme.txt\"\r\n\
            ETag: \"etag-doc-12345\"\r\n\
            Last-Modified: Wed, 21 Oct 2026 12:00:00 GMT\r\n\
            Connection: close\r\n\r\n\
            Hello World!"
                .to_vec(),
        )
    })
    .await;

    let (dir, target) = temp_file("readme.txt");
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(&server.url("/doc"), &target, CancellationToken::new(), None)
        .await
        .unwrap();

    assert_eq!(summary.content_type.as_deref(), Some("text/plain"));
    assert_eq!(summary.suggested_filename.as_deref(), Some("readme.txt"));
    assert_eq!(
        summary.last_modified.as_deref(),
        Some("Wed, 21 Oct 2026 12:00:00 GMT")
    );

    let etag = summary.etag.unwrap();
    assert_eq!(etag.value, "etag-doc-12345");
    assert!(!etag.is_weak);
    assert!(etag.can_use_with_if_range());

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_destination_policy_enforcement() {
    let options = DownloadOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::RestrictPrivateNetworks);
    let worker = DownloadWorker::new(options).unwrap();

    let (dir, target) = temp_file("blocked.bin");
    let err = worker
        .download(
            "http://127.0.0.1:8080/file",
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();

    assert!(matches!(err, DownloadError::RestrictedDestination { .. }));
    assert!(!target.exists());

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_cancellation_latency_on_stalled_connection() {
    // Regression test for prompt cooperative cancellation:
    // A stalled connection with a 10s idle timeout must be interrupted immediately
    // upon cancel() rather than blocking until timeout.
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let _ = socket.read(&mut buf).await;

        let headers = "HTTP/1.1 200 OK\r\nContent-Length: 1048576\r\n\r\n";
        let _ = socket.write_all(headers.as_bytes()).await;
        let _ = socket.flush().await;

        // Stall completely for 10 seconds without sending body or closing socket
        tokio::time::sleep(Duration::from_secs(10)).await;
    })
    .await;

    let (dir, target) = temp_file("stalled_cancel.bin");
    let cancel = CancellationToken::new();
    let cancel_trigger = cancel.clone();
    let (tx, mut rx) = mpsc::unbounded_channel();

    let options = DownloadOptions::default().with_read_timeout(Duration::from_secs(10));
    let worker = Arc::new(DownloadWorker::new(options).unwrap());
    let worker_clone = Arc::clone(&worker);
    let target_clone = target.clone();
    let url = server.url("/stall_stream");

    let download_handle = tokio::spawn(async move {
        worker_clone
            .download_with_metadata(&url, &target_clone, None, cancel, Some(tx))
            .await
    });

    // Wait until download has connected and entered the stalled read loop
    tokio::time::sleep(Duration::from_millis(50)).await;

    // Trigger cancellation and measure elapsed time until completion
    let cancel_start = std::time::Instant::now();
    cancel_trigger.cancel();

    let result = download_handle.await.unwrap();
    let cancel_latency = cancel_start.elapsed();

    // Cancellation latency regression assertion: must be prompt (< 500ms), NOT 10s
    assert!(
        cancel_latency < Duration::from_millis(500),
        "Cancellation latency too high: {cancel_latency:?}, expected < 500ms"
    );

    assert!(matches!(result, Err(DownloadError::Cancelled)));
    assert!(
        !target.exists(),
        "Target file must not exist on cancellation"
    );

    // Invariant: Staging file is preserved
    let staging = Path::new(&format!("{}.fbstaging", target.display())).to_path_buf();
    assert!(
        staging.exists(),
        "Staging file should be preserved on cancel"
    );

    // Invariant: Completed is NEVER emitted
    let mut saw_completed = false;
    let mut saw_cancelled = false;
    while let Ok(prog) = rx.try_recv() {
        if prog.state == WorkerState::Completed {
            saw_completed = true;
        }
        if prog.state == WorkerState::Cancelled {
            saw_cancelled = true;
        }
    }
    assert!(!saw_completed, "Must never emit Completed on cancellation");
    assert!(saw_cancelled, "Must emit Cancelled progress state");

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_redirect_to_private_host_blocked() {
    // Verifies that RestrictPrivateNetworks protects against redirect-based SSRF/rebinding
    let server = MockServer::spawn_raw(|mut socket, _| async move {
        let mut buf = vec![0u8; 1024];
        let _ = socket.read(&mut buf).await;

        // Redirect to a private destination
        let response = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:8080/internal\r\n\r\n";
        let _ = socket.write_all(response.as_bytes()).await;
        let _ = socket.flush().await;
    })
    .await;

    let options = DownloadOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::RestrictPrivateNetworks);
    let worker = DownloadWorker::new(options).unwrap();

    let (dir, target) = temp_file("redirect_blocked.bin");
    let err = worker
        .download(
            &server.url("/start"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap_err();

    assert!(matches!(err, DownloadError::RestrictedDestination { .. }));
    assert!(
        !target.exists(),
        "Target file must not exist when redirect is blocked"
    );

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_commit_overwrites_existing_destination() {
    let payload = vec![42u8; 64 * 1024];
    let payload_clone = payload.clone();

    let server = MockServer::spawn(move |method, _, _, _| {
        let data = payload_clone.clone();
        async move {
            if method == "HEAD" {
                Some(
                    format!(
                        "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n",
                        data.len()
                    )
                    .into_bytes(),
                )
            } else {
                let mut resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    data.len()
                )
                .into_bytes();
                resp.extend_from_slice(&data);
                Some(resp)
            }
        }
    })
    .await;

    let (dir, target) = temp_file("overwrite_target.bin");

    // Pre-create the destination file with stale content
    std::fs::write(
        &target,
        b"OLD STALE DATA THAT SHOULD BE ATOMICALLY OVERWRITTEN",
    )
    .unwrap();
    assert!(target.exists());

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(
            &server.url("/file"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(summary.state, WorkerState::Completed);

    let committed_bytes = std::fs::read(&target).unwrap();
    assert_eq!(committed_bytes, payload);

    let _ = std::fs::remove_dir_all(dir);
}

#[tokio::test]
async fn test_download_cross_origin_redirect_strips_auth_headers() {
    use std::sync::Mutex;

    let server_a_headers = Arc::new(Mutex::new(Vec::<String>::new()));
    let server_b_headers = Arc::new(Mutex::new(Vec::<String>::new()));

    let b_headers_clone = Arc::clone(&server_b_headers);
    let server_b = MockServer::spawn(move |_method, path, req_str, _| {
        let b_headers = Arc::clone(&b_headers_clone);
        async move {
            b_headers.lock().unwrap().push(req_str);
            if path == "/target.bin" {
                Some(
                    b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\n1234567890"
                        .to_vec(),
                )
            } else {
                None
            }
        }
    })
    .await;

    let b_url = server_b.url("/target.bin");
    let a_headers_clone = Arc::clone(&server_a_headers);
    let server_a = MockServer::spawn(move |_method, path, req_str, _| {
        let a_headers = Arc::clone(&a_headers_clone);
        let b_target = b_url.clone();
        async move {
            a_headers.lock().unwrap().push(req_str);
            if path == "/origin" {
                let resp = format!(
                    "HTTP/1.1 302 Found\r\nLocation: {b_target}\r\nConnection: close\r\n\r\n"
                );
                Some(resp.into_bytes())
            } else {
                None
            }
        }
    })
    .await;

    let (dir, target) = temp_file("cross_origin_auth.bin");

    let options = DownloadOptions::default()
        .with_header(
            reqwest::header::AUTHORIZATION,
            reqwest::header::HeaderValue::from_static("Bearer secret_token_xyz_123"),
        )
        .with_header(
            reqwest::header::COOKIE,
            reqwest::header::HeaderValue::from_static("session_id=ultra_sensitive_session"),
        );

    let worker = DownloadWorker::new(options).unwrap();
    let summary = worker
        .download(
            &server_a.url("/origin"),
            &target,
            CancellationToken::new(),
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 10);
    assert_eq!(std::fs::read(&target).unwrap(), b"1234567890");

    // Origin server (Server A) MUST have received the sensitive headers
    let a_requests = server_a_headers.lock().unwrap();
    assert!(!a_requests.is_empty());
    for (i, req) in a_requests.iter().enumerate() {
        let lower = req.to_lowercase();
        assert!(
            lower.contains("authorization: bearer secret_token_xyz_123"),
            "Origin Server A request #{i} must contain Authorization header, got:\n{req}"
        );
        assert!(
            lower.contains("cookie: session_id=ultra_sensitive_session"),
            "Origin Server A request #{i} must contain Cookie header, got:\n{req}"
        );
    }

    // Cross-origin redirect server (Server B) MUST NOT have received Authorization or Cookie
    let b_requests = server_b_headers.lock().unwrap();
    assert!(!b_requests.is_empty());
    for b_req in b_requests.iter() {
        let lower = b_req.to_lowercase();
        assert!(
            !lower.contains("authorization:"),
            "CRITICAL SECURITY VIOLATION: Cross-origin redirect leaked Authorization header to Server B!\nRequest:\n{b_req}"
        );
        assert!(
            !lower.contains("cookie:"),
            "CRITICAL SECURITY VIOLATION: Cross-origin redirect leaked Cookie header to Server B!\nRequest:\n{b_req}"
        );
    }

    let _ = std::fs::remove_dir_all(dir);
}
