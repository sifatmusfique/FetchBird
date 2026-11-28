//! Durable Staging Journal (.fbjournal) for crash-consistent range recovery.
//!
//! Implements FB-006: Versioned binary layout, strict durability barrier (data before metadata),
//! group-commit coordinator actor, torn tail truncation, entity verification, and IntervalSet recovery.

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::fs::{self, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt, SeekFrom};
use tokio::sync::{mpsc, oneshot};
use tracing::{debug, warn};

use crate::staging::{journal_path_for, StorageError};
use fetchbird_core::IntervalSet;

/// Magic bytes identifying a FetchBird Staging Journal v1 file.
pub const JOURNAL_MAGIC: &[u8; 8] = b"FBJOURN1";

/// Current binary journal format version.
pub const JOURNAL_VERSION: u16 = 1;

/// Exact header size in bytes.
pub const HEADER_SIZE: usize = 256;

/// Exact checkpoint record size in bytes.
pub const RECORD_SIZE: usize = 40;

/// Record type: Byte range checkpoint.
pub const RECORD_TYPE_CHECKPOINT: u16 = 0x0001;

/// Record type: Download fully completed.
pub const RECORD_TYPE_COMPLETED: u16 = 0x0002;

/// Header flag: Strong ETag is present and verified.
pub const FLAG_STRONG_ETAG: u32 = 0x00000001;

static NONCE_COUNTER: AtomicU64 = AtomicU64::new(1);

/// Generate a unique 64-bit staging nonce to bind a staging file to its journal.
pub fn generate_staging_nonce() -> u64 {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0);
    let count = NONCE_COUNTER.fetch_add(1, Ordering::Relaxed);
    nanos ^ count.rotate_left(32) ^ 0x517cc1b727220a95
}

/// In-memory representation of the 256-byte journal header.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JournalHeader {
    pub version: u16,
    pub flags: u32,
    pub task_id: [u8; 16],
    pub staging_nonce: u64,
    pub total_size: u64,
    pub created_at: u64,
    pub strong_etag: Option<String>,
}

impl JournalHeader {
    /// Serialize header to an exact 256-byte array with CRC32.
    pub fn serialize(&self) -> [u8; HEADER_SIZE] {
        let mut buf = [0u8; HEADER_SIZE];
        buf[0..8].copy_from_slice(JOURNAL_MAGIC);
        buf[8..10].copy_from_slice(&self.version.to_le_bytes());
        buf[10..12].copy_from_slice(&(HEADER_SIZE as u16).to_le_bytes());
        buf[12..16].copy_from_slice(&self.flags.to_le_bytes());
        buf[16..32].copy_from_slice(&self.task_id);
        buf[32..40].copy_from_slice(&self.staging_nonce.to_le_bytes());
        buf[40..48].copy_from_slice(&self.total_size.to_le_bytes());
        buf[48..56].copy_from_slice(&self.created_at.to_le_bytes());

        if let Some(ref etag) = self.strong_etag {
            let etag_bytes = etag.as_bytes();
            let len = etag_bytes.len().min(64);
            buf[56] = len as u8;
            buf[57..57 + len].copy_from_slice(&etag_bytes[..len]);
        } else {
            buf[56] = 0;
        }

        let mut hasher = crc32fast::Hasher::new();
        hasher.update(&buf[0..121]);
        let crc = hasher.finalize();
        buf[121..125].copy_from_slice(&crc.to_le_bytes());

        buf
    }

    /// Deserialize and validate a 256-byte header.
    pub fn deserialize(buf: &[u8; HEADER_SIZE]) -> Result<Self, StorageError> {
        if &buf[0..8] != JOURNAL_MAGIC {
            return Err(StorageError::JournalCorrupt {
                reason: "Invalid magic bytes in journal header".to_string(),
            });
        }

        let version = u16::from_le_bytes(buf[8..10].try_into().unwrap());
        if version != JOURNAL_VERSION {
            return Err(StorageError::JournalCorrupt {
                reason: format!("Unsupported journal version: {version}"),
            });
        }

        let header_size = u16::from_le_bytes(buf[10..12].try_into().unwrap()) as usize;
        if header_size != HEADER_SIZE {
            return Err(StorageError::JournalCorrupt {
                reason: format!("Mismatched header size: {header_size}"),
            });
        }

        let expected_crc = u32::from_le_bytes(buf[121..125].try_into().unwrap());
        let mut hasher = crc32fast::Hasher::new();
        hasher.update(&buf[0..121]);
        if hasher.finalize() != expected_crc {
            return Err(StorageError::JournalCorrupt {
                reason: "Journal header CRC32 checksum mismatch".to_string(),
            });
        }

        let flags = u32::from_le_bytes(buf[12..16].try_into().unwrap());
        let mut task_id = [0u8; 16];
        task_id.copy_from_slice(&buf[16..32]);
        let staging_nonce = u64::from_le_bytes(buf[32..40].try_into().unwrap());
        let total_size = u64::from_le_bytes(buf[40..48].try_into().unwrap());
        let created_at = u64::from_le_bytes(buf[48..56].try_into().unwrap());

        let etag_len = buf[56] as usize;
        let strong_etag = if etag_len > 0 && etag_len <= 64 {
            std::str::from_utf8(&buf[57..57 + etag_len])
                .ok()
                .map(|s| s.to_string())
        } else {
            None
        };

        Ok(Self {
            version,
            flags,
            task_id,
            staging_nonce,
            total_size,
            created_at,
            strong_etag,
        })
    }
}

/// In-memory representation of a 40-byte journal record.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JournalRecord {
    pub record_type: u16,
    pub worker_id: u16,
    pub seq: u32,
    pub staging_nonce: u64,
    pub start_offset: u64,
    pub end_offset: u64,
}

impl JournalRecord {
    /// Serialize record to an exact 40-byte array with CRC32.
    pub fn serialize(&self) -> [u8; RECORD_SIZE] {
        let mut buf = [0u8; RECORD_SIZE];
        buf[0..2].copy_from_slice(&self.record_type.to_le_bytes());
        buf[2..4].copy_from_slice(&self.worker_id.to_le_bytes());
        buf[4..8].copy_from_slice(&self.seq.to_le_bytes());
        buf[8..16].copy_from_slice(&self.staging_nonce.to_le_bytes());
        buf[16..24].copy_from_slice(&self.start_offset.to_le_bytes());
        buf[24..32].copy_from_slice(&self.end_offset.to_le_bytes());
        buf[32..36].copy_from_slice(&0u32.to_le_bytes()); // reserved

        let mut hasher = crc32fast::Hasher::new();
        hasher.update(&buf[0..36]);
        let crc = hasher.finalize();
        buf[36..40].copy_from_slice(&crc.to_le_bytes());

        buf
    }

    /// Deserialize and validate a 40-byte record.
    pub fn deserialize(buf: &[u8; RECORD_SIZE], offset: u64) -> Result<Self, StorageError> {
        let expected_crc = u32::from_le_bytes(buf[36..40].try_into().unwrap());
        let mut hasher = crc32fast::Hasher::new();
        hasher.update(&buf[0..36]);
        if hasher.finalize() != expected_crc {
            return Err(StorageError::JournalRecordCorrupt {
                offset,
                reason: "Record CRC32 checksum mismatch".to_string(),
            });
        }

        let record_type = u16::from_le_bytes(buf[0..2].try_into().unwrap());
        let worker_id = u16::from_le_bytes(buf[2..4].try_into().unwrap());
        let seq = u32::from_le_bytes(buf[4..8].try_into().unwrap());
        let staging_nonce = u64::from_le_bytes(buf[8..16].try_into().unwrap());
        let start_offset = u64::from_le_bytes(buf[16..24].try_into().unwrap());
        let end_offset = u64::from_le_bytes(buf[24..32].try_into().unwrap());

        Ok(Self {
            record_type,
            worker_id,
            seq,
            staging_nonce,
            start_offset,
            end_offset,
        })
    }
}

/// Status returned by inspecting on-disk staging and journal.
#[derive(Debug, PartialEq, Eq)]
pub enum JournalRecoveryStatus {
    /// 100% of bytes are durable on disk. Ready for immediate commit.
    Completed { total_size: u64, staging_nonce: u64 },
    /// Valid partial transfer. Safe to resume missing intervals.
    Recoverable {
        total_size: u64,
        completed_intervals: IntervalSet,
        staging_nonce: u64,
        next_seq: u32,
    },
    /// Journal or staging file is corrupt, mismatched, or invalid. Must restart from byte 0.
    Corrupt { reason: String },
}

/// Request sent to the JournalCoordinator actor to record a durable checkpoint.
#[derive(Debug)]
pub struct CheckpointRequest {
    pub worker_id: u16,
    pub start_offset: u64,
    pub end_offset: u64,
    pub ack_tx: oneshot::Sender<Result<(), StorageError>>,
}

/// Cloneable handle for sending checkpoint requests to the coordinator.
#[derive(Clone)]
pub struct JournalHandle {
    tx: mpsc::Sender<CheckpointRequest>,
}

impl JournalHandle {
    /// Record an interval as durable and await physical journal synchronization.
    pub async fn record_checkpoint(
        &self,
        worker_id: u16,
        start_offset: u64,
        end_offset: u64,
    ) -> Result<(), StorageError> {
        let (ack_tx, ack_rx) = oneshot::channel();
        self.tx
            .send(CheckpointRequest {
                worker_id,
                start_offset,
                end_offset,
                ack_tx,
            })
            .await
            .map_err(|_| StorageError::Io {
                path: PathBuf::from("journal_actor"),
                source: std::io::Error::new(
                    std::io::ErrorKind::BrokenPipe,
                    "Journal coordinator actor shut down",
                ),
            })?;

        ack_rx.await.map_err(|_| StorageError::Io {
            path: PathBuf::from("journal_actor"),
            source: std::io::Error::new(
                std::io::ErrorKind::ConnectionAborted,
                "Journal coordinator dropped response channel",
            ),
        })?
    }
}

/// High-level Durable Staging Journal manager.
pub struct DurableStagingJournal {
    journal_path: PathBuf,
    staging_path: PathBuf,
    header: JournalHeader,
    next_seq: u32,
}

impl DurableStagingJournal {
    /// Create and initialize a new journal file on disk.
    pub async fn create(
        target_path: &Path,
        task_id: [u8; 16],
        staging_nonce: u64,
        total_size: u64,
        strong_etag: Option<&str>,
    ) -> Result<Self, StorageError> {
        let journal_path = journal_path_for(target_path);
        let staging_path = crate::staging_path_for(target_path);

        let mut flags = 0u32;
        if strong_etag.is_some() {
            flags |= FLAG_STRONG_ETAG;
        }

        let now_millis = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);

        let header = JournalHeader {
            version: JOURNAL_VERSION,
            flags,
            task_id,
            staging_nonce,
            total_size,
            created_at: now_millis,
            strong_etag: strong_etag.map(|s| s.to_string()),
        };

        let header_bytes = header.serialize();

        let mut file = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(true)
            .open(&journal_path)
            .await
            .map_err(|e| StorageError::Io {
                path: journal_path.clone(),
                source: e,
            })?;

        file.write_all(&header_bytes)
            .await
            .map_err(|e| StorageError::Io {
                path: journal_path.clone(),
                source: e,
            })?;

        file.sync_all().await.map_err(|e| StorageError::Io {
            path: journal_path.clone(),
            source: e,
        })?;

        Ok(Self {
            journal_path,
            staging_path,
            header,
            next_seq: 1,
        })
    }

    /// Recover and validate existing journal and staging files.
    pub async fn recover(
        target_path: &Path,
        expected_total_size: u64,
        expected_strong_etag: Option<&str>,
    ) -> Result<JournalRecoveryStatus, StorageError> {
        let journal_path = journal_path_for(target_path);
        let staging_path = crate::staging_path_for(target_path);

        if !journal_path.exists() || !staging_path.exists() {
            return Ok(JournalRecoveryStatus::Corrupt {
                reason: "Journal or staging file does not exist".to_string(),
            });
        }

        // Verify staging file physical size
        let staging_meta = match fs::metadata(&staging_path).await {
            Ok(m) => m,
            Err(e) => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!("Failed to read staging metadata: {e}"),
                });
            }
        };

        if staging_meta.len() != expected_total_size {
            return Ok(JournalRecoveryStatus::Corrupt {
                reason: format!(
                    "Staging file size mismatch: physical size {}, expected {}",
                    staging_meta.len(),
                    expected_total_size
                ),
            });
        }

        // Read and parse header
        let mut file = match OpenOptions::new()
            .read(true)
            .write(true)
            .open(&journal_path)
            .await
        {
            Ok(f) => f,
            Err(e) => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!("Failed to open journal file: {e}"),
                });
            }
        };

        let file_len = match file.metadata().await {
            Ok(m) => m.len(),
            Err(e) => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!("Failed to read journal file length: {e}"),
                });
            }
        };

        if file_len < HEADER_SIZE as u64 {
            return Ok(JournalRecoveryStatus::Corrupt {
                reason: "Journal file smaller than 256-byte header".to_string(),
            });
        }

        let mut header_buf = [0u8; HEADER_SIZE];
        if let Err(e) = file.read_exact(&mut header_buf).await {
            return Ok(JournalRecoveryStatus::Corrupt {
                reason: format!("Failed to read journal header: {e}"),
            });
        }

        let header = match JournalHeader::deserialize(&header_buf) {
            Ok(h) => h,
            Err(e) => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!("Header deserialization error: {e}"),
                });
            }
        };

        // Entity identity verification
        if header.total_size != expected_total_size {
            return Ok(JournalRecoveryStatus::Corrupt {
                reason: format!(
                    "Total size mismatch: journal has {}, probe reported {}",
                    header.total_size, expected_total_size
                ),
            });
        }

        match (header.strong_etag.as_deref(), expected_strong_etag) {
            (Some(j_etag), Some(e_etag)) if j_etag != e_etag => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!(
                        "Strong ETag changed: journal has '{j_etag}', probe reported '{e_etag}'"
                    ),
                });
            }
            (None, Some(e_etag)) => {
                return Ok(JournalRecoveryStatus::Corrupt {
                    reason: format!("Journal has no ETag but probe reported '{e_etag}'"),
                });
            }
            _ => {}
        }

        // Replay records
        let mut completed_intervals = IntervalSet::new();
        let mut expected_seq = 1u32;
        let mut is_completed = false;
        let mut valid_file_pos = HEADER_SIZE as u64;

        let mut record_buf = [0u8; RECORD_SIZE];
        loop {
            match file.read_exact(&mut record_buf).await {
                Ok(_) => match JournalRecord::deserialize(&record_buf, valid_file_pos) {
                    Ok(rec) => {
                        if rec.staging_nonce != header.staging_nonce {
                            warn!(
                                    "Journal record at offset {} has mismatched staging nonce. Halting replay.",
                                    valid_file_pos
                                );
                            break;
                        }
                        if rec.seq != expected_seq {
                            warn!(
                                    "Journal record at offset {} has out-of-order sequence (expected {}, got {}). Halting replay.",
                                    valid_file_pos, expected_seq, rec.seq
                                );
                            break;
                        }

                        if rec.record_type == RECORD_TYPE_CHECKPOINT {
                            if rec.start_offset < rec.end_offset
                                && rec.end_offset <= header.total_size
                            {
                                completed_intervals.insert(rec.start_offset, rec.end_offset);
                            } else {
                                warn!(
                                        "Journal record at offset {} has invalid range [{}, {}). Halting replay.",
                                        valid_file_pos, rec.start_offset, rec.end_offset
                                    );
                                break;
                            }
                        } else if rec.record_type == RECORD_TYPE_COMPLETED {
                            is_completed = true;
                        }

                        expected_seq += 1;
                        valid_file_pos += RECORD_SIZE as u64;
                    }
                    Err(e) => {
                        warn!(
                                "Corrupted journal record at offset {}: {}. Truncating tail to valid prefix.",
                                valid_file_pos, e
                            );
                        break;
                    }
                },
                Err(e) if e.kind() == std::io::ErrorKind::UnexpectedEof => {
                    // Clean EOF or partial record at tail
                    break;
                }
                Err(e) => {
                    warn!(
                        "Error reading journal record at offset {}: {}",
                        valid_file_pos, e
                    );
                    break;
                }
            }
        }

        // Truncate any torn tail to the last known valid record boundary
        if valid_file_pos < file_len {
            debug!(
                "Truncating journal '{}' from {} to {} bytes",
                journal_path.display(),
                file_len,
                valid_file_pos
            );
            let _ = file.set_len(valid_file_pos).await;
            let _ = file.sync_all().await;
        }

        if is_completed || completed_intervals.is_complete(header.total_size) {
            Ok(JournalRecoveryStatus::Completed {
                total_size: header.total_size,
                staging_nonce: header.staging_nonce,
            })
        } else {
            Ok(JournalRecoveryStatus::Recoverable {
                total_size: header.total_size,
                completed_intervals,
                staging_nonce: header.staging_nonce,
                next_seq: expected_seq,
            })
        }
    }

    /// Return reference to header.
    pub fn header(&self) -> &JournalHeader {
        &self.header
    }

    /// Return journal file path.
    /// Return staging file path.
    pub fn staging_path(&self) -> &Path {
        &self.staging_path
    }

    pub fn journal_path(&self) -> &Path {
        &self.journal_path
    }

    /// Spawn group-commit actor to handle concurrent worker checkpoints.
    pub fn start_coordinator(
        self,
        _batch_delay: Duration,
    ) -> (
        JournalHandle,
        tokio::task::JoinHandle<Result<(), StorageError>>,
    ) {
        let (tx, mut rx) = mpsc::channel::<CheckpointRequest>(64);
        let journal_path = self.journal_path.clone();
        let staging_nonce = self.header.staging_nonce;
        let mut next_seq = self.next_seq;

        let handle = tokio::spawn(async move {
            let mut file = OpenOptions::new()
                .read(true)
                .write(true)
                .open(&journal_path)
                .await
                .map_err(|e| StorageError::Io {
                    path: journal_path.clone(),
                    source: e,
                })?;

            file.seek(SeekFrom::End(0))
                .await
                .map_err(|e| StorageError::Io {
                    path: journal_path.clone(),
                    source: e,
                })?;

            while let Some(first_req) = rx.recv().await {
                let mut batch = vec![first_req];

                // Drain pending requests up to batch limit of 32
                while batch.len() < 32 {
                    match rx.try_recv() {
                        Ok(req) => batch.push(req),
                        Err(_) => break,
                    }
                }

                let mut buffer = Vec::with_capacity(batch.len() * RECORD_SIZE);
                for req in &batch {
                    let record = JournalRecord {
                        record_type: RECORD_TYPE_CHECKPOINT,
                        worker_id: req.worker_id,
                        seq: next_seq,
                        staging_nonce,
                        start_offset: req.start_offset,
                        end_offset: req.end_offset,
                    };
                    buffer.extend_from_slice(&record.serialize());
                    next_seq += 1;
                }

                let write_res = match file.write_all(&buffer).await {
                    Ok(_) => file.sync_data().await.map_err(|e| StorageError::Io {
                        path: journal_path.clone(),
                        source: e,
                    }),
                    Err(e) => Err(StorageError::Io {
                        path: journal_path.clone(),
                        source: e,
                    }),
                };

                for req in batch {
                    let _ = req
                        .ack_tx
                        .send(write_res.as_ref().map(|_| ()).map_err(|e| match e {
                            StorageError::Io { path, source } => StorageError::Io {
                                path: path.clone(),
                                source: std::io::Error::new(source.kind(), source.to_string()),
                            },
                            other => StorageError::JournalCorrupt {
                                reason: other.to_string(),
                            },
                        }));
                }
            }

            file.sync_all().await.map_err(|e| StorageError::Io {
                path: journal_path.clone(),
                source: e,
            })?;

            Ok(())
        });

        (JournalHandle { tx }, handle)
    }

    /// Append RECORD_TYPE_COMPLETED and synchronize file.
    pub async fn mark_completed(&mut self) -> Result<(), StorageError> {
        let mut file = OpenOptions::new()
            .write(true)
            .open(&self.journal_path)
            .await
            .map_err(|e| StorageError::Io {
                path: self.journal_path.clone(),
                source: e,
            })?;

        file.seek(SeekFrom::End(0))
            .await
            .map_err(|e| StorageError::Io {
                path: self.journal_path.clone(),
                source: e,
            })?;

        let record = JournalRecord {
            record_type: RECORD_TYPE_COMPLETED,
            worker_id: 0,
            seq: self.next_seq,
            staging_nonce: self.header.staging_nonce,
            start_offset: self.header.total_size,
            end_offset: self.header.total_size,
        };
        self.next_seq += 1;

        file.write_all(&record.serialize())
            .await
            .map_err(|e| StorageError::Io {
                path: self.journal_path.clone(),
                source: e,
            })?;

        file.sync_all().await.map_err(|e| StorageError::Io {
            path: self.journal_path.clone(),
            source: e,
        })?;

        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_journal_header_serialization_and_crc() {
        let header = JournalHeader {
            version: JOURNAL_VERSION,
            flags: FLAG_STRONG_ETAG,
            task_id: [1; 16],
            staging_nonce: 0x1234567890ABCDEF,
            total_size: 1048576,
            created_at: 1700000000000,
            strong_etag: Some("etag-12345".to_string()),
        };

        let bytes = header.serialize();
        assert_eq!(bytes.len(), HEADER_SIZE);

        let parsed = JournalHeader::deserialize(&bytes).unwrap();
        assert_eq!(header, parsed);

        // Mutate single bit in header -> CRC failure
        let mut corrupt_bytes = bytes;
        corrupt_bytes[20] ^= 0x01;
        let err = JournalHeader::deserialize(&corrupt_bytes).unwrap_err();
        match err {
            StorageError::JournalCorrupt { reason } => {
                assert!(reason.contains("CRC32"));
            }
            other => panic!("Expected JournalCorrupt, got: {other:?}"),
        }
    }

    #[test]
    fn test_journal_record_serialization_and_crc() {
        let record = JournalRecord {
            record_type: RECORD_TYPE_CHECKPOINT,
            worker_id: 2,
            seq: 42,
            staging_nonce: 0x9988776655443322,
            start_offset: 1024,
            end_offset: 2048,
        };

        let bytes = record.serialize();
        assert_eq!(bytes.len(), RECORD_SIZE);

        let parsed = JournalRecord::deserialize(&bytes, 256).unwrap();
        assert_eq!(record, parsed);

        // Mutate bit in record -> CRC failure
        let mut corrupt_bytes = bytes;
        corrupt_bytes[10] ^= 0x01;
        let err = JournalRecord::deserialize(&corrupt_bytes, 256).unwrap_err();
        match err {
            StorageError::JournalRecordCorrupt { offset, reason } => {
                assert_eq!(offset, 256);
                assert!(reason.contains("CRC32"));
            }
            other => panic!("Expected JournalRecordCorrupt, got: {other:?}"),
        }
    }
}
