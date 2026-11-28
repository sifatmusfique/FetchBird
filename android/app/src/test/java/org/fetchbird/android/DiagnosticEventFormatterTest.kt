package org.fetchbird.android

import org.fetchbird.android.ui.util.DiagnosticEventFormatter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class DiagnosticEventFormatterTest {

    @Test
    fun `maps known technical event types to readable titles`() {
        assertEquals("Download started", DiagnosticEventFormatter.formatEventTitle("DOWNLOAD_STARTED"))
        assertEquals("Connection checked", DiagnosticEventFormatter.formatEventTitle("probe_complete"))
        assertEquals("File integrity verified", DiagnosticEventFormatter.formatEventTitle("CHECKSUM_VERIFIED"))
        assertEquals("Saved to download folder", DiagnosticEventFormatter.formatEventTitle("SAF_COMMIT"))
    }

    @Test
    fun `converts unknown snake_case event codes into sentence case`() {
        assertEquals("Custom socket reset", DiagnosticEventFormatter.formatEventTitle("CUSTOM_SOCKET_RESET"))
        assertEquals("System event", DiagnosticEventFormatter.formatEventTitle("   "))
    }

    @Test
    fun `formats internal domains to concise consumer labels`() {
        assertEquals("Download engine", DiagnosticEventFormatter.formatDomain("Rust Engine"))
        assertEquals("Network", DiagnosticEventFormatter.formatDomain("HTTP/TLS"))
        assertEquals("Storage", DiagnosticEventFormatter.formatDomain("SAF/Storage"))
        assertEquals("Scheduler", DiagnosticEventFormatter.formatDomain("JobScheduler UIDT"))
    }

    @Test
    fun `classifies timestamps into Today, Yesterday, and Earlier`() {
        val nowMs = Instant.parse("2026-11-29T12:00:00Z").toEpochMilli()
        val todayMs = Instant.parse("2026-11-29T01:15:00Z").toEpochMilli()
        val yesterdayMs = Instant.parse("2026-11-28T23:45:00Z").toEpochMilli()
        val earlierMs = Instant.parse("2026-11-25T10:00:00Z").toEpochMilli()

        assertEquals("Today", DiagnosticEventFormatter.classifyDateGroup(todayMs, ZoneOffset.UTC, nowMs))
        assertEquals("Yesterday", DiagnosticEventFormatter.classifyDateGroup(yesterdayMs, ZoneOffset.UTC, nowMs))
        assertEquals("Earlier", DiagnosticEventFormatter.classifyDateGroup(earlierMs, ZoneOffset.UTC, nowMs))
    }
}
