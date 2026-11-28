use crate::mock_server::{generate_byte, BenchmarkMockServer, MockServerConfig};
use fetchbird_net::{
    CancellationToken, ConcurrencyLimits, DownloadOptions, DownloadWorker,
    NetworkDestinationPolicy, RangeOrchestrator,
};
use ring::digest::{digest, SHA256};
use std::time::Instant;

#[derive(Clone, Debug)]
pub struct ThroughputResult {
    pub scenario: String,
    pub payload_bytes: usize,
    pub worker_count: usize,
    pub duration_ms: u64,
    pub throughput_mbps: f64,
    pub speedup: f64,
    pub sha256_verified: bool,
}

pub async fn run_throughput_benchmarks(payload_size: usize) -> Vec<ThroughputResult> {
    let mut results = Vec::new();
    let temp_dir = std::env::temp_dir().join(format!("fb_bench_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&temp_dir);

    // Precompute expected SHA-256 hash
    let mut expected_bytes = Vec::with_capacity(payload_size);
    for i in 0..payload_size {
        expected_bytes.push(generate_byte(i));
    }
    let expected_hash = digest(&SHA256, &expected_bytes);

    // Start mock server
    let server_cfg = MockServerConfig {
        payload_size,
        ..Default::default()
    };
    let server = BenchmarkMockServer::start(server_cfg).await;
    let url = server.url();

    // 1. Single Stream Benchmark
    let single_dest = temp_dir.join("single_stream.bin");
    let options = DownloadOptions {
        destination_policy: NetworkDestinationPolicy::AllowAll,
        ..Default::default()
    };

    let start = Instant::now();
    let cancel = CancellationToken::new();
    let worker = DownloadWorker::new(options.clone()).expect("Failed to create worker");
    let single_res = worker.download(&url, &single_dest, cancel, None).await;
    let single_duration = start.elapsed();

    let single_bytes = single_res.map(|r| r.bytes_written).unwrap_or(0);
    let single_duration_ms = single_duration.as_millis().max(1) as u64;
    let single_throughput =
        (single_bytes as f64 / 1_048_576.0) / (single_duration.as_secs_f64().max(0.001));

    let single_valid = if let Ok(data) = std::fs::read(&single_dest) {
        digest(&SHA256, &data).as_ref() == expected_hash.as_ref()
    } else {
        false
    };

    results.push(ThroughputResult {
        scenario: "Single-Stream (1 worker)".to_string(),
        payload_bytes: single_bytes as usize,
        worker_count: 1,
        duration_ms: single_duration_ms,
        throughput_mbps: single_throughput,
        speedup: 1.0,
        sha256_verified: single_valid,
    });

    let _ = std::fs::remove_file(&single_dest);

    // 2. Parallel Range Workers (1, 2, 4, 8, 16)
    let worker_counts = [1, 2, 4, 8, 16];
    for &workers in &worker_counts {
        let dest = temp_dir.join(format!("parallel_{}_workers.bin", workers));
        let cancel = CancellationToken::new();

        let limits = ConcurrencyLimits {
            max_workers_per_task: workers as u16,
            global_connection_cap: 32,
            ..Default::default()
        };
        let orchestrator = RangeOrchestrator::new(options.clone(), limits);

        let start = Instant::now();
        let res = orchestrator.download(&url, &dest, cancel, None).await;
        let duration = start.elapsed();

        let bytes = res.map(|r| r.bytes_written).unwrap_or(0);
        let duration_ms = duration.as_millis().max(1) as u64;
        let throughput = (bytes as f64 / 1_048_576.0) / (duration.as_secs_f64().max(0.001));
        let speedup = throughput / single_throughput.max(0.01);

        let valid = if let Ok(data) = std::fs::read(&dest) {
            digest(&SHA256, &data).as_ref() == expected_hash.as_ref()
        } else {
            false
        };

        results.push(ThroughputResult {
            scenario: format!("RangeOrchestrator ({} workers)", workers),
            payload_bytes: bytes as usize,
            worker_count: workers,
            duration_ms,
            throughput_mbps: throughput,
            speedup,
            sha256_verified: valid,
        });

        let _ = std::fs::remove_file(&dest);
    }

    let _ = std::fs::remove_dir_all(&temp_dir);
    results
}
