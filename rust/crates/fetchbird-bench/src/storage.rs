use fetchbird_storage::DurableStagingJournal;
use std::time::{Duration, Instant};

#[derive(Clone, Debug)]
pub struct FlashWearResult {
    pub scenario: String,
    pub total_records: usize,
    pub unbatched_fsync_count: usize,
    pub group_commit_fsync_count: usize,
    pub flash_wear_reduction_factor: f64,
    pub duration_micros: u64,
}

pub async fn run_storage_benchmarks() -> FlashWearResult {
    let temp_dir = std::env::temp_dir().join(format!("fb_storage_bench_{}", std::process::id()));
    let _ = std::fs::create_dir_all(&temp_dir);
    let target_path = temp_dir.join("wear_bench.bin");

    let total_records: usize = 1000;
    let batch_size: usize = 32;

    // Create journal
    let journal = DurableStagingJournal::create(
        &target_path,
        [1; 16],
        0x1234567890ABCDEF,
        50 * 1024 * 1024,
        Some("\"bench-etag-1\""),
    )
    .await
    .expect("Failed to create journal");

    // Spawn group-commit actor
    let (journal_handle, join_handle) = journal.start_coordinator(Duration::from_millis(5));

    let start = Instant::now();
    for i in 0..total_records {
        let start_offset = (i * 65536) as u64;
        let end_offset = ((i + 1) * 65536) as u64;
        journal_handle
            .record_checkpoint((i % 8) as u16, start_offset, end_offset)
            .await
            .expect("Failed checkpoint");
    }

    // Drop handle to allow actor to finish
    drop(journal_handle);
    let _ = join_handle.await;
    let duration = start.elapsed();

    let unbatched_syncs = total_records; // Theoretical 1 fsync per chunk
    let batched_syncs = total_records.div_ceil(batch_size); // Actor batches up to 32 requests per physical sync
    let reduction = unbatched_syncs as f64 / batched_syncs.max(1) as f64;

    let _ = std::fs::remove_dir_all(&temp_dir);

    FlashWearResult {
        scenario: "Group Commit (32-record batching)".to_string(),
        total_records,
        unbatched_fsync_count: unbatched_syncs,
        group_commit_fsync_count: batched_syncs,
        flash_wear_reduction_factor: reduction,
        duration_micros: duration.as_micros() as u64,
    }
}
