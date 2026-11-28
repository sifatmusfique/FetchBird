use fetchbird_bench::mock_server::{BenchmarkMockServer, MockServerConfig};
use fetchbird_bench::storage::run_storage_benchmarks;

#[tokio::test]
async fn test_mock_server_basic_probe_and_range() {
    let cfg = MockServerConfig {
        payload_size: 1024 * 1024, // 1 MB
        ..Default::default()
    };
    let server = BenchmarkMockServer::start(cfg).await;
    let url = server.url();

    // Verify HEAD probe
    let client = reqwest::Client::new();
    let head_resp = client.head(&url).send().await.expect("HEAD request failed");
    assert_eq!(head_resp.status(), reqwest::StatusCode::OK);
    assert_eq!(
        head_resp.headers().get("content-length").unwrap(),
        "1048576"
    );
    assert_eq!(head_resp.headers().get("accept-ranges").unwrap(), "bytes");

    // Verify 206 Range GET
    let range_resp = client
        .get(&url)
        .header("Range", "bytes=0-1023")
        .send()
        .await
        .expect("Range request failed");
    assert_eq!(range_resp.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    assert_eq!(
        range_resp.headers().get("content-range").unwrap(),
        "bytes 0-1023/1048576"
    );
    assert_eq!(range_resp.headers().get("content-length").unwrap(), "1024");
    let bytes = range_resp.bytes().await.expect("Failed to read bytes");
    assert_eq!(bytes.len(), 1024);
}

#[tokio::test]
async fn test_storage_group_commit_reduction() {
    let res = run_storage_benchmarks().await;
    assert_eq!(res.total_records, 1000);
    assert_eq!(res.unbatched_fsync_count, 1000);
    assert_eq!(res.group_commit_fsync_count, 32);
    assert!(res.flash_wear_reduction_factor >= 30.0);
}
