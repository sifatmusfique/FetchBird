use fetchbird_net::{
    probe_url, probe_url_with_options, EtagInfo, HttpMetadata, NetworkDestinationPolicy,
    ProbeError, ProbeOptions, RangeSupport,
};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use tokio::sync::oneshot;

/// Lightweight, deterministic mock HTTP server for testing edge cases.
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
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();
        let handler = Arc::new(handler);
        let request_count = Arc::new(AtomicUsize::new(0));

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => {
                        break;
                    }
                    accept_res = listener.accept() => {
                        if let Ok((mut socket, _)) = accept_res {
                            let handler_clone = Arc::clone(&handler);
                            let count_clone = Arc::clone(&request_count);
                            tokio::spawn(async move {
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

                                count_clone.fetch_add(1, Ordering::Relaxed);

                                if let Some(resp_bytes) = handler_clone(method, path, req_str, count_clone).await {
                                    let _ = socket.write_all(&resp_bytes).await;
                                    let _ = socket.flush().await;
                                }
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

#[tokio::test]
async fn test_valid_head_and_verified_nonzero_range() {
    let server = MockServer::spawn(|method, _path, req_raw, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 10485760\r\n\
                Content-Type: application/zip\r\n\
                Accept-Ranges: bytes\r\n\
                Content-Disposition: attachment; filename=\"archive_2026.zip\"\r\n\
                ETag: \"etag-strong-123\"\r\n\
                Last-Modified: Mon, 20 Oct 2026 12:00:00 GMT\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            // For a file >= 2 bytes, prober MUST send Range: bytes=1-1
            assert!(
                req_raw.contains("range: bytes=1-1") || req_raw.contains("Range: bytes=1-1"),
                "Expected Range: bytes=1-1, got: {req_raw}"
            );
            assert!(
                req_raw
                    .to_ascii_lowercase()
                    .contains("accept-encoding: identity"),
                "Expected Accept-Encoding: identity, got: {req_raw}"
            );
            Some(
                b"HTTP/1.1 206 Partial Content\r\n\
                Content-Range: bytes 1-1/10485760\r\n\
                Content-Length: 1\r\n\
                Content-Type: application/zip\r\n\
                Connection: close\r\n\r\n\
                Z"
                .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let meta = probe_url(&server.url("/archive_2026.zip")).await.unwrap();
    assert_eq!(meta.content_length, Some(10485760));
    assert_eq!(meta.range_support, RangeSupport::Verified);
    assert_eq!(meta.suggested_filename.as_deref(), Some("archive_2026.zip"));
    assert_eq!(meta.content_type.as_deref(), Some("application/zip"));
    assert_eq!(meta.status_code, 206);

    let etag = meta.etag.as_ref().unwrap();
    assert_eq!(etag.value, "etag-strong-123");
    assert!(!etag.is_weak);
    assert!(etag.can_use_with_if_range());
    assert_eq!(
        etag.to_if_range_header().as_deref(),
        Some("\"etag-strong-123\"")
    );
    assert_eq!(
        meta.if_range_validator().as_deref(),
        Some("\"etag-strong-123\"")
    );
    assert!(meta.can_safely_resume());
}

#[tokio::test]
async fn test_head_unsupported_fallback_with_nonzero_secondary_check() {
    let server = MockServer::spawn(|method, _path, req_raw, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 405 Method Not Allowed\r\n\
                Allow: GET\r\n\
                Content-Length: 0\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            if req_raw.contains("bytes=0-0") {
                // First GET probe when total size is unknown
                Some(
                    b"HTTP/1.1 206 Partial Content\r\n\
                    Content-Range: bytes 0-0/2097152\r\n\
                    Content-Length: 1\r\n\
                    Content-Type: video/mp4\r\n\
                    Content-Disposition: attachment; filename*=UTF-8''video%20stream.mp4\r\n\
                    ETag: W/\"weak-video-etag\"\r\n\
                    Last-Modified: Mon, 20 Oct 2026 12:00:00 GMT\r\n\
                    Connection: close\r\n\r\n\
                    V"
                    .to_vec(),
                )
            } else if req_raw.contains("bytes=1-1") {
                // Secondary GET probe verifying nonzero seek support
                Some(
                    b"HTTP/1.1 206 Partial Content\r\n\
                    Content-Range: bytes 1-1/2097152\r\n\
                    Content-Length: 1\r\n\
                    Content-Type: video/mp4\r\n\
                    Connection: close\r\n\r\n\
                    I"
                    .to_vec(),
                )
            } else {
                None
            }
        } else {
            None
        }
    })
    .await;

    let meta = probe_url(&server.url("/stream.mp4")).await.unwrap();
    assert_eq!(meta.content_length, Some(2097152));
    assert_eq!(meta.range_support, RangeSupport::Verified);
    assert_eq!(meta.suggested_filename.as_deref(), Some("video stream.mp4"));
    assert_eq!(meta.content_type.as_deref(), Some("video/mp4"));

    let etag = meta.etag.as_ref().unwrap();
    assert_eq!(etag.value, "weak-video-etag");
    assert!(etag.is_weak);
    assert!(!etag.can_use_with_if_range());
    assert_eq!(etag.to_if_range_header(), None);
    // Weak ETag cannot be used for If-Range; prober falls back to Last-Modified
    assert_eq!(
        meta.if_range_validator().as_deref(),
        Some("Mon, 20 Oct 2026 12:00:00 GMT")
    );
    assert!(meta.can_safely_resume());
}

#[tokio::test]
async fn test_one_byte_file_probes_range_0_0() {
    let server = MockServer::spawn(|method, _path, req_raw, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 1\r\n\
                Accept-Ranges: bytes\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            // For a 1-byte file, prober must send Range: bytes=0-0
            assert!(req_raw.contains("bytes=0-0"));
            Some(
                b"HTTP/1.1 206 Partial Content\r\n\
                Content-Range: bytes 0-0/1\r\n\
                Content-Length: 1\r\n\
                Connection: close\r\n\r\n\
                X"
                .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let meta = probe_url(&server.url("/single_byte.bin")).await.unwrap();
    assert_eq!(meta.content_length, Some(1));
    assert_eq!(meta.range_support, RangeSupport::Verified);
}

#[tokio::test]
async fn test_mismatched_content_range_offset_rejected() {
    let server = MockServer::spawn(|method, _path, _, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 2048\r\n\
                Accept-Ranges: bytes\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            // Server erroneously sends bytes 0-10/2048 instead of requested 1-1
            Some(
                b"HTTP/1.1 206 Partial Content\r\n\
                Content-Range: bytes 0-10/2048\r\n\
                Content-Length: 11\r\n\
                Connection: close\r\n\r\n\
                0123456789X"
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let err = probe_url(&server.url("/bad_offset")).await.unwrap_err();
    match err {
        ProbeError::MalformedHeader { name, reason } => {
            assert_eq!(name, "Content-Range");
            assert!(reason.contains("does not match requested probe range"));
        }
        other => panic!("Expected MalformedHeader, got: {other:?}"),
    }
}

#[tokio::test]
async fn test_mismatched_content_range_total_rejected() {
    let server = MockServer::spawn(|method, _path, _, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 2048\r\n\
                Accept-Ranges: bytes\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            // Server sends 1-1/99999 where total 99999 contradicts HEAD Content-Length 2048
            Some(
                b"HTTP/1.1 206 Partial Content\r\n\
                Content-Range: bytes 1-1/99999\r\n\
                Content-Length: 1\r\n\
                Connection: close\r\n\r\n\
                X"
                .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let err = probe_url(&server.url("/bad_total")).await.unwrap_err();
    match err {
        ProbeError::MalformedHeader { name, reason } => {
            assert_eq!(name, "Content-Range");
            assert!(reason.contains("does not match expected length"));
        }
        other => panic!("Expected MalformedHeader, got: {other:?}"),
    }
}

#[tokio::test]
async fn test_ignored_range_requests_return_200() {
    let server = MockServer::spawn(|method, _path, _, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 5000000\r\n\
                Content-Type: application/octet-stream\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            // Server ignores Range header and returns HTTP 200 OK with full content
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 5000000\r\n\
                Content-Type: application/octet-stream\r\n\
                Connection: close\r\n\r\n\
                PayloadStart..."
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let meta = probe_url(&server.url("/file.bin")).await.unwrap();
    assert_eq!(meta.content_length, Some(5000000));
    assert_eq!(meta.range_support, RangeSupport::Unsupported);
    assert!(!meta.supports_ranges());
}

#[tokio::test]
async fn test_etag_and_if_range_invariants() {
    let strong = EtagInfo::parse("\"abcdef123456\"").unwrap();
    assert!(!strong.is_weak);
    assert!(strong.can_use_with_if_range());
    assert_eq!(
        strong.to_if_range_header().as_deref(),
        Some("\"abcdef123456\"")
    );

    let weak = EtagInfo::parse("W/\"abcdef123456\"").unwrap();
    assert!(weak.is_weak);
    assert!(!weak.can_use_with_if_range());
    assert_eq!(weak.to_if_range_header(), None);

    // HttpMetadata with strong ETag
    let meta_strong = HttpMetadata {
        final_url: "https://example.com/file".to_string(),
        content_length: Some(100),
        content_type: None,
        suggested_filename: None,
        etag: Some(strong.clone()),
        last_modified: Some("Mon, 20 Oct 2026 12:00:00 GMT".to_string()),
        range_support: RangeSupport::Verified,
        status_code: 206,
        redirect_count: 0,
    };
    assert_eq!(
        meta_strong.if_range_validator().as_deref(),
        Some("\"abcdef123456\"")
    );
    assert!(meta_strong.can_safely_resume());

    // HttpMetadata with weak ETag and Last-Modified fallback
    let meta_weak = HttpMetadata {
        final_url: "https://example.com/file".to_string(),
        content_length: Some(100),
        content_type: None,
        suggested_filename: None,
        etag: Some(weak.clone()),
        last_modified: Some("Mon, 20 Oct 2026 12:00:00 GMT".to_string()),
        range_support: RangeSupport::Verified,
        status_code: 206,
        redirect_count: 0,
    };
    assert_eq!(
        meta_weak.if_range_validator().as_deref(),
        Some("Mon, 20 Oct 2026 12:00:00 GMT")
    );
    assert!(meta_weak.can_safely_resume());

    // HttpMetadata with weak ETag and no Last-Modified cannot safely resume
    let meta_weak_no_lm = HttpMetadata {
        final_url: "https://example.com/file".to_string(),
        content_length: Some(100),
        content_type: None,
        suggested_filename: None,
        etag: Some(weak),
        last_modified: None,
        range_support: RangeSupport::Verified,
        status_code: 206,
        redirect_count: 0,
    };
    assert_eq!(meta_weak_no_lm.if_range_validator(), None);
    assert!(!meta_weak_no_lm.can_safely_resume());
}

#[tokio::test]
async fn test_destination_policy_allow_all_permits_lan() {
    let server = MockServer::spawn(|_method, _path, _, _| async move {
        Some(
            b"HTTP/1.1 200 OK\r\n\
            Content-Length: 100\r\n\
            Connection: close\r\n\r\n"
                .to_vec(),
        )
    })
    .await;

    // Default AllowAll permits 127.0.0.1 (local LAN / loopback)
    let options = ProbeOptions::default().with_verify_ranges(false);
    let meta = probe_url_with_options(&server.url("/test"), options)
        .await
        .unwrap();
    assert_eq!(meta.content_length, Some(100));
}

#[tokio::test]
async fn test_destination_policy_restrict_private_initial() {
    let options = ProbeOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::RestrictPrivateNetworks);

    // Initial probe targeting 127.0.0.1 rejected immediately before socket connection
    let err = probe_url_with_options("http://127.0.0.1:9090/test", options.clone())
        .await
        .unwrap_err();
    assert!(matches!(err, ProbeError::RestrictedDestination { .. }));

    // Initial probe targeting localhost rejected
    let err_lh = probe_url_with_options("http://localhost:8080/test", options)
        .await
        .unwrap_err();
    assert!(matches!(err_lh, ProbeError::RestrictedDestination { .. }));
}

#[tokio::test]
async fn test_destination_policy_restrict_private_redirect() {
    let server = MockServer::spawn(|_method, path, _, _| async move {
        if path == "/start" {
            // Attempt to redirect to a private IP (e.g. router admin / NAS)
            Some(
                b"HTTP/1.1 302 Found\r\n\
                Location: http://192.168.1.1/admin\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let options = ProbeOptions::default()
        .with_destination_policy(NetworkDestinationPolicy::RestrictPrivateNetworks);

    // The probe starts, but the redirect hop to 192.168.1.1 is intercepted and rejected
    let err = probe_url_with_options(&server.url("/start"), options)
        .await
        .unwrap_err();
    assert!(matches!(err, ProbeError::RestrictedDestination { .. }));
}

#[tokio::test]
async fn test_credential_and_secret_redaction_in_redirect_and_errors() {
    let server = MockServer::spawn(|_method, path, _, _| async move {
        if path == "/loop1" {
            Some(b"HTTP/1.1 302 Found\r\nLocation: /loop2?token=SECRET_SESSION\r\nConnection: close\r\n\r\n".to_vec())
        } else {
            Some(b"HTTP/1.1 302 Found\r\nLocation: /loop1?token=SECRET_SESSION\r\nConnection: close\r\n\r\n".to_vec())
        }
    })
    .await;

    let options = ProbeOptions::default().with_max_redirects(2);
    let target = server.url("/loop1?token=SECRET_SESSION");
    let err = probe_url_with_options(&target, options).await.unwrap_err();

    let err_str = err.to_string();
    assert!(
        !err_str.contains("SECRET_SESSION"),
        "Secret leaked in error string: {err_str}"
    );
    assert!(err_str.contains("token=***") || err_str.contains("Too many redirects"));
}

#[tokio::test]
async fn test_missing_content_length_unknown_size() {
    let server = MockServer::spawn(|method, _path, _, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Type: text/plain\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Type: text/plain\r\n\
                Connection: close\r\n\r\n\
                chunked data here"
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let meta = probe_url(&server.url("/stream")).await.unwrap();
    assert_eq!(meta.content_length, None);
    assert_eq!(meta.range_support, RangeSupport::Unsupported);
}

#[tokio::test]
async fn test_malformed_content_range_returns_error() {
    let server = MockServer::spawn(|method, _path, _, _| async move {
        if method == "HEAD" {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Accept-Ranges: bytes\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else if method == "GET" {
            Some(
                b"HTTP/1.1 206 Partial Content\r\n\
                Content-Range: bytes invalid-range/bad\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else {
            None
        }
    })
    .await;

    let err = probe_url(&server.url("/malformed")).await.unwrap_err();
    assert!(matches!(err, ProbeError::MalformedHeader { .. }));
}

#[tokio::test]
async fn test_redirect_followed_successfully() {
    let server = MockServer::spawn(|_method, path, _, _| async move {
        if path == "/start" {
            Some(
                b"HTTP/1.1 302 Found\r\n\
                Location: /destination/final_archive.tar.gz\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        } else {
            Some(
                b"HTTP/1.1 200 OK\r\n\
                Content-Length: 4096\r\n\
                Content-Type: application/gzip\r\n\
                Accept-Ranges: bytes\r\n\
                Connection: close\r\n\r\n"
                    .to_vec(),
            )
        }
    })
    .await;

    let options = ProbeOptions::default().with_verify_ranges(false);
    let meta = probe_url_with_options(&server.url("/start"), options)
        .await
        .unwrap();

    assert!(meta.final_url.contains("/destination/final_archive.tar.gz"));
    assert_eq!(
        meta.suggested_filename.as_deref(),
        Some("final_archive.tar.gz")
    );
    assert_eq!(meta.redirect_count, 1);
}

#[tokio::test]
async fn test_redirect_loop_detected() {
    let server = MockServer::spawn(|_method, path, _, _| async move {
        if path == "/loop1" {
            Some(b"HTTP/1.1 302 Found\r\nLocation: /loop2\r\nConnection: close\r\n\r\n".to_vec())
        } else {
            Some(b"HTTP/1.1 302 Found\r\nLocation: /loop1\r\nConnection: close\r\n\r\n".to_vec())
        }
    })
    .await;

    let options = ProbeOptions::default().with_max_redirects(3);
    let err = probe_url_with_options(&server.url("/loop1"), options)
        .await
        .unwrap_err();
    assert!(matches!(err, ProbeError::TooManyRedirects { .. }));
}

#[tokio::test]
async fn test_http_404_error() {
    let server = MockServer::spawn(|_method, _path, _, _| async move {
        Some(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec())
    })
    .await;

    let err = probe_url(&server.url("/missing")).await.unwrap_err();
    match err {
        ProbeError::HttpStatus { status, .. } => assert_eq!(status, 404),
        other => panic!("Expected HttpStatus(404), got {other:?}"),
    }
}

#[tokio::test]
async fn test_response_timeout() {
    let server = MockServer::spawn(|_method, _path, _, _| async move {
        tokio::time::sleep(Duration::from_millis(500)).await;
        Some(
            b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\n1234567890"
                .to_vec(),
        )
    })
    .await;

    let options = ProbeOptions::default()
        .with_connect_timeout(Duration::from_millis(100))
        .with_request_timeout(Duration::from_millis(100));

    let err = probe_url_with_options(&server.url("/hang"), options)
        .await
        .unwrap_err();
    assert!(matches!(err, ProbeError::Timeout));
}

#[tokio::test]
async fn test_unexpected_connection_termination() {
    let server = MockServer::spawn(|_method, _path, _, _| async move {
        // Return None to immediately close socket without writing HTTP response
        None
    })
    .await;

    let err = probe_url(&server.url("/drop")).await.unwrap_err();
    assert!(matches!(err, ProbeError::Network(_) | ProbeError::Timeout));
}
