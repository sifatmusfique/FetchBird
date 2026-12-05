package org.fetchbird.android.domain.model

import androidx.compose.runtime.Immutable

enum class DownloadStatus {
    DRAFT,
    PROBING,
    QUEUED,
    RUNNING,
    PAUSING,
    PAUSED,
    RETRY_WAIT,
    VERIFYING,
    COMMITTING,
    CONFLICT,
    COMPLETED,
    FAILED,
    CANCELED
}

enum class ConflictPolicy {
    AUTO_RENAME,
    OVERWRITE,
    DEDUPLICATE,
    REPICK_SAF
}

enum class EventLevel {
    ERROR,
    WARN,
    INFO,
    DEBUG
}

@Immutable
data class SegmentState(
    val id: String,
    val downloadId: String,
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val committedThrough: Long,
    val status: String, // VERIFIED, CORRUPTED, DOWNLOADING, QUEUED, PAUSED
    val speedBytesPerSec: Long = 0L,
    val attemptCount: Int = 0
) {
    val totalBytes: Long get() = (endByte - startByte + 1).coerceAtLeast(0L)
    val downloadedBytes: Long get() = (committedThrough - startByte).coerceIn(0L, totalBytes)
    val progressFraction: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

@Immutable
data class DownloadItem(
    val id: String,
    val sourceUrl: String,
    val displayName: String,
    val status: DownloadStatus,
    val totalBytes: Long? = null,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val peakSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val contentType: String? = null,
    val destinationUri: String? = null,
    val finalFileUri: String? = null,
    val stagingKey: String = "",
    val checksumAlgorithm: String? = null,
    val checksumExpected: String? = null,
    val checksumComputed: String? = null,
    val priority: Int = 1, // 0 = P0 URGENT, 1 = P1 NORMAL, 2 = P2 LOW
    val workerCount: Int = 4,
    val supportsRange: Boolean = false,
    val wifiOnly: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val credentialRef: String? = null,
    val retryCount: Int = 0,
    val retryCountdownSec: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val elapsedMs: Long = 0L
) {
    val progressPercent: Int
        get() = if (totalBytes != null && totalBytes > 0) {
            ((downloadedBytes.toDouble() / totalBytes) * 100.0).toInt().coerceIn(0, 100)
        } else 0

    val progressFraction: Float
        get() = if (totalBytes != null && totalBytes > 0) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val completedDurationMs: Long?
        get() {
            if (status != DownloadStatus.COMPLETED) return null
            if (elapsedMs > 0L) return elapsedMs
            val done = completedAt ?: return null
            return (done - createdAt).takeIf { it >= 0L }
        }
}

@Immutable
data class SocialMediaFormatOption(
    val id: String,
    val label: String,
    val selector: String,
    val ext: String,
    val approxSizeBytes: Long? = null,
    val isAudioOnly: Boolean = false,
    val maxHeight: Int? = null,
    val maxFps: Int? = null,
    val audioFormatArg: String? = null,
    val audioQualityArg: String? = null
)

@Immutable
data class ProbeMetadata(
    val url: String,
    val finalUrl: String,
    val statusCode: Int,
    val rttMs: Long,
    val contentLength: Long?,
    val supportsRange: Boolean,
    val etag: String?,
    val lastModified: String?,
    val contentType: String?,
    val suggestedFilename: String,
    val isTls: Boolean,
    val isHttp2: Boolean = false,
    val authRequired: Boolean = false,
    val authRealm: String? = null,
    val authScheme: String? = null,
    val isSocialMedia: Boolean = false,
    val socialPlatform: String? = null,
    val uploader: String? = null,
    val durationSeconds: Long? = null,
    val thumbnailUrl: String? = null,
    val selectedFormatId: String = "best_hd",
    val formatOptions: List<SocialMediaFormatOption> = emptyList()
)

@Immutable
data class TransferEventItem(
    val id: Long = 0L,
    val downloadId: String,
    val taskLabel: String = "",
    val occurredAt: Long,
    val level: EventLevel,
    val domain: String, // Rust Engine, HTTP/TLS, SAF/Storage, JobScheduler UIDT
    val eventType: String,
    val errorCode: String? = null,
    val messageRedacted: String,
    val trace: String? = null
)

@Immutable
data class CustomHeaderEntry(
    val id: String,
    val host: String,
    val name: String,
    val value: String,
    val isSecret: Boolean = false,
    val originLocked: Boolean = true,
    val isSpoofRule: Boolean = false
)

@Immutable
data class SniffedMediaItem(
    val id: String,
    val url: String,
    val filename: String,
    val mimeType: String,
    val category: String, // HLS/M3U8, RAW MP4, AUDIO/VTT, ARCHIVE
    val sizeBytes: Long? = null,
    val qualityLabel: String = "Direct HTTP",
    val supportsRange: Boolean = true,
    val detectedAt: Long = System.currentTimeMillis()
)

@Immutable
data class PlaylistEntry(
    val id: String,
    val title: String,
    val url: String,
    val durationSeconds: Long? = null
)

@Immutable
data class PlaylistProbeResult(
    val title: String,
    val uploader: String?,
    val sourceUrl: String,
    val entries: List<PlaylistEntry>
)

@Immutable
data class ScheduleRules(
    val enabled: Boolean = false,
    val startHour: Int = 2,
    val endHour: Int = 6,
    val activeDaysMask: Int = 0b1111111, // Mon..Sun
    val unmeteredWifiOnly: Boolean = true,
    val ssidWhitelist: List<String> = emptyList(),
    val roamVpnGuard: Boolean = false,
    val requireCharging: Boolean = false,
    val minBatteryPercent: Int = 25,
    val thermalProtection: Boolean = true
)
