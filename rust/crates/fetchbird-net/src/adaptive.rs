//! Dynamic range reallocation and throughput-aware worker scheduler.
//!
//! Implements FB-012: Adaptive scheduling, straggler mitigation via dynamic work-stealing,
//! throughput-aware worker count calculation, and coordination across segmented parallel workers.

use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::time::Instant;

use fetchbird_core::SegmentAssignment;

use crate::parallel::ConcurrencyLimits;

/// Configuration governing the adaptive scheduler.
#[derive(Debug, Clone)]
pub struct AdaptiveConfig {
    /// Enable dynamic straggler reallocation and work stealing. Default: true.
    pub enabled: bool,
    /// Minimum remaining uncommitted bytes in a segment to permit splitting. Default: 256 KiB.
    pub min_split_bytes: u64,
    /// Speed ratio threshold relative to cluster average below which a worker is a straggler. Default: 0.35.
    pub straggler_speed_ratio: f64,
    /// Polling and evaluation interval for scheduler supervisor ticks. Default: 200ms.
    pub evaluation_interval: Duration,
    /// Warm-up period before evaluating straggler status. Default: 1s.
    pub warmup_duration: Duration,
    /// Maximum splits permitted for any segment branch. Default: 4.
    pub max_splits_per_segment: usize,
    /// Enable dynamic worker count scaling based on size and RTT. Default: true.
    pub dynamic_worker_scaling: bool,
}

impl Default for AdaptiveConfig {
    fn default() -> Self {
        Self {
            enabled: true,
            min_split_bytes: 256 * 1024,
            straggler_speed_ratio: 0.35,
            evaluation_interval: Duration::from_millis(200),
            warmup_duration: Duration::from_secs(1),
            max_splits_per_segment: 4,
            dynamic_worker_scaling: true,
        }
    }
}

impl AdaptiveConfig {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_enabled(mut self, enabled: bool) -> Self {
        self.enabled = enabled;
        self
    }

    pub fn with_min_split_bytes(mut self, bytes: u64) -> Self {
        self.min_split_bytes = bytes.max(64 * 1024);
        self
    }

    pub fn with_straggler_speed_ratio(mut self, ratio: f64) -> Self {
        self.straggler_speed_ratio = ratio.clamp(0.05, 0.95);
        self
    }

    pub fn with_evaluation_interval(mut self, interval: Duration) -> Self {
        self.evaluation_interval = interval.max(Duration::from_millis(50));
        self
    }

    pub fn with_warmup_duration(mut self, duration: Duration) -> Self {
        self.warmup_duration = duration;
        self
    }

    pub fn with_max_splits_per_segment(mut self, max: usize) -> Self {
        self.max_splits_per_segment = max.max(1);
        self
    }

    pub fn with_dynamic_worker_scaling(mut self, enabled: bool) -> Self {
        self.dynamic_worker_scaling = enabled;
        self
    }
}

/// Dynamically calculate optimal worker count based on total entity size,
/// measured round-trip time (RTT), and concurrency limits.
pub fn calculate_adaptive_worker_count(
    total_size: u64,
    rtt: Option<Duration>,
    limits: &ConcurrencyLimits,
) -> u16 {
    let max_workers = limits.max_workers_per_task.clamp(1, 16);
    let min_seg = limits.min_segment_bytes.max(1);

    if total_size < min_seg.saturating_mul(2) {
        return 1;
    }

    let size_based_workers =
        ((total_size / min_seg).min(max_workers as u64) as u16).clamp(1, max_workers);

    let rtt_adjusted = match rtt {
        Some(d) if d >= Duration::from_millis(80) => (size_based_workers + 2).min(max_workers),
        Some(d) if d <= Duration::from_millis(5) => size_based_workers.min(4),
        _ => size_based_workers,
    };

    rtt_adjusted.clamp(1, max_workers)
}

/// Live metrics tracked for an active range worker.
#[derive(Debug)]
pub struct ActiveWorkerMetrics {
    pub worker_id: u16,
    pub segment_id: usize,
    pub original_start: u64,
    pub target_end: Arc<AtomicU64>,
    pub current_cursor: Arc<AtomicU64>,
    pub bytes_written: Arc<AtomicU64>,
    pub start_time: Instant,
    pub split_count: Arc<AtomicUsize>,
    pub is_finished: Arc<AtomicBool>,
}

impl ActiveWorkerMetrics {
    /// Create new metrics tracker for an initial segment assignment.
    pub fn new(worker_id: u16, segment_id: usize, start_offset: u64, end_offset: u64) -> Self {
        Self {
            worker_id,
            segment_id,
            original_start: start_offset,
            target_end: Arc::new(AtomicU64::new(end_offset)),
            current_cursor: Arc::new(AtomicU64::new(start_offset)),
            bytes_written: Arc::new(AtomicU64::new(0)),
            start_time: Instant::now(),
            split_count: Arc::new(AtomicUsize::new(0)),
            is_finished: Arc::new(AtomicBool::new(false)),
        }
    }

    /// Remaining uncompleted bytes for this worker.
    pub fn remaining_bytes(&self) -> u64 {
        let target = self.target_end.load(Ordering::SeqCst);
        let cursor = self.current_cursor.load(Ordering::SeqCst);
        target.saturating_sub(cursor)
    }

    /// Moving average speed in bytes per second since start.
    pub fn current_speed_bps(&self) -> f64 {
        let elapsed = self.start_time.elapsed().as_secs_f64();
        if elapsed < 0.05 {
            return 0.0;
        }
        let bytes = self.bytes_written.load(Ordering::Relaxed) as f64;
        bytes / elapsed
    }

    /// Mark this worker as completed.
    pub fn mark_finished(&self) {
        self.is_finished.store(true, Ordering::SeqCst);
    }
}

/// Result of an adaptive range split.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SplitResult {
    /// ID of the worker whose range was shortened.
    pub original_worker_id: u16,
    /// New shortened end offset for original worker.
    pub new_original_end: u64,
    /// Reassigned segment assignment for the newly spawned worker.
    pub stolen_assignment: SegmentAssignment,
}

/// Range reallocation engine for straggler mitigation.
pub struct RangeReallocator;

impl RangeReallocator {
    /// Attempt to split an individual worker if eligible.
    pub fn try_split_worker(
        worker: &ActiveWorkerMetrics,
        new_worker_id: u16,
        config: &AdaptiveConfig,
    ) -> Option<SplitResult> {
        if !config.enabled {
            return None;
        }
        if worker.is_finished.load(Ordering::Relaxed) {
            return None;
        }
        if worker.split_count.load(Ordering::Relaxed) >= config.max_splits_per_segment {
            return None;
        }

        let target_end = worker.target_end.load(Ordering::SeqCst);
        let cursor = worker.current_cursor.load(Ordering::SeqCst);
        let remaining = target_end.saturating_sub(cursor);

        if remaining < config.min_split_bytes.saturating_mul(2) {
            return None;
        }

        let half = remaining / 2;
        let buffer_align = 64 * 1024;
        let aligned_half = if half > buffer_align {
            (half / buffer_align) * buffer_align
        } else {
            half
        };

        let new_end = cursor + aligned_half;
        if new_end <= cursor || new_end >= target_end {
            return None;
        }
        if new_end.saturating_sub(cursor) < config.min_split_bytes
            || target_end.saturating_sub(new_end) < config.min_split_bytes
        {
            return None;
        }

        // Atomically truncate original worker's target_end
        worker.target_end.store(new_end, Ordering::SeqCst);
        worker.split_count.fetch_add(1, Ordering::Relaxed);

        let stolen = SegmentAssignment::new(new_end, target_end, new_worker_id).ok()?;

        Some(SplitResult {
            original_worker_id: worker.worker_id,
            new_original_end: new_end,
            stolen_assignment: stolen,
        })
    }

    /// Find the best candidate among active workers to split and reallocate to an idle worker.
    pub fn find_best_split_candidate(
        workers: &[Arc<ActiveWorkerMetrics>],
        cluster_avg_speed: f64,
        next_worker_id: u16,
        config: &AdaptiveConfig,
    ) -> Option<SplitResult> {
        if !config.enabled || workers.is_empty() {
            return None;
        }

        // First pass: Find actual stragglers (speed < threshold * cluster_avg_speed)
        let mut best_straggler: Option<(&Arc<ActiveWorkerMetrics>, u64)> = None;
        for w in workers {
            if w.is_finished.load(Ordering::Relaxed) {
                continue;
            }
            if w.split_count.load(Ordering::Relaxed) >= config.max_splits_per_segment {
                continue;
            }
            let rem = w.remaining_bytes();
            if rem < config.min_split_bytes.saturating_mul(2) {
                continue;
            }

            let elapsed = w.start_time.elapsed();
            let speed = w.current_speed_bps();
            let is_straggler = elapsed >= config.warmup_duration
                && cluster_avg_speed > 0.0
                && speed < (cluster_avg_speed * config.straggler_speed_ratio);

            if is_straggler {
                match best_straggler {
                    Some((_, max_rem)) if rem > max_rem => {
                        best_straggler = Some((w, rem));
                    }
                    None => {
                        best_straggler = Some((w, rem));
                    }
                    _ => {}
                }
            }
        }

        if let Some((target_worker, _)) = best_straggler {
            return Self::try_split_worker(target_worker, next_worker_id, config);
        }

        // Second pass: Tail work-stealing (idle worker available, steal from largest remaining backlog)
        let mut largest_backlog: Option<(&Arc<ActiveWorkerMetrics>, u64)> = None;
        for w in workers {
            if w.is_finished.load(Ordering::Relaxed) {
                continue;
            }
            if w.split_count.load(Ordering::Relaxed) >= config.max_splits_per_segment {
                continue;
            }
            let rem = w.remaining_bytes();
            // Tail work stealing requires a healthy remaining size
            if rem >= config.min_split_bytes.saturating_mul(2) {
                match largest_backlog {
                    Some((_, max_rem)) if rem > max_rem => {
                        largest_backlog = Some((w, rem));
                    }
                    None => {
                        largest_backlog = Some((w, rem));
                    }
                    _ => {}
                }
            }
        }

        if let Some((target_worker, _)) = largest_backlog {
            return Self::try_split_worker(target_worker, next_worker_id, config);
        }

        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_adaptive_worker_count_scaling() {
        let limits = ConcurrencyLimits {
            max_workers_per_task: 8,
            global_connection_cap: 24,
            worker_buffer_bytes: 64 * 1024,
            min_segment_bytes: 256 * 1024,
            ..Default::default()
        };

        // Small file (< 512 KiB) -> 1 worker
        assert_eq!(
            calculate_adaptive_worker_count(100 * 1024, None, &limits),
            1
        );

        // 1 MiB -> 4 workers (1024 / 256 = 4)
        assert_eq!(
            calculate_adaptive_worker_count(1024 * 1024, None, &limits),
            4
        );

        // High RTT (100ms) with 2 MiB -> scales up by 2
        assert_eq!(
            calculate_adaptive_worker_count(
                2 * 1024 * 1024,
                Some(Duration::from_millis(100)),
                &limits
            ),
            8
        );

        // Ultra-low RTT (2ms) -> clamped to 4 max
        assert_eq!(
            calculate_adaptive_worker_count(
                10 * 1024 * 1024,
                Some(Duration::from_millis(2)),
                &limits
            ),
            4
        );
    }

    #[test]
    fn test_adaptive_range_split_straggler() {
        let config = AdaptiveConfig::default();
        let metrics = Arc::new(ActiveWorkerMetrics::new(0, 0, 0, 2 * 1024 * 1024));

        // Advance cursor to 512 KiB
        metrics.current_cursor.store(512 * 1024, Ordering::SeqCst);
        assert_eq!(metrics.remaining_bytes(), 1536 * 1024);

        let split = RangeReallocator::try_split_worker(&metrics, 1, &config).unwrap();

        assert_eq!(split.original_worker_id, 0);
        // Half of 1536 KiB is 768 KiB. Aligned to 64 KiB: 768 KiB.
        // New end = 512 + 768 = 1280 KiB.
        assert_eq!(split.new_original_end, 1280 * 1024);
        assert_eq!(metrics.target_end.load(Ordering::SeqCst), 1280 * 1024);

        assert_eq!(split.stolen_assignment.start_offset, 1280 * 1024);
        assert_eq!(split.stolen_assignment.end_offset, 2 * 1024 * 1024);
        assert_eq!(split.stolen_assignment.worker_id, 1);
    }

    #[test]
    fn test_adaptive_range_split_rejects_too_small() {
        let config = AdaptiveConfig::default(); // min_split_bytes = 256 KiB
                                                // Remaining = 300 KiB (< 2 * 256 KiB = 512 KiB)
        let metrics = Arc::new(ActiveWorkerMetrics::new(0, 0, 0, 300 * 1024));

        let split = RangeReallocator::try_split_worker(&metrics, 1, &config);
        assert!(split.is_none());
    }

    #[test]
    fn test_adaptive_best_candidate_selection() {
        let config = AdaptiveConfig::default();
        let w0 = Arc::new(ActiveWorkerMetrics::new(0, 0, 0, 4 * 1024 * 1024));
        let w1 = Arc::new(ActiveWorkerMetrics::new(
            1,
            1,
            4 * 1024 * 1024,
            8 * 1024 * 1024,
        ));

        // w0 has 1 MB left, w1 has 3 MB left
        w0.current_cursor.store(3 * 1024 * 1024, Ordering::SeqCst);
        w1.current_cursor.store(5 * 1024 * 1024, Ordering::SeqCst);

        let split = RangeReallocator::find_best_split_candidate(
            &[w0, Arc::clone(&w1)],
            1_000_000.0,
            2,
            &config,
        )
        .unwrap();
        assert_eq!(split.original_worker_id, 1);
        assert_eq!(split.stolen_assignment.worker_id, 2);
    }
}
