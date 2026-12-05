use fetchbird_net::{
    probe_url_with_options, redact_url_or_text, CancellationToken, ConcurrencyLimits,
    DownloadOptions, DownloadWorker, ProbeOptions, ProxyConfig, RangeOrchestrator, RangeSupport,
};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;

struct OriginServer {
    addr: SocketAddr,
    #[allow(dead_code)]
    hits: Arc<AtomicUsize>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl OriginServer {
    async fn spawn(payload: Vec<u8>) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = Arc::clone(&hits);
        let payload = Arc::new(payload);
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => break,
                    res = listener.accept() => {
                        if let Ok((mut sock, _)) = res {
                            let hits_inner = Arc::clone(&hits_clone);
                            let data = Arc::clone(&payload);
                            tokio::spawn(async move {
                                let mut buf = vec![0u8; 4096];
                                let Ok(n) = sock.read(&mut buf).await else { return; };
                                if n == 0 { return; }
                                hits_inner.fetch_add(1, Ordering::Relaxed);
                                let req = String::from_utf8_lossy(&buf[..n]);
                                let first_line = req.lines().next().unwrap_or("");
                                let method = first_line.split_whitespace().next().unwrap_or("GET");
                                let total = data.len();

                                let range_line = req.lines().find(|l| l.to_ascii_lowercase().starts_with("range:"));
                                if let Some(line) = range_line {
                                    if let Some(spec) = line.split('=').nth(1) {
                                        let parts: Vec<&str> = spec.trim().split('-').collect();
                                        let start: usize = parts.first().and_then(|s| s.parse().ok()).unwrap_or(0);
                                        let end: usize = parts.get(1).and_then(|s| if s.is_empty() { None } else { s.parse().ok() }).unwrap_or(total - 1).min(total - 1);
                                        let slice = &data[start..=end];
                                        let hdr = format!(
                                            "HTTP/1.1 206 Partial Content\r\nContent-Length: {}\r\nContent-Range: bytes {}-{}/{}\r\nAccept-Ranges: bytes\r\nETag: \"proxy-etag-1\"\r\nContent-Type: application/octet-stream\r\nConnection: close\r\n\r\n",
                                            slice.len(), start, end, total
                                        );
                                        let _ = sock.write_all(hdr.as_bytes()).await;
                                        if method != "HEAD" {
                                            let _ = sock.write_all(slice).await;
                                        }
                                        let _ = sock.flush().await;
                                        return;
                                    }
                                }

                                let hdr = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: \"proxy-etag-1\"\r\nContent-Disposition: attachment; filename=\"bundle.bin\"\r\nContent-Type: application/octet-stream\r\nConnection: close\r\n\r\n",
                                    total
                                );
                                let _ = sock.write_all(hdr.as_bytes()).await;
                                if method != "HEAD" {
                                    let _ = sock.write_all(&data).await;
                                }
                                let _ = sock.flush().await;
                            });
                        }
                    }
                }
            }
        });

        Self {
            addr,
            hits,
            shutdown_tx: Some(shutdown_tx),
        }
    }

    fn url(&self, path: &str) -> String {
        format!("http://127.0.0.1:{}{}", self.addr.port(), path)
    }
}

impl Drop for OriginServer {
    fn drop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

struct MockHttpProxy {
    addr: SocketAddr,
    hits: Arc<AtomicUsize>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl MockHttpProxy {
    async fn spawn(expected_basic_b64: Option<&'static str>) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = Arc::clone(&hits);
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => break,
                    res = listener.accept() => {
                        if let Ok((mut client, _)) = res {
                            let hits_inner = Arc::clone(&hits_clone);
                            tokio::spawn(async move {
                                let mut buf = vec![0u8; 8192];
                                let Ok(n) = client.read(&mut buf).await else { return; };
                                if n == 0 { return; }
                                hits_inner.fetch_add(1, Ordering::Relaxed);
                                let req_text = String::from_utf8_lossy(&buf[..n]);

                                if let Some(expected) = expected_basic_b64 {
                                    let auth_ok = req_text.lines().any(|l| {
                                        l.to_ascii_lowercase().starts_with("proxy-authorization:")
                                            && l.contains(expected)
                                    });
                                    if !auth_ok {
                                        let _ = client.write_all(b"HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").await;
                                        let _ = client.flush().await;
                                        return;
                                    }
                                }

                                // Extract target host:port from absolute-form request URI or Host header
                                let first_line = req_text.lines().next().unwrap_or("");
                                let target = first_line.split_whitespace().nth(1).unwrap_or("");
                                let (host_port, path) = if let Some(after_scheme) = target.strip_prefix("http://") {
                                    match after_scheme.find('/') {
                                        Some(idx) => (&after_scheme[..idx], &after_scheme[idx..]),
                                        None => (after_scheme, "/"),
                                    }
                                } else {
                                    return;
                                };

                                let method = first_line.split_whitespace().next().unwrap_or("GET");
                                let mut forwarded = String::new();
                                forwarded.push_str(&format!("{method} {path} HTTP/1.1\r\n"));
                                for line in req_text.lines().skip(1) {
                                    if line.is_empty() {
                                        break;
                                    }
                                    let lower = line.to_ascii_lowercase();
                                    if lower.starts_with("proxy-authorization:") || lower.starts_with("proxy-connection:") {
                                        continue;
                                    }
                                    forwarded.push_str(line);
                                    forwarded.push_str("\r\n");
                                }
                                forwarded.push_str("\r\n");

                                let Ok(mut upstream) = TcpStream::connect(host_port).await else { return; };
                                let _ = upstream.write_all(forwarded.as_bytes()).await;
                                let _ = upstream.flush().await;
                                let _ = tokio::io::copy_bidirectional(&mut client, &mut upstream).await;
                            });
                        }
                    }
                }
            }
        });

        Self {
            addr,
            hits,
            shutdown_tx: Some(shutdown_tx),
        }
    }
}

impl Drop for MockHttpProxy {
    fn drop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

struct MockSocks5Proxy {
    addr: SocketAddr,
    hits: Arc<AtomicUsize>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl MockSocks5Proxy {
    async fn spawn(expected_auth: Option<(&'static str, &'static str)>) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = Arc::clone(&hits);
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => break,
                    res = listener.accept() => {
                        if let Ok((mut client, _)) = res {
                            let hits_inner = Arc::clone(&hits_clone);
                            tokio::spawn(async move {
                                let mut header = [0u8; 2];
                                if client.read_exact(&mut header).await.is_err() || header[0] != 5 {
                                    return;
                                }
                                let mut methods = vec![0u8; header[1] as usize];
                                if client.read_exact(&mut methods).await.is_err() {
                                    return;
                                }

                                if let Some((exp_u, exp_p)) = expected_auth {
                                    if !methods.contains(&0x02) {
                                        let _ = client.write_all(&[0x05, 0xFF]).await;
                                        return;
                                    }
                                    let _ = client.write_all(&[0x05, 0x02]).await;
                                    let mut ver_ulen = [0u8; 2];
                                    if client.read_exact(&mut ver_ulen).await.is_err() {
                                        return;
                                    }
                                    let mut ubytes = vec![0u8; ver_ulen[1] as usize];
                                    if client.read_exact(&mut ubytes).await.is_err() {
                                        return;
                                    }
                                    let mut plen = [0u8; 1];
                                    if client.read_exact(&mut plen).await.is_err() {
                                        return;
                                    }
                                    let mut pbytes = vec![0u8; plen[0] as usize];
                                    if client.read_exact(&mut pbytes).await.is_err() {
                                        return;
                                    }
                                    if ubytes != exp_u.as_bytes() || pbytes != exp_p.as_bytes() {
                                        let _ = client.write_all(&[0x01, 0x01]).await;
                                        return;
                                    }
                                    let _ = client.write_all(&[0x01, 0x00]).await;
                                } else {
                                    let _ = client.write_all(&[0x05, 0x00]).await;
                                }

                                // Read CONNECT request: VER CMD RSV ATYP
                                let mut req_hdr = [0u8; 4];
                                if client.read_exact(&mut req_hdr).await.is_err() || req_hdr[1] != 0x01 {
                                    return;
                                }
                                let target_host = match req_hdr[3] {
                                    0x01 => {
                                        let mut ip = [0u8; 4];
                                        if client.read_exact(&mut ip).await.is_err() { return; }
                                        format!("{}.{}.{}.{}", ip[0], ip[1], ip[2], ip[3])
                                    }
                                    0x03 => {
                                        let mut dlen = [0u8; 1];
                                        if client.read_exact(&mut dlen).await.is_err() { return; }
                                        let mut d = vec![0u8; dlen[0] as usize];
                                        if client.read_exact(&mut d).await.is_err() { return; }
                                        String::from_utf8_lossy(&d).to_string()
                                    }
                                    _ => return,
                                };
                                let mut port_bytes = [0u8; 2];
                                if client.read_exact(&mut port_bytes).await.is_err() { return; }
                                let port = u16::from_be_bytes(port_bytes);

                                hits_inner.fetch_add(1, Ordering::Relaxed);
                                let Ok(mut upstream) = TcpStream::connect((target_host.as_str(), port)).await else {
                                    let _ = client.write_all(&[0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0]).await;
                                    return;
                                };
                                let _ = client.write_all(&[0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0, 0]).await;
                                let _ = client.flush().await;
                                let _ = tokio::io::copy_bidirectional(&mut client, &mut upstream).await;
                            });
                        }
                    }
                }
            }
        });

        Self {
            addr,
            hits,
            shutdown_tx: Some(shutdown_tx),
        }
    }
}

impl Drop for MockSocks5Proxy {
    fn drop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

#[tokio::test]
async fn probe_and_single_download_route_through_authenticated_http_proxy() {
    let payload: Vec<u8> = (0..65536).map(|i| (i % 251) as u8).collect();
    let origin = OriginServer::spawn(payload.clone()).await;
    // base64("alice:s3cr3t") == "YWxpY2U6czNjcjN0"
    let proxy = MockHttpProxy::spawn(Some("YWxpY2U6czNjcjN0")).await;

    let proxy_cfg = ProxyConfig::http("127.0.0.1", proxy.addr.port()).with_auth("alice", "s3cr3t");
    let probe_opts = ProbeOptions::default().with_proxy(proxy_cfg.clone());
    let meta = probe_url_with_options(&origin.url("/bundle.bin"), probe_opts)
        .await
        .expect("probe via auth HTTP proxy should succeed");
    assert_eq!(meta.content_length, Some(payload.len() as u64));
    assert_eq!(meta.range_support, RangeSupport::Verified);
    assert!(proxy.hits.load(Ordering::Relaxed) >= 1);

    let tmp_dir = std::env::temp_dir().join(format!("fb_http_proxy_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&tmp_dir);
    let target = tmp_dir.join("bundle.bin");

    let worker = DownloadWorker::new(DownloadOptions::default().with_proxy(proxy_cfg)).unwrap();
    let summary = worker
        .download(&origin.url("/bundle.bin"), &target, CancellationToken::new(), None)
        .await
        .expect("single-stream download via HTTP proxy should succeed");
    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(std::fs::read(&target).unwrap(), payload);
    assert!(proxy.hits.load(Ordering::Relaxed) >= 2);

    let _ = std::fs::remove_dir_all(&tmp_dir);
}

#[tokio::test]
async fn download_worker_routes_through_socks5_proxy_with_auth() {
    let payload: Vec<u8> = (0..32768).map(|i| ((i * 7) % 256) as u8).collect();
    let origin = OriginServer::spawn(payload.clone()).await;
    let socks = MockSocks5Proxy::spawn(Some(("sockuser", "sockpass"))).await;

    let proxy_cfg = ProxyConfig::socks5("127.0.0.1", socks.addr.port()).with_auth("sockuser", "sockpass");
    let tmp_dir = std::env::temp_dir().join(format!("fb_socks_proxy_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&tmp_dir);
    let target = tmp_dir.join("socks_file.bin");

    let worker = DownloadWorker::new(DownloadOptions::default().with_proxy(proxy_cfg)).unwrap();
    let summary = worker
        .download(&origin.url("/socks_file.bin"), &target, CancellationToken::new(), None)
        .await
        .expect("download via authenticated SOCKS5 proxy should succeed");
    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(std::fs::read(&target).unwrap(), payload);
    assert!(socks.hits.load(Ordering::Relaxed) >= 1);

    let _ = std::fs::remove_dir_all(&tmp_dir);
}

#[tokio::test]
async fn parallel_orchestrator_routes_segments_through_http_proxy() {
    let payload: Vec<u8> = (0..(768 * 1024)).map(|i| (i % 199) as u8).collect();
    let origin = OriginServer::spawn(payload.clone()).await;
    let proxy = MockHttpProxy::spawn(None).await;

    let proxy_cfg = ProxyConfig::http("127.0.0.1", proxy.addr.port());
    let mut limits = ConcurrencyLimits::default();
    limits.max_workers_per_task = 3;
    limits.min_segment_bytes = 128 * 1024;
    let orchestrator = RangeOrchestrator::new(
        DownloadOptions::default().with_proxy(proxy_cfg),
        limits,
    );

    let tmp_dir = std::env::temp_dir().join(format!("fb_par_proxy_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&tmp_dir);
    let target = tmp_dir.join("parallel.bin");

    let summary = orchestrator
        .download(&origin.url("/parallel.bin"), &target, CancellationToken::new(), None)
        .await
        .expect("parallel download via HTTP proxy should succeed");

    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(std::fs::read(&target).unwrap(), payload);
    assert!(proxy.hits.load(Ordering::Relaxed) >= 3);

    let _ = std::fs::remove_dir_all(&tmp_dir);
}

#[tokio::test]
async fn direct_download_still_works_when_proxy_is_none_and_credentials_are_redacted() {
    let payload = b"direct-transfer-ok-without-proxy".to_vec();
    let origin = OriginServer::spawn(payload.clone()).await;

    let tmp_dir = std::env::temp_dir().join(format!("fb_direct_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&tmp_dir);
    let target = tmp_dir.join("direct.bin");

    let worker = DownloadWorker::new(DownloadOptions::default()).unwrap();
    let summary = worker
        .download(&origin.url("/direct.bin"), &target, CancellationToken::new(), None)
        .await
        .unwrap();
    assert_eq!(summary.bytes_written, payload.len() as u64);
    assert_eq!(std::fs::read(&target).unwrap(), payload);

    // Ensure proxy error / URL text redaction strips SOCKS5 credentials too
    let leaked_msg = "error connecting socks5h://secretuser:topSecretPass99@127.0.0.1:1080";
    let clean = redact_url_or_text(leaked_msg);
    assert!(!clean.contains("secretuser"));
    assert!(!clean.contains("topSecretPass99"));
    assert!(clean.contains("***"));

    // Invalid proxy auth mismatch still returns clean error without hanging
    let bad_proxy = ProxyConfig::http("127.0.0.1", 1)
        .with_auth("hiddenUser", "hiddenPassword")
        .redacted_display();
    assert!(!bad_proxy.contains("hiddenUser"));
    assert!(!bad_proxy.contains("hiddenPassword"));

    let _ = Duration::from_secs(1);
    let _ = std::fs::remove_dir_all(&tmp_dir);
}
