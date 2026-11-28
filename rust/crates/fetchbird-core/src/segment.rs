//! Byte-range segment assignment and checked partitioning.

use thiserror::Error;

/// Errors arising from invalid segment definitions or partitioning.
#[derive(Debug, Error, PartialEq, Eq)]
pub enum SegmentError {
    #[error("Invalid range: start offset {start} exceeds end offset {end}")]
    InvalidRange { start: u64, end: u64 },
    #[error("Arithmetic overflow during segment calculation")]
    Overflow,
}

/// Immutable assignment given to a range worker.
/// The worker owns exclusive write access to [start_offset, end_offset).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct SegmentAssignment {
    /// Zero-indexed first byte this worker may write (inclusive).
    pub start_offset: u64,
    /// First byte this worker may NOT write (exclusive).
    pub end_offset: u64,
    /// Worker identity for logging and telemetry.
    pub worker_id: u16,
}

impl SegmentAssignment {
    /// Create a new segment assignment, ensuring start <= end.
    pub fn new(start_offset: u64, end_offset: u64, worker_id: u16) -> Result<Self, SegmentError> {
        if start_offset > end_offset {
            return Err(SegmentError::InvalidRange {
                start: start_offset,
                end: end_offset,
            });
        }
        Ok(Self {
            start_offset,
            end_offset,
            worker_id,
        })
    }

    /// Length in bytes for this segment.
    pub fn length(&self) -> u64 {
        self.end_offset.saturating_sub(self.start_offset)
    }

    /// Returns true if this segment represents zero bytes.
    pub fn is_empty(&self) -> bool {
        self.start_offset == self.end_offset
    }

    /// Format standard HTTP Range header: `bytes=<start>-<end_inclusive>`.
    /// Returns None if the segment is empty.
    pub fn to_range_header(&self) -> Option<String> {
        if self.is_empty() {
            return None;
        }
        let end_inclusive = self.end_offset.checked_sub(1)?;
        Some(format!("bytes={}-{}", self.start_offset, end_inclusive))
    }

    /// Format HTTP Range header from a safe starting offset: `bytes=<from_offset>-<end_inclusive>`.
    /// Used for retrying incomplete segments from an explicitly known safe offset.
    pub fn to_range_header_from(&self, from_offset: u64) -> Option<String> {
        if from_offset < self.start_offset || from_offset >= self.end_offset {
            return None;
        }
        let end_inclusive = self.end_offset.checked_sub(1)?;
        Some(format!("bytes={}-{}", from_offset, end_inclusive))
    }
}

/// Partition `total_bytes` into at most `max_workers` disjoint half-open segments.
///
/// Properties guaranteed by checked arithmetic:
/// - Sum of all segment lengths == total_bytes (exact, no remainder lost).
/// - No segment overlaps with any other segment.
/// - Adjacent segments meet continuously without gaps.
/// - If total_bytes == 0 or max_workers == 0, returns an empty Vec.
/// - If total_bytes < max_workers, worker count is clamped to total_bytes.
pub fn partition_segments(total_bytes: u64, max_workers: u16) -> Vec<SegmentAssignment> {
    if total_bytes == 0 || max_workers == 0 {
        return Vec::new();
    }

    let n = (max_workers as u64).min(total_bytes);
    let base_size = total_bytes / n;
    let remainder = total_bytes % n;

    let mut segments = Vec::with_capacity(n as usize);
    let mut offset: u64 = 0;

    for i in 0..n {
        let extra = if i < remainder { 1 } else { 0 };
        let seg_len = match base_size.checked_add(extra) {
            Some(len) => len,
            None => return Vec::new(),
        };
        let end = match offset.checked_add(seg_len) {
            Some(e) => e,
            None => return Vec::new(),
        };

        segments.push(SegmentAssignment {
            start_offset: offset,
            end_offset: end,
            worker_id: i as u16,
        });

        offset = end;
    }

    segments
}

/// Strategy for executing a download.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransferStrategy {
    /// Single-stream sequential download worker.
    Sequential,
    /// Parallel range worker orchestrator with N concurrent workers.
    Parallel { worker_count: u16 },
}

/// Partition a set of disjoint half-open gaps [start, end) across worker_count workers.
///
/// Ensures all gaps are completely covered with no overlaps and no gaps omitted.
pub fn partition_gaps(gaps: &[(u64, u64)], worker_count: u16) -> Vec<SegmentAssignment> {
    if gaps.is_empty() || worker_count == 0 {
        return Vec::new();
    }
    let total_gap_bytes: u64 = gaps.iter().map(|&(s, e)| e.saturating_sub(s)).sum();
    if total_gap_bytes == 0 {
        return Vec::new();
    }

    let workers = (worker_count as u64).min(total_gap_bytes).max(1);
    let base_chunk = total_gap_bytes / workers;
    let remainder = total_gap_bytes % workers;

    let mut assignments = Vec::new();
    let mut current_worker: u16 = 0;
    let mut current_worker_target = base_chunk
        + if (current_worker as u64) < remainder {
            1
        } else {
            0
        };
    let mut current_worker_accum: u64 = 0;

    for &(gap_start, gap_end) in gaps {
        let mut cur_offset = gap_start;
        while cur_offset < gap_end {
            let needed_for_worker = current_worker_target.saturating_sub(current_worker_accum);
            let available_in_gap = gap_end.saturating_sub(cur_offset);

            if needed_for_worker == 0 && (current_worker as u64) + 1 < workers {
                current_worker += 1;
                current_worker_target = base_chunk
                    + if (current_worker as u64) < remainder {
                        1
                    } else {
                        0
                    };
                current_worker_accum = 0;
                continue;
            }

            let slice_len = if (current_worker as u64) + 1 >= workers {
                available_in_gap
            } else {
                available_in_gap.min(needed_for_worker.max(1))
            };

            let seg_end = cur_offset + slice_len;
            if let Ok(seg) = SegmentAssignment::new(cur_offset, seg_end, current_worker) {
                assignments.push(seg);
            }
            cur_offset = seg_end;
            current_worker_accum = current_worker_accum.saturating_add(slice_len);

            if current_worker_accum >= current_worker_target
                && (current_worker as u64) + 1 < workers
            {
                current_worker += 1;
                current_worker_target = base_chunk
                    + if (current_worker as u64) < remainder {
                        1
                    } else {
                        0
                    };
                current_worker_accum = 0;
            }
        }
    }

    assignments
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_partition_zero_bytes() {
        let segs = partition_segments(0, 4);
        assert!(segs.is_empty());
    }

    #[test]
    fn test_partition_zero_workers() {
        let segs = partition_segments(1000, 0);
        assert!(segs.is_empty());
    }

    #[test]
    fn test_partition_single_byte() {
        let segs = partition_segments(1, 8);
        assert_eq!(segs.len(), 1);
        assert_eq!(segs[0].start_offset, 0);
        assert_eq!(segs[0].end_offset, 1);
        assert_eq!(segs[0].length(), 1);
        assert_eq!(segs[0].to_range_header().unwrap(), "bytes=0-0");
    }

    #[test]
    fn test_partition_exact_division() {
        let segs = partition_segments(1000, 4);
        assert_eq!(segs.len(), 4);
        assert_eq!(
            segs[0],
            SegmentAssignment {
                start_offset: 0,
                end_offset: 250,
                worker_id: 0
            }
        );
        assert_eq!(
            segs[1],
            SegmentAssignment {
                start_offset: 250,
                end_offset: 500,
                worker_id: 1
            }
        );
        assert_eq!(
            segs[2],
            SegmentAssignment {
                start_offset: 500,
                end_offset: 750,
                worker_id: 2
            }
        );
        assert_eq!(
            segs[3],
            SegmentAssignment {
                start_offset: 750,
                end_offset: 1000,
                worker_id: 3
            }
        );

        let sum: u64 = segs.iter().map(|s| s.length()).sum();
        assert_eq!(sum, 1000);
    }

    #[test]
    fn test_partition_remainder_distribution() {
        let segs = partition_segments(1003, 4);
        assert_eq!(segs.len(), 4);
        // Remainder 3 distributed to workers 0, 1, 2 (+1 each: 251), worker 3 gets base (250)
        assert_eq!(segs[0].length(), 251);
        assert_eq!(segs[1].length(), 251);
        assert_eq!(segs[2].length(), 251);
        assert_eq!(segs[3].length(), 250);

        let sum: u64 = segs.iter().map(|s| s.length()).sum();
        assert_eq!(sum, 1003);
    }

    #[test]
    fn test_partition_workers_exceed_bytes() {
        let segs = partition_segments(3, 16);
        assert_eq!(segs.len(), 3);
        assert_eq!(
            segs[0],
            SegmentAssignment {
                start_offset: 0,
                end_offset: 1,
                worker_id: 0
            }
        );
        assert_eq!(
            segs[1],
            SegmentAssignment {
                start_offset: 1,
                end_offset: 2,
                worker_id: 1
            }
        );
        assert_eq!(
            segs[2],
            SegmentAssignment {
                start_offset: 2,
                end_offset: 3,
                worker_id: 2
            }
        );
    }

    #[test]
    fn test_partition_coverage_and_disjointness() {
        for (size, workers) in [(10, 3), (100, 7), (1024 * 1024, 4), (1234567, 16)] {
            let segs = partition_segments(size, workers);
            assert_eq!(segs.len(), (workers as u64).min(size) as usize);

            let mut prev_end = 0;
            for seg in &segs {
                assert_eq!(seg.start_offset, prev_end, "Gaps or overlaps detected");
                assert!(seg.end_offset > seg.start_offset, "Empty segment generated");
                prev_end = seg.end_offset;
            }
            assert_eq!(prev_end, size, "Total coverage mismatch");
        }
    }

    #[test]
    fn test_segment_assignment_range_headers() {
        let seg = SegmentAssignment::new(100, 200, 1).unwrap();
        assert_eq!(seg.length(), 100);
        assert_eq!(seg.to_range_header().unwrap(), "bytes=100-199");
        assert_eq!(seg.to_range_header_from(150).unwrap(), "bytes=150-199");
        assert_eq!(seg.to_range_header_from(100).unwrap(), "bytes=100-199");
        assert!(seg.to_range_header_from(99).is_none());
        assert!(seg.to_range_header_from(200).is_none());
    }

    #[test]
    fn test_partition_gaps_coverage() {
        let gaps = vec![(10, 30), (70, 90)];
        let assignments = partition_gaps(&gaps, 2);
        assert_eq!(assignments.len(), 2);
        assert_eq!(assignments[0].start_offset, 10);
        assert_eq!(assignments[0].end_offset, 30);
        assert_eq!(assignments[0].worker_id, 0);

        assert_eq!(assignments[1].start_offset, 70);
        assert_eq!(assignments[1].end_offset, 90);
        assert_eq!(assignments[1].worker_id, 1);

        // Partition 1 large gap across 4 workers
        let single_gap = vec![(0, 100)];
        let p_gaps = partition_gaps(&single_gap, 4);
        let p_segs = partition_segments(100, 4);
        assert_eq!(p_gaps.len(), p_segs.len());
        for (g, s) in p_gaps.iter().zip(p_segs.iter()) {
            assert_eq!(g.start_offset, s.start_offset);
            assert_eq!(g.end_offset, s.end_offset);
            assert_eq!(g.worker_id, s.worker_id);
        }
    }
}
