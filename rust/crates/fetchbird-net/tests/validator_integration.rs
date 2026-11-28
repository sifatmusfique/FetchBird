//! Integration tests for FB-007 Resume Validator and conditional HTTP range resumption.

use fetchbird_net::{
    CancellationToken, DownloadError, DownloadOptions, DownloadWorker, EtagInfo, HttpMetadata,
    RangeSupport,
};
use fetchbird_storage::staging_path_for;
use std::net::SocketAddr;
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(0);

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
        "fetchbird_res_test_{}_{}",
        std::process::id(),
        count
    ));
    let _ = std::fs::create_dir_all(&dir);
    let target = dir.join(name);
    (dir, target)
}

fn make_probe_meta(
    final_url: &str,
    len: u64,
    etag: Option<&str>,
    is_weak: bool,
    last_mod: Option<&str>,
) -> HttpMetadata {
    HttpMetadata {
        final_url: final_url.to_string(),
        content_length: Some(len),
        content_type: Some("application/octet-stream".to_string()),
        suggested_filename: None,
        etag: etag.map(|v| EtagInfo {
            raw: if is_weak {
                format!("W/\"{v}\"")
            } else {
                format!("\"{v}\"")
            },
            value: v.to_string(),
            is_weak,
        }),
        last_modified: last_mod.map(|s| s.to_string()),
        range_support: RangeSupport::Verified,
        status_code: 200,
        redirect_count: 0,
    }
}

#[tokio::test]
async fn test_resume_strong_etag_206_append() {
    let server = MockServer::spawn(|_method, _path, req_str, _count| async move {
        assert!(
            req_str.contains("If-Range: \"strong-v1\"")
                || req_str.contains("if-range: \"strong-v1\"")
        );
        assert!(
            req_str.contains("Range: bytes=500-999") || req_str.contains("range: bytes=500-999")
        );

        let remaining = vec![0xBB; 500];
        let headers = "HTTP/1.1 206 Partial Content\r\n\
             Content-Type: application/octet-stream\r\n\
             ETag: \"strong-v1\"\r\n\
             Content-Range: bytes 500-999/1000\r\n\
             Content-Length: 500\r\n\r\n";
        let mut resp = headers.as_bytes().to_vec();
        resp.extend_from_slice(&remaining);
        Some(resp)
    })
    .await;

    let (_dir, target) = temp_file("resume_strong_etag.bin");
    let staging = staging_path_for(&target);

    let initial_part = vec![0xAA; 500];
    tokio::fs::write(&staging, &initial_part).await.unwrap();

    let meta = make_probe_meta(&server.url("/file"), 1000, Some("strong-v1"), false, None);
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let summary = worker
        .download_with_metadata(&server.url("/file"), &target, Some(&meta), cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 1000);
    assert_eq!(summary.file_path, target);
    assert!(target.exists());
    assert!(!staging.exists());

    let final_data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(final_data.len(), 1000);
    assert_eq!(&final_data[0..500], &initial_part[..]);
    assert_eq!(&final_data[500..1000], &vec![0xBB; 500][..]);
}

#[tokio::test]
async fn test_resume_etag_mismatch_server_returns_200_restarts_stream() {
    let server = MockServer::spawn(|_method, _path, req_str, _count| async move {
        assert!(
            req_str.contains("If-Range: \"old-v1\"") || req_str.contains("if-range: \"old-v1\"")
        );

        // Server representation changed! RFC 9110 Section 13.1.2: return full 200 OK stream from byte 0
        let full_new_file = vec![0xCC; 1000];
        let headers = "HTTP/1.1 200 OK\r\n\
             Content-Type: application/octet-stream\r\n\
             ETag: \"new-v2\"\r\n\
             Content-Length: 1000\r\n\r\n";
        let mut resp = headers.as_bytes().to_vec();
        resp.extend_from_slice(&full_new_file);
        Some(resp)
    })
    .await;

    let (_dir, target) = temp_file("resume_etag_mismatch.bin");
    let staging = staging_path_for(&target);

    tokio::fs::write(&staging, &vec![0xAA; 500]).await.unwrap();

    let meta = make_probe_meta(&server.url("/file"), 1000, Some("old-v1"), false, None);
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let summary = worker
        .download_with_metadata(&server.url("/file"), &target, Some(&meta), cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 1000);
    assert!(target.exists());
    assert!(!staging.exists());

    let final_data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(final_data.len(), 1000);
    assert_eq!(final_data, vec![0xCC; 1000]);
}

#[tokio::test]
async fn test_resume_weak_etag_rejected_restarts_stream() {
    let server = MockServer::spawn(|_method, _path, req_str, _count| async move {
        // RFC 9110: Weak ETags MUST NOT be sent in If-Range
        assert!(!req_str.to_lowercase().contains("if-range:"));
        assert!(!req_str.to_lowercase().contains("range:"));

        let full_file = vec![0xDD; 1000];
        let headers = "HTTP/1.1 200 OK\r\n\
             Content-Type: application/octet-stream\r\n\
             ETag: W/\"weak-v1\"\r\n\
             Content-Length: 1000\r\n\r\n";
        let mut resp = headers.as_bytes().to_vec();
        resp.extend_from_slice(&full_file);
        Some(resp)
    })
    .await;

    let (_dir, target) = temp_file("resume_weak_etag.bin");
    let staging = staging_path_for(&target);

    tokio::fs::write(&staging, &vec![0xAA; 500]).await.unwrap();

    let meta = make_probe_meta(&server.url("/file"), 1000, Some("weak-v1"), true, None);
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let summary = worker
        .download_with_metadata(&server.url("/file"), &target, Some(&meta), cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 1000);
    let final_data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(final_data, vec![0xDD; 1000]);
}

#[tokio::test]
async fn test_resume_last_modified_fallback_206_append() {
    let lm_str = "Wed, 21 Oct 2026 07:28:00 GMT";
    let server = MockServer::spawn(move |_method, _path, req_str, _count| {
        let lm = lm_str.to_string();
        async move {
            assert!(
                req_str.contains(&format!("If-Range: {lm}"))
                    || req_str.contains(&format!("if-range: {lm}"))
            );
            assert!(
                req_str.contains("Range: bytes=400-999")
                    || req_str.contains("range: bytes=400-999")
            );

            let remaining = vec![0xEE; 600];
            let headers = format!(
                "HTTP/1.1 206 Partial Content\r\n\
                 Content-Type: application/octet-stream\r\n\
                 Last-Modified: {lm}\r\n\
                 Content-Range: bytes 400-999/1000\r\n\
                 Content-Length: 600\r\n\r\n"
            );
            let mut resp = headers.into_bytes();
            resp.extend_from_slice(&remaining);
            Some(resp)
        }
    })
    .await;

    let (_dir, target) = temp_file("resume_last_mod.bin");
    let staging = staging_path_for(&target);

    let initial_part = vec![0xAA; 400];
    tokio::fs::write(&staging, &initial_part).await.unwrap();

    let meta = make_probe_meta(&server.url("/file"), 1000, None, false, Some(lm_str));
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let summary = worker
        .download_with_metadata(&server.url("/file"), &target, Some(&meta), cancel, None)
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 1000);
    let final_data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(final_data.len(), 1000);
    assert_eq!(&final_data[0..400], &initial_part[..]);
    assert_eq!(&final_data[400..1000], &vec![0xEE; 600][..]);
}

#[tokio::test]
async fn test_resume_content_range_mismatch_fails() {
    let server = MockServer::spawn(|_method, _path, _req_str, _count| async move {
        let chunk = vec![0xEE; 500];
        let headers = "HTTP/1.1 206 Partial Content\r\n\
             Content-Type: application/octet-stream\r\n\
             ETag: \"strong-v1\"\r\n\
             Content-Range: bytes 0-499/1000\r\n\
             Content-Length: 500\r\n\r\n";
        let mut resp = headers.as_bytes().to_vec();
        resp.extend_from_slice(&chunk);
        Some(resp)
    })
    .await;

    let (_dir, target) = temp_file("resume_cr_mismatch.bin");
    let staging = staging_path_for(&target);
    tokio::fs::write(&staging, &vec![0xAA; 500]).await.unwrap();

    let meta = make_probe_meta(&server.url("/file"), 1000, Some("strong-v1"), false, None);
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let res = worker
        .download_with_metadata(&server.url("/file"), &target, Some(&meta), cancel, None)
        .await;

    assert!(matches!(
        res,
        Err(DownloadError::ContentRangeMismatch { .. })
    ));
}

#[tokio::test]
async fn test_resume_already_complete_staging_commits_without_network() {
    let (_dir, target) = temp_file("resume_complete.bin");
    let staging = staging_path_for(&target);

    let complete_data = vec![0x77; 1000];
    tokio::fs::write(&staging, &complete_data).await.unwrap();

    let meta = make_probe_meta(
        "http://127.0.0.1:9/dummy",
        1000,
        Some("strong-v1"),
        false,
        None,
    );
    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let cancel = CancellationToken::new();

    let summary = worker
        .download_with_metadata(
            "http://127.0.0.1:9/dummy",
            &target,
            Some(&meta),
            cancel,
            None,
        )
        .await
        .unwrap();

    assert_eq!(summary.bytes_written, 1000);
    assert!(target.exists());
    assert!(!staging.exists());

    let final_data = tokio::fs::read(&target).await.unwrap();
    assert_eq!(final_data, complete_data);
}
