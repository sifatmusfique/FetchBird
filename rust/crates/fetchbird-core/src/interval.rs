//! In-memory tracking of completed byte intervals.

/// A set of non-overlapping, sorted half-open byte intervals [start, end).
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct IntervalSet {
    /// Non-overlapping, sorted list of (start, end) intervals.
    intervals: Vec<(u64, u64)>,
}

impl IntervalSet {
    /// Create an empty interval set.
    pub fn new() -> Self {
        Self {
            intervals: Vec::new(),
        }
    }

    /// Insert a half-open interval [start, end).
    /// If start >= end, this is a no-op.
    /// Merges overlapping or contiguous intervals automatically.
    pub fn insert(&mut self, start: u64, end: u64) {
        if start >= end {
            return;
        }

        let mut new_intervals = Vec::with_capacity(self.intervals.len() + 1);
        let mut cur_start = start;
        let mut cur_end = end;
        let mut inserted = false;

        for &(s, e) in &self.intervals {
            if inserted {
                new_intervals.push((s, e));
            } else if cur_end < s {
                // Completely before (s, e) with a gap
                new_intervals.push((cur_start, cur_end));
                new_intervals.push((s, e));
                inserted = true;
            } else if cur_start > e {
                // Completely after (s, e)
                new_intervals.push((s, e));
            } else {
                // Overlapping or contiguous (cur_end >= s && cur_start <= e)
                cur_start = cur_start.min(s);
                cur_end = cur_end.max(e);
            }
        }

        if !inserted {
            new_intervals.push((cur_start, cur_end));
        }

        self.intervals = new_intervals;
    }

    /// Return the list of sorted, non-overlapping intervals.
    pub fn intervals(&self) -> &[(u64, u64)] {
        &self.intervals
    }

    /// Calculate the sum of bytes across all intervals using checked arithmetic.
    pub fn total_bytes(&self) -> u64 {
        let mut total: u64 = 0;
        for &(s, e) in &self.intervals {
            if let Some(len) = e.checked_sub(s) {
                total = total.saturating_add(len);
            }
        }
        total
    }

    /// Check if the intervals completely cover [0, total_size) with no gaps or missing bytes.
    pub fn is_complete(&self, total_size: u64) -> bool {
        if total_size == 0 {
            return self.intervals.is_empty();
        }
        if self.intervals.len() == 1 {
            let (s, e) = self.intervals[0];
            return s == 0 && e == total_size;
        }
        false
    }

    /// Compute any gaps (missing intervals) within [0, total_size).
    pub fn gaps(&self, total_size: u64) -> Vec<(u64, u64)> {
        if total_size == 0 {
            return Vec::new();
        }
        let mut gaps = Vec::new();
        let mut current_offset: u64 = 0;

        for &(s, e) in &self.intervals {
            if s > current_offset {
                gaps.push((current_offset, s.min(total_size)));
            }
            current_offset = current_offset.max(e);
            if current_offset >= total_size {
                break;
            }
        }

        if current_offset < total_size {
            gaps.push((current_offset, total_size));
        }

        gaps
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_interval_set_insert_and_merge() {
        let mut set = IntervalSet::new();
        set.insert(10, 20);
        assert_eq!(set.intervals(), &[(10, 20)]);
        assert_eq!(set.total_bytes(), 10);

        // Disjoint after
        set.insert(30, 40);
        assert_eq!(set.intervals(), &[(10, 20), (30, 40)]);
        assert_eq!(set.total_bytes(), 20);

        // Merge contiguous
        set.insert(20, 30);
        assert_eq!(set.intervals(), &[(10, 40)]);
        assert_eq!(set.total_bytes(), 30);

        // Overlapping insert
        set.insert(5, 15);
        assert_eq!(set.intervals(), &[(5, 40)]);
        assert_eq!(set.total_bytes(), 35);
    }

    #[test]
    fn test_interval_set_is_complete() {
        let mut set = IntervalSet::new();
        assert!(set.is_complete(0));
        assert!(!set.is_complete(100));

        set.insert(0, 50);
        assert!(!set.is_complete(100));

        set.insert(50, 100);
        assert!(set.is_complete(100));
        assert!(!set.is_complete(101));
    }

    #[test]
    fn test_interval_set_gaps() {
        let mut set = IntervalSet::new();
        assert_eq!(set.gaps(100), vec![(0, 100)]);

        set.insert(10, 30);
        set.insert(70, 90);
        assert_eq!(set.gaps(100), vec![(0, 10), (30, 70), (90, 100)]);

        set.insert(0, 10);
        set.insert(30, 70);
        set.insert(90, 100);
        assert!(set.gaps(100).is_empty());
        assert!(set.is_complete(100));
    }
}
