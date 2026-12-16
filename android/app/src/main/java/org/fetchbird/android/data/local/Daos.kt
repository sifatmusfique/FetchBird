package org.fetchbird.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY priority ASC, created_at DESC")
    fun getAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads ORDER BY created_at DESC")
    suspend fun getAllDownloadsOnce(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE state IN (:states) ORDER BY priority ASC, created_at ASC")
    fun getDownloadsByState(states: List<String>): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun observeDownload(id: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE state IN ('RUNNING', 'PROBING', 'QUEUED')")
    suspend fun getInFlightOrQueued(): List<DownloadEntity>

    @Upsert
    suspend fun insertOrUpdate(download: DownloadEntity)

    @Query("UPDATE downloads SET state = :state, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateState(id: String, state: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET downloaded_bytes = :downloadedBytes, expected_bytes = COALESCE(:expectedBytes, expected_bytes), updated_at = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: String, downloadedBytes: Long, expectedBytes: Long?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET priority = :priority, updated_at = :updatedAt WHERE id = :id")
    suspend fun updatePriority(id: String, priority: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET state = 'PAUSED', updated_at = :updatedAt WHERE state IN ('RUNNING', 'PROBING', 'RETRY_WAIT')")
    suspend fun pauseAllActive(updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET state = 'QUEUED', updated_at = :updatedAt WHERE state IN ('PAUSED', 'RETRY_WAIT')")
    suspend fun queuePausedAndRetryWait(updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET elapsed_ms = elapsed_ms + :deltaMs, updated_at = :updatedAt WHERE id = :id")
    suspend fun addElapsedMs(id: String, deltaMs: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM downloads WHERE state = 'COMPLETED' OR state = 'CANCELED'")
    suspend fun clearCompletedAndCanceled()

    @Query("DELETE FROM downloads WHERE state IN ('COMPLETED', 'FAILED', 'CANCELED')")
    suspend fun clearHistory()

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SegmentDao {
    @Query("SELECT * FROM segments WHERE download_id = :downloadId ORDER BY segment_index ASC")
    fun observeSegments(downloadId: String): Flow<List<SegmentEntity>>

    @Query("SELECT * FROM segments WHERE download_id = :downloadId ORDER BY segment_index ASC")
    suspend fun getSegments(downloadId: String): List<SegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(segments: List<SegmentEntity>)

    @Query("UPDATE segments SET committed_through = :committedThrough, state = :state WHERE id = :id")
    suspend fun updateProgress(id: String, committedThrough: Long, state: String)

    @Query("DELETE FROM segments WHERE download_id = :downloadId")
    suspend fun deleteForDownload(downloadId: String)
}

@Dao
interface TransferEventDao {
    @Query("SELECT * FROM transfer_events ORDER BY occurred_at DESC LIMIT 500")
    fun observeRecentEvents(): Flow<List<TransferEventEntity>>

    @Query("SELECT * FROM transfer_events ORDER BY occurred_at DESC")
    suspend fun getAllEvents(): List<TransferEventEntity>

    @Query("SELECT COUNT(*) FROM transfer_events")
    fun observeEventCount(): Flow<Int>

    @Insert
    suspend fun insert(event: TransferEventEntity)

    @Query("DELETE FROM transfer_events WHERE id NOT IN (SELECT id FROM transfer_events ORDER BY occurred_at DESC LIMIT :keepCount)")
    suspend fun pruneOldest(keepCount: Int = 10_000)

    @Query("DELETE FROM transfer_events")
    suspend fun purgeAll()
}

@Dao
interface AuthCredentialDao {
    @Query("SELECT * FROM auth_credentials WHERE host = :host")
    suspend fun getByHost(host: String): List<AuthCredentialEntity>

    @Query("SELECT * FROM auth_credentials ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<AuthCredentialEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AuthCredentialEntity)

    @Query("DELETE FROM auth_credentials WHERE host = :host")
    suspend fun deleteByHost(host: String)

    @Query("DELETE FROM auth_credentials")
    suspend fun deleteAll()
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings WHERE key = :key")
    suspend fun get(key: String): SettingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: SettingEntity)
}
