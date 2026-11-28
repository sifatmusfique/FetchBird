use std::net::SocketAddr;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use tokio::sync::oneshot;

#[derive(Clone, Debug)]
pub struct MockServerConfig {
    pub payload_size: usize,
    pub latency: Option<Duration>,
    pub rate_limit_bps: Option<u64>,
    pub drop_after_bytes: Option<usize>,
    pub etag: String,
}

impl Default for MockServerConfig {
    fn default() -> Self {
        Self {
            payload_size: 10 * 1024 * 1024, // 10 MB default
            latency: None,
            rate_limit_bps: None,
            drop_after_bytes: None,
            etag: "\"bench-etag-1\"".to_string(),
        }
    }
}

pub struct BenchmarkMockServer {
    pub addr: SocketAddr,
    pub request_count: Arc<AtomicUsize>,
    pub bytes_sent: Arc<AtomicUsize>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

/// Generates a deterministic byte pattern at a given offset without allocating huge arrays.
pub fn generate_byte(offset: usize) -> u8 {
    ((offset.wrapping_mul(31).wrapping_add(17)) % 251) as u8
}

pub fn generate_payload_chunk(start: usize, len: usize) -> Vec<u8> {
    let mut chunk = Vec::with_capacity(len);
    for i in start..(start + len) {
        chunk.push(generate_byte(i));
    }
    chunk
}

impl BenchmarkMockServer {
    pub async fn start(config: MockServerConfig) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0")
            .await
            .expect("Failed to bind benchmark mock server");
        let addr = listener.local_addr().expect("Failed to get local addr");

        let request_count = Arc::new(AtomicUsize::new(0));
        let bytes_sent = Arc::new(AtomicUsize::new(0));
        let (shutdown_tx, mut shutdown_rx) = oneshot::channel();

        let req_counter = Arc::clone(&request_count);
        let sent_counter = Arc::clone(&bytes_sent);
        let config = Arc::new(config);

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => break,
                    accept_res = listener.accept() => {
                        let (mut socket, _) = match accept_res {
                            Ok(pair) => pair,
                            Err(_) => break,
                        };

                        let cfg = Arc::clone(&config);
                        let req_cnt = Arc::clone(&req_counter);
                        let sent_cnt = Arc::clone(&sent_counter);

                        tokio::spawn(async move {
                            let mut buf = vec![0u8; 4096];
                            let n = match socket.read(&mut buf).await {
                                Ok(n) if n > 0 => n,
                                _ => return,
                            };

                            req_cnt.fetch_add(1, Ordering::Relaxed);
                            let req_str = String::from_utf8_lossy(&buf[..n]);
                            let first_line = req_str.lines().next().unwrap_or("");
                            let is_head = first_line.starts_with("HEAD");

                            if let Some(latency) = cfg.latency {
                                tokio::time::sleep(latency).await;
                            }

                            let mut range_opt: Option<(usize, usize)> = None;
                            for line in req_str.lines() {
                                if line.to_ascii_lowercase().starts_with("range:") {
                                    if let Some(eq_idx) = line.find('=') {
                                        let range_part = &line[eq_idx + 1..].trim();
                                        if let Some(dash_idx) = range_part.find('-') {
                                            let start_str = &range_part[..dash_idx].trim();
                                            let end_str = &range_part[dash_idx + 1..].trim();
                                            let start: usize = start_str.parse().unwrap_or(0);
                                            let end: usize = if end_str.is_empty() {
                                                cfg.payload_size.saturating_sub(1)
                                            } else {
                                                end_str.parse().unwrap_or(cfg.payload_size.saturating_sub(1))
                                            };
                                            range_opt = Some((start, end));
                                        }
                                    }
                                }
                            }

                            if is_head {
                                let resp = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: {}\r\nConnection: close\r\n\r\n",
                                    cfg.payload_size, cfg.etag
                                );
                                let _ = socket.write_all(resp.as_bytes()).await;
                                return;
                            }

                            if let Some((start, end)) = range_opt {
                                let total = cfg.payload_size;
                                let valid_end = end.min(total.saturating_sub(1));
                                let content_len = if valid_end >= start {
                                    valid_end - start + 1
                                } else {
                                    0
                                };

                                let header = format!(
                                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nETag: {}\r\nConnection: close\r\n\r\n",
                                    start, valid_end, total, content_len, cfg.etag
                                );

                                if socket.write_all(header.as_bytes()).await.is_err() {
                                    return;
                                }

                                let chunk_size = 64 * 1024;
                                let mut curr = start;


                                while curr <= valid_end {
                                    if let Some(drop_limit) = cfg.drop_after_bytes {
                                        if sent_cnt.load(Ordering::Relaxed) >= drop_limit {
                                            let _ = socket.shutdown().await;
                                            return;
                                        }
                                    }

                                    let remaining = valid_end - curr + 1;
                                    let to_send = remaining.min(chunk_size);
                                    let chunk = generate_payload_chunk(curr, to_send);

                                    if socket.write_all(&chunk).await.is_err() {
                                        return;
                                    }

                                    curr += to_send;

                                    sent_cnt.fetch_add(to_send, Ordering::Relaxed);

                                    if let Some(rate) = cfg.rate_limit_bps {
                                        let delay_ms = (to_send as u64 * 1000) / rate.max(1);
                                        if delay_ms > 0 {
                                            tokio::time::sleep(Duration::from_millis(delay_ms)).await;
                                        }
                                    }
                                }
                                let _ = socket.flush().await;
                            } else {
                                let header = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nETag: {}\r\nConnection: close\r\n\r\n",
                                    cfg.payload_size, cfg.etag
                                );
                                if socket.write_all(header.as_bytes()).await.is_err() {
                                    return;
                                }

                                let chunk_size = 64 * 1024;
                                let mut curr = 0;
                                while curr < cfg.payload_size {
                                    let remaining = cfg.payload_size - curr;
                                    let to_send = remaining.min(chunk_size);
                                    let chunk = generate_payload_chunk(curr, to_send);
                                    if socket.write_all(&chunk).await.is_err() {
                                        return;
                                    }
                                    curr += to_send;
                                    sent_cnt.fetch_add(to_send, Ordering::Relaxed);
                                }
                                let _ = socket.flush().await;
                            }
                        });
                    }
                }
            }
        });

        Self {
            addr,
            request_count,
            bytes_sent,
            shutdown_tx: Some(shutdown_tx),
        }
    }

    pub fn url(&self) -> String {
        format!("http://{}/bench.bin", self.addr)
    }

    pub fn stop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

impl Drop for BenchmarkMockServer {
    fn drop(&mut self) {
        self.stop();
    }
}
