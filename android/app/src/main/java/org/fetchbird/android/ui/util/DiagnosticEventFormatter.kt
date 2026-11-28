package org.fetchbird.android.ui.util

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

object DiagnosticEventFormatter {

    private val titleMap = mapOf(
        "DOWNLOAD_STARTED" to "Download started",
        "TRANSFER_STARTED" to "Download started",
        "PROBE_COMPLETE" to "Connection checked",
        "PROBE_OK" to "Connection checked",
        "HTTP_PROBE" to "Server probe completed",
        "SEGMENT_SPLIT" to "Download segments balanced",
        "RANGE_REALLOC" to "Segments reallocated",
        "SAF_COMMIT" to "Saved to download folder",
        "SAF_CONFLICT" to "File name conflict detected",
        "CHECKSUM_VERIFIED" to "File integrity verified",
        "SHA256_VERIFIED" to "SHA-256 verified",
        "PAUSE_USER" to "Download paused",
        "PAUSED" to "Download paused",
        "RESUME_USER" to "Download resumed",
        "RESUMED" to "Download resumed",
        "RETRY_SCHEDULED" to "Retry scheduled",
        "ERROR_HTTP" to "Server returned an error",
        "ERROR_NETWORK" to "Network connection interrupted",
        "ERROR_STORAGE" to "Storage write error",
        "COMPLETED" to "Download completed",
        "CANCELED" to "Download canceled",
        "FAILED" to "Download failed",
        "EXTRACTOR_START" to "Extracting media formats",
        "EXTRACTOR_DONE" to "Media formats ready",
        "UIDT_SCHEDULED" to "Scheduled job queued"
    )

    fun formatEventTitle(eventType: String): String {
        val normalized = eventType.trim().uppercase(Locale.US)
        if (normalized.isEmpty()) return "System event"
        titleMap[normalized]?.let { return it }
        return normalized
            .replace('_', ' ')
            .lowercase(Locale.US)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }

    fun formatDomain(domain: String): String {
        return when (domain.trim()) {
            "Rust Engine" -> "Download engine"
            "HTTP/TLS" -> "Network"
            "SAF/Storage" -> "Storage"
            "JobScheduler UIDT" -> "Scheduler"
            else -> domain.trim().ifEmpty { "System" }
        }
    }

    fun classifyDateGroup(
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val itemDate = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return when {
            !itemDate.isBefore(today) -> "Today"
            itemDate == today.minusDays(1) -> "Yesterday"
            else -> "Earlier"
        }
    }
}
