package org.fetchbird.android

import org.fetchbird.android.data.local.SegmentEntity
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.engine.TransferResumePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferResumeLogicTest {

    @Test
    fun `computeCommittedBytes sums partial and verified segment offsets accurately`() {
        val segments = listOf(
            SegmentEntity("d1_seg_0", "d1", 0, 0L, 1_310_719L, 1_310_720L, "VERIFIED"),
            SegmentEntity("d1_seg_1", "d1", 1, 1_310_720L, 2_621_439L, 2_102_731L, "PAUSED"),
            SegmentEntity("d1_seg_2", "d1", 2, 2_621_440L, 3_932_159L, 2_621_440L, "PAUSED")
        )

        val committed = TransferResumePlanner.computeCommittedBytes(segments)
        assertEquals(1_310_720L + (2_102_731L - 1_310_720L), committed)
    }

    @Test
    fun `canReuseParallelSegments requires staging file and matching byte span`() {
        val segments = listOf(
            SegmentEntity("d1_seg_0", "d1", 0, 0L, 4_999_999L, 2_000_000L, "PAUSED"),
            SegmentEntity("d1_seg_1", "d1", 1, 5_000_000L, 9_999_999L, 6_500_000L, "PAUSED")
        )

        assertTrue(TransferResumePlanner.canReuseParallelSegments(segments, stagingExists = true, expectedTotalBytes = 10_000_000L))
        assertFalse(TransferResumePlanner.canReuseParallelSegments(segments, stagingExists = false, expectedTotalBytes = 10_000_000L))
        assertFalse(TransferResumePlanner.canReuseParallelSegments(segments, stagingExists = true, expectedTotalBytes = 9_999_999L))
        assertFalse(TransferResumePlanner.canReuseParallelSegments(emptyList(), stagingExists = true, expectedTotalBytes = 10_000_000L))
    }

    @Test
    fun `hasValidatorMismatch ignores weak etag rotation when size matches and flags real changes`() {
        assertFalse(
            TransferResumePlanner.hasValidatorMismatch(
                oldEtag = "W/\"node-a\"",
                newEtag = "W/\"node-b\"",
                oldExpectedBytes = 10_485_760L,
                newExpectedBytes = 10_485_760L
            )
        )
        assertTrue(
            TransferResumePlanner.hasValidatorMismatch(
                oldEtag = "\"strong-a\"",
                newEtag = "\"strong-b\"",
                oldExpectedBytes = 10_485_760L,
                newExpectedBytes = 10_485_760L
            )
        )
        assertTrue(
            TransferResumePlanner.hasValidatorMismatch(
                oldEtag = "\"same\"",
                newEtag = "\"same\"",
                oldExpectedBytes = 10_485_760L,
                newExpectedBytes = 12_000_000L
            )
        )
    }

    @Test
    fun `computeSequentialResumeOffset avoids preallocated zero length and uses committed offset`() {
        assertEquals(
            4_194_304L,
            TransferResumePlanner.computeSequentialResumeOffset(
                supportsRange = true,
                stagingExists = true,
                stagingLength = 10_485_760L,
                existingSeg0Committed = 4_194_304L,
                preallocateDiskSpace = true
            )
        )
        assertEquals(
            0L,
            TransferResumePlanner.computeSequentialResumeOffset(
                supportsRange = true,
                stagingExists = true,
                stagingLength = 10_485_760L,
                existingSeg0Committed = null,
                preallocateDiskSpace = true
            )
        )
        assertEquals(
            2_500_000L,
            TransferResumePlanner.computeSequentialResumeOffset(
                supportsRange = true,
                stagingExists = true,
                stagingLength = 2_500_000L,
                existingSeg0Committed = null,
                preallocateDiskSpace = false
            )
        )
    }

    @Test
    fun `computeInitialWorkerCount scales connections by total size`() {
        assertEquals(16, TransferResumePlanner.computeInitialWorkerCount(16, 50L * 1024 * 1024))
        assertEquals(4, TransferResumePlanner.computeInitialWorkerCount(16, 2L * 1024 * 1024))
        assertEquals(1, TransferResumePlanner.computeInitialWorkerCount(16, 300L * 1024))
        assertEquals(8, TransferResumePlanner.computeInitialWorkerCount(8, 50L * 1024 * 1024))
    }

    @Test
    fun `computeStealSplit divides remaining range evenly on 4KB boundaries and preserves total span`() {
        val total = 24L * 1024 * 1024
        val split = TransferResumePlanner.computeStealSplit(
            donorCursor = 2L * 1024 * 1024,
            donorEndByte = total - 1L
        )!!
        assertEquals(0L, split.stolenStartByte % 4096L)
        assertEquals(split.stolenStartByte - 1L, split.donorNewEndByte)
        assertEquals(total - 1L, split.stolenEndByte)

        val donor = SegmentEntity("d_seg_0", "d", 0, 0L, split.donorNewEndByte, 2L * 1024 * 1024, "DOWNLOADING")
        val stolen = SegmentEntity("d_seg_1", "d", 1, split.stolenStartByte, split.stolenEndByte, split.stolenStartByte, "QUEUED")
        assertTrue(TransferResumePlanner.canReuseParallelSegments(listOf(donor, stolen), stagingExists = true, expectedTotalBytes = total))

        // Rejects splitting segments with < 2 MiB remaining
        val tooSmall = TransferResumePlanner.computeStealSplit(
            donorCursor = total - (1500L * 1024L),
            donorEndByte = total - 1L
        )
        assertEquals(null, tooSmall)
    }

    @Test
    fun `computeEtaSeconds computes stable rolling ceiling ETA and rejects bogus extremes`() {
        // 10 MB remaining at ~2.0 MB/s -> 5s (ceiling)
        assertEquals(
            5L,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 6L * 1024 * 1024,
                totalBytes = 16L * 1024 * 1024,
                recentSpeedsBps = listOf(2L * 1024 * 1024, 2L * 1024 * 1024)
            )
        )
        // Small remaining < speed rounds up to 1s instead of 0s
        assertEquals(
            1L,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 15_500_000L,
                totalBytes = 16_000_000L,
                recentSpeedsBps = listOf(2_000_000L)
            )
        )
        // Done -> null
        assertEquals(
            null,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 16_000_000L,
                totalBytes = 16_000_000L,
                recentSpeedsBps = listOf(2_000_000L)
            )
        )
        // Stalled (<1024 B/s) -> null
        assertEquals(
            null,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 1_000_000L,
                totalBytes = 16_000_000L,
                recentSpeedsBps = listOf(512L)
            )
        )
        // >99h -> null
        assertEquals(
            null,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 0L,
                totalBytes = 10_000_000_000L,
                recentSpeedsBps = listOf(2_048L)
            )
        )
        // Unknown total falls back safely
        assertEquals(
            42L,
            TransferResumePlanner.computeEtaSeconds(
                downloadedBytes = 1_000_000L,
                totalBytes = null,
                recentSpeedsBps = listOf(2_000_000L),
                fallbackEtaSec = 42L
            )
        )
    }

    @Test
    fun `isCancelableStatus and isClearableHistoryStatus partition active and terminal states accurately`() {
        val expectedCancelable = setOf(
            DownloadStatus.RUNNING,
            DownloadStatus.PROBING,
            DownloadStatus.QUEUED,
            DownloadStatus.PAUSED,
            DownloadStatus.RETRY_WAIT,
            DownloadStatus.VERIFYING,
            DownloadStatus.COMMITTING
        )
        val expectedClearable = setOf(
            DownloadStatus.COMPLETED,
            DownloadStatus.FAILED,
            DownloadStatus.CANCELED
        )

        for (status in DownloadStatus.entries) {
            assertEquals(
                "Unexpected cancelable state for $status",
                status in expectedCancelable,
                TransferResumePlanner.isCancelableStatus(status)
            )
            assertEquals(
                "Unexpected clearable history state for $status",
                status in expectedClearable,
                TransferResumePlanner.isClearableHistoryStatus(status)
            )
            assertFalse(
                "No status should be both cancelable and clearable: $status",
                TransferResumePlanner.isCancelableStatus(status) && TransferResumePlanner.isClearableHistoryStatus(status)
            )
        }
    }

    @Test
    fun `shouldRunRangeGetProbe falls back cleanly when HEAD drops or returns recoverable codes`() {
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(null))
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(200))
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(400))
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(403))
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(405))
        assertTrue(TransferResumePlanner.shouldRunRangeGetProbe(501))
        assertFalse(TransferResumePlanner.shouldRunRangeGetProbe(404))
        assertFalse(TransferResumePlanner.shouldRunRangeGetProbe(410))
    }

    @Test
    fun `shouldRetryWithNativeUserAgent triggers only on eligible errors without custom UA`() {
        assertTrue(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = null,
                threwIo = true
            )
        )
        assertTrue(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = 403,
                threwIo = false
            )
        )
        assertTrue(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = 406,
                threwIo = false
            )
        )
        assertFalse(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = true,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = null,
                threwIo = true
            )
        )
        assertFalse(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.NATIVE_CLIENT_UA,
                statusCode = null,
                threwIo = true
            )
        )
        assertFalse(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = 404,
                threwIo = false
            )
        )
        assertFalse(
            TransferResumePlanner.shouldRetryWithNativeUserAgent(
                hasCustomUserAgent = false,
                currentUserAgent = TransferResumePlanner.DEFAULT_BROWSER_UA,
                statusCode = 200,
                threwIo = false
            )
        )
    }

    @Test
    fun `rate limit worker throttling and backoff scale safely to single worker and 60s cap`() {
        assertEquals(8, TransferResumePlanner.computeRateLimitWorkerLimit(16))
        assertEquals(4, TransferResumePlanner.computeRateLimitWorkerLimit(8))
        assertEquals(2, TransferResumePlanner.computeRateLimitWorkerLimit(4))
        assertEquals(1, TransferResumePlanner.computeRateLimitWorkerLimit(2))
        assertEquals(1, TransferResumePlanner.computeRateLimitWorkerLimit(1))

        assertEquals(5_000L, TransferResumePlanner.computeRateLimitBackoffMs(attempt = 1, retryAfterSeconds = 5L, segmentIndex = 3))
        assertEquals(60_000L, TransferResumePlanner.computeRateLimitBackoffMs(attempt = 2, retryAfterSeconds = 120L, segmentIndex = 0))
        assertEquals(1_000L, TransferResumePlanner.computeRateLimitBackoffMs(attempt = 1, retryAfterSeconds = 0L, segmentIndex = 0))

        assertEquals(4_750L, TransferResumePlanner.computeRateLimitBackoffMs(attempt = 1, retryAfterSeconds = null, segmentIndex = 3))
        assertEquals(30_000L, TransferResumePlanner.computeRateLimitBackoffMs(attempt = 4, retryAfterSeconds = null, segmentIndex = 0))
    }

    @Test
    fun `shouldReplaceGenericDisplayName replaces placeholders and preserves custom filenames`() {
        assertTrue(TransferResumePlanner.shouldReplaceGenericDisplayName("download", "Deva 2025 Hindi WEB-DL 720p.mkv"))
        assertTrue(TransferResumePlanner.shouldReplaceGenericDisplayName("uc", "archive.zip"))
        assertTrue(TransferResumePlanner.shouldReplaceGenericDisplayName("download_1234.bin", "installer.apk"))
        assertTrue(TransferResumePlanner.shouldReplaceGenericDisplayName("movie_clip", "Deva 2025 Hindi WEB-DL 720p.mkv"))
        assertFalse(TransferResumePlanner.shouldReplaceGenericDisplayName("my_movie.mkv", "other.mkv"))
        assertFalse(TransferResumePlanner.shouldReplaceGenericDisplayName("download", "download_9999.bin"))
        assertFalse(TransferResumePlanner.shouldReplaceGenericDisplayName("download", ""))
    }
}
