//! Asynchronous token-bucket bandwidth rate limiter.
//!
//! Provides strict bandwidth capping (`max_bandwidth_bps`) across single-stream
//! and concurrent parallel range workers with cooperative cancellation support.

use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;
use tokio::sync::Mutex;
use tokio::time::Instant;
use tokio_util::sync::CancellationToken;

use crate::download::DownloadError;

#[derive(Debug)]
struct BucketState {
    tokens: f64,
    last_refill: Instant,
}

impl BucketState {
    fn refill(&mut self, rate_bps: u64, capacity: f64) {
        let now = Instant::now();
        let elapsed = now.duration_since(self.last_refill).as_secs_f64();
        if elapsed > 0.0 {
            self.tokens = (self.tokens + elapsed * (rate_bps as f64)).min(capacity);
            self.last_refill = now;
        }
    }
}

/// Thread-safe, async-friendly token bucket rate limiter.
#[derive(Debug)]
pub struct TokenBucketRateLimiter {
    rate_bps: AtomicU64,
    capacity: f64,
    state: Mutex<BucketState>,
}

impl TokenBucketRateLimiter {
    /// Create a new rate limiter with the specified bytes-per-second rate limit.
    ///
    /// Burst capacity defaults to 1 second of transfer rate, bounded between 64 KiB and 8 MiB.
    pub fn new(rate_bps: u64) -> Self {
        let capacity = (rate_bps as f64).clamp(64.0 * 1024.0, 8.0 * 1024.0 * 1024.0);
        Self {
            rate_bps: AtomicU64::new(rate_bps),
            capacity,
            state: Mutex::new(BucketState {
                tokens: capacity,
                last_refill: Instant::now(),
            }),
        }
    }

    /// Create with explicit burst capacity in bytes.
    pub fn with_capacity(rate_bps: u64, capacity_bytes: u64) -> Self {
        let capacity = (capacity_bytes as f64).max(1024.0);
        Self {
            rate_bps: AtomicU64::new(rate_bps),
            capacity,
            state: Mutex::new(BucketState {
                tokens: capacity,
                last_refill: Instant::now(),
            }),
        }
    }

    /// Current bandwidth limit in bytes per second.
    pub fn rate_bps(&self) -> u64 {
        self.rate_bps.load(Ordering::Relaxed)
    }

    /// Dynamically update bandwidth limit in bytes per second.
    pub fn set_rate_bps(&self, new_rate_bps: u64) {
        self.rate_bps.store(new_rate_bps, Ordering::Relaxed);
    }

    /// Acquire permits for `bytes` streamed from the network.
    ///
    /// If sufficient tokens are available, permits are granted immediately.
    /// Otherwise, calculates the required sleep duration to pace the stream to `rate_bps`
    /// and asynchronously sleeps while respecting `cancel_token`.
    pub async fn acquire_with_cancel(
        &self,
        bytes: usize,
        cancel_token: &CancellationToken,
    ) -> Result<(), DownloadError> {
        let rate = self.rate_bps.load(Ordering::Relaxed);
        if rate == 0 || bytes == 0 {
            return Ok(());
        }

        let wait_duration = {
            let mut state = self.state.lock().await;
            state.refill(rate, self.capacity);

            if state.tokens >= bytes as f64 {
                state.tokens -= bytes as f64;
                Duration::ZERO
            } else {
                let deficit = bytes as f64 - state.tokens;
                let wait_secs = deficit / (rate as f64);
                state.tokens -= bytes as f64;
                Duration::from_secs_f64(wait_secs)
            }
        };

        if !wait_duration.is_zero() {
            tokio::select! {
                biased;
                _ = cancel_token.cancelled() => Err(DownloadError::Cancelled),
                _ = tokio::time::sleep(wait_duration) => Ok(()),
            }
        } else {
            Ok(())
        }
    }

    /// Convenience acquire without cancellation token.
    pub async fn acquire(&self, bytes: usize) {
        let dummy = CancellationToken::new();
        let _ = self.acquire_with_cancel(bytes, &dummy).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn test_rate_limiter_instant_burst() {
        // Rate: 100 KB/s, capacity: 64 KB
        let limiter = TokenBucketRateLimiter::with_capacity(100_000, 64 * 1024);
        let cancel = CancellationToken::new();

        let start = Instant::now();
        limiter
            .acquire_with_cancel(32 * 1024, &cancel)
            .await
            .unwrap();
        assert!(start.elapsed() < Duration::from_millis(50));
    }

    #[tokio::test]
    async fn test_rate_limiter_throttles_within_bounds() {
        // Rate: 50 KB/s, burst capacity 0 (start empty)
        let limiter = TokenBucketRateLimiter::with_capacity(50_000, 1024);
        // Drain initial tokens
        let cancel = CancellationToken::new();
        limiter.acquire_with_cancel(1024, &cancel).await.unwrap();

        let start = Instant::now();
        // Request 25 KB -> should take approx 500ms
        limiter.acquire_with_cancel(25_000, &cancel).await.unwrap();
        let elapsed = start.elapsed();
        assert!(
            elapsed >= Duration::from_millis(350),
            "Elapsed: {:?}",
            elapsed
        );
        assert!(
            elapsed <= Duration::from_millis(800),
            "Elapsed: {:?}",
            elapsed
        );
    }

    #[tokio::test]
    async fn test_rate_limiter_cancellation() {
        let limiter = TokenBucketRateLimiter::with_capacity(10_000, 1024);
        let cancel = CancellationToken::new();
        limiter.acquire_with_cancel(1024, &cancel).await.unwrap();

        let cancel_clone = cancel.clone();
        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(50)).await;
            cancel_clone.cancel();
        });

        let start = Instant::now();
        // Request 100 KB at 10 KB/s would normally take 10 seconds
        let res = limiter.acquire_with_cancel(100_000, &cancel).await;
        assert!(matches!(res, Err(DownloadError::Cancelled)));
        assert!(start.elapsed() < Duration::from_millis(300));
    }

    #[tokio::test]
    async fn test_rate_limiter_zero_rate_unlimited() {
        let limiter = TokenBucketRateLimiter::new(0);
        let cancel = CancellationToken::new();
        let start = Instant::now();
        limiter
            .acquire_with_cancel(1_000_000, &cancel)
            .await
            .unwrap();
        assert!(start.elapsed() < Duration::from_millis(50));
    }

    #[tokio::test]
    async fn test_rate_limiter_dynamic_change() {
        let limiter = TokenBucketRateLimiter::new(100_000);
        assert_eq!(limiter.rate_bps(), 100_000);
        limiter.set_rate_bps(500_000);
        assert_eq!(limiter.rate_bps(), 500_000);
    }
}
