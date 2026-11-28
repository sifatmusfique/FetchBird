package org.fetchbird.android.engine

import android.content.Context
import android.os.SystemClock
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.model.SocialMediaFormatOption
import org.fetchbird.android.domain.util.FormatUtils
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal data class SocialRawFormat(
    val height: Int,
    val ext: String,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val fileSizeBytes: Long?,
    val tbrKbps: Int = 0,
    val abrKbps: Int = 0
)

object SocialUrlClassifier {
    private val socialHostSuffixes = listOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "facebook.com",
        "fb.watch",
        "fb.com",
        "instagram.com",
        "instagr.am",
        "tiktok.com",
        "twitter.com",
        "x.com",
        "t.co",
        "reddit.com",
        "redd.it",
        "v.redd.it",
        "vimeo.com",
        "twitch.tv",
        "dailymotion.com",
        "dai.ly",
        "pinterest.com",
        "pin.it",
        "threads.net",
        "bsky.app",
        "soundcloud.com",
        "bilibili.com",
        "b23.tv",
        "vk.com",
        "streamable.com",
        "kick.com",
        "rumble.com",
        "snapchat.com",
        "sharechat.com",
        "linkedin.com",
        "likee.video",
        "snackvideo.com",
        "ok.ru"
    )

    private const val FORMAT_REF_PREFIX = "social_fmt:"

    val defaultFormats: List<SocialMediaFormatOption> = listOf(
        SocialMediaFormatOption(
            id = "best_hd",
            label = "Best Available (MP4)",
            selector = "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b",
            ext = "mp4"
        ),
        SocialMediaFormatOption(
            id = "2160p",
            label = "4K 2160p (MP4)",
            selector = "bv*[height<=2160][ext=mp4]+ba[ext=m4a]/b[height<=2160][ext=mp4]/bv*[height<=2160]+ba/b[height<=2160]/b",
            ext = "mp4",
            maxHeight = 2160
        ),
        SocialMediaFormatOption(
            id = "1440p",
            label = "2K 1440p (MP4)",
            selector = "bv*[height<=1440][ext=mp4]+ba[ext=m4a]/b[height<=1440][ext=mp4]/bv*[height<=1440]+ba/b[height<=1440]/b",
            ext = "mp4",
            maxHeight = 1440
        ),
        SocialMediaFormatOption(
            id = "1080p",
            label = "1080p Full HD",
            selector = "bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/bv*[height<=1080]+ba/b[height<=1080]/b",
            ext = "mp4",
            maxHeight = 1080
        ),
        SocialMediaFormatOption(
            id = "720p",
            label = "720p HD",
            selector = "bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720][ext=mp4]/bv*[height<=720]+ba/b[height<=720]/b",
            ext = "mp4",
            maxHeight = 720
        ),
        SocialMediaFormatOption(
            id = "480p",
            label = "480p SD",
            selector = "bv*[height<=480][ext=mp4]+ba[ext=m4a]/b[height<=480][ext=mp4]/bv*[height<=480]+ba/b[height<=480]/b",
            ext = "mp4",
            maxHeight = 480
        ),
        SocialMediaFormatOption(
            id = "360p",
            label = "360p Data Saver",
            selector = "bv*[height<=360][ext=mp4]+ba[ext=m4a]/b[height<=360][ext=mp4]/bv*[height<=360]+ba/b[height<=360]/b",
            ext = "mp4",
            maxHeight = 360
        ),
        SocialMediaFormatOption(
            id = "audio_m4a",
            label = "M4A • High (Original AAC)",
            selector = "ba[ext=m4a]/ba/bestaudio/best",
            ext = "m4a",
            isAudioOnly = true
        ),
        SocialMediaFormatOption(
            id = "audio_mp3_320",
            label = "MP3 • 320 kbps (HQ)",
            selector = "ba/bestaudio/best",
            ext = "mp3",
            isAudioOnly = true,
            audioFormatArg = "mp3",
            audioQualityArg = "320K"
        ),
        SocialMediaFormatOption(
            id = "audio_mp3_192",
            label = "MP3 • 192 kbps",
            selector = "ba/bestaudio/best",
            ext = "mp3",
            isAudioOnly = true,
            audioFormatArg = "mp3",
            audioQualityArg = "192K"
        ),
        SocialMediaFormatOption(
            id = "audio_mp3_128",
            label = "MP3 • 128 kbps (Compact)",
            selector = "ba/bestaudio/best",
            ext = "mp3",
            isAudioOnly = true,
            audioFormatArg = "mp3",
            audioQualityArg = "128K"
        )
    )

    fun isSocialMediaUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return socialHostSuffixes.any { suffix ->
            host == suffix || host.endsWith(".$suffix")
        }
    }

    fun isSocialTask(url: String, contentType: String?, credentialRef: String?): Boolean {
        if (credentialRef?.startsWith(FORMAT_REF_PREFIX) == true) return true
        if (contentType?.startsWith("social/") == true) return true
        return isSocialMediaUrl(url)
    }

    fun detectPlatformLabel(url: String, extractorKey: String? = null): String {
        val key = extractorKey?.trim()?.lowercase().orEmpty()
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return when {
            key.contains("youtube") || host.contains("youtube") || host.endsWith("youtu.be") -> "YouTube"
            key.contains("facebook") || host.contains("facebook") || host.contains("fb.watch") || host.endsWith("fb.com") -> "Facebook"
            key.contains("instagram") || host.contains("instagram") || host.contains("instagr.am") -> "Instagram"
            key.contains("tiktok") || host.contains("tiktok") -> "TikTok"
            key.contains("twitter") || host == "x.com" || host.endsWith(".x.com") || host.contains("twitter.com") -> "X / Twitter"
            key.contains("reddit") || host.contains("reddit") || host.contains("redd.it") -> "Reddit"
            key.contains("vimeo") || host.contains("vimeo") -> "Vimeo"
            key.contains("twitch") || host.contains("twitch") -> "Twitch"
            key.contains("threads") || host.contains("threads.net") -> "Threads"
            key.contains("pinterest") || host.contains("pinterest") || host.endsWith("pin.it") -> "Pinterest"
            !extractorKey.isNullOrBlank() -> extractorKey.replaceFirstChar { it.uppercase() }
            else -> "Social Web"
        }
    }

    fun encodeCredentialRef(formatId: String): String = "$FORMAT_REF_PREFIX$formatId"

    fun isYouTubeUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "youtu.be" ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    internal fun isRetryableExtractorError(message: String?): Boolean {
        val msg = message?.lowercase().orEmpty()
        return msg.contains("403") ||
            msg.contains("forbidden") ||
            msg.contains("416") ||
            msg.contains("nsig") ||
            msg.contains("signature") ||
            msg.contains("unable to download video data")
    }

    fun resolveFormatOption(formatIdOrRef: String?): SocialMediaFormatOption {
        val id = formatIdOrRef?.removePrefix(FORMAT_REF_PREFIX)?.trim().orEmpty()
        return defaultFormats.firstOrNull { it.id == id } ?: defaultFormats.first()
    }

    internal fun buildFormatOptions(
        rawFormats: List<SocialRawFormat>,
        durationSeconds: Long? = null
    ): List<SocialMediaFormatOption> {
        if (rawFormats.isEmpty()) return defaultFormats.filter { it.maxHeight == null || it.maxHeight <= 1080 }

        val maxVideoHeight = rawFormats.filter { it.hasVideo && it.height > 0 }.maxOfOrNull { it.height } ?: 1080
        val dur = durationSeconds?.takeIf { it > 0L }

        fun estimateAudioSize(): Long? {
            val topAudio = rawFormats
                .filter { !it.hasVideo && it.hasAudio }
                .maxWithOrNull(compareBy<SocialRawFormat> { it.fileSizeBytes ?: 0L }.thenBy { it.abrKbps })
                ?: return null
            val direct = topAudio.fileSizeBytes?.takeIf { it > 0L }
            if (direct != null) return direct
            val kbps = topAudio.abrKbps.takeIf { it > 0 } ?: topAudio.tbrKbps.takeIf { it > 0 } ?: return null
            return dur?.let { (kbps.toLong() * 125L) * it }
        }

        val bestAudioSize = estimateAudioSize()

        fun estimateForMaxHeight(maxH: Int?): Long? {
            val candidates = rawFormats.filter { it.hasVideo && (maxH == null || it.height in 1..maxH) }
            val topVideo = candidates.maxByOrNull { it.height } ?: return null
            val vSize = topVideo.fileSizeBytes?.takeIf { it > 0L }
                ?: topVideo.tbrKbps.takeIf { it > 0 }?.let { kbps -> dur?.let { (kbps.toLong() * 125L) * it } }
                ?: return null
            return if (topVideo.hasAudio) vSize else vSize + (bestAudioSize ?: 0L)
        }

        return defaultFormats.mapNotNull { base ->
            if (!base.isAudioOnly && base.maxHeight != null) {
                val threshold = when (base.maxHeight) {
                    2160 -> 1800
                    1440 -> 1200
                    else -> base.maxHeight
                }
                if (base.maxHeight > 1080 && maxVideoHeight < threshold) return@mapNotNull null
                if (base.maxHeight <= 1080 && maxVideoHeight < base.maxHeight && maxVideoHeight >= 360 && base.maxHeight > 480) {
                    // Skip heights strictly higher than source when known
                    return@mapNotNull null
                }
            }
            val estSize = when {
                base.id == "best_hd" -> estimateForMaxHeight(null)
                !base.isAudioOnly -> estimateForMaxHeight(base.maxHeight)
                base.id == "audio_m4a" -> bestAudioSize
                base.audioQualityArg != null && dur != null -> {
                    val kbps = base.audioQualityArg.removeSuffix("K").toLongOrNull()
                    kbps?.let { it * 125L * dur }
                }
                else -> bestAudioSize
            }
            base.copy(approxSizeBytes = estSize)
        }
    }
}

class SocialMediaExtractor(private val context: Context) {

    companion object {
        private const val INFO_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val UPDATE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val PREFS_NAME = "fetchbird_social_prefs"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"
    }

    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private val activeExecutions = AtomicInteger(0)
    private val autoUpdateAttempted = AtomicBoolean(false)
    private val infoCacheDir = File(context.cacheDir, "yt_info").apply { mkdirs() }
    private val prefs by lazy { context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    @Volatile
    private var initialized = false

    suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                initialized = true
            }
        }
    }

    suspend fun updateExtractorsIfNeeded() {
        if (!autoUpdateAttempted.compareAndSet(false, true)) return
        if (activeExecutions.get() > 0) return
        val lastCheck = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        if (System.currentTimeMillis() - lastCheck < UPDATE_CHECK_INTERVAL_MS) return
        runCatching {
            updateExtractors()
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
        }
    }

    fun invalidateCache(url: String) {
        runCatching { infoCacheFile(url.trim()).delete() }
    }

    private fun infoCacheFile(trimmedUrl: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(trimmedUrl.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
        return File(infoCacheDir, "$hex.json")
    }

    private fun getFreshInfoCacheFile(trimmedUrl: String): File? {
        val file = infoCacheFile(trimmedUrl)
        if (!file.isFile || file.length() <= 2L) return null
        val age = System.currentTimeMillis() - file.lastModified()
        return if (age in 0L..INFO_CACHE_TTL_MS) file else {
            runCatching { file.delete() }
            null
        }
    }

    private fun applyCommonOptions(
        request: YoutubeDLRequest,
        url: String,
        includeRemoteComponents: Boolean = false
    ) {
        request.apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--no-check-certificates")
            addOption("--no-check-formats")
            addOption("--socket-timeout", "12")
            addOption("--extractor-retries", "1")
            if (includeRemoteComponents && SocialUrlClassifier.isYouTubeUrl(url)) {
                addOption("--remote-components", "ejs:github")
            }
        }
    }

    private data class ExtractedInfo(
        val title: String?,
        val uploader: String?,
        val durationSeconds: Long?,
        val webpageUrl: String?,
        val extractor: String?,
        val thumbnail: String?,
        val formats: List<SocialRawFormat>
    )

    private fun fetchVideoInfoAndCache(trimmed: String, request: YoutubeDLRequest): ExtractedInfo {
        request.addOption("--dump-json")
        val response = YoutubeDL.getInstance().execute(request)
        val rawJson = response.out?.trim().orEmpty()
        if (!rawJson.startsWith("{")) {
            throw IllegalStateException("Failed to fetch video information")
        }
        val json = JSONObject(rawJson)
        runCatching {
            infoCacheDir.mkdirs()
            infoCacheFile(trimmed).writeText(rawJson)
        }
        val fmtArray = json.optJSONArray("formats")
        val parsedFormats = if (fmtArray != null) {
            List(fmtArray.length()) { idx ->
                val obj = fmtArray.optJSONObject(idx) ?: return@List null
                val exactSize = obj.optLong("filesize", -1L).takeIf { it > 0L }
                    ?: obj.optLong("filesize_approx", -1L).takeIf { it > 0L }
                val vCodec = obj.optString("vcodec", "")
                val aCodec = obj.optString("acodec", "")
                SocialRawFormat(
                    height = obj.optInt("height", 0),
                    ext = obj.optString("ext", "mp4").ifBlank { "mp4" },
                    hasVideo = vCodec.isNotBlank() && vCodec != "none",
                    hasAudio = aCodec.isNotBlank() && aCodec != "none",
                    fileSizeBytes = exactSize,
                    tbrKbps = obj.optDouble("tbr", 0.0).toInt().coerceAtLeast(0),
                    abrKbps = obj.optDouble("abr", 0.0).toInt().coerceAtLeast(0)
                )
            }.filterNotNull()
        } else {
            emptyList()
        }
        return ExtractedInfo(
            title = json.optString("title", "").takeIf { it.isNotBlank() },
            uploader = json.optString("uploader", "").takeIf { it.isNotBlank() },
            durationSeconds = json.optDouble("duration", 0.0).toLong().takeIf { it > 0L },
            webpageUrl = json.optString("webpage_url", "").takeIf { it.isNotBlank() },
            extractor = json.optString("extractor", "").takeIf { it.isNotBlank() },
            thumbnail = json.optString("thumbnail", "").takeIf { it.isNotBlank() },
            formats = parsedFormats
        )
    }

    suspend fun extractMetadata(url: String): ProbeMetadata = withContext(Dispatchers.IO) {
        ensureInitialized()
        val startNs = System.nanoTime()
        val trimmed = url.trim()
        val info: ExtractedInfo = activeWithTracking {
            try {
                val request = YoutubeDLRequest(trimmed).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = false)
                }
                fetchVideoInfoAndCache(trimmed, request)
            } catch (primaryErr: Throwable) {
                if (primaryErr is YoutubeDL.CanceledException ||
                    primaryErr is InterruptedException ||
                    primaryErr is CancellationException ||
                    !SocialUrlClassifier.isYouTubeUrl(trimmed)
                ) {
                    throw primaryErr
                }
                val fallbackReq = YoutubeDLRequest(trimmed).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = true)
                    addOption("--extractor-args", "youtube:player_client=android_vr,tv,web_safari")
                    addOption("--force-ipv4")
                }
                fetchVideoInfoAndCache(trimmed, fallbackReq)
            }
        }
        val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        val options = SocialUrlClassifier.buildFormatOptions(info.formats, info.durationSeconds)
        val platform = SocialUrlClassifier.detectPlatformLabel(trimmed, info.extractor)
        val cleanTitle = FormatUtils.sanitizeFilename(info.title ?: "${platform}_video")
        val suggestedFilename = if (cleanTitle.endsWith(".mp4", true) || cleanTitle.endsWith(".m4a", true) || cleanTitle.endsWith(".mp3", true)) {
            cleanTitle
        } else {
            "$cleanTitle.mp4"
        }

        ProbeMetadata(
            url = trimmed,
            finalUrl = info.webpageUrl ?: trimmed,
            statusCode = 200,
            rttMs = rttMs,
            contentLength = options.firstOrNull()?.approxSizeBytes,
            supportsRange = false,
            etag = null,
            lastModified = null,
            contentType = "social/${platform.lowercase()}",
            suggestedFilename = suggestedFilename,
            isTls = trimmed.startsWith("https://", ignoreCase = true),
            isSocialMedia = true,
            socialPlatform = platform,
            uploader = info.uploader,
            durationSeconds = info.durationSeconds,
            thumbnailUrl = info.thumbnail,
            selectedFormatId = options.first().id,
            formatOptions = options
        )
    }

    suspend fun downloadMedia(
        downloadId: String,
        url: String,
        formatOption: SocialMediaFormatOption,
        workDir: File,
        speedLimitBytesPerSec: Long,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (progressPct: Float, downloadedBytes: Long, speedBps: Long, etaSeconds: Long?) -> Unit
    ): File = withContext(Dispatchers.IO) {
        ensureInitialized()
        workDir.mkdirs()

        val trimmed = url.trim()
        suspend fun runAttempt(
            infoJsonFile: File? = null,
            extraArgs: Map<String, String> = emptyMap(),
            forceIpv4: Boolean = false,
            includeRemoteComponents: Boolean = false
        ) {
            val request = if (infoJsonFile != null) {
                YoutubeDLRequest(emptyList()).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = false)
                    addOption("--load-info-json", infoJsonFile.absolutePath)
                }
            } else {
                YoutubeDLRequest(trimmed).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = includeRemoteComponents)
                }
            }
            request.apply {
                addOption("--continue")
                addOption("--newline")
                addOption("--no-mtime")
                addOption("--retries", "3")
                addOption("--concurrent-fragments", "4")
                addOption("-f", formatOption.selector)
                if (formatOption.isAudioOnly && !formatOption.audioFormatArg.isNullOrBlank()) {
                    addOption("--extract-audio")
                    addOption("--audio-format", formatOption.audioFormatArg)
                    formatOption.audioQualityArg?.let { q ->
                        addOption("--audio-quality", q)
                    }
                } else if (!formatOption.isAudioOnly) {
                    addOption("--merge-output-format", "mp4")
                }
                if (speedLimitBytesPerSec > 0L) {
                    addOption("--limit-rate", "${(speedLimitBytesPerSec / 1024L).coerceAtLeast(32L)}K")
                }
                if (forceIpv4) {
                    addOption("--force-ipv4")
                }
                extraArgs.forEach { (k, v) -> addOption(k, v) }
                addOption("-o", "${workDir.absolutePath}/payload.%(ext)s")
            }

            var lastUpdateAt = SystemClock.elapsedRealtime()
            var lastBytesCount = getWorkDirBytes(workDir)

            activeWithTracking {
                YoutubeDL.getInstance().execute(request, downloadId) { progress, etaInSeconds, _ ->
                    val now = SystemClock.elapsedRealtime()
                    val dt = now - lastUpdateAt
                    if (dt >= 500L) {
                        val curBytes = getWorkDirBytes(workDir)
                        val deltaBytes = (curBytes - lastBytesCount).coerceAtLeast(0L)
                        val speed = (deltaBytes * 1000L) / dt.coerceAtLeast(1L)
                        lastUpdateAt = now
                        lastBytesCount = curBytes
                        runBlocking {
                            onProgress(
                                progress.coerceIn(0f, 100f),
                                curBytes,
                                speed,
                                etaInSeconds.takeIf { it >= 0L }
                            )
                        }
                    }
                }
            }
        }

        val cachedInfoFile = getFreshInfoCacheFile(trimmed)
        try {
            if (cachedInfoFile != null) {
                try {
                    runAttempt(infoJsonFile = cachedInfoFile)
                } catch (cacheErr: Throwable) {
                    if (isCancelled() ||
                        cacheErr is YoutubeDL.CanceledException ||
                        cacheErr is InterruptedException ||
                        cacheErr is CancellationException
                    ) {
                        throw cacheErr
                    }
                    runCatching { cachedInfoFile.delete() }
                    runAttempt(includeRemoteComponents = false)
                }
            } else {
                runAttempt(includeRemoteComponents = false)
            }
        } catch (primaryErr: Throwable) {
            if (isCancelled() ||
                primaryErr is YoutubeDL.CanceledException ||
                primaryErr is InterruptedException ||
                primaryErr is CancellationException ||
                !SocialUrlClassifier.isRetryableExtractorError(primaryErr.message)
            ) {
                throw primaryErr
            }
            if (activeExecutions.get() == 0) {
                runCatching { updateExtractors() }
            }
            if (isCancelled()) throw CancellationException("Download paused or canceled")
            try {
                val args = if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    mapOf("--extractor-args" to "youtube:player_client=android_vr,tv,web_safari")
                } else {
                    emptyMap()
                }
                runAttempt(extraArgs = args, forceIpv4 = true, includeRemoteComponents = true)
            } catch (fallbackErr: Throwable) {
                if (isCancelled() ||
                    fallbackErr is YoutubeDL.CanceledException ||
                    fallbackErr is InterruptedException ||
                    fallbackErr is CancellationException ||
                    !SocialUrlClassifier.isRetryableExtractorError(fallbackErr.message)
                ) {
                    throw fallbackErr
                }
                // Stale expired fragment/URL inside .part can trigger HTTP 403/416 on resume; retry cleanly.
                workDir.listFiles()?.forEach { file ->
                    if (file.isFile && (file.name.endsWith(".part", true) || file.name.endsWith(".ytdl", true))) {
                        file.delete()
                    }
                }
                val args = if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    mapOf("--extractor-args" to "youtube:player_client=tv,web_safari,android_vr")
                } else {
                    emptyMap()
                }
                runAttempt(extraArgs = args, forceIpv4 = true, includeRemoteComponents = true)
            }
        }

        val produced = workDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part", true) && !it.name.endsWith(".ytdl", true) && !it.name.endsWith(".temp", true) && it.length() > 0L }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Social extractor finished without producing a playable media file.")

        produced
    }

    fun cancelProcess(downloadId: String) {
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(downloadId)
        }
    }

    suspend fun updateExtractors(): String = withContext(Dispatchers.IO) {
        ensureInitialized()
        updateMutex.withLock {
            if (activeExecutions.get() > 0) {
                return@withLock "Cannot update extractors while a media transfer is active"
            }
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "Extractors updated to latest stable yt-dlp"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Extractors are already up to date"
                else -> "Extractor check completed"
            }
        }
    }

    fun getWorkDirBytes(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (f in files) {
            if (f.isFile) total += f.length()
        }
        return total
    }

    private inline fun <T> activeWithTracking(block: () -> T): T {
        activeExecutions.incrementAndGet()
        return try {
            block()
        } finally {
            activeExecutions.decrementAndGet()
        }
    }
}
