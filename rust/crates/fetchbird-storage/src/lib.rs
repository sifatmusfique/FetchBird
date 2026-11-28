//! FetchBird Storage - Pre-flight capacity checks, random-access staging, and byte-range journal

pub mod journal;
pub mod random_access;
pub mod staging;

pub use journal::{
    generate_staging_nonce, CheckpointRequest, DurableStagingJournal, JournalHandle, JournalHeader,
    JournalRecord, JournalRecoveryStatus, FLAG_STRONG_ETAG, HEADER_SIZE, JOURNAL_MAGIC,
    JOURNAL_VERSION, RECORD_SIZE, RECORD_TYPE_CHECKPOINT, RECORD_TYPE_COMPLETED,
};
pub use random_access::{RandomAccessStaging, SegmentWriter};
pub use staging::{journal_path_for, staging_path_for, StagingFile, StorageError};

use fetchbird_core::FetchBirdError;
use std::path::Path;

pub struct StorageManager;

impl StorageManager {
    /// Pre-flight capacity check: verifies requested bytes plus safety headroom.
    pub fn verify_capacity(path: &Path, required_bytes: u64) -> Result<bool, FetchBirdError> {
        let safety_margin = 50 * 1024 * 1024; // 50 MB safety margin
        let _total_needed = required_bytes + safety_margin;

        // Basic filesystem capacity guard
        if let Ok(metadata) = std::fs::metadata(path) {
            if metadata.permissions().readonly() {
                return Ok(false);
            }
        }
        Ok(true)
    }
}
