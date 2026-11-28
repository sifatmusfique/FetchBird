//! Random-access staging file and bounded segment writers for parallel range downloads.

use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};
use tokio::fs::{self, File, OpenOptions};
use tokio::io::{AsyncSeekExt, AsyncWriteExt};

use crate::journal::{generate_staging_nonce, JournalHandle};
use crate::staging::{journal_path_for, staging_path_for, StorageError};
use crate::StorageManager;
use fetchbird_core::{IntervalSet, SegmentAssignment};

/// Staging file supporting concurrent random-access writes from multiple workers.
///
/// Pre-allocates a sparse `.fbstaging` file on disk. Each range worker receives an
/// independent `SegmentWriter` handle with its own file descriptor and seek position,
/// guaranteeing non-interfering parallel disk I/O.
pub struct RandomAccessStaging {
    target_path: PathBuf,
    staging_path: PathBuf,
    total_size: u64,
    staging_nonce: u64,
}

/// Per-worker random-access write handle with runtime boundary enforcement and checkpointing.
pub struct SegmentWriter {
    file: File,
    assignment: SegmentAssignment,
    cursor: u64,
    bytes_written: u64,
    uncommitted_start: u64,
    last_checkpoint: Instant,
}

impl RandomAccessStaging {
    /// Create and pre-allocate a new random-access staging file for `target_path`.
    pub async fn create(target_path: &Path, total_size: u64) -> Result<Self, StorageError> {
        let parent_dir = target_path.parent().unwrap_or_else(|| Path::new("."));
        fs::create_dir_all(parent_dir)
            .await
            .map_err(|e| StorageError::Io {
                path: parent_dir.to_path_buf(),
                source: e,
            })?;

        // Storage capacity pre-flight check
        if total_size > 0
            && !StorageManager::verify_capacity(target_path, total_size).unwrap_or(false)
        {
            return Err(StorageError::InsufficientStorage {
                required: total_size,
            });
        }

        let staging_path = staging_path_for(target_path);
        let staging_nonce = generate_staging_nonce();

        // Create and pre-allocate staging file
        let file = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(true)
            .open(&staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: staging_path.clone(),
                source: e,
            })?;

        if total_size > 0 {
            file.set_len(total_size)
                .await
                .map_err(|e| StorageError::Io {
                    path: staging_path.clone(),
                    source: e,
                })?;
        }

        drop(file);

        Ok(Self {
            target_path: target_path.to_path_buf(),
            staging_path,
            total_size,
            staging_nonce,
        })
    }

    /// Open an existing staging file for resumption without truncating it.
    pub async fn open_existing(
        target_path: &Path,
        total_size: u64,
        staging_nonce: u64,
    ) -> Result<Self, StorageError> {
        let staging_path = staging_path_for(target_path);
        if !staging_path.exists() {
            return Err(StorageError::Io {
                path: staging_path.clone(),
                source: std::io::Error::new(
                    std::io::ErrorKind::NotFound,
                    "Staging file does not exist",
                ),
            });
        }

        let meta = fs::metadata(&staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: staging_path.clone(),
                source: e,
            })?;

        if meta.len() < total_size {
            return Err(StorageError::IncompleteFile {
                written: meta.len(),
                expected: total_size,
            });
        }

        Ok(Self {
            target_path: target_path.to_path_buf(),
            staging_path,
            total_size,
            staging_nonce,
        })
    }

    /// Open an independent write handle for a specific segment.
    pub async fn open_writer(
        &self,
        assignment: SegmentAssignment,
    ) -> Result<SegmentWriter, StorageError> {
        self.open_writer_from(assignment, assignment.start_offset)
            .await
    }

    /// Open an independent write handle for a segment starting at an explicitly known safe offset.
    pub async fn open_writer_from(
        &self,
        assignment: SegmentAssignment,
        from_offset: u64,
    ) -> Result<SegmentWriter, StorageError> {
        if from_offset < assignment.start_offset || from_offset > assignment.end_offset {
            return Err(StorageError::InvalidSafeOffset {
                offset: from_offset,
                start: assignment.start_offset,
                end: assignment.end_offset,
            });
        }

        let mut file = OpenOptions::new()
            .read(true)
            .write(true)
            .open(&self.staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: self.staging_path.clone(),
                source: e,
            })?;

        file.seek(std::io::SeekFrom::Start(from_offset))
            .await
            .map_err(|e| StorageError::Io {
                path: self.staging_path.clone(),
                source: e,
            })?;

        let bytes_written = from_offset.saturating_sub(assignment.start_offset);

        Ok(SegmentWriter {
            file,
            assignment,
            cursor: from_offset,
            bytes_written,
            uncommitted_start: from_offset,
            last_checkpoint: Instant::now(),
        })
    }

    /// Return reference to staging file path.
    pub fn staging_path(&self) -> &Path {
        &self.staging_path
    }

    /// Return reference to target file path.
    pub fn target_path(&self) -> &Path {
        &self.target_path
    }

    /// Return expected total size.
    pub fn total_size(&self) -> u64 {
        self.total_size
    }

    /// Return staging nonce.
    pub fn staging_nonce(&self) -> u64 {
        self.staging_nonce
    }

    /// Commit the completed staging file to its final target path.
    pub async fn commit(self, completed: &IntervalSet) -> Result<PathBuf, StorageError> {
        if !completed.is_complete(self.total_size) {
            return Err(StorageError::IncompleteFile {
                written: completed.total_bytes(),
                expected: self.total_size,
            });
        }

        // Verify on-disk size matches expected
        let meta = fs::metadata(&self.staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: self.staging_path.clone(),
                source: e,
            })?;

        if meta.len() != self.total_size {
            return Err(StorageError::IncompleteFile {
                written: meta.len(),
                expected: self.total_size,
            });
        }

        // Physical media sync
        {
            let sync_file = OpenOptions::new()
                .read(true)
                .write(true)
                .open(&self.staging_path)
                .await
                .map_err(|e| StorageError::Io {
                    path: self.staging_path.clone(),
                    source: e,
                })?;
            sync_file.sync_all().await.map_err(|e| StorageError::Io {
                path: self.staging_path.clone(),
                source: e,
            })?;
        }

        if self.target_path.is_dir() {
            return Err(StorageError::Io {
                path: self.target_path.clone(),
                source: std::io::Error::new(
                    std::io::ErrorKind::AlreadyExists,
                    format!(
                        "Target path '{}' is a directory",
                        self.target_path.display()
                    ),
                ),
            });
        }

        // Atomic rename
        fs::rename(&self.staging_path, &self.target_path)
            .await
            .map_err(|e| StorageError::Io {
                path: self.target_path.clone(),
                source: e,
            })?;

        #[cfg(unix)]
        {
            if let Some(parent) = self.target_path.parent() {
                if let Ok(dir) = std::fs::File::open(parent) {
                    let _ = dir.sync_all();
                }
            }
        }

        // Clean up journal file on successful commit
        let journal_path = journal_path_for(&self.target_path);
        if journal_path.exists() {
            let _ = fs::remove_file(&journal_path).await;
        }

        Ok(self.target_path)
    }

    /// Cancel download: preserve staging and journal files on disk.
    pub async fn cancel(self) -> Result<PathBuf, StorageError> {
        Ok(self.staging_path)
    }

    /// Discard download: remove staging and journal files from disk.
    pub async fn discard(self) -> Result<(), StorageError> {
        if self.staging_path.exists() {
            let _ = fs::remove_file(&self.staging_path).await;
        }
        let journal_path = journal_path_for(&self.target_path);
        if journal_path.exists() {
            let _ = fs::remove_file(&journal_path).await;
        }
        Ok(())
    }
}

impl SegmentWriter {
    /// Write a chunk of data into the assigned segment.
    pub async fn write_chunk(&mut self, data: &[u8]) -> Result<(), StorageError> {
        let chunk_len = data.len() as u64;
        let write_end = self
            .cursor
            .checked_add(chunk_len)
            .ok_or(StorageError::OffsetOverflow)?;

        if write_end > self.assignment.end_offset {
            return Err(StorageError::SegmentBoundaryViolation {
                worker_id: self.assignment.worker_id,
                attempted_end: write_end,
                segment_end: self.assignment.end_offset,
            });
        }

        self.file
            .write_all(data)
            .await
            .map_err(|e| StorageError::Io {
                path: PathBuf::from(format!("segment_worker_{}", self.assignment.worker_id)),
                source: e,
            })?;

        self.cursor = write_end;
        self.bytes_written = self
            .bytes_written
            .checked_add(chunk_len)
            .ok_or(StorageError::OffsetOverflow)?;

        Ok(())
    }

    /// Flush in-memory file buffers.
    pub async fn flush(&mut self) -> Result<(), StorageError> {
        self.file.flush().await.map_err(|e| StorageError::Io {
            path: PathBuf::from(format!("segment_worker_{}", self.assignment.worker_id)),
            source: e,
        })
    }

    /// Flush in-memory buffers and sync physical file data.
    pub async fn flush_and_sync(&mut self) -> Result<(), StorageError> {
        self.flush().await?;
        self.file.sync_all().await.map_err(|e| StorageError::Io {
            path: PathBuf::from(format!("segment_worker_{}", self.assignment.worker_id)),
            source: e,
        })
    }

    /// Check if dual-trigger or force threshold is reached, sync staging data, and log journal checkpoint.
    pub async fn record_checkpoint_if_needed(
        &mut self,
        handle: Option<&JournalHandle>,
        force: bool,
    ) -> Result<bool, StorageError> {
        let uncommitted_len = self.cursor.saturating_sub(self.uncommitted_start);
        if uncommitted_len == 0 {
            return Ok(false);
        }

        let size_threshold_reached = uncommitted_len >= 1024 * 1024; // 1 MiB
        let time_threshold_reached = self.last_checkpoint.elapsed() >= Duration::from_secs(2);
        let segment_completed = self.is_complete();

        if force || size_threshold_reached || time_threshold_reached || segment_completed {
            // Strict durability barrier: sync staging data FIRST
            self.flush_and_sync().await?;

            if let Some(j_handle) = handle {
                j_handle
                    .record_checkpoint(
                        self.assignment.worker_id,
                        self.uncommitted_start,
                        self.cursor,
                    )
                    .await?;
            }

            self.uncommitted_start = self.cursor;
            self.last_checkpoint = Instant::now();
            Ok(true)
        } else {
            Ok(false)
        }
    }

    /// Current write offset in the staging file.
    pub fn cursor(&self) -> u64 {
        self.cursor
    }

    /// Safe uncommitted start offset.
    pub fn uncommitted_start(&self) -> u64 {
        self.uncommitted_start
    }

    /// Total bytes written by this writer instance.
    pub fn bytes_written(&self) -> u64 {
        self.bytes_written
    }

    /// The segment assignment this writer is bound to.
    pub fn assignment(&self) -> &SegmentAssignment {
        &self.assignment
    }

    /// Returns true if this writer has filled its entire assigned segment.
    pub fn is_complete(&self) -> bool {
        self.cursor == self.assignment.end_offset
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};

    static TEST_COUNTER: AtomicUsize = AtomicUsize::new(100);

    fn test_dir(prefix: &str) -> (PathBuf, PathBuf) {
        let count = TEST_COUNTER.fetch_add(1, Ordering::SeqCst);
        let dir = std::env::temp_dir().join(format!("fetchbird_storage_test_{prefix}_{count}"));
        let target = dir.join("output.bin");
        (dir, target)
    }

    #[tokio::test]
    async fn test_random_access_parallel_writes_and_commit() {
        let (dir, target) = test_dir("commit");
        let total_size = 100u64;

        let staging = RandomAccessStaging::create(&target, total_size)
            .await
            .unwrap();
        assert_eq!(staging.total_size(), total_size);

        let seg1 = SegmentAssignment::new(0, 50, 0).unwrap();
        let seg2 = SegmentAssignment::new(50, 100, 1).unwrap();

        let mut writer1 = staging.open_writer(seg1).await.unwrap();
        let mut writer2 = staging.open_writer(seg2).await.unwrap();

        let chunk1 = vec![0xAA; 50];
        let chunk2 = vec![0xBB; 50];

        writer1.write_chunk(&chunk1).await.unwrap();
        writer1.flush_and_sync().await.unwrap();
        assert!(writer1.is_complete());

        writer2.write_chunk(&chunk2).await.unwrap();
        writer2.flush_and_sync().await.unwrap();
        assert!(writer2.is_complete());

        drop(writer1);
        drop(writer2);

        let mut completed = IntervalSet::new();
        completed.insert(0, 50);
        completed.insert(50, 100);

        let committed_path = staging.commit(&completed).await.unwrap();
        assert_eq!(committed_path, target);
        assert!(target.exists());

        let bytes = fs::read(&target).await.unwrap();
        assert_eq!(bytes.len(), 100);
        assert_eq!(&bytes[0..50], &chunk1[..]);
        assert_eq!(&bytes[50..100], &chunk2[..]);

        let _ = fs::remove_dir_all(&dir).await;
    }

    #[tokio::test]
    async fn test_boundary_violation_in_release_safe_code() {
        let (dir, target) = test_dir("boundary");
        let total_size = 20u64;

        let staging = RandomAccessStaging::create(&target, total_size)
            .await
            .unwrap();
        let seg = SegmentAssignment::new(0, 10, 0).unwrap();
        let mut writer = staging.open_writer(seg).await.unwrap();

        writer.write_chunk(&[1; 8]).await.unwrap();
        assert_eq!(writer.cursor(), 8);

        // Attempting 3 bytes when only 2 remain in segment
        let err = writer.write_chunk(&[2; 3]).await.unwrap_err();
        match err {
            StorageError::SegmentBoundaryViolation {
                worker_id,
                attempted_end,
                segment_end,
            } => {
                assert_eq!(worker_id, 0);
                assert_eq!(attempted_end, 11);
                assert_eq!(segment_end, 10);
            }
            other => panic!("Expected SegmentBoundaryViolation, got: {other:?}"),
        }

        let _ = fs::remove_dir_all(&dir).await;
    }

    #[tokio::test]
    async fn test_commit_rejects_incomplete_interval_set() {
        let (dir, target) = test_dir("incomplete");
        let total_size = 100u64;

        let staging = RandomAccessStaging::create(&target, total_size)
            .await
            .unwrap();
        let mut completed = IntervalSet::new();
        completed.insert(0, 50); // Only half written

        let err = staging.commit(&completed).await.unwrap_err();
        match err {
            StorageError::IncompleteFile { written, expected } => {
                assert_eq!(written, 50);
                assert_eq!(expected, 100);
            }
            other => panic!("Expected IncompleteFile, got: {other:?}"),
        }

        let _ = fs::remove_dir_all(&dir).await;
    }
}
