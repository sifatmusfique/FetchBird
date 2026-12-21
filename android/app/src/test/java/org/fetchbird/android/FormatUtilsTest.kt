package org.fetchbird.android

import org.fetchbird.android.domain.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun formatBytesFormatsAllRanges() {
        assertEquals("Unknown", FormatUtils.formatBytes(null))
        assertEquals("512 B", FormatUtils.formatBytes(512L))
        assertEquals("1.5 KB", FormatUtils.formatBytes(1536L))
        assertEquals("2.0 MB", FormatUtils.formatBytes(2L * 1024L * 1024L))
        assertEquals("1.50 GB", FormatUtils.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun nextAutoRenameFindsFirstFreeSuffix() {
        val existing = setOf("ubuntu.iso", "ubuntu (1).iso", "ubuntu (2).iso")
        assertEquals("ubuntu (3).iso", FormatUtils.nextAutoRenameFilename("ubuntu.iso", existing))
        assertEquals("fresh.iso", FormatUtils.nextAutoRenameFilename("fresh.iso", existing))
    }

    @Test
    fun extractFilenamePrefersContentDispositionAndSanitizes() {
        val name = FormatUtils.extractFilenameFromUrl(
            "https://example.com/dl?id=1",
            "attachment; filename=\"fedora:41*workstation.iso\""
        )
        assertEquals("fedora_41_workstation.iso", name)
    }

    @Test
    fun extractFilenameDecodesRfc5987FilenameStar() {
        val both = FormatUtils.extractFilenameFromUrl(
            "https://drive.usercontent.google.com/download?id=123",
            "attachment; filename=\"Deva 2025 Hindi WEB-DL 720p.mkv\"; filename*=UTF-8''Deva%202025%20Hindi%20WEB-DL%20720p.mkv"
        )
        assertEquals("Deva 2025 Hindi WEB-DL 720p.mkv", both)

        val starOnly = FormatUtils.extractFilenameFromUrl(
            "https://drive.usercontent.google.com/download?id=123",
            "attachment; filename*=UTF-8''Movie%20%282025%29+720p.mkv"
        )
        assertEquals("Movie (2025)+720p.mkv", starOnly)
    }

    @Test
    fun formatHourFormats12HourClock() {
        assertEquals("12:00 AM", FormatUtils.formatHour(0))
        assertEquals("02:00 AM", FormatUtils.formatHour(2))
        assertEquals("12:00 PM", FormatUtils.formatHour(12))
        assertEquals("06:00 PM", FormatUtils.formatHour(18))
    }

    @Test
    fun formatEtaRejectsZeroOrNullAndFormatsDurations() {
        assertEquals("--", FormatUtils.formatEta(null))
        assertEquals("--", FormatUtils.formatEta(0L))
        assertEquals("1s", FormatUtils.formatEta(1L))
        assertEquals("1m 15s", FormatUtils.formatEta(75L))
        assertEquals("1h 1m", FormatUtils.formatEta(3665L))
    }

    @Test
    fun formatDurationFormatsElapsedCompletionTimes() {
        assertEquals("<1s", FormatUtils.formatDuration(0L))
        assertEquals("<1s", FormatUtils.formatDuration(450L))
        assertEquals("1s", FormatUtils.formatDuration(1000L))
        assertEquals("42s", FormatUtils.formatDuration(42_500L))
        assertEquals("2m", FormatUtils.formatDuration(120_000L))
        assertEquals("2m 5s", FormatUtils.formatDuration(125_000L))
        assertEquals("1h", FormatUtils.formatDuration(3600_000L))
        assertEquals("1h 4m", FormatUtils.formatDuration(3840_000L))
    }
}
