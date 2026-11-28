use crate::mock_server::{BenchmarkMockServer, MockServerConfig};
use fetchbird_net::{
    CancellationToken, ConcurrencyLimits, DownloadOptions, DownloadWorker,
    NetworkDestinationPolicy, RangeOrchestrator,
};
use std::time::{Duration, Instant};

#[derive(Clone, Debug)]
pub struct NetworkLatencyResult {
    pub latency_ms: u64,
    pub single_throughput_mbps: f64,
    pub parallel_4_throughput_mbps: f64,
    pub parallel_speedup: f64,
}

pub async fn run_network_benchmarks() -> Vec<NetworkLatencyResult> {
    let mut results = Vec::new();
    let payload_size = 5 * 1024 * 1024; // 5 MB
    let latencies = [5, 25, 75]; // 5ms, 25ms, 75ms RTT simulation
    let temp_dir = std::env::temp_dir().join(format!("fb_net_bench_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&temp_dir);

    for &lat_ms in &latencies {
        let server_cfg = MockServerConfig {
            payload_size,
            latency: Some(Duration::from_millis(lat_ms)),
            ..Default::default()
        };
        let server = BenchmarkMockServer::start(server_cfg).await;
        let url = server.url();

        let options = DownloadOptions {
            destination_policy: NetworkDestinationPolicy::AllowAll,
            ..Default::default()
        };

        // 1-worker Single Stream
        let dest_single = temp_dir.join(format!("net_single_{}ms.bin", lat_ms));
        let worker = DownloadWorker::new(options.clone()).expect("worker");

        let start = Instant::now();
        let _ = worker
            .download(&url, &dest_single, CancellationToken::new(), None)
            .await;
        let single_duration = start.elapsed();
        let single_tp =
            (payload_size as f64 / 1_048_576.0) / single_duration.as_secs_f64().max(0.001);
        let _ = std::fs::remove_file(&dest_single);

        // 4-worker Range Orchestrator
        let dest_parallel = temp_dir.join(format!("net_parallel_{}ms.bin", lat_ms));
        let limits = ConcurrencyLimits {
            max_workers_per_task: 4,
            global_connection_cap: 32,
            ..Default::default()
        };
        let orchestrator = RangeOrchestrator::new(options, limits);

        let start = Instant::now();
        let _ = orchestrator
            .download(&url, &dest_parallel, CancellationToken::new(), None)
            .await;
        let parallel_duration = start.elapsed();
        let parallel_tp =
            (payload_size as f64 / 1_048_576.0) / parallel_duration.as_secs_f64().max(0.001);
        let _ = std::fs::remove_file(&dest_parallel);

        results.push(NetworkLatencyResult {
            latency_ms: lat_ms,
            single_throughput_mbps: single_tp,
            parallel_4_throughput_mbps: parallel_tp,
            parallel_speedup: parallel_tp / single_tp.max(0.01),
        });
    }

    let _ = std::fs::remove_dir_all(&temp_dir);
    results
}
