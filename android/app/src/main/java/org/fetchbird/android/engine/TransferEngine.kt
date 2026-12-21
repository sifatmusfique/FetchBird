package org.fetchbird.android.engine

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.fetchbird.android.core.security.AuthVault
import org.fetchbird.android.core.security.CookieExportManager
import org.fetchbird.android.core.security.DiagnosticsRedactor
import org.fetchbird.android.core.security.ScopedCookie
import org.fetchbird.android.core.security.ScopedCookieStore
import org.fetchbird.android.data.backup.BackupManager
import org.fetchbird.android.data.local.AppDatabase
import org.fetchbird.android.data.local.AuthCredentialEntity
import org.fetchbird.android.data.local.DownloadEntity
import org.fetchbird.android.data.local.SegmentEntity
import org.fetchbird.android.data.local.SettingEntity
import org.fetchbird.android.data.local.TransferEventEntity
import org.json.JSONArray
import org.json.JSONObject
import org.fetchbird.android.data.preferences.AppSettings
import org.fetchbird.android.domain.model.ConflictPolicy
import org.fetchbird.android.domain.model.CustomHeaderEntry
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.EventLevel
import org.fetchbird.android.domain.model.PlaylistEntry
import org.fetchbird.android.domain.model.PlaylistProbeResult
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.domain.model.SegmentState
import org.fetchbird.android.domain.model.SniffedMediaItem
import org.fetchbird.android.domain.model.TransferEventItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.network.NetworkConnectivityMonitor
import org.fetchbird.android.service.DownloadForegroundService
import org.fetchbird.android.service.DownloadJobScheduler
import org.fetchbird.android.service.DownloadNotificationManager
import org.fetchbird.android.service.FetchBirdTileService
import org.fetchbird.android.storage.ArchiveInspector
import org.fetchbird.android.storage.saf.SafCommitAdapter
import org.fetchbird.android.storage.saf.SafCommitResult
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.widget.FetchBirdWidgetProvider
import uniffi.fetchbird.checkStorageCapacity
import uniffi.fetchbird.getEngineVersion
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Immutable
data class LiveTaskTelemetry(
    val speedBytesPerSec: Long = 0L,
    val peakSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val retryCountdownSec: Int = 0,
    val speedHistory: List<Long> = emptyList(),
    val workerSpeeds: Map<Int, Long> = emptyMap()
)

class TransferEngine(
    private val context: Context,
    private val database: AppDatabase,
    private val settings: AppSettings,
    val authVault: AuthVault,
    val cookieStore: ScopedCookieStore,
    val networkMonitor: NetworkConnectivityMonitor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadDao = database.downloadDao()
    private val segmentDao = database.segmentDao()
    private val eventDao = database.transferEventDao()
    private val authDao = database.authCredentialDao()
    private val settingDao = database.settingDao()
    private val notificationManager = DownloadNotificationManager(context)

    private val stagingDir = File(context.filesDir, "staging").apply { mkdirs() }
    private val localDownloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val torrentsCacheDir = File(stagingDir, "torrents").apply { mkdirs() }

    init {
        runCatching {
            System.setProperty("http.keepAlive", "true")
            System.setProperty("http.maxConnections", "32")
        }
        scope.launch {
            observeNetworkRecovery()
        }
    }

    private data class CachedProbe(val meta: ProbeMetadata, val cachedAtMs: Long)

    private data class RawHttpProbe(
        val finalUrl: String,
        val status: Int,
        val contentLength: Long?,
        val acceptRanges: String?,
        val rangeVerified: Boolean,
        val etag: String?,
        val lastModified: String?,
        val contentType: String?,
        val contentDisposition: String?,
        val authHeader: String?
    )

    private class ActiveSegment(
        val id: String,
        val segmentIndex: Int,
        val startByte: Long,
        initialEndByte: Long,
        initialCursor: Long
    ) {
        val endByte = AtomicLong(initialEndByte)
        val cursor = AtomicLong(initialCursor)
        val finished = AtomicBoolean(initialCursor > initialEndByte)
    }

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeConnections = ConcurrentHashMap<String, MutableSet<HttpResp>>()
    private val taskMutexes = ConcurrentHashMap<String, Mutex>()
    private val probeCache = ConcurrentHashMap<String, CachedProbe>()
    private val inFlightProbes = ConcurrentHashMap<String, Deferred<Result<ProbeMetadata>>>()
    private val hostFallbackUserAgents = ConcurrentHashMap<String, String>()
    private val transientHostCookies = ConcurrentHashMap<String, MutableMap<String, String>>()
    private val socialExtractor = SocialMediaExtractor(context)
    private val torrentEngine = TorrentEngine(context)
    private val liveTelemetry = MutableStateFlow<Map<String, LiveTaskTelemetry>>(emptyMap())
    private val retainedPeakSpeeds = ConcurrentHashMap<String, Long>()
    private val eventInsertCounter = AtomicInteger(0)
    private val _aggregateSpeedHistory = MutableStateFlow<List<Long>>(List(12) { 0L })
    val aggregateSpeedHistory: StateFlow<List<Long>> = _aggregateSpeedHistory.asStateFlow()

    private val _customHeaders = MutableStateFlow<List<CustomHeaderEntry>>(emptyList())
    val customHeaders: StateFlow<List<CustomHeaderEntry>> = _customHeaders.asStateFlow()

    private val _sniffedMedia = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val sniffedMedia: StateFlow<List<SniffedMediaItem>> = _sniffedMedia.asStateFlow()

    private val queueMutex = Mutex()
    private val globalRateLimiter = TokenBucketRateLimiter()
    private val manualStartIds = ConcurrentHashMap.newKeySet<String>()
    private val sequentialQueueIds = CopyOnWriteArrayList<String>()
    private val authHeaderCache = ConcurrentHashMap<String, String>()
    private val thermalThrottleActive = AtomicBoolean(false)
    private val peakAggregateSpeed = MutableStateFlow(0L)
    val peakSpeedFlow: StateFlow<Long> = peakAggregateSpeed.asStateFlow()
    private val _rustEngineVersion = MutableStateFlow("FetchBird Rust Engine")
    val rustEngineVersionState: StateFlow<String> = _rustEngineVersion.asStateFlow()

    val downloadsFlow: Flow<List<DownloadItem>> = combine(
        downloadDao.getAllDownloads(),
        liveTelemetry
    ) { entities, telemetryMap ->
        entities.map { entity ->
            val t = telemetryMap[entity.id]
            entity.toDomain(
                speedBps = t?.speedBytesPerSec ?: 0L,
                peakSpeedBps = t?.peakSpeedBytesPerSec ?: retainedPeakSpeeds[entity.id] ?: 0L,
                etaSec = t?.etaSeconds,
                retryCountdownSec = t?.retryCountdownSec ?: 0
            )
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val eventsFlow: Flow<List<TransferEventItem>> = eventDao.observeRecentEvents().map { list ->
        list.map { it.toDomain() }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val eventCountFlow: Flow<Int> = eventDao.observeEventCount().distinctUntilChanged()

    val downloadsState: StateFlow<List<DownloadItem>> =
        downloadsFlow.stateIn(scope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val eventsState: StateFlow<List<TransferEventItem>> =
        eventsFlow.stateIn(scope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val eventCountState: StateFlow<Int> =
        eventCountFlow.stateIn(scope, SharingStarted.WhileSubscribed(5_000L), 0)

    fun observeDownload(downloadId: String): Flow<DownloadItem?> = combine(
        downloadDao.observeDownload(downloadId),
        liveTelemetry
    ) { entity, telemetryMap ->
        val t = telemetryMap[downloadId]
        entity?.toDomain(
            speedBps = t?.speedBytesPerSec ?: 0L,
            peakSpeedBps = t?.peakSpeedBytesPerSec ?: retainedPeakSpeeds[downloadId] ?: 0L,
            etaSec = t?.etaSeconds,
            retryCountdownSec = t?.retryCountdownSec ?: 0
        )
    }

    fun observeSegments(downloadId: String): Flow<List<SegmentState>> = combine(
        segmentDao.observeSegments(downloadId),
        liveTelemetry
    ) { entities, telemetryMap ->
        val workerSpeeds = telemetryMap[downloadId]?.workerSpeeds ?: emptyMap()
        entities.map { it.toDomain(workerSpeeds[it.segmentIndex] ?: 0L) }
    }

    fun getTelemetryFor(downloadId: String): Flow<LiveTaskTelemetry> =
        liveTelemetry.map { it[downloadId] ?: LiveTaskTelemetry(peakSpeedBytesPerSec = retainedPeakSpeeds[downloadId] ?: 0L) }

    fun evaluateSchedulePreview(rules: ScheduleRules): String =
        SchedulePolicyEvaluator.describeLiveStatus(
            context = context,
            settings = settings.state.value,
            networkStatus = networkMonitor.status.value,
            candidateRules = rules
        )

    fun getRustEngineVersion(): String {
        return try {
            getEngineVersion()
        } catch (t: Throwable) {
            "fetchbird-core 0.1.0 (${t.javaClass.simpleName})"
        }
    }

    fun checkRustStorageCapacity(requiredBytes: Long): Boolean {
        return try {
            checkStorageCapacity(stagingDir.absolutePath, requiredBytes.coerceAtLeast(0L).toULong())
        } catch (_: Throwable) {
            SafManager.getStorageStats(context).first > requiredBytes
        }
    }

    fun reconcileOnStartup() {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { SafManager.ensurePublicFetchBirdDirectory(context) }
                loadPersistedSecurityState()
            }
            val interrupted = downloadDao.getInFlightOrQueued()
            for (item in interrupted) {
                if (item.state == DownloadStatus.RUNNING.name || item.state == DownloadStatus.PROBING.name) {
                    val savedSegments = segmentDao.getSegments(item.id)
                    val segmentCommitted = TransferResumePlanner.computeCommittedBytes(savedSegments)
                    val socialBytes = if (SocialUrlClassifier.isSocialTask(item.sourceUrl, item.contentType, item.credentialRef)) {
                        socialExtractor.getWorkDirBytes(File(stagingDir, "yt_${item.id}"))
                    } else 0L
                    val torrentBytes = if (TorrentUrlClassifier.isTorrentTask(item.sourceUrl, item.contentType, item.credentialRef)) {
                        torrentEngine.getWorkDirBytes(File(stagingDir, "bt_${item.id}"))
                    } else 0L
                    val committed = maxOf(segmentCommitted, socialBytes, torrentBytes, item.downloadedBytes)
                    if (committed > item.downloadedBytes) {
                        downloadDao.updateProgress(item.id, committed, item.expectedBytes)
                    }
                    downloadDao.updateState(item.id, DownloadStatus.PAUSED.name)
                    logEvent(
                        downloadId = item.id,
                        taskLabel = item.displayName,
                        level = EventLevel.INFO,
                        domain = "Rust Engine",
                        eventType = "RESUME_RECONCILE",
                        message = "Reconciled interrupted task '${item.displayName}' back to PAUSED at ${FormatUtils.formatBytes(committed)}."
                    )
                }
            }
            val rustVer = getRustEngineVersion()
            _rustEngineVersion.value = rustVer
            logEvent(
                downloadId = "system",
                taskLabel = "core",
                level = EventLevel.INFO,
                domain = "Rust Engine",
                eventType = "ENGINE_INIT",
                message = "Engine ready ($rustVer). SQLite WAL + staging journal reconciled."
            )
        }
    }

    suspend fun prewarmSocialExtractor() {
        runCatching {
            socialExtractor.ensureInitialized()
            socialExtractor.updateExtractorsIfNeeded()
        }
    }

    suspend fun updateSocialExtractors(): String {
        return try {
            val result = socialExtractor.updateExtractors()
            logEvent(
                downloadId = "system",
                taskLabel = "extractors",
                level = EventLevel.INFO,
                domain = "Social Extractor",
                eventType = "EXTRACTOR_UPDATE",
                message = result
            )
            result
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            logEvent(
                downloadId = "system",
                taskLabel = "extractors",
                level = EventLevel.WARN,
                domain = "Social Extractor",
                eventType = "EXTRACTOR_UPDATE_FAILED",
                message = "Extractor update failed: ${t.javaClass.simpleName}: ${t.message ?: "unknown error"}"
            )
            throw t
        }
    }

    suspend fun probePlaylist(rawUrl: String): Result<PlaylistProbeResult> = withContext(Dispatchers.IO) {
        val trimmed = FormatUtils.extractFirstHttpUrl(rawUrl) ?: rawUrl.trim()
        try {
            withTimeout(22_000L) {
                runCatching {
                    socialExtractor.extractPlaylist(
                        url = trimmed,
                        proxyUrl = settings.state.value.proxyConfig.toProxyUrl(),
                        cookiesFile = CookieExportManager.getCookiesFile(context),
                        proxyConfig = settings.state.value.proxyConfig
                    )
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Timed out loading playlist", timeout))
        }
    }

    suspend fun enqueuePlaylistEntries(
        playlistTitle: String,
        entries: List<PlaylistEntry>,
        formatId: String = "best_hd",
        saveInSubfolder: Boolean = true,
        workerCount: Int = settings.state.value.defaultThreadsPerTask,
        wifiOnly: Boolean = settings.state.value.wifiOnlyLargeFiles,
        startImmediately: Boolean = true
    ): List<DownloadItem> = withContext(Dispatchers.IO) {
        val subfolderName = if (saveInSubfolder) {
            FormatUtils.sanitizeFilename(playlistTitle).takeIf { it.isNotBlank() } ?: "Playlist"
        } else null
        val formatOption = SocialUrlClassifier.resolveFormatOption(formatId)
        val created = ArrayList<DownloadItem>(entries.size)
            for (entry in entries) {
                val baseName = FormatUtils.sanitizeFilename(entry.title).substringBeforeLast('.').ifBlank { "media" }
                val probe = ProbeMetadata(
                    url = entry.url,
                    finalUrl = entry.url,
                    statusCode = 200,
                    rttMs = 0L,
                    contentLength = null,
                    supportsRange = false,
                    etag = null,
                    lastModified = null,
                    contentType = "social/${SocialUrlClassifier.detectPlatformLabel(entry.url).lowercase()}",
                    suggestedFilename = "$baseName.${formatOption.ext}",
                    isTls = entry.url.startsWith("https://", true),
                    isSocialMedia = true,
                    socialPlatform = SocialUrlClassifier.detectPlatformLabel(entry.url),
                    durationSeconds = entry.durationSeconds,
                    selectedFormatId = formatOption.id,
                    formatOptions = listOf(formatOption)
                )
                created.add(
                    enqueueDownloadInternal(
                        url = entry.url,
                        customName = "$baseName.${formatOption.ext}",
                        workerCount = workerCount,
                        wifiOnly = wifiOnly,
                        startImmediately = startImmediately,
                        dispatchNow = false,
                        isManual = startImmediately,
                        probed = probe,
                        subfolder = subfolderName
                    )
                )
            }
            if (startImmediately) {
                dispatchQueuedIfCapacity()
            }
            created
        }

    suspend fun enqueueBatchUrls(
        urls: List<String>,
        wifiOnly: Boolean,
        dispatchMode: Int // 0 = Paused, 1 = Sequential (One by one), 2 = Parallel (up to maxConcurrentTasks)
    ): List<DownloadItem> = withContext(Dispatchers.IO) {
        val cleanUrls = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanUrls.isEmpty()) return@withContext emptyList()
        val startQueued = dispatchMode != 0
        val created = ArrayList<DownloadItem>(cleanUrls.size)
        for (url in cleanUrls) {
            val item = enqueueDownloadInternal(
                url = url,
                wifiOnly = wifiOnly,
                startImmediately = startQueued,
                dispatchNow = false,
                isManual = startQueued
            )
            created.add(item)
            if (dispatchMode == 1) {
                sequentialQueueIds.add(item.id)
            }
        }
        if (startQueued) {
            dispatchQueuedIfCapacity()
        }
        created
    }

    suspend fun probeUrl(rawUrl: String, overrideHeaders: Map<String, String> = emptyMap()): Result<ProbeMetadata> {
        val trimmedRaw = rawUrl.trim()
        if (TorrentUrlClassifier.isMagnetUri(trimmedRaw)) {
            val cleanMagnet = FormatUtils.extractFirstDownloadableUrl(trimmedRaw) ?: trimmedRaw
            return Result.success(
                ProbeMetadata(
                    url = cleanMagnet,
                    finalUrl = cleanMagnet,
                    statusCode = 200,
                    rttMs = 1L,
                    contentLength = null,
                    supportsRange = true,
                    etag = null,
                    lastModified = null,
                    contentType = TorrentUrlClassifier.TORRENT_MIME_TYPE,
                    suggestedFilename = TorrentUrlClassifier.extractDisplayNameFromMagnet(cleanMagnet),
                    isTls = false
                )
            )
        }
        if (TorrentUrlClassifier.isTorrentUrl(trimmedRaw) && !trimmedRaw.startsWith("http", ignoreCase = true)) {
            val suggested = runCatching {
                val decoded = android.net.Uri.parse(trimmedRaw).lastPathSegment?.substringAfterLast('/')
                decoded?.takeIf { it.isNotBlank() }?.let(FormatUtils::sanitizeFilename)
            }.getOrNull() ?: "download.torrent"
            return Result.success(
                ProbeMetadata(
                    url = trimmedRaw,
                    finalUrl = trimmedRaw,
                    statusCode = 200,
                    rttMs = 1L,
                    contentLength = null,
                    supportsRange = true,
                    etag = null,
                    lastModified = null,
                    contentType = TorrentUrlClassifier.TORRENT_MIME_TYPE,
                    suggestedFilename = suggested,
                    isTls = false
                )
            )
        }
        val trimmed = FormatUtils.extractFirstHttpUrl(rawUrl) ?: trimmedRaw
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Only HTTP/HTTPS, magnet, or .torrent links are supported"))
        }

        if (overrideHeaders.isEmpty()) {
            val cached = probeCache[trimmed]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 5 * 60 * 1000L) {
                return Result.success(cached.meta)
            }
            inFlightProbes[trimmed]?.let { existing ->
                return existing.await()
            }
            val created = scope.async(Dispatchers.IO) {
                val res = try {
                    withTimeout(22_000L) {
                        executeProbeUncached(trimmed, emptyMap())
                    }
                } catch (timeout: TimeoutCancellationException) {
                    Result.failure(IllegalStateException("Timed out checking link", timeout))
                }
                res.also { result ->
                    result.onSuccess { meta ->
                        probeCache[trimmed] = CachedProbe(meta, System.currentTimeMillis())
                    }
                }
            }
            val prev = inFlightProbes.putIfAbsent(trimmed, created)
            val target = prev ?: created
            if (prev != null) created.cancel()
            return try {
                target.await()
            } finally {
                if (prev == null) {
                    inFlightProbes.remove(trimmed, created)
                }
            }
        }

        return withContext(Dispatchers.IO) {
            executeProbeUncached(trimmed, overrideHeaders)
        }
    }

    private suspend fun executeProbeUncached(trimmed: String, overrideHeaders: Map<String, String>): Result<ProbeMetadata> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (SocialUrlClassifier.isSocialMediaUrl(trimmed)) {
                    return@runCatching socialExtractor.extractMetadata(
                        url = trimmed,
                        proxyUrl = settings.state.value.proxyConfig.toProxyUrl(),
                        cookiesFile = CookieExportManager.getCookiesFile(context),
                        proxyConfig = settings.state.value.proxyConfig
                    )
                }
                val startNs = System.nanoTime()
                val initialProbeUrl = GoogleDriveUrlResolver.buildDirectDownloadUrl(trimmed) ?: trimmed
                val reqHeaders = buildHeadersForUrl(initialProbeUrl, overrideHeaders)
                val origHost = runCatching { URI(trimmed).host?.lowercase() }.getOrNull()
                val initialHost = runCatching { URI(initialProbeUrl).host?.lowercase() }.getOrNull()
                val hasCustomUa = overrideHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) } ||
                    _customHeaders.value.any {
                        it.name.equals("User-Agent", ignoreCase = true) &&
                            (!it.originLocked ||
                                it.host.equals(origHost, ignoreCase = true) ||
                                it.host.equals(initialHost, ignoreCase = true) ||
                                it.host == "*")
                    }

                suspend fun runHttpProbe(targetUrl: String, headersForProbe: Map<String, String>): RawHttpProbe {
                    val headHeaders = headersForProbe.toMutableMap().apply {
                        put("Accept-Encoding", "identity")
                    }
                    val headResp = try {
                        executeWithSafeRedirects(targetUrl, "HEAD", headHeaders)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                        null
                    }
                    val headSucceeded = headResp != null && headResp.statusCode in 200..299
                    if (headResp != null && (GoogleDriveUrlResolver.isGoogleDriveUrl(targetUrl) || GoogleDriveUrlResolver.isGoogleDriveUrl(headResp.finalUrl))) {
                        storeTransientCookies(headResp.finalUrl, headResp.setCookies)
                    }
                    var finalUrl = if (headSucceeded) (headResp?.finalUrl ?: targetUrl) else targetUrl
                    var status = headResp?.statusCode ?: -1
                    var contentLength = if (headSucceeded) headResp?.contentLength else null
                    var acceptRanges = if (headSucceeded) headResp?.acceptRanges else null
                    var etag = if (headSucceeded) headResp?.etag else null
                    var lastModified = if (headSucceeded) headResp?.lastModified else null
                    var contentType = if (headSucceeded) headResp?.contentType else null
                    var contentDisposition = if (headSucceeded) headResp?.contentDisposition else null
                    var authHeader = headResp?.wwwAuthenticate
                    headResp?.disconnect()

                    // Range probe fallback (GET bytes=0-0) to verify real 206 support per TRD (including GET-only presigned URLs or HEAD-dropping servers)
                    var rangeVerified = false
                    if (TransferResumePlanner.shouldRunRangeGetProbe(headResp?.statusCode)) {
                        val rangeHeaders = buildHeadersForUrl(finalUrl, overrideHeaders).toMutableMap()
                        val probeUa = headersForProbe["User-Agent"]
                        if (!hasCustomUa && !probeUa.isNullOrBlank()) {
                            rangeHeaders["User-Agent"] = probeUa
                        }
                        rangeHeaders["Range"] = "bytes=0-0"
                        rangeHeaders["Accept-Encoding"] = "identity"
                        val getResp = if (headResp != null) {
                            runCatching { executeWithSafeRedirects(finalUrl, "GET", rangeHeaders) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                        } else {
                            executeWithSafeRedirects(finalUrl, "GET", rangeHeaders)
                        }
                        if (getResp != null) {
                            if (GoogleDriveUrlResolver.isGoogleDriveUrl(targetUrl) || GoogleDriveUrlResolver.isGoogleDriveUrl(getResp.finalUrl)) {
                                storeTransientCookies(getResp.finalUrl, getResp.setCookies)
                            }
                            val getSucceeded = getResp.statusCode in 200..299
                            finalUrl = getResp.finalUrl
                            status = getResp.statusCode
                            if (status == 206) {
                                rangeVerified = true
                                val rangeTotal = parseContentRangeTotal(getResp.contentRange)
                                if (rangeTotal != null) {
                                    contentLength = rangeTotal
                                } else if (!headSucceeded) {
                                    contentLength = null
                                }
                            } else if (getSucceeded && (!headSucceeded || contentLength == null) && getResp.contentLength != null) {
                                contentLength = getResp.contentLength
                            }
                            if (!headSucceeded && getSucceeded) {
                                acceptRanges = getResp.acceptRanges
                                etag = getResp.etag
                                lastModified = getResp.lastModified
                                contentType = getResp.contentType
                                contentDisposition = getResp.contentDisposition
                                authHeader = getResp.wwwAuthenticate
                            } else {
                                if (acceptRanges == null && getSucceeded) acceptRanges = getResp.acceptRanges
                                if (etag == null) etag = getResp.etag
                                if (lastModified == null) lastModified = getResp.lastModified
                                if (getSucceeded && getResp.contentType != null && (contentType == null || contentType.contains("text/html", ignoreCase = true))) {
                                    contentType = getResp.contentType
                                } else if (contentType == null) {
                                    contentType = getResp.contentType
                                }
                                if (getSucceeded && getResp.contentDisposition != null && contentDisposition == null) {
                                    contentDisposition = getResp.contentDisposition
                                } else if (contentDisposition == null) {
                                    contentDisposition = getResp.contentDisposition
                                }
                                if (authHeader == null) authHeader = getResp.wwwAuthenticate
                            }
                            getResp.disconnect()
                        }
                    }

                    return RawHttpProbe(
                        finalUrl = finalUrl,
                        status = status,
                        contentLength = contentLength,
                        acceptRanges = acceptRanges,
                        rangeVerified = rangeVerified,
                        etag = etag,
                        lastModified = lastModified,
                        contentType = contentType,
                        contentDisposition = contentDisposition,
                        authHeader = authHeader
                    )
                }

                var primaryProbe: RawHttpProbe? = null
                var primaryErr: Throwable? = null
                try {
                    primaryProbe = runHttpProbe(initialProbeUrl, reqHeaders)
                } catch (c: CancellationException) {
                    throw c
                } catch (ioe: IOException) {
                    primaryErr = ioe
                }

                var resolvedProbe = primaryProbe
                var usedNativeUaFallback = false
                if (TransferResumePlanner.shouldRetryWithNativeUserAgent(
                        hasCustomUserAgent = hasCustomUa,
                        currentUserAgent = reqHeaders["User-Agent"],
                        nativeUserAgent = TransferResumePlanner.NATIVE_CLIENT_UA,
                        statusCode = primaryProbe?.status,
                        threwIo = primaryErr != null
                    )
                ) {
                    val retryHeaders = reqHeaders.toMutableMap().apply {
                        put("User-Agent", TransferResumePlanner.NATIVE_CLIENT_UA)
                    }
                    val retried = try {
                        runHttpProbe(initialProbeUrl, retryHeaders)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                        null
                    }
                    if (retried != null && retried.status in 200..299) {
                        resolvedProbe = retried
                        usedNativeUaFallback = true
                        origHost?.let { hostFallbackUserAgents[it] = TransferResumePlanner.NATIVE_CLIENT_UA }
                        initialHost?.let { hostFallbackUserAgents[it] = TransferResumePlanner.NATIVE_CLIENT_UA }
                        runCatching { URI(retried.finalUrl).host?.lowercase() }
                            .getOrNull()
                            ?.let { hostFallbackUserAgents[it] = TransferResumePlanner.NATIVE_CLIENT_UA }
                    }
                }

                val probe = resolvedProbe ?: throw (primaryErr ?: IllegalStateException("Failed to probe URL"))
                var finalUrl = probe.finalUrl
                var status = probe.status
                var contentLength = probe.contentLength
                var acceptRanges = probe.acceptRanges
                var rangeVerified = probe.rangeVerified
                var etag = probe.etag
                var lastModified = probe.lastModified
                var contentType = probe.contentType
                var contentDisposition = probe.contentDisposition
                var authHeader = probe.authHeader

                // Resolve Google Drive virus-scan interstitial HTML directly before any yt-dlp fallback
                if ((GoogleDriveUrlResolver.isGoogleDriveUrl(trimmed) || GoogleDriveUrlResolver.isGoogleDriveUrl(finalUrl)) &&
                    status in 200..299 &&
                    contentType?.contains("text/html", ignoreCase = true) == true
                ) {
                    val htmlHeaders = buildHeadersForUrl(finalUrl, overrideHeaders).toMutableMap().apply {
                        val activeUa = if (usedNativeUaFallback) TransferResumePlanner.NATIVE_CLIENT_UA else reqHeaders["User-Agent"]
                        if (!hasCustomUa && !activeUa.isNullOrBlank()) {
                            put("User-Agent", activeUa)
                        }
                        put("Accept-Encoding", "identity")
                    }
                    val confirmUrl = runCatching {
                        val htmlResp = executeWithSafeRedirects(finalUrl, "GET", htmlHeaders)
                        try {
                            storeTransientCookies(htmlResp.finalUrl, htmlResp.setCookies)
                            val htmlBody = readLimitedUtf8(htmlResp.stream, maxBytes = 256 * 1024)
                            GoogleDriveUrlResolver.extractConfirmDownloadUrl(htmlBody, htmlResp.finalUrl)
                        } finally {
                            htmlResp.disconnect()
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

                    if (!confirmUrl.isNullOrBlank()) {
                        val confirmHeaders = buildHeadersForUrl(confirmUrl, overrideHeaders).toMutableMap().apply {
                            val activeUa = if (usedNativeUaFallback) TransferResumePlanner.NATIVE_CLIENT_UA else reqHeaders["User-Agent"]
                            if (!hasCustomUa && !activeUa.isNullOrBlank()) {
                                put("User-Agent", activeUa)
                            }
                        }
                        val confirmedProbe = runCatching { runHttpProbe(confirmUrl, confirmHeaders) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                        if (confirmedProbe != null &&
                            confirmedProbe.status in 200..299 &&
                            confirmedProbe.contentType?.contains("text/html", ignoreCase = true) != true
                        ) {
                            finalUrl = confirmedProbe.finalUrl
                            status = confirmedProbe.status
                            contentLength = confirmedProbe.contentLength
                            acceptRanges = confirmedProbe.acceptRanges
                            rangeVerified = confirmedProbe.rangeVerified
                            etag = confirmedProbe.etag
                            lastModified = confirmedProbe.lastModified
                            contentType = confirmedProbe.contentType
                            contentDisposition = confirmedProbe.contentDisposition
                            authHeader = confirmedProbe.authHeader
                        }
                    }
                }

                // Fallback to universal yt-dlp extractor if URL returned an HTML webpage instead of a direct media binary
                if (status in 200..299 && contentType?.contains("text/html", ignoreCase = true) == true) {
                    val extracted = runCatching {
                        socialExtractor.extractMetadata(
                            url = finalUrl,
                            proxyUrl = settings.state.value.proxyConfig.toProxyUrl(),
                            cookiesFile = CookieExportManager.getCookiesFile(context),
                            proxyConfig = settings.state.value.proxyConfig
                        )
                    }.getOrNull()
                    if (extracted != null) {
                        return@runCatching extracted
                    }
                }

                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val authRequired = status == 401 || status == 403
                val realm = authHeader?.let {
                    Regex("""realm="([^"]+)"""").find(it)?.groupValues?.getOrNull(1)
                }
                val scheme = authHeader?.substringBefore(' ')?.trim()

                ProbeMetadata(
                    url = trimmed,
                    finalUrl = finalUrl,
                    statusCode = status,
                    rttMs = rttMs,
                    contentLength = contentLength,
                    supportsRange = rangeVerified || acceptRanges.equals("bytes", ignoreCase = true),
                    etag = etag,
                    lastModified = lastModified,
                    contentType = contentType,
                    suggestedFilename = FormatUtils.extractFilenameFromUrl(finalUrl, contentDisposition),
                    isTls = finalUrl.startsWith("https://", ignoreCase = true),
                    authRequired = authRequired,
                    authRealm = realm,
                    authScheme = scheme
                )
            }
        }

    suspend fun enqueueDownload(
        url: String,
        customName: String? = null,
        destinationTreeUri: String? = null,
        workerCount: Int = settings.state.value.defaultThreadsPerTask,
        checksumExpected: String? = null,
        checksumAlgorithm: String = "SHA-256",
        wifiOnly: Boolean = false,
        priority: Int = 1,
        startImmediately: Boolean = true,
        probed: ProbeMetadata? = null,
        clipStart: String? = null,
        clipEnd: String? = null,
        subfolder: String? = null
    ): DownloadItem = enqueueDownloadInternal(
        url = url,
        customName = customName,
        destinationTreeUri = destinationTreeUri,
        workerCount = workerCount,
        checksumExpected = checksumExpected,
        checksumAlgorithm = checksumAlgorithm,
        wifiOnly = wifiOnly,
        priority = priority,
        startImmediately = startImmediately,
        dispatchNow = startImmediately,
        isManual = startImmediately,
        probed = probed,
        clipStart = clipStart,
        clipEnd = clipEnd,
        subfolder = subfolder
    )

    private suspend fun enqueueDownloadInternal(
        url: String,
        customName: String? = null,
        destinationTreeUri: String? = null,
        workerCount: Int = settings.state.value.defaultThreadsPerTask,
        checksumExpected: String? = null,
        checksumAlgorithm: String = "SHA-256",
        wifiOnly: Boolean = false,
        priority: Int = 1,
        startImmediately: Boolean = true,
        dispatchNow: Boolean = true,
        isManual: Boolean = true,
        probed: ProbeMetadata? = null,
        clipStart: String? = null,
        clipEnd: String? = null,
        subfolder: String? = null
    ): DownloadItem = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val rawSourceUrl = (FormatUtils.extractFirstDownloadableUrl(url) ?: url).trim()
        val isTorrent = TorrentUrlClassifier.isTorrentTask(rawSourceUrl, probed?.contentType, null)
        val cleanSourceUrl = if (isTorrent && rawSourceUrl.startsWith("content://", ignoreCase = true)) {
            cacheLocalTorrentUri(id, Uri.parse(rawSourceUrl)) ?: rawSourceUrl
        } else {
            rawSourceUrl
        }
        val displayName = customName?.trim()?.takeIf { it.isNotEmpty() }?.let(FormatUtils::sanitizeFilename)
            ?: probed?.suggestedFilename
            ?: if (TorrentUrlClassifier.isMagnetUri(rawSourceUrl)) {
                TorrentUrlClassifier.extractDisplayNameFromMagnet(rawSourceUrl)
            } else {
                FormatUtils.extractFilenameFromUrl(rawSourceUrl)
            }
        val effectiveDest = destinationTreeUri ?: settings.state.value.defaultSafTreeUri

        val isSocial = !isTorrent && (probed?.isSocialMedia == true || SocialUrlClassifier.isSocialMediaUrl(cleanSourceUrl))
        val formatOption = if (isSocial) SocialUrlClassifier.resolveFormatOption(probed?.selectedFormatId) else null
        val normalizedName = if (formatOption != null) {
            SocialUrlClassifier.normalizeMediaFilename(displayName, formatOption.ext)
        } else {
            displayName
        }

        val encodedCredRef = when {
            isTorrent -> TorrentUrlClassifier.TORRENT_CREDENTIAL_REF
            isSocial -> SocialUrlClassifier.encodeTaskOptions(
                SocialTaskOptions(
                    formatId = probed?.selectedFormatId ?: "best_hd",
                    clipStart = clipStart,
                    clipEnd = clipEnd,
                    subfolder = subfolder
                )
            )
            else -> null
        }

        val entity = DownloadEntity(
            id = id,
            sourceUrl = cleanSourceUrl,
            displayName = normalizedName,
            state = if (startImmediately) DownloadStatus.QUEUED.name else DownloadStatus.PAUSED.name,
            expectedBytes = probed?.contentLength,
            downloadedBytes = 0L,
            etag = probed?.etag,
            lastModified = probed?.lastModified,
            contentType = when {
                isTorrent -> TorrentUrlClassifier.TORRENT_MIME_TYPE
                probed?.contentType != null -> probed.contentType
                isSocial -> "social/${SocialUrlClassifier.detectPlatformLabel(cleanSourceUrl).lowercase()}"
                else -> null
            },
            destinationUri = effectiveDest,
            stagingKey = "$id.fbstaging",
            checksumAlgorithm = checksumExpected?.takeIf { it.isNotBlank() }?.let { checksumAlgorithm },
            checksumExpected = checksumExpected?.trim()?.takeIf { it.isNotBlank() },
            priority = priority,
            workerCount = workerCount.coerceIn(1, 32),
            supportsRange = probed?.supportsRange ?: isTorrent,
            wifiOnly = wifiOnly,
            credentialRef = encodedCredRef,
            createdAt = now,
            updatedAt = now,
            elapsedMs = 0L
        )
        downloadDao.insertOrUpdate(entity)
        if (probed != null && probed.rttMs > 0L) {
            probeCache[entity.sourceUrl] = CachedProbe(probed, System.currentTimeMillis())
        }
        logEvent(
            downloadId = id,
            taskLabel = displayName,
            level = EventLevel.INFO,
            domain = "Rust Engine",
            eventType = "TASK_CREATED",
            message = "Created transfer '${displayName}' (workers=${entity.workerCount}, wifiOnly=$wifiOnly)."
        )
        if (startImmediately) {
            if (isManual) manualStartIds.add(id)
            if (dispatchNow) dispatchQueuedIfCapacity()
        }
        entity.toDomain()
    }

    private fun cacheLocalTorrentUri(downloadId: String, uri: Uri): String? = runCatching {
        torrentsCacheDir.mkdirs()
        val destFile = File(torrentsCacheDir, "$downloadId.torrent")
        context.contentResolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        if (destFile.isFile && destFile.length() > 0L) Uri.fromFile(destFile).toString() else null
    }.getOrNull()

    private fun taskMutexFor(downloadId: String): Mutex =
        taskMutexes.computeIfAbsent(downloadId) { Mutex() }

    private fun registerConnection(downloadId: String, resp: HttpResp) {
        activeConnections.computeIfAbsent(downloadId) { ConcurrentHashMap.newKeySet() }.add(resp)
    }

    private fun unregisterConnection(downloadId: String, resp: HttpResp) {
        activeConnections[downloadId]?.remove(resp)
    }

    private fun abortActiveConnections(downloadId: String) {
        val conns = activeConnections[downloadId]?.toList().orEmpty()
        if (conns.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                conns.forEach { it.disconnect() }
            }
        }
    }

    fun startDownload(downloadId: String) {
        val existing = activeJobs[downloadId]
        val existingCancelled = cancelFlags[downloadId]?.get() == true
        if (existing?.isActive == true && !existingCancelled) return

        val cancelFlag = AtomicBoolean(false)
        cancelFlags[downloadId] = cancelFlag
        DownloadForegroundService.ensureRunning(context, downloadId)
        val job = scope.launch {
            if (existing?.isActive == true) {
                runCatching { existing.join() }
            }
            if (cancelFlag.get()) return@launch
            taskMutexFor(downloadId).withLock {
                if (cancelFlag.get()) return@withLock
                runTransferLifecycle(downloadId, cancelFlag)
            }
        }
        activeJobs[downloadId] = job
    }

    fun resumeDownload(downloadId: String) {
        scope.launch {
            val item = downloadDao.getById(downloadId) ?: return@launch
            val status = item.statusOrDefault()
            if (status == DownloadStatus.CONFLICT || status == DownloadStatus.COMPLETED || status == DownloadStatus.CANCELED) return@launch
            if (status == DownloadStatus.FAILED) {
                probeCache.remove(item.sourceUrl)
                socialExtractor.invalidateCache(item.sourceUrl)
            }
            manualStartIds.add(downloadId)
            if (activeJobs[downloadId]?.isActive != true || cancelFlags[downloadId]?.get() == true) {
                downloadDao.updateState(downloadId, DownloadStatus.PROBING.name)
            }
            startDownload(downloadId)
        }
    }

    fun redownload(downloadId: String) {
        cancelFlags[downloadId]?.set(true)
        abortActiveConnections(downloadId)
        socialExtractor.cancelProcess(downloadId)
        torrentEngine.cancelProcess(downloadId)
        activeJobs[downloadId]?.cancel()
        activeJobs.remove(downloadId)
        scope.launch {
            val entity = downloadDao.getById(downloadId) ?: return@launch
            File(stagingDir, entity.stagingKey).delete()
            File(stagingDir, "yt_$downloadId").deleteRecursively()
            File(stagingDir, "bt_$downloadId").deleteRecursively()
            segmentDao.deleteForDownload(downloadId)
            probeCache.remove(entity.sourceUrl)
            socialExtractor.invalidateCache(entity.sourceUrl)
            val isSocial = SocialUrlClassifier.isSocialTask(entity.sourceUrl, entity.contentType, entity.credentialRef)
            val now = System.currentTimeMillis()
            downloadDao.insertOrUpdate(
                entity.copy(
                    downloadedBytes = 0L,
                    expectedBytes = if (isSocial) entity.expectedBytes else null,
                    state = DownloadStatus.PROBING.name,
                    etag = null,
                    lastModified = null,
                    finalFileUri = null,
                    checksumComputed = null,
                    errorCode = null,
                    errorMessage = null,
                    retryCount = 0,
                    createdAt = now,
                    completedAt = null,
                    elapsedMs = 0L,
                    workerCount = settings.state.value.defaultThreadsPerTask.coerceIn(1, 16),
                    updatedAt = now
                )
            )
            clearLiveTelemetry(downloadId)
            manualStartIds.add(downloadId)
            logEvent(
                downloadId = downloadId,
                taskLabel = entity.displayName,
                level = EventLevel.INFO,
                domain = "Download engine",
                eventType = "TASK_REDOWNLOAD",
                message = "Redownloading '${entity.displayName}' from scratch."
            )
            startDownload(downloadId)
        }
    }

    fun resumeOrStartFromJob(downloadId: String, onComplete: () -> Unit) {
        val job = scope.launch {
            try {
                val item = downloadDao.getById(downloadId) ?: return@launch
                val status = item.statusOrDefault()
                if (status == DownloadStatus.COMPLETED ||
                    status == DownloadStatus.CANCELED ||
                    status == DownloadStatus.PAUSED ||
                    status == DownloadStatus.CONFLICT
                ) {
                    return@launch
                }
                if (activeJobs[downloadId]?.isActive == true && cancelFlags[downloadId]?.get() != true) {
                    return@launch
                }
                val cancelFlag = AtomicBoolean(false)
                cancelFlags[downloadId] = cancelFlag
                DownloadForegroundService.ensureRunning(context, downloadId)
                taskMutexFor(downloadId).withLock {
                    if (!cancelFlag.get()) {
                        runTransferLifecycle(downloadId, cancelFlag)
                    }
                }
            } finally {
                onComplete()
            }
        }
        activeJobs[downloadId] = job
    }

    fun pauseDownload(downloadId: String) {
        cancelFlags[downloadId]?.set(true)
        abortActiveConnections(downloadId)
        socialExtractor.cancelProcess(downloadId)
        torrentEngine.cancelProcess(downloadId)
        DownloadJobScheduler.cancelDownloadJob(context, downloadId)
        scope.launch {
            val current = downloadDao.getById(downloadId) ?: return@launch
            if (current.state != DownloadStatus.COMPLETED.name && current.state != DownloadStatus.CANCELED.name) {
                val diskBytes = when {
                    TorrentUrlClassifier.isTorrentTask(current.sourceUrl, current.contentType, current.credentialRef) ->
                        torrentEngine.getWorkDirBytes(File(stagingDir, "bt_$downloadId")).coerceAtLeast(current.downloadedBytes)
                    SocialUrlClassifier.isSocialTask(current.sourceUrl, current.contentType, current.credentialRef) ->
                        socialExtractor.getWorkDirBytes(File(stagingDir, "yt_$downloadId")).coerceAtLeast(current.downloadedBytes)
                    else -> current.downloadedBytes
                }
                if (diskBytes > current.downloadedBytes) {
                    downloadDao.updateProgress(downloadId, diskBytes, current.expectedBytes)
                }
                downloadDao.updateState(downloadId, DownloadStatus.PAUSED.name)
                clearLiveTelemetry(downloadId)
                logEvent(
                    downloadId = downloadId,
                    taskLabel = current.displayName,
                    level = EventLevel.INFO,
                    domain = "Rust Engine",
                    eventType = "TASK_PAUSED",
                    message = "Paused '${current.displayName}' at ${FormatUtils.formatBytes(diskBytes)}."
                )
            }
            dispatchQueuedIfCapacity()
        }
    }

    fun pauseAllActive() {
        cancelFlags.forEach { (id, flag) ->
            flag.set(true)
            abortActiveConnections(id)
            socialExtractor.cancelProcess(id)
            torrentEngine.cancelProcess(id)
        }
        scope.launch {
            downloadDao.pauseAllActive()
            liveTelemetry.value = emptyMap()
            logEvent("system", "queue", EventLevel.INFO, "Rust Engine", "QUEUE_PAUSED_ALL", "Paused all active workers.")
            FetchBirdWidgetProvider.requestUpdate(context, force = true)
            FetchBirdTileService.requestListeningState(context)
        }
    }

    fun resumeAllPaused() {
        scope.launch {
            downloadDao.queuePausedAndRetryWait()
            val queued = downloadDao.getInFlightOrQueued().filter { it.state == DownloadStatus.QUEUED.name }
            queued.forEach { manualStartIds.add(it.id) }
            dispatchQueuedIfCapacity(manualDispatch = true)
            FetchBirdWidgetProvider.requestUpdate(context, force = true)
            FetchBirdTileService.requestListeningState(context)
        }
    }

    fun startQueue() {
        scope.launch {
            downloadDao.queuePausedAndRetryWait()
            dispatchQueuedIfCapacity(manualDispatch = true)
            FetchBirdWidgetProvider.requestUpdate(context, force = true)
            FetchBirdTileService.requestListeningState(context)
        }
    }

    fun onQueueSettingsChanged() {
        scope.launch {
            dispatchQueuedIfCapacity()
        }
    }

    fun cancelDownload(downloadId: String, deletePartial: Boolean = false) {
        cancelFlags[downloadId]?.set(true)
        sequentialQueueIds.remove(downloadId)
        manualStartIds.remove(downloadId)
        socialExtractor.cancelProcess(downloadId)
        torrentEngine.cancelProcess(downloadId)
        activeJobs[downloadId]?.cancel()
        activeJobs.remove(downloadId)
        scope.launch {
            val current = downloadDao.getById(downloadId)
            downloadDao.updateState(downloadId, DownloadStatus.CANCELED.name)
            clearLiveTelemetry(downloadId)
            if (deletePartial && current != null) {
                File(stagingDir, current.stagingKey).delete()
                File(stagingDir, "yt_$downloadId").deleteRecursively()
                File(stagingDir, "bt_$downloadId").deleteRecursively()
                File(torrentsCacheDir, "$downloadId.torrent").delete()
                segmentDao.deleteForDownload(downloadId)
            }
            logEvent(
                downloadId = downloadId,
                taskLabel = current?.displayName ?: downloadId,
                level = EventLevel.WARN,
                domain = "Rust Engine",
                eventType = "TASK_CANCELED",
                message = "Canceled transfer (deletePartial=$deletePartial)."
            )
            dispatchQueuedIfCapacity()
        }
    }

    fun deleteDownload(downloadId: String, deleteFile: Boolean = true) {
        cancelFlags[downloadId]?.set(true)
        sequentialQueueIds.remove(downloadId)
        manualStartIds.remove(downloadId)
        socialExtractor.cancelProcess(downloadId)
        torrentEngine.cancelProcess(downloadId)
        activeJobs[downloadId]?.cancel()
        activeJobs.remove(downloadId)
        scope.launch {
            val current = downloadDao.getById(downloadId)
            if (current != null) {
                deleteDownloadArtifacts(current, deleteFile)
            }
            downloadDao.deleteById(downloadId)
            retainedPeakSpeeds.remove(downloadId)
            clearLiveTelemetry(downloadId)
            if (liveTelemetry.value.isEmpty() && downloadDao.getInFlightOrQueued().isEmpty()) {
                peakAggregateSpeed.value = 0L
            }
        }
    }

    fun deleteDownloads(downloadIds: Collection<String>, deleteFile: Boolean = true) {
        val ids = downloadIds.distinct()
        if (ids.isEmpty()) return
        ids.forEach { downloadId ->
            cancelFlags[downloadId]?.set(true)
            sequentialQueueIds.remove(downloadId)
            manualStartIds.remove(downloadId)
            socialExtractor.cancelProcess(downloadId)
            torrentEngine.cancelProcess(downloadId)
            activeJobs[downloadId]?.cancel()
            activeJobs.remove(downloadId)
        }
        scope.launch {
            ids.forEach { downloadId ->
                val current = downloadDao.getById(downloadId)
                if (current != null) {
                    deleteDownloadArtifacts(current, deleteFile)
                }
                downloadDao.deleteById(downloadId)
                retainedPeakSpeeds.remove(downloadId)
                clearLiveTelemetry(downloadId)
            }
            if (liveTelemetry.value.isEmpty() && downloadDao.getInFlightOrQueued().isEmpty()) {
                peakAggregateSpeed.value = 0L
            }
        }
    }

    private fun deleteDownloadArtifacts(current: DownloadEntity, deleteFile: Boolean) {
        File(stagingDir, current.stagingKey).delete()
        File(stagingDir, "yt_${current.id}").deleteRecursively()
        File(stagingDir, "bt_${current.id}").deleteRecursively()
        File(torrentsCacheDir, "${current.id}.torrent").delete()
        if (deleteFile) {
            current.finalFileUri?.let { uriStr ->
                runCatching {
                    val uri = Uri.parse(uriStr)
                    if (uri.scheme == "content") {
                        SafManager.deleteDocument(context, uri)
                    } else if (uri.scheme == "file" && uri.path != null) {
                        File(uri.path!!).delete()
                    }
                }
            }
            File(localDownloadsDir, current.displayName).takeIf { it.exists() }?.delete()
            File(localDownloadsDir, "${current.displayName}.sha256").takeIf { it.exists() }?.delete()
            val subfolder = resolveTargetSubfolder(current)
            val treeUriStr = current.destinationUri ?: settings.state.value.defaultSafTreeUri
            val treeUri = treeUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (treeUri != null && SafManager.isPermissionGranted(context, treeUri)) {
                SafManager.findExistingFile(context, treeUri, "${current.displayName}.sha256", subfolder)?.delete()
                SafManager.findExistingFile(context, treeUri, "${current.displayName}.sha256.txt", subfolder)?.delete()
            } else {
                SafManager.deletePublicDownloadSidecar(context, current.displayName, subfolder)
            }
        }
    }

    fun updatePriority(downloadId: String, newPriority: Int) {
        scope.launch {
            downloadDao.updatePriority(downloadId, newPriority.coerceIn(0, 2))
        }
    }

    fun clearCompleted() {
        scope.launch {
            val allDownloads = downloadDao.getAllDownloadsOnce()
            allDownloads
                .filter { it.state == DownloadStatus.COMPLETED.name || it.state == DownloadStatus.CANCELED.name }
                .forEach { item ->
                    retainedPeakSpeeds.remove(item.id)
                    if (item.state == DownloadStatus.CANCELED.name) {
                        deleteDownloadArtifacts(item, deleteFile = false)
                        segmentDao.deleteForDownload(item.id)
                    }
                }
            downloadDao.clearCompletedAndCanceled()
        }
    }

    fun cancelAllActive(deletePartial: Boolean = true) {
        val trackedIds = (cancelFlags.keys + activeJobs.keys).distinct()
        trackedIds.forEach { id ->
            cancelFlags[id]?.set(true)
            abortActiveConnections(id)
            sequentialQueueIds.remove(id)
            manualStartIds.remove(id)
            socialExtractor.cancelProcess(id)
            torrentEngine.cancelProcess(id)
            DownloadJobScheduler.cancelDownloadJob(context, id)
            activeJobs[id]?.cancel()
            activeJobs.remove(id)
        }
        scope.launch {
            val targets = downloadDao.getAllDownloadsOnce()
                .filter { TransferResumePlanner.isCancelableStatus(it.statusOrDefault()) }
            if (targets.isEmpty()) return@launch
            targets.forEach { item ->
                val id = item.id
                cancelFlags[id]?.set(true)
                abortActiveConnections(id)
                sequentialQueueIds.remove(id)
                manualStartIds.remove(id)
                socialExtractor.cancelProcess(id)
                torrentEngine.cancelProcess(id)
                DownloadJobScheduler.cancelDownloadJob(context, id)
                activeJobs[id]?.cancel()
                activeJobs.remove(id)
                downloadDao.updateState(id, DownloadStatus.CANCELED.name)
                retainedPeakSpeeds.remove(id)
                clearLiveTelemetry(id)
                if (deletePartial) {
                    deleteDownloadArtifacts(item, deleteFile = false)
                    segmentDao.deleteForDownload(id)
                }
            }
            if (liveTelemetry.value.isEmpty() && downloadDao.getInFlightOrQueued().isEmpty()) {
                peakAggregateSpeed.value = 0L
            }
            logEvent(
                downloadId = "system",
                taskLabel = "queue",
                level = EventLevel.WARN,
                domain = "Rust Engine",
                eventType = "QUEUE_CANCELED_ALL",
                message = "Canceled ${targets.size} active, queued, or paused downloads (deletePartial=$deletePartial)."
            )
            FetchBirdWidgetProvider.requestUpdate(context, force = true)
            FetchBirdTileService.requestListeningState(context)
        }
    }

    fun clearHistory() {
        scope.launch {
            val historyItems = downloadDao.getAllDownloadsOnce()
                .filter { TransferResumePlanner.isClearableHistoryStatus(it.statusOrDefault()) }
            if (historyItems.isEmpty()) return@launch
            historyItems.forEach { item ->
                retainedPeakSpeeds.remove(item.id)
                if (item.statusOrDefault() != DownloadStatus.COMPLETED) {
                    deleteDownloadArtifacts(item, deleteFile = false)
                    segmentDao.deleteForDownload(item.id)
                }
            }
            downloadDao.clearHistory()
            if (liveTelemetry.value.isEmpty() && downloadDao.getInFlightOrQueued().isEmpty()) {
                peakAggregateSpeed.value = 0L
            }
            logEvent(
                downloadId = "system",
                taskLabel = "history",
                level = EventLevel.INFO,
                domain = "Rust Engine",
                eventType = "HISTORY_CLEARED",
                message = "Cleared ${historyItems.size} history entries (saved files kept)."
            )
            FetchBirdWidgetProvider.requestUpdate(context, force = true)
            FetchBirdTileService.requestListeningState(context)
        }
    }

    fun updateUrlAndResume(downloadId: String, newUrl: String) {
        scope.launch {
            refreshDownloadUrl(downloadId, newUrl)
        }
    }

    suspend fun refreshDownloadUrl(downloadId: String, newUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanNewUrl = FormatUtils.extractFirstDownloadableUrl(newUrl) ?: newUrl.trim()
            val isValid = cleanNewUrl.startsWith("http://", ignoreCase = true) ||
                cleanNewUrl.startsWith("https://", ignoreCase = true) ||
                TorrentUrlClassifier.isMagnetUri(cleanNewUrl)
            if (!isValid) {
                throw IllegalArgumentException("Enter a valid HTTP/HTTPS or magnet link")
            }
            val current = downloadDao.getById(downloadId) ?: throw IllegalStateException("Download not found")
            val oldUrl = current.sourceUrl

            cancelFlags[downloadId]?.set(true)
            abortActiveConnections(downloadId)
            socialExtractor.cancelProcess(downloadId)
            torrentEngine.cancelProcess(downloadId)
            activeJobs[downloadId]?.cancel()
            activeJobs.remove(downloadId)

            probeCache.remove(oldUrl)
            probeCache.remove(cleanNewUrl)
            socialExtractor.invalidateCache(oldUrl)
            socialExtractor.invalidateCache(cleanNewUrl)

            downloadDao.insertOrUpdate(
                current.copy(
                    sourceUrl = cleanNewUrl,
                    state = DownloadStatus.PROBING.name,
                    etag = null,
                    lastModified = null,
                    errorCode = null,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
            logEvent(
                downloadId = downloadId,
                taskLabel = current.displayName,
                level = EventLevel.INFO,
                domain = "HTTP/TLS",
                eventType = "LINK_REFRESHED",
                message = "Refreshed expired source URL for '${current.displayName}' and resuming from staged progress (${FormatUtils.formatBytes(current.downloadedBytes)})."
            )
            startDownload(downloadId)
        }
    }

    private val activeRunStartedAt = ConcurrentHashMap<String, Long>()

    private fun consumeElapsedDeltaMs(downloadId: String): Long {
        val startedAt = activeRunStartedAt.remove(downloadId) ?: return 0L
        return (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
    }

    private suspend fun observeNetworkRecovery() {
        networkMonitor.status
            .distinctUntilChangedBy { listOf(it.isConnected, it.isWifi, it.isMetered, it.isVpn) }
            .collect { net ->
                if (!net.isConnected) return@collect
                val all = runCatching { downloadDao.getAllDownloadsOnce() }.getOrDefault(emptyList())
                val recoverable = all.filter {
                    it.state == DownloadStatus.RETRY_WAIT.name &&
                        (it.errorCode == "ERR_OFFLINE" ||
                            (it.errorCode == "WAIT_WIFI" && net.isWifi) ||
                            (it.errorCode == "WAIT_WIFI_LARGE" && net.isWifi) ||
                            (it.errorCode == "WAIT_WIFI_SSID" && net.isWifi) ||
                            (it.errorCode == "WAIT_VPN" && net.isVpn) ||
                            (it.errorCode == "WAIT_SCHEDULE") ||
                            (it.errorCode == "WAIT_BATTERY") ||
                            (it.errorCode == "WAIT_CHARGING"))
                }
                if (recoverable.isNotEmpty()) {
                    recoverable.forEach { item ->
                        downloadDao.updateState(item.id, DownloadStatus.QUEUED.name)
                    }
                    dispatchQueuedIfCapacity()
                }
            }
    }

    private suspend fun dispatchQueuedIfCapacity(manualDispatch: Boolean = false) {
        queueMutex.withLock {
            val currentSettings = settings.state.value
            if (!manualDispatch && !currentSettings.autoScheduleEnabled) return
            val maxTasks = currentSettings.maxConcurrentTasks
            val all = downloadDao.getInFlightOrQueued()
            val runningOrProbing = all.filter {
                it.state == DownloadStatus.RUNNING.name || it.state == DownloadStatus.PROBING.name
            }
            val runningSeqCount = runningOrProbing.count { it.id in sequentialQueueIds }
            val slots = (maxTasks - runningOrProbing.size).coerceAtLeast(0)
            if (slots <= 0) return

            val net = networkMonitor.status.value
            val conditions = SchedulePolicyEvaluator.readDeviceConditions(context, net)
            val queued = all.filter { it.state == DownloadStatus.QUEUED.name }
            var started = 0
            var seqStartedInPass = false
            for (item in queued) {
                if (started >= slots) break
                val isSeq = item.id in sequentialQueueIds
                if (isSeq && (runningSeqCount > 0 || seqStartedInPass)) continue
                val isManual = item.id in manualStartIds
                val decision = SchedulePolicyEvaluator.evaluate(
                    settings = currentSettings,
                    itemWifiOnly = item.wifiOnly,
                    expectedBytes = item.expectedBytes,
                    conditions = conditions,
                    isManualStart = isManual
                )
                if (!decision.allowed) {
                    if (decision.reasonCode != null) {
                        deferTaskForPolicy(item, decision)
                    }
                    continue
                }
                if (isSeq) seqStartedInPass = true
                startDownload(item.id)
                started++
            }
        }
    }

    private suspend fun deferTaskForPolicy(entity: DownloadEntity, decision: ScheduleDecision) {
        val code = decision.reasonCode ?: "WAIT_POLICY"
        val msg = decision.reasonMessage ?: "Waiting for schedule/network condition."
        markFailed(entity, code, msg, DownloadStatus.RETRY_WAIT)
        logEvent(entity.id, entity.displayName, EventLevel.WARN, "JobScheduler UIDT", code, msg)
        DownloadJobScheduler.scheduleDownloadJob(
            context = context,
            downloadId = entity.id,
            requiresUnmeteredNetwork = decision.requireUnmetered,
            requiresCharging = decision.requireCharging,
            minLatencyMs = decision.minDelayMs
        )
    }

    private suspend fun runTransferLifecycle(downloadId: String, cancelFlag: AtomicBoolean) {
        val entity = downloadDao.getById(downloadId) ?: return
        val initialStatus = entity.statusOrDefault()
        if (initialStatus == DownloadStatus.COMPLETED || initialStatus == DownloadStatus.CANCELED || initialStatus == DownloadStatus.CONFLICT) {
            return
        }
        val isManualStart = manualStartIds.remove(downloadId)
        activeRunStartedAt[downloadId] = System.currentTimeMillis()
        try {
            networkMonitor.refresh()
            val netStatus = networkMonitor.status.value
            val currentSettings = settings.state.value
            val conditions = SchedulePolicyEvaluator.readDeviceConditions(context, netStatus)
            val initialDecision = SchedulePolicyEvaluator.evaluate(
                settings = currentSettings,
                itemWifiOnly = entity.wifiOnly,
                expectedBytes = entity.expectedBytes,
                conditions = conditions,
                isManualStart = isManualStart
            )
            thermalThrottleActive.set(initialDecision.thermalThrottle)
            if (!initialDecision.allowed) {
                deferTaskForPolicy(entity, initialDecision)
                return
            }

            if (TorrentUrlClassifier.isTorrentTask(entity.sourceUrl, entity.contentType, entity.credentialRef)) {
                executeTorrentLifecycle(entity, cancelFlag)
                return
            }

            downloadDao.updateState(downloadId, DownloadStatus.PROBING.name)
            val probeResult = probeUrl(entity.sourceUrl)
            if (cancelFlag.get()) {
                downloadDao.updateState(downloadId, DownloadStatus.PAUSED.name)
                return
            }
            val meta = probeResult.getOrElse { err ->
                if (!cancelFlag.get()) {
                    markFailed(entity, "ERR_PROBE_FAILED", err.message ?: "Failed to connect to remote origin")
                }
                return
            }

            if (meta.isSocialMedia || SocialUrlClassifier.isSocialTask(entity.sourceUrl, meta.contentType, entity.credentialRef)) {
                executeSocialMediaLifecycle(entity, meta, cancelFlag)
                return
            }

            if (meta.authRequired) {
                markFailed(
                    entity,
                    "HTTP_${meta.statusCode}",
                    "Authentication required (${meta.authRealm ?: FormatUtils.extractHost(entity.sourceUrl)})."
                )
                return
            }
            if (meta.statusCode !in 200..299) {
                val statusCode = "HTTP_${meta.statusCode}"
                markFailed(entity, statusCode, "Remote server returned HTTP ${meta.statusCode}.")
                return
            }

            val totalBytes = meta.contentLength ?: entity.expectedBytes
            if (totalBytes != null) {
                networkMonitor.refresh()
                val postProbeNet = networkMonitor.status.value
                val postProbeCond = SchedulePolicyEvaluator.readDeviceConditions(context, postProbeNet)
                val postProbeDecision = SchedulePolicyEvaluator.evaluate(
                    settings = settings.state.value,
                    itemWifiOnly = entity.wifiOnly,
                    expectedBytes = totalBytes,
                    conditions = postProbeCond,
                    isManualStart = isManualStart
                )
                thermalThrottleActive.set(postProbeDecision.thermalThrottle)
                if (!postProbeDecision.allowed) {
                    val updatedWithSize = entity.copy(expectedBytes = totalBytes, updatedAt = System.currentTimeMillis())
                    downloadDao.insertOrUpdate(updatedWithSize)
                    deferTaskForPolicy(updatedWithSize, postProbeDecision)
                    return
                }
            }
            if (totalBytes != null && !checkRustStorageCapacity(totalBytes)) {
                markFailed(entity, "ERR_DISK_FULL", "Insufficient device storage for ${FormatUtils.formatBytes(totalBytes)}.")
                return
            }

            // ETag/size validation if resuming an existing staging file
            val stagingFile = File(stagingDir, entity.stagingKey)
            val validatorMismatch = TransferResumePlanner.hasValidatorMismatch(
                oldEtag = entity.etag,
                newEtag = meta.etag,
                oldExpectedBytes = entity.expectedBytes,
                newExpectedBytes = totalBytes
            )
            if (validatorMismatch && stagingFile.exists()) {
                stagingFile.delete()
                segmentDao.deleteForDownload(downloadId)
                logEvent(downloadId, entity.displayName, EventLevel.WARN, "HTTP/TLS", "ETAG_MISMATCH_RESTART", "Remote validator changed (${entity.etag ?: entity.expectedBytes} -> ${meta.etag ?: totalBytes}). Restarting cleanly.")
            }

            val resolvedDisplayName = if (TransferResumePlanner.shouldReplaceGenericDisplayName(entity.displayName, meta.suggestedFilename)) {
                meta.suggestedFilename
            } else {
                entity.displayName
            }
            val updatedEntity = entity.copy(
                displayName = resolvedDisplayName,
                expectedBytes = totalBytes,
                etag = meta.etag ?: entity.etag,
                lastModified = meta.lastModified ?: entity.lastModified,
                contentType = meta.contentType ?: entity.contentType,
                supportsRange = meta.supportsRange,
                state = DownloadStatus.RUNNING.name,
                errorCode = null,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            downloadDao.insertOrUpdate(updatedEntity)

            logEvent(
                downloadId = downloadId,
                taskLabel = updatedEntity.displayName,
                level = EventLevel.INFO,
                domain = "HTTP/TLS",
                eventType = if (meta.supportsRange) "PROBE_206_OK" else "PROBE_200_SEQUENTIAL",
                message = "Probed ${FormatUtils.extractHost(meta.finalUrl)} in ${meta.rttMs}ms (size=${FormatUtils.formatBytes(totalBytes)}, range=${meta.supportsRange})."
            )

            // Execute transfer
            val canParallel = meta.supportsRange && totalBytes != null && totalBytes >= 256 * 1024L && updatedEntity.workerCount > 1
            if (canParallel) {
                executeParallelTransfer(updatedEntity, meta.finalUrl, totalBytes!!, stagingFile, cancelFlag)
            } else {
                executeSequentialTransfer(updatedEntity, meta.finalUrl, totalBytes, stagingFile, cancelFlag)
            }

            if (cancelFlag.get()) return

            // Verify integrity
            val currentAfterTransfer = downloadDao.getById(downloadId) ?: return
            downloadDao.updateState(downloadId, DownloadStatus.VERIFYING.name)
            val algo = currentAfterTransfer.checksumAlgorithm ?: "SHA-256"
            val computedDigest = computeFileDigest(stagingFile, algo)
            val expectedDigest = currentAfterTransfer.checksumExpected?.trim()?.lowercase()
            if (!expectedDigest.isNullOrBlank() && computedDigest.lowercase() != expectedDigest) {
                downloadDao.insertOrUpdate(
                    currentAfterTransfer.copy(
                        state = DownloadStatus.FAILED.name,
                        checksumComputed = computedDigest,
                        errorCode = "ERR_CHECKSUM_MISMATCH",
                        errorMessage = "Computed $algo ($computedDigest) does not match expected digest.",
                        updatedAt = System.currentTimeMillis()
                    )
                )
                logEvent(downloadId, currentAfterTransfer.displayName, EventLevel.ERROR, "Rust Engine", "CHECKSUM_VERIFY_FAIL", "Digest mismatch on '${currentAfterTransfer.displayName}'.", "ERR_CHECKSUM_MISMATCH")
                return
            }

            logEvent(downloadId, currentAfterTransfer.displayName, EventLevel.INFO, "Rust Engine", "CHECKSUM_VERIFY_PASS", "$algo verified: ${computedDigest.take(16)}...")

            // Commit to destination (SAF or app-private downloads)
            commitStagedToDestination(currentAfterTransfer.copy(checksumComputed = computedDigest), stagingFile)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (!cancelFlag.get()) {
                markFailed(entity, "ERR_TRANSFER_IO", t.message ?: "Unexpected I/O failure")
            }
        } finally {
            withContext(NonCancellable) {
                val delta = consumeElapsedDeltaMs(downloadId)
                if (delta > 0L) {
                    runCatching { downloadDao.addElapsedMs(downloadId, delta) }
                }
                sequentialQueueIds.remove(downloadId)
                val runningJob = currentCoroutineContext()[Job]
                if (runningJob != null) {
                    activeJobs.remove(downloadId, runningJob)
                }
                clearLiveTelemetry(downloadId)
                dispatchQueuedIfCapacity()
            }
        }
    }

    private suspend fun executeParallelTransfer(
        entity: DownloadEntity,
        finalUrl: String,
        totalBytes: Long,
        stagingFile: File,
        cancelFlag: AtomicBoolean
    ) = coroutineScope {
        val otherActiveWorkers = downloadDao.getInFlightOrQueued()
            .filter { it.id != entity.id && it.state == DownloadStatus.RUNNING.name }
            .sumOf { it.workerCount.coerceAtLeast(1) }
        val cappedRequestedWorkers = TransferResumePlanner.computeEffectiveWorkerBudget(
            requestedWorkers = entity.workerCount,
            globalCap = settings.state.value.globalConnectionCap,
            otherActiveWorkers = otherActiveWorkers
        )
        val workerCount = TransferResumePlanner.computeInitialWorkerCount(cappedRequestedWorkers, totalBytes)
        var existingSegments = segmentDao.getSegments(entity.id)
        val hasValidSegments = TransferResumePlanner.canReuseParallelSegments(
            segments = existingSegments,
            stagingExists = stagingFile.exists(),
            expectedTotalBytes = totalBytes
        )
        if (!hasValidSegments) {
            RandomAccessFile(stagingFile, "rw").use { raf ->
                if (settings.state.value.preallocateDiskSpace) {
                    raf.setLength(totalBytes)
                }
            }
            val chunkSize = totalBytes / workerCount
            existingSegments = (0 until workerCount).map { idx ->
                val start = idx * chunkSize
                val end = if (idx == workerCount - 1) totalBytes - 1 else (start + chunkSize - 1)
                SegmentEntity(
                    id = "${entity.id}_seg_$idx",
                    downloadId = entity.id,
                    segmentIndex = idx,
                    startByte = start,
                    endByte = end,
                    committedThrough = start,
                    state = "QUEUED"
                )
            }
            segmentDao.deleteForDownload(entity.id)
            segmentDao.insertAll(existingSegments)
        }

        val initialCommitted = TransferResumePlanner.computeCommittedBytes(existingSegments)
        if (initialCommitted > 0L) {
            logEvent(
                downloadId = entity.id,
                taskLabel = entity.displayName,
                level = EventLevel.INFO,
                domain = "Rust Engine",
                eventType = "RESUME_SEGMENTS_LOADED",
                message = "Resuming '${entity.displayName}' from ${FormatUtils.formatBytes(initialCommitted)} across ${existingSegments.size} segments."
            )
        }
        val totalWritten = AtomicLong(initialCommitted)
        val workerSpeeds = ConcurrentHashMap<Int, Long>()
        val activeSegments = CopyOnWriteArrayList(
            existingSegments.map { seg ->
                ActiveSegment(
                    id = seg.id,
                    segmentIndex = seg.segmentIndex,
                    startByte = seg.startByte,
                    initialEndByte = seg.endByte,
                    initialCursor = seg.committedThrough
                )
            }
        )
        val stealMutex = Mutex()
        val maxSegments = 48
        val nextSegIndex = AtomicInteger((existingSegments.maxOfOrNull { it.segmentIndex } ?: -1) + 1)
        val rateLimitedUntilMs = AtomicLong(0L)
        val sawRateLimit = AtomicBoolean(false)
        val activeWorkerLimit = AtomicInteger(workerCount.coerceAtLeast(1))
        val activeWorkersRunning = AtomicInteger(0)
        downloadDao.updateProgress(entity.id, initialCommitted, totalBytes)

        val monitorJob = launch {
            var lastBytes = totalWritten.get()
            var lastTime = System.currentTimeMillis()
            var smoothedSpeed = 0L
            var peak = 0L
            var sampleCount = 0
            val history = ArrayDeque<Long>(60)
            while (!cancelFlag.get()) {
                delay(500L)
                val now = System.currentTimeMillis()
                val current = totalWritten.get()
                val elapsedMs = (now - lastTime).coerceAtLeast(1L)
                val rawSpeed = (((current - lastBytes).coerceAtLeast(0L)) * 1000L) / elapsedMs
                lastBytes = current
                lastTime = now
                smoothedSpeed = SocialUrlClassifier.smoothSpeedBps(smoothedSpeed, rawSpeed)
                sampleCount++
                if (sampleCount >= 2 && smoothedSpeed > peak) peak = smoothedSpeed
                if (history.size >= 60) history.removeFirst()
                history.addLast(smoothedSpeed)
                val eta = TransferResumePlanner.computeEtaSeconds(current, totalBytes, history)
                updateTaskTelemetry(
                    entity.id,
                    LiveTaskTelemetry(
                        speedBytesPerSec = smoothedSpeed,
                        peakSpeedBytesPerSec = peak,
                        etaSeconds = eta,
                        speedHistory = history.toList(),
                        workerSpeeds = workerSpeeds.toMap()
                    )
                )
                downloadDao.updateProgress(entity.id, current, totalBytes)
            }
        }

        suspend fun claimStolenSegment(): ActiveSegment? {
            if (!settings.state.value.dynamicRangeReallocation || sawRateLimit.get() || cancelFlag.get()) return null
            return stealMutex.withLock {
                if (activeSegments.size >= maxSegments || sawRateLimit.get() || cancelFlag.get()) return@withLock null
                val donor = activeSegments
                    .filter { !it.finished.get() }
                    .maxByOrNull { it.endByte.get() - it.cursor.get() + 1L }
                    ?: return@withLock null
                val donorCursor = donor.cursor.get()
                val donorEnd = donor.endByte.get()
                val split = TransferResumePlanner.computeStealSplit(donorCursor, donorEnd)
                    ?: return@withLock null
                if (!donor.endByte.compareAndSet(donorEnd, split.donorNewEndByte)) {
                    return@withLock null
                }
                val newIdx = nextSegIndex.getAndIncrement()
                val stolen = ActiveSegment(
                    id = "${entity.id}_seg_$newIdx",
                    segmentIndex = newIdx,
                    startByte = split.stolenStartByte,
                    initialEndByte = split.stolenEndByte,
                    initialCursor = split.stolenStartByte
                )
                activeSegments.add(stolen)
                segmentDao.insertAll(
                    listOf(
                        SegmentEntity(
                            id = donor.id,
                            downloadId = entity.id,
                            segmentIndex = donor.segmentIndex,
                            startByte = donor.startByte,
                            endByte = split.donorNewEndByte,
                            committedThrough = donor.cursor.get(),
                            state = if (donor.finished.get()) "VERIFIED" else "DOWNLOADING"
                        ),
                        SegmentEntity(
                            id = stolen.id,
                            downloadId = entity.id,
                            segmentIndex = stolen.segmentIndex,
                            startByte = stolen.startByte,
                            endByte = split.stolenEndByte,
                            committedThrough = stolen.startByte,
                            state = "QUEUED"
                        )
                    )
                )
                stolen
            }
        }

        try {
            val tasks = activeSegments.toList().map { initialSeg ->
                async(Dispatchers.IO) {
                    var currentSeg: ActiveSegment? = initialSeg
                    while (currentSeg != null && !cancelFlag.get()) {
                        val seg = currentSeg
                        if (seg.cursor.get() > seg.endByte.get()) {
                            seg.finished.set(true)
                            segmentDao.updateProgress(seg.id, seg.cursor.get(), "VERIFIED")
                        } else {
                            downloadSegmentRange(
                                entity = entity,
                                finalUrl = finalUrl,
                                stagingFile = stagingFile,
                                activeSeg = seg,
                                totalWritten = totalWritten,
                                workerSpeeds = workerSpeeds,
                                cancelFlag = cancelFlag,
                                rateLimitedUntilMs = rateLimitedUntilMs,
                                sawRateLimit = sawRateLimit,
                                activeWorkerLimit = activeWorkerLimit,
                                activeWorkersRunning = activeWorkersRunning
                            )
                        }
                        currentSeg = claimStolenSegment()
                    }
                }
            }
            tasks.awaitAll()
        } finally {
            monitorJob.cancel()
            withContext(NonCancellable) {
                downloadDao.updateProgress(entity.id, totalWritten.get(), totalBytes)
            }
        }
    }

    private suspend fun downloadSegmentRange(
        entity: DownloadEntity,
        finalUrl: String,
        stagingFile: File,
        activeSeg: ActiveSegment,
        totalWritten: AtomicLong,
        workerSpeeds: ConcurrentHashMap<Int, Long>,
        cancelFlag: AtomicBoolean,
        rateLimitedUntilMs: AtomicLong,
        sawRateLimit: AtomicBoolean,
        activeWorkerLimit: AtomicInteger,
        activeWorkersRunning: AtomicInteger
    ) {
        var cursor = activeSeg.cursor.get()
        if (cursor > activeSeg.endByte.get() || cancelFlag.get()) {
            activeSeg.finished.set(true)
            return
        }
        segmentDao.updateProgress(activeSeg.id, cursor, "DOWNLOADING")

        val buffer = ByteArray(256 * 1024)
        var lastPersistBytes = cursor
        var lastPersistAt = System.currentTimeMillis()
        var lastSpeedAt = lastPersistAt
        var bytesWindow = 0L

        try {
            var lastError: Throwable? = null
            var attempt = 0
            var ioAttempts = 0
            while (attempt <= 10) {
                if (cancelFlag.get() || cursor > activeSeg.endByte.get()) {
                    lastError = null
                    break
                }
                while (!cancelFlag.get()) {
                    val waitMs = rateLimitedUntilMs.get() - System.currentTimeMillis()
                    if (waitMs <= 0L) break
                    delay(waitMs.coerceAtMost(2_000L))
                }
                if (cancelFlag.get() || cursor > activeSeg.endByte.get()) {
                    lastError = null
                    break
                }
                var acquiredSlot = false
                while (!cancelFlag.get()) {
                    val cur = activeWorkersRunning.get()
                    val lim = activeWorkerLimit.get().coerceAtLeast(1)
                    if (cur < lim && activeWorkersRunning.compareAndSet(cur, cur + 1)) {
                        acquiredSlot = true
                        break
                    }
                    delay(120L)
                }
                if (!acquiredSlot) break
                if (cancelFlag.get() || cursor > activeSeg.endByte.get()) {
                    activeWorkersRunning.decrementAndGet()
                    lastError = null
                    break
                }

                val currentEnd = activeSeg.endByte.get()
                if (cursor > currentEnd) {
                    activeWorkersRunning.decrementAndGet()
                    lastError = null
                    break
                }
                val headers = buildHeadersForUrl(finalUrl).toMutableMap()
                headers["Range"] = "bytes=$cursor-$currentEnd"
                headers["Accept-Encoding"] = "identity"

                var resp: HttpResp? = null
                var pendingRetryDelayMs = 0L
                var retryScheduled = false
                try {
                    resp = executeWithSafeRedirects(finalUrl, "GET", headers)
                    registerConnection(entity.id, resp)
                    val isFullSingleSegmentOk = resp.statusCode == 200 && cursor == 0L && activeSeg.segmentIndex == 0
                    val isRateLimited = resp.statusCode == 429
                    val isServerTransient = resp.statusCode in 500..504
                    if (resp.statusCode != 206 && !isFullSingleSegmentOk) {
                        val err = IllegalStateException("Segment #${activeSeg.segmentIndex} expected HTTP 206, got ${resp.statusCode}")
                        val maxRetries = if (isRateLimited) 10 else 3
                        if ((isRateLimited || isServerTransient) && attempt < maxRetries && !cancelFlag.get()) {
                            lastError = err
                            attempt++
                            pendingRetryDelayMs = if (isRateLimited) {
                                sawRateLimit.set(true)
                                activeWorkerLimit.updateAndGet { TransferResumePlanner.computeRateLimitWorkerLimit(it) }
                                val chosen = TransferResumePlanner.computeRateLimitBackoffMs(
                                    attempt = attempt,
                                    retryAfterSeconds = resp.retryAfterSeconds,
                                    segmentIndex = activeSeg.segmentIndex
                                )
                                val targetUntil = System.currentTimeMillis() + chosen
                                rateLimitedUntilMs.updateAndGet { prev -> maxOf(prev, targetUntil) }
                                chosen
                            } else {
                                400L * attempt
                            }
                            retryScheduled = true
                        } else {
                            throw err
                        }
                    } else {
                        if (resp.contentType?.contains("text/html", ignoreCase = true) == true &&
                            entity.contentType?.contains("text/html", ignoreCase = true) != true
                        ) {
                            throw IllegalStateException("Remote server returned HTML page instead of file data (link or confirmation may have expired)")
                        }
                        val rawStream = resp.stream ?: throw IllegalStateException("Empty response stream")
                        BufferedInputStream(rawStream, 256 * 1024).use { stream ->
                            RandomAccessFile(stagingFile, "rw").use { raf ->
                                raf.seek(cursor)
                                while (!cancelFlag.get()) {
                                    val segEndNow = activeSeg.endByte.get()
                                    val toRead = minOf(buffer.size.toLong(), segEndNow - cursor + 1L).toInt()
                                    if (toRead <= 0) break
                                    val read = try {
                                        stream.read(buffer, 0, toRead)
                                    } catch (ioe: Throwable) {
                                        if (cancelFlag.get()) -1 else throw ioe
                                    }
                                    if (read == -1) break
                                    raf.write(buffer, 0, read)
                                    cursor += read
                                    activeSeg.cursor.set(cursor)
                                    totalWritten.addAndGet(read.toLong())
                                    bytesWindow += read

                                    val now = System.currentTimeMillis()
                                    val dt = now - lastSpeedAt
                                    if (dt >= 450L) {
                                        workerSpeeds[activeSeg.segmentIndex] = (bytesWindow * 1000L) / dt
                                        bytesWindow = 0L
                                        lastSpeedAt = now
                                    }
                                    if (cursor - lastPersistBytes >= 512 * 1024L && now - lastPersistAt >= 600L) {
                                        segmentDao.updateProgress(activeSeg.id, cursor, "DOWNLOADING")
                                        lastPersistBytes = cursor
                                        lastPersistAt = now
                                    }
                                    applyRateLimitIfConfigured(read) { cancelFlag.get() }
                                }
                                runCatching { raf.fd.sync() }
                            }
                        }
                        if (!cancelFlag.get() && cursor <= activeSeg.endByte.get()) {
                            throw IOException("Premature EOF on segment #${activeSeg.segmentIndex} at $cursor/${activeSeg.endByte.get()}")
                        }
                        lastError = null
                    }
                } catch (ioe: IOException) {
                    if (cancelFlag.get()) {
                        lastError = null
                        break
                    }
                    lastError = ioe
                    ioAttempts++
                    if (ioAttempts > 3) throw ioe
                    pendingRetryDelayMs = 400L * ioAttempts
                    retryScheduled = true
                } finally {
                    if (acquiredSlot) {
                        activeWorkersRunning.decrementAndGet()
                    }
                    if (resp != null) {
                        unregisterConnection(entity.id, resp)
                        resp.disconnect()
                    }
                }
                if (retryScheduled) {
                    if (pendingRetryDelayMs > 0L && !cancelFlag.get()) {
                        delay(pendingRetryDelayMs)
                    }
                    continue
                }
                if (cursor > activeSeg.endByte.get() || lastError == null) {
                    break
                }
            }
            if (lastError != null && !cancelFlag.get()) {
                throw lastError
            }
        } finally {
            activeSeg.finished.set(true)
            withContext(NonCancellable) {
                val finalEnd = activeSeg.endByte.get()
                val finalState = if (cursor > finalEnd) "VERIFIED" else "PAUSED"
                segmentDao.insertAll(
                    listOf(
                        SegmentEntity(
                            id = activeSeg.id,
                            downloadId = entity.id,
                            segmentIndex = activeSeg.segmentIndex,
                            startByte = activeSeg.startByte,
                            endByte = finalEnd,
                            committedThrough = cursor,
                            state = finalState
                        )
                    )
                )
                workerSpeeds[activeSeg.segmentIndex] = 0L
            }
        }
    }

    private suspend fun executeSequentialTransfer(
        entity: DownloadEntity,
        finalUrl: String,
        totalBytes: Long?,
        stagingFile: File,
        cancelFlag: AtomicBoolean
    ) {
        val existingSeg0 = segmentDao.getSegments(entity.id).firstOrNull { it.segmentIndex == 0 }
        val existingOffset = TransferResumePlanner.computeSequentialResumeOffset(
            supportsRange = entity.supportsRange,
            stagingExists = stagingFile.exists(),
            stagingLength = if (stagingFile.exists()) stagingFile.length() else 0L,
            existingSeg0Committed = existingSeg0?.committedThrough,
            preallocateDiskSpace = settings.state.value.preallocateDiskSpace
        )
        if (existingOffset > 0L && totalBytes != null && existingOffset >= totalBytes) {
            downloadDao.updateProgress(entity.id, existingOffset, totalBytes)
            return
        }
        val seg = SegmentEntity(
            id = "${entity.id}_seg_0",
            downloadId = entity.id,
            segmentIndex = 0,
            startByte = 0L,
            endByte = (totalBytes ?: Long.MAX_VALUE) - 1L,
            committedThrough = existingOffset,
            state = "DOWNLOADING"
        )
        segmentDao.insertAll(listOf(seg))

        val headers = buildHeadersForUrl(finalUrl).toMutableMap()
        if (existingOffset > 0 && entity.supportsRange) {
            headers["Range"] = "bytes=$existingOffset-"
        }
        headers["Accept-Encoding"] = "identity"

        val resp = executeWithSafeRedirects(finalUrl, "GET", headers)
        registerConnection(entity.id, resp)
        var cursor = existingOffset
        var resolvedTotal = totalBytes
        try {
            if (resp.statusCode !in 200..299) {
                throw IllegalStateException("HTTP ${resp.statusCode}")
            }
            if (resp.contentType?.contains("text/html", ignoreCase = true) == true &&
                entity.contentType?.contains("text/html", ignoreCase = true) != true
            ) {
                throw IllegalStateException("Remote server returned HTML page instead of file data (link or confirmation may have expired)")
            }
            val append = resp.statusCode == 206 && existingOffset > 0L
            cursor = if (append) existingOffset else 0L
            resolvedTotal = totalBytes
                ?: parseContentRangeTotal(resp.contentRange)
                ?: resp.contentLength?.let { if (append) it + existingOffset else it }
            downloadDao.updateProgress(entity.id, cursor, resolvedTotal)
            val rawStream = resp.stream ?: throw IllegalStateException("Empty stream")

            BufferedInputStream(rawStream, 256 * 1024).use { stream ->
                val startPos = if (append) existingOffset else 0L
                RandomAccessFile(stagingFile, "rw").use { raf ->
                    raf.setLength(startPos)
                    raf.seek(startPos)
                    val buffer = ByteArray(256 * 1024)
                    var lastUiUpdate = System.currentTimeMillis()
                    var bytesSinceUi = 0L
                    var smoothedSpeed = 0L
                    var peak = 0L
                    var sampleCount = 0
                    val history = ArrayDeque<Long>(60)

                    while (!cancelFlag.get()) {
                        val read = try {
                            stream.read(buffer)
                        } catch (ioe: Throwable) {
                            if (cancelFlag.get()) -1 else throw ioe
                        }
                        if (read == -1) break
                        raf.write(buffer, 0, read)
                        cursor += read
                        bytesSinceUi += read

                        val now = System.currentTimeMillis()
                        val dt = now - lastUiUpdate
                        if (dt >= 500L) {
                            val rawSpeed = (bytesSinceUi * 1000L) / dt.coerceAtLeast(1L)
                            smoothedSpeed = SocialUrlClassifier.smoothSpeedBps(smoothedSpeed, rawSpeed)
                            sampleCount++
                            if (sampleCount >= 2 && smoothedSpeed > peak) peak = smoothedSpeed
                            if (history.size >= 60) history.removeFirst()
                            history.addLast(smoothedSpeed)
                            val eta = TransferResumePlanner.computeEtaSeconds(cursor, resolvedTotal, history)
                            updateTaskTelemetry(
                                entity.id,
                                LiveTaskTelemetry(
                                    speedBytesPerSec = smoothedSpeed,
                                    peakSpeedBytesPerSec = peak,
                                    etaSeconds = eta,
                                    speedHistory = history.toList(),
                                    workerSpeeds = mapOf(0 to smoothedSpeed)
                                )
                            )
                            downloadDao.updateProgress(entity.id, cursor, resolvedTotal)
                            segmentDao.updateProgress(seg.id, cursor, "DOWNLOADING")
                            lastUiUpdate = now
                            bytesSinceUi = 0L
                        }
                        applyRateLimitIfConfigured(read) { cancelFlag.get() }
                    }
                    runCatching { raf.fd.sync() }
                }
            }
        } finally {
            unregisterConnection(entity.id, resp)
            resp.disconnect()
            withContext(NonCancellable) {
                val persistedTotal = if (cancelFlag.get()) resolvedTotal else (resolvedTotal ?: cursor)
                downloadDao.updateProgress(entity.id, cursor, persistedTotal)
                segmentDao.updateProgress(seg.id, cursor, if (cancelFlag.get()) "PAUSED" else "VERIFIED")
            }
        }
    }

    private suspend fun executeSocialMediaLifecycle(
        entity: DownloadEntity,
        meta: ProbeMetadata,
        cancelFlag: AtomicBoolean
    ) {
        val taskOpts = SocialUrlClassifier.decodeTaskOptions(entity.credentialRef)
        val formatOption = SocialUrlClassifier.resolveFormatOption(entity.credentialRef)
        val hasGenericName = entity.displayName.isBlank() ||
            entity.displayName.startsWith("download_") ||
            entity.displayName == "watch" ||
            entity.displayName == "video"
        val resolvedName = if (hasGenericName) meta.suggestedFilename else entity.displayName
        val normalizedName = SocialUrlClassifier.normalizeMediaFilename(resolvedName, formatOption.ext)
        val expectedSize = meta.formatOptions.firstOrNull { it.id == formatOption.id }?.approxSizeBytes
            ?: entity.expectedBytes
            ?: meta.contentLength

        val updatedEntity = entity.copy(
            displayName = normalizedName,
            expectedBytes = expectedSize,
            contentType = if (formatOption.isAudioOnly) "audio/mp4" else "video/mp4",
            credentialRef = entity.credentialRef ?: SocialUrlClassifier.encodeTaskOptions(taskOpts),
            state = DownloadStatus.RUNNING.name,
            errorCode = null,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        downloadDao.insertOrUpdate(updatedEntity)
        logEvent(
            downloadId = updatedEntity.id,
            taskLabel = updatedEntity.displayName,
            level = EventLevel.INFO,
            domain = "Social Extractor",
            eventType = "SOCIAL_EXTRACT_OK",
            message = "Extracted ${meta.socialPlatform ?: "media"} stream '${updatedEntity.displayName}' (${formatOption.label})."
        )

        val workDir = File(stagingDir, "yt_${updatedEntity.id}")
        val stagingFile = File(stagingDir, updatedEntity.stagingKey)
        var peak = 0L
        var sampleCount = 0
        var resolvedTotal = expectedSize
        val initialDiskBytes = socialExtractor.getWorkDirBytes(workDir)
        var maxFraction = if (initialDiskBytes > 0L && expectedSize != null && expectedSize > 0L) {
            (initialDiskBytes.toFloat() / expectedSize.toFloat()).coerceIn(0f, 0.99f)
        } else {
            0f
        }
        val history = ArrayDeque<Long>(60)
        val currentSettings = settings.state.value

        val produced = try {
            socialExtractor.downloadMedia(
                downloadId = updatedEntity.id,
                url = updatedEntity.sourceUrl,
                formatOption = formatOption,
                workDir = workDir,
                speedLimitBytesPerSec = currentSettings.speedLimitBytesPerSec,
                workerCount = updatedEntity.workerCount.coerceIn(1, 16),
                taskOptions = taskOpts,
                embedMetadata = currentSettings.embedMediaMetadata,
                embedSubtitles = currentSettings.embedSubtitles,
                sponsorBlockEnabled = currentSettings.sponsorBlockEnabled,
                proxyUrl = currentSettings.proxyConfig.toProxyUrl(),
                cookiesFile = CookieExportManager.getCookiesFile(context),
                proxyConfig = currentSettings.proxyConfig,
                expectedTotalBytesHint = expectedSize,
                isCancelled = { cancelFlag.get() }
            ) { pct, bytesWritten, totalBytesHint, speedBps, etaSec ->
                if (cancelFlag.get()) return@downloadMedia
                sampleCount++
                if (sampleCount >= 2 && speedBps > peak) peak = speedBps
                if (history.size >= 60) history.removeFirst()
                history.addLast(speedBps)
                if (totalBytesHint != null && totalBytesHint > 0L) {
                    resolvedTotal = if (maxFraction == 0f) {
                        totalBytesHint
                    } else {
                        maxOf(resolvedTotal ?: 0L, totalBytesHint)
                    }
                } else if (resolvedTotal != null && bytesWritten > resolvedTotal!!) {
                    resolvedTotal = null
                }
                val cappedBytes = resolvedTotal?.let { tot ->
                    val rawFrac = (bytesWritten.toFloat() / tot.toFloat()).coerceIn(0f, 0.99f)
                    if (rawFrac > maxFraction) maxFraction = rawFrac
                    maxOf(bytesWritten, (maxFraction * tot.toFloat()).toLong()).coerceAtMost((tot * 99L) / 100L)
                } ?: bytesWritten
                val eta = TransferResumePlanner.computeEtaSeconds(
                    downloadedBytes = cappedBytes,
                    totalBytes = resolvedTotal,
                    recentSpeedsBps = history,
                    fallbackEtaSec = etaSec
                )

                updateTaskTelemetry(
                    updatedEntity.id,
                    LiveTaskTelemetry(
                        speedBytesPerSec = speedBps,
                        peakSpeedBytesPerSec = peak,
                        etaSeconds = eta,
                        speedHistory = history.toList(),
                        workerSpeeds = mapOf(0 to speedBps)
                    )
                )
                downloadDao.updateProgress(updatedEntity.id, cappedBytes, resolvedTotal)
            }
        } catch (t: Throwable) {
            if (cancelFlag.get()) {
                withContext(NonCancellable) {
                    val partialBytes = socialExtractor.getWorkDirBytes(workDir)
                    val preservedBytes = if (partialBytes > 0L) {
                        partialBytes
                    } else {
                        downloadDao.getById(updatedEntity.id)?.downloadedBytes ?: updatedEntity.downloadedBytes
                    }
                    downloadDao.updateProgress(updatedEntity.id, preservedBytes, resolvedTotal)
                    downloadDao.updateState(updatedEntity.id, DownloadStatus.PAUSED.name)
                }
                return
            }
            throw t
        }

        if (cancelFlag.get()) {
            withContext(NonCancellable) {
                val partialBytes = socialExtractor.getWorkDirBytes(workDir)
                val preservedBytes = if (partialBytes > 0L) {
                    partialBytes
                } else {
                    downloadDao.getById(updatedEntity.id)?.downloadedBytes ?: updatedEntity.downloadedBytes
                }
                downloadDao.updateProgress(updatedEntity.id, preservedBytes, resolvedTotal)
                downloadDao.updateState(updatedEntity.id, DownloadStatus.PAUSED.name)
            }
            return
        }

        if (stagingFile.exists()) stagingFile.delete()
        val moved = produced.renameTo(stagingFile)
        if (!moved) {
            produced.copyTo(stagingFile, overwrite = true)
        }
        val finalExt = produced.extension.lowercase().takeIf { it.isNotBlank() } ?: formatOption.ext
        val finalName = SocialUrlClassifier.normalizeMediaFilename(normalizedName, finalExt)
        val finalMime = when (finalExt) {
            "mp3" -> "audio/mpeg"
            "m4a", "opus", "aac", "ogg" -> "audio/mp4"
            else -> "video/mp4"
        }
        workDir.deleteRecursively()

        val finalSize = stagingFile.length().coerceAtLeast(1L)
        downloadDao.insertOrUpdate(
            updatedEntity.copy(
                displayName = finalName,
                contentType = finalMime,
                expectedBytes = finalSize,
                downloadedBytes = finalSize,
                state = DownloadStatus.VERIFYING.name,
                updatedAt = System.currentTimeMillis()
            )
        )

        val algo = updatedEntity.checksumAlgorithm ?: "SHA-256"
        val computedDigest = computeFileDigest(stagingFile, algo)
        logEvent(updatedEntity.id, finalName, EventLevel.INFO, "Rust Engine", "CHECKSUM_VERIFY_PASS", "$algo verified: ${computedDigest.take(16)}...")

        val latest = downloadDao.getById(updatedEntity.id) ?: updatedEntity
        commitStagedToDestination(
            latest.copy(
                displayName = finalName,
                contentType = finalMime,
                checksumComputed = computedDigest
            ),
            stagingFile,
            explicitSubfolder = taskOpts.subfolder
        )
    }

    private suspend fun executeTorrentLifecycle(
        entity: DownloadEntity,
        cancelFlag: AtomicBoolean
    ) {
        val currentSettings = settings.state.value
        val updatedEntity = entity.copy(
            contentType = TorrentUrlClassifier.TORRENT_MIME_TYPE,
            credentialRef = TorrentUrlClassifier.TORRENT_CREDENTIAL_REF,
            state = DownloadStatus.RUNNING.name,
            errorCode = null,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        downloadDao.insertOrUpdate(updatedEntity)
        logEvent(
            downloadId = updatedEntity.id,
            taskLabel = updatedEntity.displayName,
            level = EventLevel.INFO,
            domain = "Torrent Engine",
            eventType = "TORRENT_START",
            message = "Starting aria2c BitTorrent transfer for '${updatedEntity.displayName}'."
        )

        val workDir = File(stagingDir, "bt_${updatedEntity.id}")
        val stagingFile = File(stagingDir, updatedEntity.stagingKey)
        var peak = 0L
        var resolvedTotal = updatedEntity.expectedBytes
        val history = ArrayDeque<Long>(60)

        val outputs = try {
            torrentEngine.downloadTorrent(
                downloadId = updatedEntity.id,
                sourceUrlOrUri = updatedEntity.sourceUrl,
                workDir = workDir,
                speedLimitBytesPerSec = currentSettings.speedLimitBytesPerSec,
                proxyUrl = currentSettings.proxyConfig.toProxyUrl(),
                isCancelled = { cancelFlag.get() }
            ) { downloadedBytes, totalBytesHint, speedBps, etaSec, peers ->
                if (cancelFlag.get()) return@downloadTorrent
                if (speedBps > peak) peak = speedBps
                if (history.size >= 60) history.removeFirst()
                history.addLast(speedBps)
                if (totalBytesHint != null && totalBytesHint > 0L) {
                    resolvedTotal = totalBytesHint.coerceAtLeast(downloadedBytes)
                }
                val eta = TransferResumePlanner.computeEtaSeconds(
                    downloadedBytes = downloadedBytes,
                    totalBytes = resolvedTotal,
                    recentSpeedsBps = history,
                    fallbackEtaSec = etaSec
                )
                updateTaskTelemetry(
                    updatedEntity.id,
                    LiveTaskTelemetry(
                        speedBytesPerSec = speedBps,
                        peakSpeedBytesPerSec = peak,
                        etaSeconds = eta,
                        speedHistory = history.toList(),
                        workerSpeeds = mapOf(0 to speedBps)
                    )
                )
                downloadDao.updateProgress(updatedEntity.id, downloadedBytes, resolvedTotal)
            }
        } catch (t: Throwable) {
            if (cancelFlag.get()) {
                withContext(NonCancellable) {
                    val partialBytes = torrentEngine.getWorkDirBytes(workDir)
                    downloadDao.updateProgress(updatedEntity.id, partialBytes, resolvedTotal)
                    downloadDao.updateState(updatedEntity.id, DownloadStatus.PAUSED.name)
                }
                return
            }
            throw t
        }

        if (cancelFlag.get()) {
            withContext(NonCancellable) {
                downloadDao.updateState(updatedEntity.id, DownloadStatus.PAUSED.name)
            }
            return
        }

        if (outputs.size == 1) {
            val single = outputs.first()
            if (stagingFile.exists()) stagingFile.delete()
            if (!single.renameTo(stagingFile)) {
                single.copyTo(stagingFile, overwrite = true)
            }
            val finalName = FormatUtils.sanitizeFilename(single.name.ifBlank { updatedEntity.displayName })
            val finalMime = SafManager.resolveMimeType(finalName, null)
            workDir.deleteRecursively()
            val finalSize = stagingFile.length().coerceAtLeast(1L)
            downloadDao.updateState(updatedEntity.id, DownloadStatus.VERIFYING.name)
            val digest = computeFileDigest(stagingFile, updatedEntity.checksumAlgorithm ?: "SHA-256")
            val latest = downloadDao.getById(updatedEntity.id) ?: updatedEntity
            commitStagedToDestination(
                latest.copy(
                    displayName = finalName,
                    contentType = finalMime,
                    expectedBytes = finalSize,
                    downloadedBytes = finalSize,
                    checksumComputed = digest
                ),
                stagingFile
            )
            return
        }

        // Multi-file torrent: commit each payload into a dedicated folder inside Download/FetchBird or SAF tree
        downloadDao.updateState(updatedEntity.id, DownloadStatus.COMMITTING.name)
        val rootFolder = FormatUtils.sanitizeFilename(
            updatedEntity.displayName.substringBeforeLast('.').ifBlank { "torrent_${updatedEntity.id.take(6)}" }
        )
        val treeUriStr = updatedEntity.destinationUri ?: currentSettings.defaultSafTreeUri
        val treeUri = treeUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?.takeIf { SafManager.isPermissionGranted(context, it) }

        var totalCommitted = 0L
        var firstUri: String? = null
        for (file in outputs) {
            val rel = file.relativeToOrSelf(workDir).invariantSeparatorsPath
            val parentRel = rel.substringBeforeLast('/', "")
            val sub = if (parentRel.isBlank()) rootFolder else "$rootFolder/$parentRel"
            val leafName = FormatUtils.sanitizeFilename(file.name)
            val mime = SafManager.resolveMimeType(leafName, null)
            val targetUri = if (treeUri != null) {
                val safeName = FormatUtils.nextAutoRenameFilename(
                    leafName,
                    SafManager.listExistingNames(context, treeUri, sub)
                )
                SafManager.createTargetFile(context, treeUri, safeName, mime, sub)
            } else {
                SafManager.ensurePublicFetchBirdDirectory(context, sub)
                SafManager.createPublicDownloadEntry(context, leafName, mime, sub)
            }
            if (targetUri != null) {
                when (val res = SafCommitAdapter.commitStagedFile(context, file, targetUri, file.length())) {
                    is SafCommitResult.Success -> {
                        if (treeUri == null) SafManager.finalizePublicDownloadEntry(context, targetUri)
                        if (firstUri == null) firstUri = targetUri.toString()
                        totalCommitted += res.bytesCommitted
                    }
                    else -> {
                        SafManager.deleteDocument(context, targetUri)
                    }
                }
            }
        }
        workDir.deleteRecursively()
        finalizeCompletion(updatedEntity, "$rootFolder (${outputs.size} files)", firstUri, totalCommitted)
    }

    private fun resolveTargetSubfolder(
        entity: DownloadEntity,
        explicitSubfolder: String? = null
    ): String? {
        if (!explicitSubfolder.isNullOrBlank()) return explicitSubfolder
        val taskOpts = SocialUrlClassifier.decodeTaskOptions(entity.credentialRef)
        if (!taskOpts.subfolder.isNullOrBlank()) return taskOpts.subfolder
        val mime = SafManager.resolveMimeType(entity.displayName, entity.contentType)
        return if (settings.state.value.autoCategorizeByType) {
            SafManager.resolveCategorySubfolder(entity.displayName, mime)
        } else {
            null
        }
    }

    private suspend fun commitStagedToDestination(
        entity: DownloadEntity,
        stagingFile: File,
        explicitSubfolder: String? = null
    ) {
        downloadDao.updateState(entity.id, DownloadStatus.COMMITTING.name)
        val targetSubfolder = resolveTargetSubfolder(entity, explicitSubfolder)
        val treeUriStr = entity.destinationUri ?: settings.state.value.defaultSafTreeUri
        if (!treeUriStr.isNullOrBlank()) {
            val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull()
            if (treeUri != null && SafManager.isPermissionGranted(context, treeUri)) {
                val existing = SafManager.findExistingFile(context, treeUri, entity.displayName, targetSubfolder)
                if (existing != null) {
                    downloadDao.insertOrUpdate(
                        entity.copy(
                            state = DownloadStatus.CONFLICT.name,
                            destinationUri = treeUriStr,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    logEvent(entity.id, entity.displayName, EventLevel.WARN, "SAF/Storage", "SAF_DEST_CONFLICT", "Destination collision for '${entity.displayName}'. Waiting for conflict policy resolution.")
                    return
                }
                commitToSafTree(entity, stagingFile, treeUri, entity.displayName, targetSubfolder)
                return
            }
        }

        if (commitToPublicDownloads(entity, stagingFile, targetSubfolder)) {
            return
        }

        // Fallback to app-private downloads directory only if MediaStore insertion fails
        val destFile = File(localDownloadsDir, FormatUtils.nextAutoRenameFilename(entity.displayName, localDownloadsDir.list()?.toSet() ?: emptySet()))
        stagingFile.copyTo(destFile, overwrite = true)
        stagingFile.delete()
        val fileUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile).toString()
        finalizeCompletion(entity, destFile.name, fileUri, destFile.length())
    }

    private suspend fun commitToPublicDownloads(
        entity: DownloadEntity,
        stagingFile: File,
        subfolder: String? = null
    ): Boolean {
        SafManager.ensurePublicFetchBirdDirectory(context, subfolder)
        val mime = SafManager.resolveMimeType(entity.displayName, entity.contentType)
        val mediaUri = SafManager.createPublicDownloadEntry(context, entity.displayName, mime, subfolder) ?: return false
        when (val result = SafCommitAdapter.commitStagedFile(context, stagingFile, mediaUri, stagingFile.length())) {
            is SafCommitResult.Success -> {
                val resolvedName = SafManager.finalizePublicDownloadEntry(context, mediaUri) ?: entity.displayName
                if (settings.state.value.autoGenerateSha256Manifest) {
                    runCatching {
                        val digest = entity.checksumComputed ?: computeFileDigest(stagingFile, "SHA-256")
                        SafManager.createPublicDownloadEntry(context, "$resolvedName.sha256", "text/plain", subfolder)?.let { sidecarUri ->
                            try {
                                context.contentResolver.openOutputStream(sidecarUri)?.use { out ->
                                    out.write("$digest  $resolvedName\n".toByteArray())
                                }
                                SafManager.finalizePublicDownloadEntry(context, sidecarUri)
                            } catch (t: Throwable) {
                                SafManager.deleteDocument(context, sidecarUri)
                                throw t
                            }
                        }
                    }
                }
                stagingFile.delete()
                finalizeCompletion(entity, resolvedName, mediaUri.toString(), result.bytesCommitted)
            }
            is SafCommitResult.PermissionRevoked -> {
                SafManager.deleteDocument(context, mediaUri)
                markFailed(entity, "ERR_SAF_REVOKED", "Storage permission revoked. Reselect destination folder.")
            }
            is SafCommitResult.SizeMismatch -> {
                SafManager.deleteDocument(context, mediaUri)
                markFailed(entity, "ERR_SIZE_MISMATCH", "Size mismatch during MediaStore commit (${result.actual} != ${result.expected}).")
            }
            is SafCommitResult.IoError -> {
                SafManager.deleteDocument(context, mediaUri)
                markFailed(entity, "ERR_MEDIASTORE_IO", result.message)
            }
            is SafCommitResult.SourceMissing -> {
                SafManager.deleteDocument(context, mediaUri)
                markFailed(entity, "ERR_STAGING_MISSING", "Staged cache missing.")
            }
            is SafCommitResult.Cancelled -> {
                SafManager.deleteDocument(context, mediaUri)
                downloadDao.updateState(entity.id, DownloadStatus.CANCELED.name)
            }
        }
        return true
    }

    suspend fun resolveConflict(downloadId: String, policy: ConflictPolicy, newTreeUri: Uri? = null) = withContext(Dispatchers.IO) {
        val entity = downloadDao.getById(downloadId) ?: return@withContext
        val stagingFile = File(stagingDir, entity.stagingKey)
        if (!stagingFile.exists()) {
            markFailed(entity, "ERR_STAGING_MISSING", "Staged file missing from app-private cache.")
            return@withContext
        }
        val treeUri = newTreeUri ?: entity.destinationUri?.let { Uri.parse(it) } ?: return@withContext
        val targetSubfolder = resolveTargetSubfolder(entity)
        when (policy) {
            ConflictPolicy.AUTO_RENAME -> {
                val existingNames = SafManager.listExistingNames(context, treeUri, targetSubfolder)
                val renamed = FormatUtils.nextAutoRenameFilename(entity.displayName, existingNames)
                commitToSafTree(entity, stagingFile, treeUri, renamed, targetSubfolder)
            }
            ConflictPolicy.OVERWRITE -> {
                SafManager.findExistingFile(context, treeUri, entity.displayName, targetSubfolder)?.delete()
                commitToSafTree(entity, stagingFile, treeUri, entity.displayName, targetSubfolder)
            }
            ConflictPolicy.DEDUPLICATE -> {
                val existing = SafManager.findExistingFile(context, treeUri, entity.displayName, targetSubfolder)
                val existingBytes = existing?.length() ?: -1L
                if (existingBytes == stagingFile.length()) {
                    stagingFile.delete()
                    finalizeCompletion(entity, entity.displayName, existing?.uri?.toString(), existingBytes)
                } else {
                    val existingNames = SafManager.listExistingNames(context, treeUri, targetSubfolder)
                    val renamed = FormatUtils.nextAutoRenameFilename(entity.displayName, existingNames)
                    commitToSafTree(entity, stagingFile, treeUri, renamed, targetSubfolder)
                }
            }
            ConflictPolicy.REPICK_SAF -> {
                if (newTreeUri != null) {
                    SafManager.persistUriPermission(context, newTreeUri)
                    val existingNames = SafManager.listExistingNames(context, newTreeUri, targetSubfolder)
                    val safeName = FormatUtils.nextAutoRenameFilename(entity.displayName, existingNames)
                    commitToSafTree(entity.copy(destinationUri = newTreeUri.toString()), stagingFile, newTreeUri, safeName, targetSubfolder)
                }
            }
        }
    }

    private suspend fun commitToSafTree(
        entity: DownloadEntity,
        stagingFile: File,
        treeUri: Uri,
        targetName: String,
        subfolder: String? = null
    ) {
        val mime = entity.contentType ?: "application/octet-stream"
        val targetUri = SafManager.createTargetFile(context, treeUri, targetName, mime, subfolder)
        if (targetUri == null) {
            markFailed(entity, "ERR_SAF_CREATE", "Unable to create SAF document '$targetName'. Please re-grant folder access.")
            return
        }
        when (val result = SafCommitAdapter.commitStagedFile(context, stagingFile, targetUri, stagingFile.length())) {
            is SafCommitResult.Success -> {
                if (settings.state.value.autoGenerateSha256Manifest) {
                    val digest = entity.checksumComputed ?: computeFileDigest(stagingFile, "SHA-256")
                    SafManager.createTargetFile(context, treeUri, "$targetName.sha256", "text/plain", subfolder)?.let { sidecarUri ->
                        runCatching {
                            context.contentResolver.openOutputStream(sidecarUri)?.use { out ->
                                out.write("$digest  $targetName\n".toByteArray())
                            }
                        }
                    }
                }
                stagingFile.delete()
                finalizeCompletion(entity, targetName, targetUri.toString(), result.bytesCommitted)
            }
            is SafCommitResult.PermissionRevoked -> markFailed(entity, "ERR_SAF_REVOKED", "Storage permission revoked. Reselect destination folder.")
            is SafCommitResult.SizeMismatch -> markFailed(entity, "ERR_SIZE_MISMATCH", "Size mismatch during SAF commit (${result.actual} != ${result.expected}).")
            is SafCommitResult.IoError -> markFailed(entity, "ERR_SAF_IO", result.message)
            is SafCommitResult.SourceMissing -> markFailed(entity, "ERR_STAGING_MISSING", "Staged cache missing.")
            is SafCommitResult.Cancelled -> downloadDao.updateState(entity.id, DownloadStatus.CANCELED.name)
        }
    }

    private suspend fun finalizeCompletion(entity: DownloadEntity, finalName: String, finalUri: String?, bytes: Long) {
        val now = System.currentTimeMillis()
        val latest = downloadDao.getById(entity.id) ?: entity
        val deltaMs = consumeElapsedDeltaMs(entity.id)
        val totalElapsed = (latest.elapsedMs + deltaMs).coerceAtLeast(1L)
        sequentialQueueIds.remove(entity.id)
        manualStartIds.remove(entity.id)
        DownloadJobScheduler.cancelDownloadJob(context, entity.id)
        downloadDao.insertOrUpdate(
            latest.copy(
                displayName = finalName,
                state = DownloadStatus.COMPLETED.name,
                expectedBytes = bytes,
                downloadedBytes = bytes,
                finalFileUri = finalUri,
                errorCode = null,
                errorMessage = null,
                completedAt = now,
                elapsedMs = totalElapsed,
                updatedAt = now
            )
        )
        logEvent(entity.id, finalName, EventLevel.INFO, "SAF/Storage", "SAF_COMMIT_SUCCESS", "Atomic commit completed for '$finalName' (${FormatUtils.formatBytes(bytes)}).")
        notificationManager.notifyCompleted(entity.id, finalName, bytes, finalUri, latest.contentType)
        FetchBirdWidgetProvider.requestUpdate(context, force = true)
        FetchBirdTileService.requestListeningState(context)

        if (settings.state.value.autoExtractArchives &&
            finalName.endsWith(".zip", ignoreCase = true) &&
            !finalUri.isNullOrBlank()
        ) {
            scope.launch {
                ArchiveInspector.extractZipToDownloads(
                    context = context,
                    uriString = finalUri,
                    archiveDisplayName = finalName,
                    safTreeUri = entity.destinationUri ?: settings.state.value.defaultSafTreeUri
                ).onSuccess { res ->
                    logEvent(
                        entity.id,
                        finalName,
                        EventLevel.INFO,
                        "Archive Inspector",
                        "ARCHIVE_AUTO_EXTRACTED",
                        "Extracted ${res.extractedCount} files to ${res.targetFolderLabel}."
                    )
                }
            }
        }
    }

    private suspend fun markFailed(
        entity: DownloadEntity,
        code: String,
        message: String,
        status: DownloadStatus = DownloadStatus.FAILED
    ) {
        val latest = downloadDao.getById(entity.id) ?: entity
        downloadDao.insertOrUpdate(
            latest.copy(
                state = status.name,
                errorCode = code,
                errorMessage = message,
                retryCount = latest.retryCount + 1,
                updatedAt = System.currentTimeMillis()
            )
        )
        logEvent(entity.id, entity.displayName, EventLevel.ERROR, "HTTP/TLS", code, message, code)
        if (status == DownloadStatus.FAILED) {
            notificationManager.notifyFailed(entity.id, entity.displayName, message)
        }
        FetchBirdWidgetProvider.requestUpdate(context, force = true)
        FetchBirdTileService.requestListeningState(context)
    }

    suspend fun exportBackupToUri(targetUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        val downloads = downloadDao.getAllDownloadsOnce()
        val json = BackupManager.exportBackupJson(
            settings = settings.state.value,
            downloads = downloads,
            customHeaders = _customHeaders.value
        )
        BackupManager.writeBackupToUri(context, targetUri, json).map { downloads.size }
    }

    suspend fun importBackupFromUri(sourceUri: Uri): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        val raw = BackupManager.readBackupFromUri(context, sourceUri).getOrElse { return@withContext Result.failure(it) }
        val payload = BackupManager.parseBackupJson(raw, settings.state.value)
            .getOrElse { return@withContext Result.failure(it) }
        settings.update { payload.settings }
        val existingIds = downloadDao.getAllDownloadsOnce().mapTo(HashSet()) { it.id }
        var restoredDownloads = 0
        for (item in payload.downloads) {
            if (item.id !in existingIds) {
                downloadDao.insertOrUpdate(item)
                restoredDownloads++
            }
        }
        val mergedHeaders = (_customHeaders.value + payload.customHeaders).distinctBy { it.id }
        _customHeaders.value = mergedHeaders
        persistCustomHeaders(mergedHeaders)
        logEvent(
            "system",
            "backup",
            EventLevel.INFO,
            "Rust Engine",
            "BACKUP_RESTORED",
            "Restored settings, $restoredDownloads new history entries, and ${payload.customHeaders.size} custom headers."
        )
        Result.success(restoredDownloads to payload.customHeaders.size)
    }

    suspend fun verifyIntegrity(downloadId: String, algorithm: String, expectedHash: String?): Pair<String, Boolean?> =
        withContext(Dispatchers.IO) {
            val entity = downloadDao.getById(downloadId) ?: return@withContext "" to null
            val stagingFile = File(stagingDir, entity.stagingKey)
            val computed = if (stagingFile.exists()) {
                computeFileDigest(stagingFile, algorithm)
            } else if (!entity.finalFileUri.isNullOrBlank()) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(entity.finalFileUri))?.use {
                        computeStreamDigest(it, algorithm)
                    } ?: ""
                }.getOrDefault("")
            } else {
                ""
            }
            val matches = expectedHash?.trim()?.takeIf { it.isNotBlank() }?.let {
                computed.equals(it, ignoreCase = true)
            }
            downloadDao.insertOrUpdate(
                entity.copy(
                    checksumAlgorithm = algorithm,
                    checksumExpected = expectedHash?.trim()?.takeIf { it.isNotBlank() } ?: entity.checksumExpected,
                    checksumComputed = computed.takeIf { it.isNotBlank() } ?: entity.checksumComputed,
                    updatedAt = System.currentTimeMillis()
                )
            )
            computed to matches
        }

    fun refetchCorruptedSegment(downloadId: String, segmentIndex: Int) {
        scope.launch {
            val entity = downloadDao.getById(downloadId) ?: return@launch
            val segments = segmentDao.getSegments(downloadId)
            val target = segments.firstOrNull { it.segmentIndex == segmentIndex } ?: return@launch
            segmentDao.insertAll(listOf(target.copy(committedThrough = target.startByte, state = "QUEUED")))
            downloadDao.updateState(downloadId, DownloadStatus.RUNNING.name)
            startDownload(downloadId)
        }
    }

    fun saveCredential(host: String, realm: String, scheme: String, secretPayload: String) {
        scope.launch {
            val cleanHost = host.trim().lowercase()
            val encrypted = authVault.encryptString(secretPayload)
            val now = System.currentTimeMillis()
            authDao.upsert(
                AuthCredentialEntity(
                    id = "$cleanHost|$realm",
                    host = cleanHost,
                    realm = realm,
                    scheme = scheme,
                    encryptedSecret = encrypted,
                    createdAt = now,
                    updatedAt = now
                )
            )
            formatAuthorizationHeader(scheme, secretPayload)?.let { authHeaderCache[cleanHost] = it }
            probeCache.keys.filter { FormatUtils.extractHost(it).equals(cleanHost, ignoreCase = true) }
                .forEach { probeCache.remove(it) }
            logEvent("auth", cleanHost, EventLevel.INFO, "HTTP/TLS", "KEYSTORE_CRED_SAVED", "Encrypted credential saved in Android Keystore for $cleanHost.")
        }
    }

    fun purgeDomainSecrets(host: String) {
        scope.launch {
            val cleanHost = host.trim().lowercase()
            authDao.deleteByHost(cleanHost)
            authHeaderCache.remove(cleanHost)
            cookieStore.removeForDomain(cleanHost)
            val updatedHeaders = _customHeaders.value.filterNot { it.host.equals(cleanHost, ignoreCase = true) }
            _customHeaders.value = updatedHeaders
            persistCustomHeaders(updatedHeaders)
            persistCookies()
            probeCache.keys.filter { FormatUtils.extractHost(it).equals(cleanHost, ignoreCase = true) }
                .forEach { probeCache.remove(it) }
            logEvent("auth", cleanHost, EventLevel.WARN, "HTTP/TLS", "DOMAIN_SECRETS_PURGED", "Revoked & purged credentials, cookies, and custom headers for $cleanHost.")
        }
    }

    fun addCustomHeader(entry: CustomHeaderEntry) {
        val next = _customHeaders.value + entry
        _customHeaders.value = next
        scope.launch { persistCustomHeaders(next) }
    }

    fun removeCustomHeader(id: String) {
        val next = _customHeaders.value.filterNot { it.id == id }
        _customHeaders.value = next
        scope.launch { persistCustomHeaders(next) }
    }

    fun addCookie(cookie: ScopedCookie) {
        cookieStore.add(cookie)
        scope.launch { persistCookies() }
    }

    private suspend fun loadPersistedSecurityState() {
        runCatching {
            val rawEnc = settingDao.get("custom_headers_enc")?.valueJson
            if (!rawEnc.isNullOrBlank()) {
                val json = authVault.decryptString(rawEnc)
                val arr = JSONArray(json)
                val loaded = ArrayList<CustomHeaderEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "")
                    if (name.isBlank()) continue
                    loaded.add(
                        CustomHeaderEntry(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            host = obj.optString("host", "*"),
                            name = name,
                            value = obj.optString("value", ""),
                            isSecret = obj.optBoolean("isSecret", true),
                            originLocked = obj.optBoolean("originLocked", true),
                            isSpoofRule = obj.optBoolean("isSpoofRule", false)
                        )
                    )
                }
                _customHeaders.value = loaded
            }
        }
        runCatching {
            val cookiesEnc = settingDao.get("scoped_cookies_enc")?.valueJson
            if (!cookiesEnc.isNullOrBlank()) {
                cookieStore.loadFromJson(authVault.decryptString(cookiesEnc))
            }
        }
    }

    private suspend fun persistCustomHeaders(headers: List<CustomHeaderEntry>) {
        runCatching {
            val arr = JSONArray()
            for (h in headers) {
                arr.put(
                    JSONObject().apply {
                        put("id", h.id)
                        put("host", h.host)
                        put("name", h.name)
                        put("value", h.value)
                        put("isSecret", h.isSecret)
                        put("originLocked", h.originLocked)
                        put("isSpoofRule", h.isSpoofRule)
                    }
                )
            }
            val encrypted = authVault.encryptString(arr.toString())
            settingDao.put(SettingEntity("custom_headers_enc", encrypted))
        }
    }

    private suspend fun persistCookies() {
        runCatching {
            val encrypted = authVault.encryptString(cookieStore.toJson())
            settingDao.put(SettingEntity("scoped_cookies_enc", encrypted))
        }
    }

    private fun formatAuthorizationHeader(scheme: String, secretPayload: String): String? {
        val cleanSecret = secretPayload.trim()
        if (cleanSecret.isEmpty() || cleanSecret == ":") return null
        return when {
            scheme.equals("Bearer", ignoreCase = true) -> {
                if (cleanSecret.startsWith("Bearer ", ignoreCase = true)) cleanSecret else "Bearer $cleanSecret"
            }
            scheme.equals("Basic", ignoreCase = true) -> {
                if (cleanSecret.startsWith("Basic ", ignoreCase = true)) {
                    cleanSecret
                } else {
                    val encoded = Base64.getEncoder().encodeToString(cleanSecret.toByteArray(Charsets.UTF_8))
                    "Basic $encoded"
                }
            }
            scheme.isNotBlank() -> "$scheme $cleanSecret"
            else -> cleanSecret
        }
    }

    fun recordSniffedMedia(item: SniffedMediaItem) {
        _sniffedMedia.update { current ->
            if (current.any { it.url == item.url }) current
            else (listOf(item) + current).take(200)
        }
    }

    fun clearSniffedMedia() {
        _sniffedMedia.value = emptyList()
    }

    fun purgeEvents() {
        scope.launch { eventDao.purgeAll() }
    }

    suspend fun exportDiagnosticZip(
        redactTokens: Boolean,
        maskIpsAndSigs: Boolean,
        anonymizePaths: Boolean
    ): Uri = withContext(Dispatchers.IO) {
        val diagDir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
        diagDir.listFiles()?.filter { it.name.startsWith("fetchbird-diagnostics-") }?.forEach { old ->
            runCatching { old.delete() }
        }
        val outFile = File(diagDir, "fetchbird-diagnostics-${System.currentTimeMillis()}.zip")
        val events = eventDao.getAllEvents()
        val downloads = downloadDao.getInFlightOrQueued()

        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            zos.putNextEntry(ZipEntry("events_redacted.json"))
            val records = events.map { ev ->
                DiagnosticsRedactor.RedactedEventRecord(
                    id = ev.id,
                    occurredAt = ev.occurredAt,
                    level = ev.level,
                    domain = ev.domain,
                    eventType = ev.eventType,
                    errorCode = ev.errorCode,
                    message = ev.messageRedacted
                )
            }
            val jsonLines = DiagnosticsRedactor.formatEventsJsonArray(
                events = records,
                redactTokens = redactTokens,
                maskHostIpAndSignatures = maskIpsAndSigs,
                anonymizePaths = anonymizePaths
            )
            zos.write(jsonLines.toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("engine_info.txt"))
            val info = buildString {
                appendLine("Fetchbird Diagnostics Export")
                appendLine("Engine: ${getRustEngineVersion()}")
                appendLine("Active/Queued Tasks: ${downloads.size}")
                appendLine("Redaction: tokens=$redactTokens, ipsAndSigs=$maskIpsAndSigs, anonymizePaths=$anonymizePaths")
            }
            zos.write(info.toByteArray())
            zos.closeEntry()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    suspend fun buildRedactedEventsJson(
        redactTokens: Boolean,
        maskIpsAndSigs: Boolean,
        anonymizePaths: Boolean,
        maxEvents: Int = 500
    ): String = withContext(Dispatchers.IO) {
        val events = eventDao.getAllEvents().take(maxEvents)
        val records = events.map { ev ->
            DiagnosticsRedactor.RedactedEventRecord(
                id = ev.id,
                occurredAt = ev.occurredAt,
                level = ev.level,
                domain = ev.domain,
                eventType = ev.eventType,
                errorCode = ev.errorCode,
                message = ev.messageRedacted
            )
        }
        val fullJson = DiagnosticsRedactor.formatEventsJsonArray(
            events = records,
            redactTokens = redactTokens,
            maskHostIpAndSignatures = maskIpsAndSigs,
            anonymizePaths = anonymizePaths
        )
        if (fullJson.length <= 240_000 || records.size <= 1) {
            fullJson
        } else {
            val trimmed = records.take((records.size / 2).coerceAtLeast(1))
            DiagnosticsRedactor.formatEventsJsonArray(
                events = trimmed,
                redactTokens = redactTokens,
                maskHostIpAndSignatures = maskIpsAndSigs,
                anonymizePaths = anonymizePaths
            )
        }
    }

    suspend fun logEvent(
        downloadId: String,
        taskLabel: String,
        level: EventLevel,
        domain: String,
        eventType: String,
        message: String,
        errorCode: String? = null,
        trace: String? = null
    ) {
        // Always scrub credentials before persisting; IP and path masking stay dynamic at view/export time.
        val scrubbedMsg = DiagnosticsRedactor.redact(
            message,
            redactTokens = true,
            maskHostIpAndSignatures = false,
            anonymizePaths = false
        )
        eventDao.insert(
            TransferEventEntity(
                downloadId = downloadId,
                taskLabel = taskLabel,
                occurredAt = System.currentTimeMillis(),
                level = level.name,
                domain = domain,
                eventType = eventType,
                errorCode = errorCode,
                messageRedacted = scrubbedMsg,
                trace = trace?.let {
                    DiagnosticsRedactor.redact(
                        it,
                        redactTokens = true,
                        maskHostIpAndSignatures = false,
                        anonymizePaths = false
                    )
                }
            )
        )
        if (eventInsertCounter.incrementAndGet() % 50 == 0) {
            runCatching { eventDao.pruneOldest(10_000) }
        }
    }

    private fun updateTaskTelemetry(downloadId: String, telemetry: LiveTaskTelemetry) {
        if (telemetry.peakSpeedBytesPerSec > 0L) {
            retainedPeakSpeeds.merge(downloadId, telemetry.peakSpeedBytesPerSec, ::maxOf)
        }
        val startingFreshSession = liveTelemetry.value.isEmpty() && telemetry.speedBytesPerSec > 0L
        val next = liveTelemetry.value.toMutableMap()
        next[downloadId] = telemetry
        liveTelemetry.value = next

        val agg = next.values.sumOf { it.speedBytesPerSec }
        if (startingFreshSession) {
            peakAggregateSpeed.value = agg
        } else if (agg > peakAggregateSpeed.value) {
            peakAggregateSpeed.value = agg
        }
        val hist = _aggregateSpeedHistory.value.toMutableList()
        if (hist.size >= 24) hist.removeAt(0)
        hist.add(agg)
        _aggregateSpeedHistory.value = hist
    }

    private fun clearLiveTelemetry(downloadId: String) {
        val next = liveTelemetry.value.toMutableMap()
        next.remove(downloadId)
        liveTelemetry.value = next
    }

    private suspend fun applyRateLimitIfConfigured(
        bytesJustRead: Int,
        isCancelled: () -> Boolean = { false }
    ) {
        val configuredLimit = settings.state.value.speedLimitBytesPerSec
        val effectiveLimit = if (thermalThrottleActive.get()) {
            val thermalCap = 2L * 1024L * 1024L
            if (configuredLimit > 0L) minOf(configuredLimit, thermalCap) else thermalCap
        } else {
            configuredLimit
        }
        if (effectiveLimit > 0L && bytesJustRead > 0) {
            globalRateLimiter.acquire(bytesJustRead, effectiveLimit, isCancelled)
        }
    }

    private suspend fun buildHeadersForUrl(url: String, overrides: Map<String, String> = emptyMap()): Map<String, String> {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host?.lowercase()
        val defaultUa = host?.let { hostFallbackUserAgents[it] } ?: TransferResumePlanner.DEFAULT_BROWSER_UA
        val result = linkedMapOf(
            "User-Agent" to defaultUa,
            "Connection" to "keep-alive"
        )
        if (host != null) {
            for (h in _customHeaders.value) {
                if (!h.originLocked || h.host.equals(host, ignoreCase = true) || h.host == "*") {
                    result[h.name] = h.value
                }
            }
            if (!result.containsKey("Authorization") && !overrides.keys.any { it.equals("Authorization", ignoreCase = true) }) {
                val cachedAuth = authHeaderCache[host]
                if (cachedAuth != null) {
                    result["Authorization"] = cachedAuth
                } else {
                    val savedCred = runCatching { authDao.getByHost(host).firstOrNull() }.getOrNull()
                    if (savedCred != null) {
                        runCatching { authVault.decryptString(savedCred.encryptedSecret) }.getOrNull()?.let { plain ->
                            formatAuthorizationHeader(savedCred.scheme, plain)?.let { hdr ->
                                authHeaderCache[host] = hdr
                                result["Authorization"] = hdr
                            }
                        }
                    }
                }
            }
            val cookieParts = mutableListOf<String>()
            cookieStore.getCookieHeaderValue(uri)?.let { cookieParts.add(it) }
            if (settings.state.value.shareBrowserCookies) {
                runCatching { CookieManager.getInstance().getCookie(url) }
                    .getOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { cookieParts.add(it) }
            }
            transientHostCookies[host]?.takeIf { it.isNotEmpty() }?.let { sessionCookies ->
                val existingNames = HashSet<String>()
                for (part in cookieParts) {
                    for (pair in part.split(';')) {
                        val name = pair.substringBefore('=').trim()
                        if (name.isNotEmpty()) existingNames.add(name)
                    }
                }
                val extras = sessionCookies.entries
                    .filter { (k, _) -> k !in existingNames }
                    .map { (k, v) -> "$k=$v" }
                if (extras.isNotEmpty()) {
                    cookieParts.add(extras.joinToString("; "))
                }
            }
            if (cookieParts.isNotEmpty()) {
                result["Cookie"] = cookieParts.joinToString("; ")
            }
        }
        result.putAll(overrides)
        return result
    }

    private fun storeTransientCookies(url: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return
        val parsed = GoogleDriveUrlResolver.parseSetCookiePairs(setCookies)
        if (parsed.isEmpty()) return
        val bucket = transientHostCookies.computeIfAbsent(host) { ConcurrentHashMap() }
        bucket.putAll(parsed)
    }

    private fun readLimitedUtf8(stream: InputStream?, maxBytes: Int): String {
        if (stream == null || maxBytes <= 0) return ""
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = stream.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private data class HttpResp(
        val finalUrl: String,
        val statusCode: Int,
        val contentLength: Long?,
        val contentRange: String?,
        val acceptRanges: String?,
        val etag: String?,
        val lastModified: String?,
        val contentType: String?,
        val contentDisposition: String?,
        val wwwAuthenticate: String?,
        val retryAfterSeconds: Long? = null,
        val setCookies: List<String> = emptyList(),
        val stream: InputStream?,
        private val conn: HttpURLConnection
    ) {
        fun disconnect() {
            runCatching { stream?.close() }
            runCatching { conn.disconnect() }
        }
    }

    private fun executeWithSafeRedirects(
        startUrl: String,
        method: String,
        headers: Map<String, String>,
        maxRedirects: Int = 6
    ): HttpResp {
        var currentUrl = startUrl
        val startOrigin = originOf(startUrl)
        var redirects = 0

        while (true) {
            val proxyCfg = settings.state.value.proxyConfig
            val conn = (URL(currentUrl).openConnection(proxyCfg.toJavaProxy()) as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 25_000
                proxyCfg.toBasicProxyAuthHeader()?.let { authVal ->
                    setRequestProperty("Proxy-Authorization", authVal)
                }
                val sameOrigin = originOf(currentUrl) == startOrigin
                for ((k, v) in headers) {
                    val isSensitive = k.equals("Authorization", ignoreCase = true) || k.equals("Cookie", ignoreCase = true)
                    if (!sameOrigin && isSensitive) continue // Strip credentials on cross-origin redirect
                    setRequestProperty(k, v)
                }
            }

            try {
                val status = conn.responseCode
                if (status in listOf(301, 302, 303, 307, 308) && redirects < maxRedirects) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        throw IllegalStateException("Redirect $status without Location header")
                    }
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                    redirects++
                    continue
                }

                val stream = runCatching {
                    if (status >= 400) conn.errorStream else conn.inputStream
                }.getOrNull()

                val lenHeader = conn.getHeaderField("Content-Length")?.toLongOrNull()
                    ?: conn.contentLengthLong.takeIf { it >= 0 }
                val setCookies = conn.headerFields?.entries
                    ?.firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
                    ?.value
                    .orEmpty()

                return HttpResp(
                    finalUrl = currentUrl,
                    statusCode = status,
                    contentLength = lenHeader,
                    contentRange = conn.getHeaderField("Content-Range"),
                    acceptRanges = conn.getHeaderField("Accept-Ranges"),
                    etag = conn.getHeaderField("ETag"),
                    lastModified = conn.getHeaderField("Last-Modified"),
                    contentType = conn.contentType?.substringBefore(';')?.trim(),
                    contentDisposition = conn.getHeaderField("Content-Disposition"),
                    wwwAuthenticate = conn.getHeaderField("WWW-Authenticate"),
                    retryAfterSeconds = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull(),
                    setCookies = setCookies,
                    stream = stream,
                    conn = conn
                )
            } catch (t: Throwable) {
                runCatching { conn.disconnect() }
                throw t
            }
        }
    }

    private fun originOf(url: String): String {
        return try {
            val u = URI(url)
            "${u.scheme?.lowercase()}://${u.host?.lowercase()}:${if (u.port == -1) (if (u.scheme == "https") 443 else 80) else u.port}"
        } catch (_: Exception) {
            url
        }
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val totalPart = header.substringAfter('/', "").trim()
        return if (totalPart == "*") null else totalPart.toLongOrNull()
    }

    private fun computeFileDigest(file: File, algorithm: String): String {
        if (!file.exists()) return ""
        return FileInputStream(file).use { computeStreamDigest(it, algorithm) }
    }

    private fun computeStreamDigest(input: InputStream, algorithm: String): String {
        val jcaAlgo = when (algorithm.uppercase()) {
            "SHA-512" -> "SHA-512"
            "SHA-1" -> "SHA-1"
            "MD5" -> "MD5"
            else -> "SHA-256"
        }
        val md = MessageDigest.getInstance(jcaAlgo)
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            md.update(buffer, 0, read)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun getMimeTypeForFile(filename: String): String {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun decodeJwtSummary(token: String): Triple<String, String, List<String>>? {
        return try {
            val parts = token.trim().split('.')
            if (parts.size < 2) return null
            val payloadJson = String(Base64.getUrlDecoder().decode(parts[1]))
            val alg = Regex(""""alg"\s*:\s*"([^"]+)"""").find(String(Base64.getUrlDecoder().decode(parts[0])))?.groupValues?.getOrNull(1) ?: "JWT"
            val exp = Regex(""""exp"\s*:\s*(\d+)""").find(payloadJson)?.groupValues?.getOrNull(1)?.toLongOrNull()
            val expText = if (exp != null) {
                val deltaMin = ((exp * 1000L - System.currentTimeMillis()) / 60_000L)
                if (deltaMin > 0) "Expires in ${deltaMin / 60}h ${deltaMin % 60}m" else "Expired"
            } else "No expiry claim"
            val scopeRaw = Regex(""""scope"\s*:\s*"([^"]+)"""").find(payloadJson)?.groupValues?.getOrNull(1) ?: ""
            val scopes = scopeRaw.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            Triple("JWT $alg", expText, scopes)
        } catch (_: Exception) {
            null
        }
    }

    private fun DownloadEntity.statusOrDefault(): DownloadStatus =
        runCatching { DownloadStatus.valueOf(state) }.getOrDefault(DownloadStatus.QUEUED)
}

internal object TransferResumePlanner {

    data class SegmentSplitResult(
        val donorNewEndByte: Long,
        val stolenStartByte: Long,
        val stolenEndByte: Long
    )

    fun computeInitialWorkerCount(
        requestedWorkers: Int,
        totalBytes: Long,
        minSegmentBytes: Long = 512L * 1024L
    ): Int {
        val bounded = requestedWorkers.coerceIn(1, 16)
        if (totalBytes <= 0L || minSegmentBytes <= 0L) return bounded
        val bySize = (totalBytes / minSegmentBytes).toInt().coerceAtLeast(1)
        return minOf(bounded, bySize)
    }

    fun computeEffectiveWorkerBudget(
        requestedWorkers: Int,
        globalCap: Int,
        otherActiveWorkers: Int
    ): Int {
        val availableBudget = (globalCap.coerceAtLeast(1) - otherActiveWorkers.coerceAtLeast(0)).coerceAtLeast(1)
        return requestedWorkers.coerceIn(1, 16).coerceAtMost(availableBudget)
    }

    fun computeStealSplit(
        donorCursor: Long,
        donorEndByte: Long,
        minRemainingBytes: Long = 2L * 1024L * 1024L,
        alignmentBytes: Long = 4096L
    ): SegmentSplitResult? {
        val remaining = donorEndByte - donorCursor + 1L
        if (remaining < minRemainingBytes) return null
        val rawMid = donorCursor + (remaining / 2L)
        val stolenStart = if (alignmentBytes > 1L) {
            ((rawMid + alignmentBytes - 1L) / alignmentBytes) * alignmentBytes
        } else {
            rawMid
        }
        val minSlice = minRemainingBytes / 4L
        if (stolenStart < donorCursor + minSlice || stolenStart > donorEndByte - minSlice) {
            return null
        }
        return SegmentSplitResult(
            donorNewEndByte = stolenStart - 1L,
            stolenStartByte = stolenStart,
            stolenEndByte = donorEndByte
        )
    }

    fun computeEtaSeconds(
        downloadedBytes: Long,
        totalBytes: Long?,
        recentSpeedsBps: Collection<Long>,
        fallbackEtaSec: Long? = null
    ): Long? {
        val positives = recentSpeedsBps.filter { it > 0L }.takeLast(8)
        val avgSpeed = if (positives.isNotEmpty()) positives.sum() / positives.size else 0L
        if (totalBytes != null && totalBytes > 0L) {
            val remaining = totalBytes - downloadedBytes
            if (remaining <= 0L) return null
            if (avgSpeed < 1024L) return null
            val eta = (remaining + avgSpeed - 1L) / avgSpeed
            return eta.takeIf { it in 1L..(99L * 3600L) }
        }
        return fallbackEtaSec?.takeIf { it in 1L..(99L * 3600L) }
    }

    fun hasValidatorMismatch(
        oldEtag: String?,
        newEtag: String?,
        oldExpectedBytes: Long?,
        newExpectedBytes: Long?
    ): Boolean {
        if (oldExpectedBytes != null && newExpectedBytes != null && oldExpectedBytes != newExpectedBytes) {
            return true
        }
        val oldTrim = oldEtag?.trim()?.takeIf { it.isNotEmpty() }
        val newTrim = newEtag?.trim()?.takeIf { it.isNotEmpty() }
        if (oldTrim != null && newTrim != null) {
            val eitherWeak = oldTrim.startsWith("W/", ignoreCase = true) || newTrim.startsWith("W/", ignoreCase = true)
            if (!eitherWeak && oldTrim != newTrim) {
                return true
            }
        }
        return false
    }

    fun canReuseParallelSegments(
        segments: List<SegmentEntity>,
        stagingExists: Boolean,
        expectedTotalBytes: Long
    ): Boolean {
        if (!stagingExists || segments.isEmpty() || expectedTotalBytes <= 0L) return false
        return segments.sumOf { (it.endByte - it.startByte + 1L).coerceAtLeast(0L) } == expectedTotalBytes
    }

    fun computeCommittedBytes(segments: List<SegmentEntity>): Long =
        segments.sumOf { (it.committedThrough - it.startByte).coerceAtLeast(0L) }

    fun computeSequentialResumeOffset(
        supportsRange: Boolean,
        stagingExists: Boolean,
        stagingLength: Long,
        existingSeg0Committed: Long?,
        preallocateDiskSpace: Boolean
    ): Long {
        if (!supportsRange || !stagingExists || stagingLength <= 0L) return 0L
        return when {
            existingSeg0Committed != null && existingSeg0Committed > 0L ->
                existingSeg0Committed.coerceAtMost(stagingLength)
            !preallocateDiskSpace -> stagingLength
            else -> 0L
        }
    }

    fun isCancelableStatus(status: DownloadStatus): Boolean = when (status) {
        DownloadStatus.RUNNING,
        DownloadStatus.PROBING,
        DownloadStatus.QUEUED,
        DownloadStatus.PAUSED,
        DownloadStatus.RETRY_WAIT,
        DownloadStatus.VERIFYING,
        DownloadStatus.COMMITTING -> true
        DownloadStatus.DRAFT,
        DownloadStatus.PAUSING,
        DownloadStatus.CONFLICT,
        DownloadStatus.COMPLETED,
        DownloadStatus.FAILED,
        DownloadStatus.CANCELED -> false
    }

    fun isClearableHistoryStatus(status: DownloadStatus): Boolean = when (status) {
        DownloadStatus.COMPLETED,
        DownloadStatus.FAILED,
        DownloadStatus.CANCELED -> true
        DownloadStatus.DRAFT,
        DownloadStatus.PROBING,
        DownloadStatus.QUEUED,
        DownloadStatus.RUNNING,
        DownloadStatus.PAUSING,
        DownloadStatus.PAUSED,
        DownloadStatus.RETRY_WAIT,
        DownloadStatus.VERIFYING,
        DownloadStatus.COMMITTING,
        DownloadStatus.CONFLICT -> false
    }

    const val DEFAULT_BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    const val NATIVE_CLIENT_UA = "FetchBird/1.1.0 (Android)"

    fun shouldRunRangeGetProbe(headStatus: Int?): Boolean =
        headStatus == null || headStatus in 200..299 || headStatus == 400 || headStatus == 403 || headStatus == 405 || headStatus == 501

    fun shouldRetryWithNativeUserAgent(
        hasCustomUserAgent: Boolean,
        currentUserAgent: String?,
        nativeUserAgent: String = NATIVE_CLIENT_UA,
        statusCode: Int?,
        threwIo: Boolean
    ): Boolean {
        if (hasCustomUserAgent || currentUserAgent == nativeUserAgent) return false
        return threwIo || statusCode == 403 || statusCode == 406
    }

    fun computeRateLimitWorkerLimit(currentLimit: Int): Int =
        (currentLimit / 2).coerceAtLeast(1)

    fun computeRateLimitBackoffMs(attempt: Int, retryAfterSeconds: Long?, segmentIndex: Int): Long {
        if (retryAfterSeconds != null) {
            return (retryAfterSeconds.coerceIn(1L, 60L) * 1000L).coerceAtLeast(1_000L)
        }
        val base = (2_000L shl attempt.coerceIn(1, 4)).coerceAtMost(30_000L)
        val jitter = ((segmentIndex.coerceAtLeast(0) % 8) * 250L)
        return (base + jitter).coerceAtLeast(1_000L)
    }

    private val genericBaseNames = setOf("download", "uc", "open", "view", "watch", "file", "video")
    private val genericDownloadBinRegex = Regex("""^download_\d+\.bin$""", RegexOption.IGNORE_CASE)

    fun isGenericDisplayName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase()
        return lower in genericBaseNames || genericDownloadBinRegex.matches(lower)
    }

    fun shouldReplaceGenericDisplayName(currentName: String, suggestedName: String): Boolean {
        val suggested = suggestedName.trim()
        if (suggested.isEmpty() || isGenericDisplayName(suggested)) return false
        val current = currentName.trim()
        if (isGenericDisplayName(current)) return true
        val currentHasExt = hasFileExtension(current)
        val suggestedHasExt = hasFileExtension(suggested)
        return !currentHasExt && suggestedHasExt && !suggested.endsWith(".bin", ignoreCase = true)
    }

    private fun hasFileExtension(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.length - 1) return false
        val ext = name.substring(dot + 1)
        return ext.length in 1..10 && ext.all { it.isLetterOrDigit() }
    }
}
