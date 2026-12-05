package org.fetchbird.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.EventLevel
import org.fetchbird.android.domain.model.SegmentState
import org.fetchbird.android.domain.model.TransferEventItem

@Entity(
    tableName = "downloads",
    indices = [Index(value = ["state", "priority"])]
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_url") val sourceUrl: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    val state: String,
    @ColumnInfo(name = "expected_bytes") val expectedBytes: Long?,
    @ColumnInfo(name = "downloaded_bytes") val downloadedBytes: Long = 0L,
    val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    @ColumnInfo(name = "content_type") val contentType: String? = null,
    @ColumnInfo(name = "destination_uri") val destinationUri: String? = null,
    @ColumnInfo(name = "final_file_uri") val finalFileUri: String? = null,
    @ColumnInfo(name = "staging_key") val stagingKey: String,
    @ColumnInfo(name = "checksum_algorithm") val checksumAlgorithm: String? = null,
    @ColumnInfo(name = "checksum_expected") val checksumExpected: String? = null,
    @ColumnInfo(name = "checksum_computed") val checksumComputed: String? = null,
    val priority: Int = 1,
    @ColumnInfo(name = "worker_count") val workerCount: Int = 4,
    @ColumnInfo(name = "supports_range") val supportsRange: Boolean = false,
    @ColumnInfo(name = "wifi_only") val wifiOnly: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long? = null,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "credential_ref") val credentialRef: String? = null,
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long = 0L
) {
    fun toDomain(
        speedBps: Long = 0L,
        peakSpeedBps: Long = 0L,
        etaSec: Long? = null,
        retryCountdownSec: Int = 0
    ): DownloadItem {
        val status = runCatching { DownloadStatus.valueOf(state) }.getOrDefault(DownloadStatus.QUEUED)
        return DownloadItem(
            id = id,
            sourceUrl = sourceUrl,
            displayName = displayName,
            status = status,
            totalBytes = expectedBytes,
            downloadedBytes = downloadedBytes,
            speedBytesPerSec = speedBps,
            peakSpeedBytesPerSec = peakSpeedBps,
            etaSeconds = etaSec,
            etag = etag,
            lastModified = lastModified,
            contentType = contentType,
            destinationUri = destinationUri,
            finalFileUri = finalFileUri,
            stagingKey = stagingKey,
            checksumAlgorithm = checksumAlgorithm,
            checksumExpected = checksumExpected,
            checksumComputed = checksumComputed,
            priority = priority,
            workerCount = workerCount,
            supportsRange = supportsRange,
            wifiOnly = wifiOnly,
            errorCode = errorCode,
            errorMessage = errorMessage,
            credentialRef = credentialRef,
            retryCount = retryCount,
            retryCountdownSec = retryCountdownSec,
            createdAt = createdAt,
            updatedAt = updatedAt,
            completedAt = completedAt,
            elapsedMs = elapsedMs
        )
    }
}

@Entity(
    tableName = "segments",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["download_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["download_id"])]
)
data class SegmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "download_id") val downloadId: String,
    @ColumnInfo(name = "segment_index") val segmentIndex: Int,
    @ColumnInfo(name = "start_byte") val startByte: Long,
    @ColumnInfo(name = "end_byte") val endByte: Long,
    @ColumnInfo(name = "committed_through") val committedThrough: Long,
    val state: String,
    @ColumnInfo(name = "attempt_count") val attemptCount: Int = 0
) {
    fun toDomain(speedBps: Long = 0L): SegmentState = SegmentState(
        id = id,
        downloadId = downloadId,
        index = segmentIndex,
        startByte = startByte,
        endByte = endByte,
        committedThrough = committedThrough,
        status = state,
        speedBytesPerSec = speedBps,
        attemptCount = attemptCount
    )
}

@Entity(tableName = "transfer_events")
data class TransferEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "download_id") val downloadId: String,
    @ColumnInfo(name = "task_label") val taskLabel: String = "",
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    val level: String = "INFO",
    val domain: String = "Rust Engine",
    @ColumnInfo(name = "event_type") val eventType: String,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "message_redacted") val messageRedacted: String,
    val trace: String? = null
) {
    fun toDomain(): TransferEventItem = TransferEventItem(
        id = id,
        downloadId = downloadId,
        taskLabel = taskLabel,
        occurredAt = occurredAt,
        level = runCatching { EventLevel.valueOf(level) }.getOrDefault(EventLevel.INFO),
        domain = domain,
        eventType = eventType,
        errorCode = errorCode,
        messageRedacted = messageRedacted,
        trace = trace
    )
}

@Entity(
    tableName = "auth_credentials",
    indices = [Index(value = ["host", "realm"], unique = true)]
)
data class AuthCredentialEntity(
    @PrimaryKey val id: String,
    val host: String,
    val realm: String,
    val scheme: String,
    @ColumnInfo(name = "encrypted_secret") val encryptedSecret: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "value_json") val valueJson: String
)
