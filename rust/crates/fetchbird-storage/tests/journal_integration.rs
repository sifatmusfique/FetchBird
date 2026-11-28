//! Deterministic integration tests for FB-006: Durable Staging Journal (.fbjournal).

use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;
use tokio::fs::{self, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt, SeekFrom};

use fetchbird_storage::{
    journal_path_for, DurableStagingJournal, JournalRecoveryStatus, RandomAccessStaging,
    HEADER_SIZE, RECORD_SIZE,
};

static TEST_COUNTER: AtomicUsize = AtomicUsize::new(500);

fn test_dir(prefix: &str) -> (PathBuf, PathBuf) {
    let count = TEST_COUNTER.fetch_add(1, Ordering::SeqCst);
    let dir = std::env::temp_dir().join(format!("fetchbird_journal_test_{prefix}_{count}"));
    let target = dir.join("file.iso");
    (dir, target)
}

#[tokio::test]
async fn test_journal_create_and_recover_empty() {
    let (dir, target) = test_dir("create_recover");
    let total_size = 10_000_000u64;
    let etag = "\"etag-initial-v1\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let journal = DurableStagingJournal::create(
        &target,
        [7; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    assert_eq!(journal.header().total_size, total_size);
    assert_eq!(journal.header().strong_etag.as_deref(), Some(etag));

    // Recovery immediately after creation should yield Recoverable with empty IntervalSet
    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Recoverable {
            total_size: rec_size,
            completed_intervals,
            staging_nonce,
            next_seq,
        } => {
            assert_eq!(rec_size, total_size);
            assert_eq!(staging_nonce, staging.staging_nonce());
            assert_eq!(next_seq, 1);
            assert!(completed_intervals.intervals().is_empty());
        }
        other => panic!("Expected Recoverable, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_journal_group_commit_actor_concurrency() {
    let (dir, target) = test_dir("concurrency");
    let total_size = 40_000_000u64;
    let etag = "\"strong-etag-concurrent\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let journal = DurableStagingJournal::create(
        &target,
        [9; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    let (handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));

    // Spawn 16 concurrent workers sending checkpoints
    let num_workers = 16u16;
    let chunk_size = total_size / num_workers as u64;

    let mut handles = Vec::new();
    for i in 0..num_workers {
        let h = handle.clone();
        let start = i as u64 * chunk_size;
        let end = start + chunk_size;
        let worker_task = tokio::spawn(async move { h.record_checkpoint(i, start, end).await });
        handles.push(worker_task);
    }

    for h in handles {
        h.await.unwrap().unwrap();
    }

    drop(handle);
    actor_task.await.unwrap().unwrap();

    // Verify recovery yields 100% completed interval set
    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Completed { total_size: s, .. } => {
            assert_eq!(s, total_size);
        }
        JournalRecoveryStatus::Recoverable {
            completed_intervals,
            ..
        } => {
            assert!(completed_intervals.is_complete(total_size));
        }
        other => panic!("Expected Completed or complete Recoverable, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_journal_torn_record_tail_truncation() {
    let (dir, target) = test_dir("torn_tail");
    let total_size = 5_000_000u64;
    let etag = "\"etag-torn-test\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let journal = DurableStagingJournal::create(
        &target,
        [3; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    let (handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));

    // Record 3 valid checkpoints
    handle.record_checkpoint(0, 0, 1_000_000).await.unwrap();
    handle
        .record_checkpoint(1, 1_000_000, 2_000_000)
        .await
        .unwrap();
    handle
        .record_checkpoint(2, 2_000_000, 3_000_000)
        .await
        .unwrap();

    drop(handle);
    actor_task.await.unwrap().unwrap();

    let journal_path = journal_path_for(&target);
    let original_len = fs::metadata(&journal_path).await.unwrap().len();
    assert_eq!(original_len, (HEADER_SIZE + 3 * RECORD_SIZE) as u64);

    // Simulate sudden power loss during a 4th record write: append 17 corrupt/torn bytes
    {
        let mut file = OpenOptions::new()
            .write(true)
            .append(true)
            .open(&journal_path)
            .await
            .unwrap();
        file.write_all(&[
            0xDE, 0xAD, 0xBE, 0xEF, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A,
            0x0B, 0x0C, 0x0D,
        ])
        .await
        .unwrap();
        file.sync_all().await.unwrap();
    }

    let torn_len = fs::metadata(&journal_path).await.unwrap().len();
    assert_eq!(torn_len, original_len + 17);

    // Recovery should gracefully discard the 17 torn bytes and truncate file to original_len
    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Recoverable {
            completed_intervals,
            staging_nonce,
            next_seq,
            ..
        } => {
            assert_eq!(staging_nonce, staging.staging_nonce());
            assert_eq!(next_seq, 4);
            assert_eq!(completed_intervals.intervals(), &[(0, 3_000_000)]);
            assert_eq!(completed_intervals.total_bytes(), 3_000_000);
        }
        other => panic!("Expected Recoverable, got: {other:?}"),
    }

    // Verify file on disk was physically truncated
    let truncated_len = fs::metadata(&journal_path).await.unwrap().len();
    assert_eq!(truncated_len, original_len);

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_journal_record_bitflip_rejection() {
    let (dir, target) = test_dir("bitflip");
    let total_size = 5_000_000u64;
    let etag = "\"etag-bitflip\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let journal = DurableStagingJournal::create(
        &target,
        [4; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    let (handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));
    handle.record_checkpoint(0, 0, 1_000_000).await.unwrap();
    handle
        .record_checkpoint(0, 1_000_000, 2_000_000)
        .await
        .unwrap();
    drop(handle);
    actor_task.await.unwrap().unwrap();

    let journal_path = journal_path_for(&target);

    // Corrupt record 2 by flipping a bit in its CRC
    {
        let mut file = OpenOptions::new()
            .read(true)
            .write(true)
            .open(&journal_path)
            .await
            .unwrap();
        // Seek to record 2 CRC (offset: 256 + 40 + 36 = 332)
        file.seek(SeekFrom::Start(332)).await.unwrap();
        let mut byte = [0u8; 1];
        file.read_exact(&mut byte).await.unwrap();
        byte[0] ^= 0x01;
        file.seek(SeekFrom::Start(332)).await.unwrap();
        file.write_all(&byte).await.unwrap();
        file.sync_all().await.unwrap();
    }

    // Recovery must stop at record 1 and discard the corrupt record 2
    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Recoverable {
            completed_intervals,
            next_seq,
            ..
        } => {
            assert_eq!(next_seq, 2);
            assert_eq!(completed_intervals.intervals(), &[(0, 1_000_000)]);
        }
        other => panic!("Expected Recoverable with prefix only, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_journal_total_size_or_etag_change_rejected() {
    let (dir, target) = test_dir("etag_change");
    let total_size = 2_000_000u64;
    let etag = "\"etag-original\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let _journal = DurableStagingJournal::create(
        &target,
        [5; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    // 1. ETag changed on server
    let status_etag =
        DurableStagingJournal::recover(&target, total_size, Some("\"etag-modified\""))
            .await
            .unwrap();
    match status_etag {
        JournalRecoveryStatus::Corrupt { reason } => {
            assert!(reason.contains("ETag changed"));
        }
        other => panic!("Expected Corrupt, got: {other:?}"),
    }

    // 2. Total size changed on server
    let status_size = DurableStagingJournal::recover(&target, 3_000_000u64, Some(etag))
        .await
        .unwrap();
    match status_size {
        JournalRecoveryStatus::Corrupt { reason } => {
            assert!(reason.contains("size mismatch"));
        }
        other => panic!("Expected Corrupt, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_journal_mark_completed() {
    let (dir, target) = test_dir("completed");
    let total_size = 1_000_000u64;
    let etag = "\"etag-completed\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let mut journal = DurableStagingJournal::create(
        &target,
        [6; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    journal.mark_completed().await.unwrap();

    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Completed {
            total_size: s,
            staging_nonce,
        } => {
            assert_eq!(s, total_size);
            assert_eq!(staging_nonce, staging.staging_nonce());
        }
        other => panic!("Expected Completed, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}

#[tokio::test]
async fn test_dynamic_gap_repartitioning_flow() {
    let (dir, target) = test_dir("gaps");
    let total_size = 100_000_000u64;
    let etag = "\"etag-gaps\"";

    let staging = RandomAccessStaging::create(&target, total_size)
        .await
        .unwrap();
    let journal = DurableStagingJournal::create(
        &target,
        [8; 16],
        staging.staging_nonce(),
        total_size,
        Some(etag),
    )
    .await
    .unwrap();

    let (handle, actor_task) = journal.start_coordinator(Duration::from_millis(5));

    // Simulated previous 4-worker run:
    // Worker 0 finished [0, 25MB)
    handle.record_checkpoint(0, 0, 25_000_000).await.unwrap();
    // Worker 1 finished [25MB, 35MB)
    handle
        .record_checkpoint(1, 25_000_000, 35_000_000)
        .await
        .unwrap();
    // Worker 2 finished [50MB, 65MB)
    handle
        .record_checkpoint(2, 50_000_000, 65_000_000)
        .await
        .unwrap();
    // Worker 3 had not committed anything

    drop(handle);
    actor_task.await.unwrap().unwrap();

    // Replay on restart
    let status = DurableStagingJournal::recover(&target, total_size, Some(etag))
        .await
        .unwrap();

    match status {
        JournalRecoveryStatus::Recoverable {
            completed_intervals,
            ..
        } => {
            // Intervals merged [0, 25MB) + [25MB, 35MB) -> [0, 35MB)
            assert_eq!(
                completed_intervals.intervals(),
                &[(0, 35_000_000), (50_000_000, 65_000_000)]
            );
            assert_eq!(completed_intervals.total_bytes(), 50_000_000);

            // Compute missing gaps for repartitioning
            let gaps = completed_intervals.gaps(total_size);
            assert_eq!(
                gaps,
                vec![(35_000_000, 50_000_000), (65_000_000, 100_000_000)]
            );
        }
        other => panic!("Expected Recoverable, got: {other:?}"),
    }

    let _ = fs::remove_dir_all(&dir).await;
}
