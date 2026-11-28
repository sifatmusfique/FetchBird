use crate::mock_server::{generate_payload_chunk, BenchmarkMockServer, MockServerConfig};
use fetchbird_net::{CancellationToken, DownloadOptions, DownloadWorker, NetworkDestinationPolicy};
use std::time::Instant;

#[derive(Clone, Debug)]
pub struct ResumeBenchmarkResult {
    pub total_file_size: usize,
    pub partial_staged_bytes: usize,
    pub cold_download_duration_ms: u64,
    pub resume_duration_ms: u64,
    pub resume_speedup: f64,
    pub bandwidth_saved_percent: f64,
}

pub async fn run_resume_benchmarks() -> ResumeBenchmarkResult {
    let payload_size = 10 * 1024 * 1024; // 10 MB
    let partial_bytes = 5 * 1024 * 1024; // 50% staged
    let temp_dir = std::env::temp_dir().join(format!("fb_resume_bench_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&temp_dir);

    let server_cfg = MockServerConfig {
        payload_size,
        ..Default::default()
    };
    let server = BenchmarkMockServer::start(server_cfg).await;
    let url = server.url();

    let dest = temp_dir.join("resume_bench.bin");
    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    // 1. Measure cold download
    let worker = DownloadWorker::new(options.clone()).expect("worker");
    let start_cold = Instant::now();
    let _ = worker
        .download(&url, &dest, CancellationToken::new(), None)
        .await;
    let cold_duration_ms = start_cold.elapsed().as_millis().max(1) as u64;

    let _ = std::fs::remove_file(&dest);

    // 2. Pre-create staging file simulating 50% partial download
    let staging_path = temp_dir.join("resume_bench.bin.fbstaging");
    let partial_data = generate_payload_chunk(0, partial_bytes);
    std::fs::write(&staging_path, &partial_data).expect("Failed write partial");

    // 3. Resume download from 50%
    let start_resume = Instant::now();
    let worker_resume = DownloadWorker::new(options).expect("worker_resume");
    let _ = worker_resume
        .download(&url, &dest, CancellationToken::new(), None)
        .await;
    let resume_duration_ms = start_resume.elapsed().as_millis().max(1) as u64;

    let _ = std::fs::remove_file(&dest);
    let _ = std::fs::remove_dir_all(&temp_dir);

    ResumeBenchmarkResult {
        total_file_size: payload_size,
        partial_staged_bytes: partial_bytes,
        cold_download_duration_ms: cold_duration_ms,
        resume_duration_ms,
        resume_speedup: cold_duration_ms as f64 / resume_duration_ms.max(1) as f64,
        bandwidth_saved_percent: (partial_bytes as f64 / payload_size as f64) * 100.0,
    }
}
