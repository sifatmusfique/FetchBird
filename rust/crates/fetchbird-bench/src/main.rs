use fetchbird_bench::network::run_network_benchmarks;
use fetchbird_bench::report::BenchmarkSuiteReport;
use fetchbird_bench::resume::run_resume_benchmarks;
use fetchbird_bench::storage::run_storage_benchmarks;
use fetchbird_bench::throughput::run_throughput_benchmarks;
use std::path::PathBuf;

#[tokio::main]
async fn main() {
    println!("Starting FetchBird Benchmark Suite (FB-011)...");

    println!("--> Running Throughput & Concurrency Scaling Benchmarks...");
    let throughput_results = run_throughput_benchmarks(10 * 1024 * 1024).await;

    println!("--> Running Network Latency & Impairment Benchmarks...");
    let network_results = run_network_benchmarks().await;

    println!("--> Running Storage Group Commit & Flash Wear Benchmarks...");
    let flash_wear = run_storage_benchmarks().await;

    println!("--> Running Resumption Latency Benchmarks...");
    let resume_result = run_resume_benchmarks().await;

    let report = BenchmarkSuiteReport {
        throughput_results,
        network_results,
        flash_wear,
        resume_result,
    };

    // Print to console
    report.print_console();

    // Export artifacts to tests/benchmarks/
    let out_dir = PathBuf::from(r"C:\dev\FetchBird\tests\benchmarks");
    let _ = std::fs::create_dir_all(&out_dir);

    let md_path = out_dir.join("benchmark_report.md");
    let json_path = out_dir.join("benchmark_results.json");

    if let Err(e) = std::fs::write(&md_path, report.to_markdown()) {
        eprintln!("Warning: Failed to write {}: {}", md_path.display(), e);
    } else {
        println!("Successfully generated {}", md_path.display());
    }

    if let Err(e) = std::fs::write(&json_path, report.to_json()) {
        eprintln!("Warning: Failed to write {}: {}", json_path.display(), e);
    } else {
        println!("Successfully generated {}", json_path.display());
    }
}
