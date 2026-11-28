//! Staging file lifecycle management for download workers.
//!
//! Implements ADR-004: two-tier storage architecture where active transfers write
//! exclusively to temporary `.fbstaging` files in app-private storage, with atomic
//! rename commits and physical synchronization.

use std::path::{Path, PathBuf};
use thiserror::Error;
use tokio::fs::{self, File, OpenOptions};
use tokio::io::{AsyncWriteExt, BufWriter};

use crate::StorageManager;

/// Errors produced during staging file operations.
#[derive(Error, Debug)]
pub enum StorageError {
    #[error("I/O error at '{path}': {source}")]
    Io {
        path: PathBuf,
        #[source]
        source: std::io::Error,
    },
    #[error("Insufficient storage space: required {required} bytes")]
    InsufficientStorage { required: u64 },
    #[error("Staging file writer is closed")]
    WriterClosed,
    #[error("Offset arithmetic overflow")]
    OffsetOverflow,
    #[error("Worker {worker_id} boundary violation: attempted write end {attempted_end} exceeds segment boundary {segment_end}")]
    SegmentBoundaryViolation {
        worker_id: u16,
        attempted_end: u64,
        segment_end: u64,
    },
    #[error("Cannot commit incomplete file: recorded {written} bytes, expected {expected}")]
    IncompleteFile { written: u64, expected: u64 },
    #[error("Invalid safe retry offset {offset}: not within segment [{start}, {end})")]
    InvalidSafeOffset { offset: u64, start: u64, end: u64 },
    #[error("Journal corruption: {reason}")]
    JournalCorrupt { reason: String },
    #[error("Journal header mismatch: expected {expected}, actual {actual}")]
    JournalHeaderMismatch { expected: String, actual: String },
    #[error("Journal record corrupt at offset {offset}: {reason}")]
    JournalRecordCorrupt { offset: u64, reason: String },
}

/// Manages the physical staging file on disk during an active transfer.
pub struct StagingFile {
    target_path: PathBuf,
    staging_path: PathBuf,
    writer: Option<BufWriter<File>>,
    bytes_written: u64,
}

impl StagingFile {
    /// Open an existing staging file in append mode for resumption.
    ///
    /// Validates storage capacity for the remaining required bytes and positions the write cursor
    /// at the end of the existing file.
    pub async fn open_append(
        target_path: &Path,
        expected_size: Option<u64>,
    ) -> Result<Self, StorageError> {
        let parent_dir = target_path.parent().unwrap_or_else(|| Path::new("."));
        fs::create_dir_all(parent_dir)
            .await
            .map_err(|e| StorageError::Io {
                path: parent_dir.to_path_buf(),
                source: e,
            })?;

        let staging_path = staging_path_for(target_path);
        let mut file = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(false)
            .open(&staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: staging_path.clone(),
                source: e,
            })?;

        let bytes_written = file.metadata().await.map(|m| m.len()).unwrap_or(0);

        let remaining = expected_size
            .map(|exp| exp.saturating_sub(bytes_written))
            .unwrap_or(0);
        let has_capacity = StorageManager::verify_capacity(parent_dir, remaining).map_err(|e| {
            StorageError::Io {
                path: parent_dir.to_path_buf(),
                source: std::io::Error::other(e.to_string()),
            }
        })?;

        if !has_capacity {
            return Err(StorageError::InsufficientStorage {
                required: remaining,
            });
        }

        use tokio::io::AsyncSeekExt;
        file.seek(std::io::SeekFrom::Start(bytes_written))
            .await
            .map_err(|e| StorageError::Io {
                path: staging_path.clone(),
                source: e,
            })?;

        Ok(Self {
            target_path: target_path.to_path_buf(),
            staging_path,
            writer: Some(BufWriter::with_capacity(64 * 1024, file)),
            bytes_written,
        })
    }

    /// Create a new staging file for `target_path`.
    ///
    /// Staging files are created with the `.fbstaging` suffix in the same directory
    /// as `target_path` to guarantee atomic renames across the same filesystem mount.
    pub async fn create(
        target_path: &Path,
        expected_size: Option<u64>,
    ) -> Result<Self, StorageError> {
        let parent_dir = target_path.parent().unwrap_or_else(|| Path::new("."));
        fs::create_dir_all(parent_dir)
            .await
            .map_err(|e| StorageError::Io {
                path: parent_dir.to_path_buf(),
                source: e,
            })?;

        // Capacity check
        let required = expected_size.unwrap_or(0);
        let has_capacity = StorageManager::verify_capacity(parent_dir, required).map_err(|e| {
            StorageError::Io {
                path: parent_dir.to_path_buf(),
                source: std::io::Error::other(e.to_string()),
            }
        })?;

        if !has_capacity {
            return Err(StorageError::InsufficientStorage { required });
        }

        let staging_path = staging_path_for(target_path);

        let file = OpenOptions::new()
            .write(true)
            .create(true)
            .truncate(true)
            .open(&staging_path)
            .await
            .map_err(|e| StorageError::Io {
                path: staging_path.clone(),
                source: e,
            })?;

        Ok(Self {
            target_path: target_path.to_path_buf(),
            staging_path,
            writer: Some(BufWriter::with_capacity(64 * 1024, file)),
            bytes_written: 0,
        })
    }

    /// Append a slice of bytes to the staging file.
    pub async fn write_chunk(&mut self, data: &[u8]) -> Result<(), StorageError> {
        let writer = self.writer.as_mut().ok_or(StorageError::WriterClosed)?;
        writer.write_all(data).await.map_err(|e| StorageError::Io {
            path: self.staging_path.clone(),
            source: e,
        })?;
        self.bytes_written += data.len() as u64;
        Ok(())
    }

    /// Flush in-memory buffered data to the operating system.
    pub async fn flush(&mut self) -> Result<(), StorageError> {
        let writer = self.writer.as_mut().ok_or(StorageError::WriterClosed)?;
        writer.flush().await.map_err(|e| StorageError::Io {
            path: self.staging_path.clone(),
            source: e,
        })
    }

    /// Flush in-memory buffers and synchronize all physical file data and metadata to storage media.
    pub async fn flush_and_sync(&mut self) -> Result<(), StorageError> {
        self.flush().await?;
        let writer = self.writer.as_mut().ok_or(StorageError::WriterClosed)?;
        writer
            .get_ref()
            .sync_all()
            .await
            .map_err(|e| StorageError::Io {
                path: self.staging_path.clone(),
                source: e,
            })
    }

    /// Return total bytes written so far.
    pub fn bytes_written(&self) -> u64 {
        self.bytes_written
    }

    /// Return reference to staging file path.
    pub fn staging_path(&self) -> &Path {
        &self.staging_path
    }

    /// Return reference to final target file path.
    pub fn target_path(&self) -> &Path {
        &self.target_path
    }

    /// Atomically finalize and commit the download by renaming the staging file to the target path.
    ///
    /// Drops the open file descriptor first to prevent file locking issues on Windows and Android.
    /// If the destination exists as a regular file, it is atomically replaced.
    /// On Unix/Android, synchronizes the parent directory after rename to guarantee crash-durability.
    pub async fn commit(mut self) -> Result<PathBuf, StorageError> {
        self.flush_and_sync().await?;
        // Drop writer to close file descriptor before rename
        self.writer = None;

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

        fs::rename(&self.staging_path, &self.target_path)
            .await
            .map_err(|e| StorageError::Io {
                path: self.target_path.clone(),
                source: e,
            })?;

        // On Unix/Android, sync parent directory descriptor for crash consistency
        #[cfg(unix)]
        {
            if let Some(parent) = self.target_path.parent() {
                if let Ok(dir) = std::fs::File::open(parent) {
                    let _ = dir.sync_all();
                }
            }
        }

        Ok(self.target_path)
    }

    /// Cancel download cleanly: flush buffered data, close file descriptors, and preserve staging file.
    pub async fn cancel(mut self) -> Result<PathBuf, StorageError> {
        let _ = self.flush().await;
        // Drop writer to release file handle
        self.writer = None;
        Ok(self.staging_path)
    }

    /// Discard download: close file handle and delete temporary staging file from disk.
    pub async fn discard(mut self) -> Result<(), StorageError> {
        self.writer = None;
        if self.staging_path.exists() {
            fs::remove_file(&self.staging_path)
                .await
                .map_err(|e| StorageError::Io {
                    path: self.staging_path.clone(),
                    source: e,
                })?;
        }
        Ok(())
    }
}

/// Compute standard `.fbstaging` path for a given target path.
/// Return the staging journal path for a target path.
pub fn journal_path_for(target_path: &Path) -> PathBuf {
    let mut journal_name = target_path
        .file_name()
        .map(|n| n.to_os_string())
        .unwrap_or_else(|| std::ffi::OsString::from("download"));
    journal_name.push(".fbjournal");
    target_path.with_file_name(journal_name)
}

pub fn staging_path_for(target_path: &Path) -> PathBuf {
    let mut os_str = target_path.as_os_str().to_os_string();
    os_str.push(".fbstaging");
    PathBuf::from(os_str)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};

    static TEST_COUNTER: AtomicUsize = AtomicUsize::new(0);

    fn test_dir(prefix: &str) -> (PathBuf, PathBuf) {
        let id = TEST_COUNTER.fetch_add(1, Ordering::SeqCst);
        let temp_dir = std::env::temp_dir().join(format!("{prefix}_{}_{}", std::process::id(), id));
        let target_file = temp_dir.join("test_file.bin");
        (temp_dir, target_file)
    }

    #[tokio::test]
    async fn test_staging_create_and_commit() {
        let (temp_dir, target_file) = test_dir("fb_test_commit");

        let mut staging = StagingFile::create(&target_file, Some(100)).await.unwrap();
        assert!(staging.staging_path().exists());
        assert!(!target_file.exists());

        staging.write_chunk(b"Hello, ").await.unwrap();
        staging.write_chunk(b"world!").await.unwrap();
        assert_eq!(staging.bytes_written(), 13);

        let committed = staging.commit().await.unwrap();
        assert_eq!(committed, target_file);
        assert!(target_file.exists());
        assert!(!staging_path_for(&target_file).exists());

        let contents = tokio::fs::read(&target_file).await.unwrap();
        assert_eq!(contents, b"Hello, world!");

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }

    #[tokio::test]
    async fn test_staging_commit_overwrites_existing_file() {
        let (temp_dir, target_file) = test_dir("fb_test_overwrite");

        // Pre-create target file with old content
        tokio::fs::create_dir_all(&temp_dir).await.unwrap();
        tokio::fs::write(&target_file, b"OLD PRE-EXISTING DATA")
            .await
            .unwrap();
        assert!(target_file.exists());

        let mut staging = StagingFile::create(&target_file, Some(50)).await.unwrap();
        staging.write_chunk(b"NEW OVERWRITTEN DATA").await.unwrap();

        let committed = staging.commit().await.unwrap();
        assert_eq!(committed, target_file);
        assert!(target_file.exists());

        let contents = tokio::fs::read(&target_file).await.unwrap();
        assert_eq!(contents, b"NEW OVERWRITTEN DATA");

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }

    #[tokio::test]
    async fn test_staging_commit_rejects_target_directory() {
        let (temp_dir, target_file) = test_dir("fb_test_dir_target");

        // Create target_file as a directory
        tokio::fs::create_dir_all(&target_file).await.unwrap();
        assert!(target_file.is_dir());

        let mut staging = StagingFile::create(&target_file, None).await.unwrap();
        staging.write_chunk(b"some data").await.unwrap();

        let res = staging.commit().await;
        assert!(res.is_err());
        assert!(target_file.is_dir(), "Target directory must remain intact");

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }

    #[tokio::test]
    async fn test_staging_cancel_preserves_staging() {
        let (temp_dir, target_file) = test_dir("fb_test_cancel");

        let mut staging = StagingFile::create(&target_file, None).await.unwrap();
        staging.write_chunk(b"partial bytes").await.unwrap();

        let preserved_staging = staging.cancel().await.unwrap();
        assert!(!target_file.exists());
        assert!(preserved_staging.exists());

        let contents = tokio::fs::read(&preserved_staging).await.unwrap();
        assert_eq!(contents, b"partial bytes");

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }

    #[tokio::test]
    async fn test_staging_discard_removes_file() {
        let (temp_dir, target_file) = test_dir("fb_test_discard");

        let mut staging = StagingFile::create(&target_file, None).await.unwrap();
        staging.write_chunk(b"to be discarded").await.unwrap();

        let staging_path = staging.staging_path().to_path_buf();
        assert!(staging_path.exists());

        staging.discard().await.unwrap();
        assert!(!staging_path.exists());
        assert!(!target_file.exists());

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }
    #[tokio::test]
    async fn test_staging_open_append() {
        let (temp_dir, target_file) = test_dir("fb_test_append");

        // Create staging file and write 5 bytes
        {
            let mut staging = StagingFile::create(&target_file, Some(10)).await.unwrap();
            staging.write_chunk(b"hello").await.unwrap();
            staging.flush_and_sync().await.unwrap();
            let _ = staging.cancel().await.unwrap();
        }

        // Resume with open_append and write remaining 5 bytes
        {
            let mut staging = StagingFile::open_append(&target_file, Some(10))
                .await
                .unwrap();
            assert_eq!(staging.bytes_written(), 5);
            staging.write_chunk(b"world").await.unwrap();
            assert_eq!(staging.bytes_written(), 10);
            staging.commit().await.unwrap();
        }

        let contents = tokio::fs::read(&target_file).await.unwrap();
        assert_eq!(contents, b"helloworld");

        let _ = tokio::fs::remove_dir_all(&temp_dir).await;
    }
}
