use crate::network::NetworkLatencyResult;
use crate::resume::ResumeBenchmarkResult;
use crate::storage::FlashWearResult;
use crate::throughput::ThroughputResult;

pub struct BenchmarkSuiteReport {
    pub throughput_results: Vec<ThroughputResult>,
    pub network_results: Vec<NetworkLatencyResult>,
    pub flash_wear: FlashWearResult,
    pub resume_result: ResumeBenchmarkResult,
}

impl BenchmarkSuiteReport {
    pub fn print_console(&self) {
        println!(
            "================================================================================"
        );
        println!("               FETCHBIRD CORE ENGINE PERFORMANCE BENCHMARK SUITE               ");
        println!(
            "================================================================================"
        );

        println!("\n[1] THROUGHPUT & CONCURRENCY SCALING (Localhost Benchmark)");
        println!(
            "{:<32} {:>10} {:>12} {:>14} {:>10}",
            "Scenario", "Size", "Duration", "Throughput", "Speedup"
        );
        println!("{:-<80}", "");
        for t in &self.throughput_results {
            println!(
                "{:<32} {:>8.1} MB {:>10} ms {:>11.1} MB/s {:>9.2}x",
                t.scenario,
                t.payload_bytes as f64 / 1_048_576.0,
                t.duration_ms,
                t.throughput_mbps,
                t.speedup
            );
        }

        println!("\n[2] NETWORK IMPAIRMENT & LATENCY RESILIENCE (Simulated RTT)");
        println!(
            "{:<16} {:>20} {:>24} {:>14}",
            "Latency (RTT)", "Single-Stream", "4 Workers Parallel", "Speedup"
        );
        println!("{:-<80}", "");
        for n in &self.network_results {
            println!(
                "{:<16} {:>17.1} MB/s {:>21.1} MB/s {:>13.2}x",
                format!("{} ms", n.latency_ms),
                n.single_throughput_mbps,
                n.parallel_4_throughput_mbps,
                n.parallel_speedup
            );
        }

        println!("\n[3] STORAGE GROUP COMMIT & FLASH WEAR ANALYSIS");
        println!(
            "  - Total Staged Records:       {}",
            self.flash_wear.total_records
        );
        println!(
            "  - Unbatched Theoretical Syncs: {}",
            self.flash_wear.unbatched_fsync_count
        );
        println!(
            "  - Group Commit Physical Syncs: {}",
            self.flash_wear.group_commit_fsync_count
        );
        println!(
            "  - Flash Wear Reduction Factor: {:.1}x reduction in UFS/eMMC write wear",
            self.flash_wear.flash_wear_reduction_factor
        );

        println!("\n[4] RESUME & REVALIDATION BENCHMARK");
        println!(
            "  - Total Entity Size:          {:.1} MB",
            self.resume_result.total_file_size as f64 / 1_048_576.0
        );
        println!(
            "  - Pre-staged Existing Bytes:  {:.1} MB ({:.0}% bandwidth saved)",
            self.resume_result.partial_staged_bytes as f64 / 1_048_576.0,
            self.resume_result.bandwidth_saved_percent
        );
        println!(
            "  - Cold Download Duration:     {} ms",
            self.resume_result.cold_download_duration_ms
        );
        println!(
            "  - Resumption Duration:        {} ms",
            self.resume_result.resume_duration_ms
        );
        println!(
            "  - Resumption Time Speedup:    {:.2}x faster than cold restart",
            self.resume_result.resume_speedup
        );
        println!(
            "================================================================================"
        );
    }

    pub fn to_markdown(&self) -> String {
        let mut md = String::new();
        md.push_str("# FetchBird — Engine Benchmark & Performance Report\n\n");
        md.push_str("**Environment:** Rust 1.99.1 (x86_64-pc-windows-msvc) / Tokio Multi-Threaded Engine\n\n");

        md.push_str("## 1. Throughput & Worker Concurrency Scaling\n\n");
        md.push_str("| Worker Configuration | Payload | Duration | Effective Throughput | Relative Speedup | SHA-256 Verified |\n");
        md.push_str("| :--- | :---: | :---: | :---: | :---: | :---: |\n");
        for t in &self.throughput_results {
            md.push_str(&format!(
                "| {} | {:.1} MB | {} ms | **{:.1} MB/s** | {:.2}x | {} |\n",
                t.scenario,
                t.payload_bytes as f64 / 1_048_576.0,
                t.duration_ms,
                t.throughput_mbps,
                t.speedup,
                if t.sha256_verified { "PASS" } else { "FAIL" }
            ));
        }

        md.push_str("\n## 2. Network Latency & Impairment Resilience\n\n");
        md.push_str("| Injected Latency (RTT) | Single-Stream Throughput | Parallel (4 Workers) Throughput | Parallel Speedup |\n");
        md.push_str("| :---: | :---: | :---: | :---: |\n");
        for n in &self.network_results {
            md.push_str(&format!(
                "| {} ms | {:.1} MB/s | **{:.1} MB/s** | **{:.2}x** |\n",
                n.latency_ms,
                n.single_throughput_mbps,
                n.parallel_4_throughput_mbps,
                n.parallel_speedup
            ));
        }

        md.push_str("\n## 3. Storage Group Commit & Flash Wear Efficiency\n\n");
        md.push_str(&format!(
            "- **Benchmark Records Written:** {}\n- **Naive Per-Chunk Syncs:** {} physical fsync calls\n- **JournalCoordinator Group Commit Syncs:** {} batched physical fsync calls\n- **Flash Wear Reduction Factor:** **{:.1}x reduction** in write amplification\n\n",
            self.flash_wear.total_records,
            self.flash_wear.unbatched_fsync_count,
            self.flash_wear.group_commit_fsync_count,
            self.flash_wear.flash_wear_reduction_factor
        ));

        md.push_str("## 4. Resumption Latency & Bandwidth Conservation\n\n");
        md.push_str(&format!(
            "- **Entity Size:** {:.1} MB\n- **Durable Pre-staged Bytes:** {:.1} MB\n- **Bandwidth Conserved:** **{:.0}%**\n- **Cold Download Time:** {} ms\n- **Resumed Download Time:** {} ms\n- **Resumption Speedup:** **{:.2}x faster**\n",
            self.resume_result.total_file_size as f64 / 1_048_576.0,
            self.resume_result.partial_staged_bytes as f64 / 1_048_576.0,
            self.resume_result.bandwidth_saved_percent,
            self.resume_result.cold_download_duration_ms,
            self.resume_result.resume_duration_ms,
            self.resume_result.resume_speedup
        ));

        md
    }

    pub fn to_json(&self) -> String {
        let mut json = String::new();
        json.push_str("{\n");
        json.push_str("  \"throughput\": [\n");
        for (i, t) in self.throughput_results.iter().enumerate() {
            let comma = if i + 1 < self.throughput_results.len() {
                ","
            } else {
                ""
            };
            json.push_str(&format!(
                "    {{\"scenario\": \"{}\", \"workers\": {}, \"duration_ms\": {}, \"throughput_mbps\": {:.2}, \"speedup\": {:.2}, \"sha256_verified\": {}}}{}\n",
                t.scenario, t.worker_count, t.duration_ms, t.throughput_mbps, t.speedup, t.sha256_verified, comma
            ));
        }
        json.push_str("  ],\n");

        json.push_str("  \"network_latency\": [\n");
        for (i, n) in self.network_results.iter().enumerate() {
            let comma = if i + 1 < self.network_results.len() {
                ","
            } else {
                ""
            };
            json.push_str(&format!(
                "    {{\"latency_ms\": {}, \"single_mbps\": {:.2}, \"parallel_4_mbps\": {:.2}, \"speedup\": {:.2}}}{}\n",
                n.latency_ms, n.single_throughput_mbps, n.parallel_4_throughput_mbps, n.parallel_speedup, comma
            ));
        }
        json.push_str("  ],\n");

        json.push_str(&format!(
            "  \"flash_wear\": {{\"total_records\": {}, \"unbatched_syncs\": {}, \"group_commit_syncs\": {}, \"reduction_factor\": {:.2}}},\n",
            self.flash_wear.total_records, self.flash_wear.unbatched_fsync_count, self.flash_wear.group_commit_fsync_count, self.flash_wear.flash_wear_reduction_factor
        ));

        json.push_str(&format!(
            "  \"resumption\": {{\"entity_size_bytes\": {}, \"staged_bytes\": {}, \"cold_ms\": {}, \"resume_ms\": {}, \"speedup\": {:.2}, \"bandwidth_saved_percent\": {:.1}}}\n",
            self.resume_result.total_file_size, self.resume_result.partial_staged_bytes, self.resume_result.cold_download_duration_ms, self.resume_result.resume_duration_ms, self.resume_result.resume_speedup, self.resume_result.bandwidth_saved_percent
        ));

        json.push_str("}\n");
        json
    }
}
