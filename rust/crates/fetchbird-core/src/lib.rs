//! FetchBird Core Engine - State Machine, Models, and Task Definitions

pub mod interval;
pub mod segment;

pub use interval::IntervalSet;
pub use segment::{
    partition_gaps, partition_segments, SegmentAssignment, SegmentError, TransferStrategy,
};

use thiserror::Error;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DownloadState {
    Draft,
    Probing,
    Queued,
    Running,
    Pausing,
    Paused,
    Verifying,
    Committing,
    Completed,
    Failed,
    Canceled,
}

#[derive(Debug, Clone)]
pub struct TaskSpec {
    pub id: String,
    pub url: String,
    pub display_name: String,
    pub destination_uri: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ByteRange {
    pub start: u64,
    pub end: u64,
}

#[derive(Error, Debug)]
pub enum FetchBirdError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("Protocol error: {0}")]
    Protocol(String),
    #[error("Insufficient storage space")]
    InsufficientStorage,
    #[error("Remote resource changed during transfer")]
    EntityChanged,
}
