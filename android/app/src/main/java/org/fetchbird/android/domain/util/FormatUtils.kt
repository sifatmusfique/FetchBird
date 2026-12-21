package org.fetchbird.android.domain.util

import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0.0 B/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB/s", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB/s", mb)
    }

    fun formatSpeedNumber(bytesPerSec: Long): Pair<String, String> {
        if (bytesPerSec <= 0L) return "0.0" to "MB/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f", kb) to "KB/s"
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f", mb) to "MB/s"
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "--"
        if (seconds < 60L) return "${seconds}s"
        val mins = seconds / 60L
        val secs = seconds % 60L
        if (mins < 60L) return "${mins}m ${secs}s"
        val hrs = mins / 60L
        val remMins = mins % 60L
        return "${hrs}h ${remMins}m"
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs < 1000L) return "<1s"
        val totalSeconds = durationMs / 1000L
        if (totalSeconds < 60L) return "${totalSeconds}s"
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        if (mins < 60L) return if (secs == 0L) "${mins}m" else "${mins}m ${secs}s"
        val hrs = mins / 60L
        val remMins = mins % 60L
        return if (remMins == 0L) "${hrs}h" else "${hrs}h ${remMins}m"
    }

    fun formatHour(hour24: Int): String {
        val normalized = ((hour24 % 24) + 24) % 24
        val period = if (normalized >= 12) "PM" else "AM"
        val hour12 = if (normalized % 12 == 0) 12 else normalized % 12
        return String.format(Locale.US, "%02d:00 %s", hour12, period)
    }

    fun formatTimeOfDay(epochMs: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun formatShortTime(epochMs: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun extractFirstHttpUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE).find(rawText.trim())
        return match?.value?.trimEnd('.', ',', ';', ')', ']', '!')
    }

    fun extractFirstDownloadableUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val magnetMatch = Regex("""magnet:\?[^\s<>"'`]+""", RegexOption.IGNORE_CASE).find(rawText.trim())
        if (magnetMatch != null) {
            return magnetMatch.value.trimEnd('.', ',', ';', ')', ']', '!')
        }
        return extractFirstHttpUrl(rawText)
    }

    fun extractHost(url: String): String {
        return try {
            URI(url).host?.lowercase(Locale.ROOT) ?: url
        } catch (_: Exception) {
            url
        }
    }

    fun extractFilenameFromUrl(url: String, contentDisposition: String? = null): String {
        if (!contentDisposition.isNullOrBlank()) {
            val extMatch = Regex(
                """filename\*\s*=\s*"?(?:[A-Za-z0-9_-]+'[^']*')([^";\r\n]+)"?""",
                RegexOption.IGNORE_CASE
            ).find(contentDisposition)
            val rawExtName = extMatch?.groupValues?.getOrNull(1)?.trim()
            if (!rawExtName.isNullOrBlank()) {
                val decoded = runCatching {
                    java.net.URLDecoder.decode(rawExtName.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(rawExtName).trim()
                if (decoded.isNotBlank()) {
                    return sanitizeFilename(decoded)
                }
            }
            val basicMatch = Regex(
                """filename\s*=\s*(?:"([^"\r\n]+)"|([^;\r\n]+))""",
                RegexOption.IGNORE_CASE
            ).find(contentDisposition)
            val dispName = (basicMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: basicMatch?.groupValues?.getOrNull(2))
                ?.trim()
                ?.trim('"')
            if (!dispName.isNullOrBlank()) {
                return sanitizeFilename(dispName)
            }
        }
        return try {
            val uri = URI(url)
            val path = uri.path ?: ""
            val candidate = path.substringAfterLast('/').substringBefore('?').trim()
            if (candidate.isNotEmpty()) {
                sanitizeFilename(candidate)
            } else {
                "download_${System.currentTimeMillis() % 10000}.bin"
            }
        } catch (_: Exception) {
            "download_${System.currentTimeMillis() % 10000}.bin"
        }
    }

    fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim('.')
        return if (cleaned.isBlank()) "download.bin" else cleaned.take(180)
    }

    fun nextAutoRenameFilename(original: String, existingNames: Set<String>): String {
        if (!existingNames.contains(original)) return original
        val dotIdx = original.lastIndexOf('.')
        val stem = if (dotIdx > 0) original.substring(0, dotIdx) else original
        val ext = if (dotIdx > 0) original.substring(dotIdx) else ""
        var counter = 1
        while (true) {
            val candidate = "$stem ($counter)$ext"
            if (!existingNames.contains(candidate)) return candidate
            counter++
        }
    }
}
