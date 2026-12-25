package org.fetchbird.android.engine

import android.content.Context
import android.os.SystemClock
import android.system.Os
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.fetchbird.android.domain.model.PlaylistEntry
import org.fetchbird.android.domain.model.PlaylistProbeResult
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.model.SocialMediaFormatOption
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.network.ProxyConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

internal data class SocialRawFormat(
    val height: Int,
    val ext: String,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val fileSizeBytes: Long?,
    val tbrKbps: Int = 0,
    val abrKbps: Int = 0,
    val fps: Int = 0,
    val directUrl: String? = null,
    val httpHeaders: Map<String, String> = emptyMap()
)

internal data class DirectMediaPlan(
    val video: SocialRawFormat?,
    val audio: SocialRawFormat?,
    val outputExt: String
)

internal class DirectStreamCheckpoint(
    val totalSize: Long,
    val firstChunkSize: Long,
    val chunkSize: Long,
    val isSequential: Boolean,
    val cursors: LongArray
) {
    fun chunkStart(index: Int): Long {
        if (isSequential) return 0L
        return if (index == 0) 0L else firstChunkSize + ((index - 1).toLong() * chunkSize)
    }

    fun chunkEnd(index: Int): Long {
        if (isSequential) return (totalSize - 1L).coerceAtLeast(0L)
        val rawEnd = if (index == 0) {
            firstChunkSize - 1L
        } else {
            firstChunkSize + (index.toLong() * chunkSize) - 1L
        }
        return if (totalSize > 0L) minOf(totalSize - 1L, rawEnd) else rawEnd
    }

    fun committedBytes(): Long {
        if (isSequential) {
            val cur = cursors.firstOrNull()?.coerceAtLeast(0L) ?: 0L
            return if (totalSize > 0L) cur.coerceAtMost(totalSize) else cur
        }
        var sum = 0L
        for (i in cursors.indices) {
            val start = chunkStart(i)
            val end = chunkEnd(i)
            val cur = cursors[i].coerceIn(start, end + 1L)
            sum += (cur - start)
        }
        return sum
    }

    fun isComplete(): Boolean {
        if (totalSize <= 0L) return false
        return committedBytes() >= totalSize
    }

    fun incompleteChunkIndices(): List<Int> {
        val out = ArrayList<Int>(cursors.size)
        for (i in cursors.indices) {
            if (cursors[i] <= chunkEnd(i)) out += i
        }
        return out
    }

    fun canResumeWith(file: File, expectedLength: Long?): Boolean {
        if (!file.isFile) return false
        if (expectedLength != null && expectedLength > 0L && totalSize > 0L && totalSize != expectedLength) {
            return false
        }
        if (isSequential) {
            val cur = cursors.firstOrNull() ?: return false
            return cur >= 0L && file.length() >= cur
        }
        if (totalSize <= 0L) return false
        return file.length() == totalSize
    }

    fun save(stateFile: File) {
        stateFile.parentFile?.mkdirs()
        val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
        val content = buildString {
            append("FB1\n")
            append(totalSize).append('\n')
            append(firstChunkSize).append('\n')
            append(chunkSize).append('\n')
            append(if (isSequential) 1 else 0).append('\n')
            append(cursors.joinToString(",")).append('\n')
        }
        runCatching {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(content, Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }.onFailure {
            runCatching { stateFile.writeText(content, Charsets.UTF_8) }
            runCatching { tmp.delete() }
        }
    }

    companion object {
        const val STATE_SUFFIX = ".fbstate"

        fun stateFileFor(targetFile: File): File =
            File(targetFile.parentFile, "${targetFile.name}$STATE_SUFFIX")

        fun createParallel(
            totalSize: Long,
            firstChunkSize: Long = 1_048_576L,
            chunkSize: Long = 4_194_304L
        ): DirectStreamCheckpoint {
            require(totalSize > 0L) { "totalSize must be positive" }
            val remaining = (totalSize - firstChunkSize).coerceAtLeast(0L)
            val extraChunks = if (remaining > 0L) ((remaining + chunkSize - 1L) / chunkSize).toInt() else 0
            val cursors = LongArray(1 + extraChunks) { idx ->
                if (idx == 0) 0L else firstChunkSize + ((idx - 1).toLong() * chunkSize)
            }
            return DirectStreamCheckpoint(
                totalSize = totalSize,
                firstChunkSize = firstChunkSize,
                chunkSize = chunkSize,
                isSequential = false,
                cursors = cursors
            )
        }

        fun createSequential(
            totalSize: Long,
            initialOffset: Long = 0L
        ): DirectStreamCheckpoint {
            val clamped = if (totalSize > 0L) initialOffset.coerceIn(0L, totalSize) else initialOffset.coerceAtLeast(0L)
            return DirectStreamCheckpoint(
                totalSize = totalSize,
                firstChunkSize = 0L,
                chunkSize = 0L,
                isSequential = true,
                cursors = longArrayOf(clamped)
            )
        }

        fun load(stateFile: File): DirectStreamCheckpoint? {
            if (!stateFile.isFile) return null
            val lines = runCatching { stateFile.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
            if (lines.size < 6 || lines[0].trim() != "FB1") return null
            val totalSize = lines[1].trim().toLongOrNull() ?: return null
            val firstChunkSize = lines[2].trim().toLongOrNull() ?: return null
            val chunkSize = lines[3].trim().toLongOrNull() ?: return null
            val isSeq = lines[4].trim() == "1"
            val rawCursors = lines[5].trim()
                .split(',')
                .mapNotNull { it.trim().toLongOrNull() }
                .toLongArray()
            if (rawCursors.isEmpty()) return null
            if (isSeq) {
                if (rawCursors.size != 1 || totalSize < 0L) return null
                val clamped = if (totalSize > 0L) rawCursors[0].coerceIn(0L, totalSize) else rawCursors[0].coerceAtLeast(0L)
                return DirectStreamCheckpoint(totalSize, 0L, 0L, true, longArrayOf(clamped))
            }
            if (totalSize <= 0L || firstChunkSize <= 0L || chunkSize <= 0L) return null
            val remaining = (totalSize - firstChunkSize).coerceAtLeast(0L)
            val extraChunks = if (remaining > 0L) ((remaining + chunkSize - 1L) / chunkSize).toInt() else 0
            val expectedCount = 1 + extraChunks
            if (rawCursors.size != expectedCount) return null
            val clamped = LongArray(expectedCount) { i ->
                val start = if (i == 0) 0L else firstChunkSize + ((i - 1).toLong() * chunkSize)
                val rawEnd = if (i == 0) firstChunkSize - 1L else firstChunkSize + (i.toLong() * chunkSize) - 1L
                val end = minOf(totalSize - 1L, rawEnd)
                rawCursors[i].coerceIn(start, end + 1L)
            }
            return DirectStreamCheckpoint(totalSize, firstChunkSize, chunkSize, false, clamped)
        }
    }
}

internal data class ExtractedSocialInfo(
    val title: String?,
    val uploader: String?,
    val durationSeconds: Long?,
    val webpageUrl: String?,
    val extractor: String?,
    val thumbnail: String?,
    val formats: List<SocialRawFormat>
)

data class SocialTaskOptions(
    val formatId: String = "best_hd",
    val clipStart: String? = null,
    val clipEnd: String? = null,
    val subfolder: String? = null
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

    fun encodeTaskOptions(options: SocialTaskOptions): String {
        val cleanFmt = options.formatId.trim().ifBlank { "best_hd" }
        val start = normalizeTimestamp(options.clipStart)
        val end = normalizeTimestamp(options.clipEnd)
        val sub = options.subfolder?.trim()?.takeIf { it.isNotEmpty() }
        if (start == null && end == null && sub == null) {
            return "$FORMAT_REF_PREFIX$cleanFmt"
        }
        return buildString {
            append(FORMAT_REF_PREFIX).append(cleanFmt)
            if (start != null || end != null) {
                append("|trim=").append(start.orEmpty()).append('~').append(end.orEmpty())
            }
            if (sub != null) {
                append("|sub=").append(URLEncoder.encode(sub, "UTF-8"))
            }
        }
    }

    fun decodeTaskOptions(credentialRef: String?): SocialTaskOptions {
        if (credentialRef.isNullOrBlank() || !credentialRef.startsWith(FORMAT_REF_PREFIX)) {
            return SocialTaskOptions()
        }
        val payload = credentialRef.removePrefix(FORMAT_REF_PREFIX)
        val parts = payload.split('|')
        val fmt = parts.firstOrNull()?.trim().orEmpty().ifBlank { "best_hd" }
        var clipStart: String? = null
        var clipEnd: String? = null
        var subfolder: String? = null
        for (part in parts.drop(1)) {
            when {
                part.startsWith("trim=") -> {
                    val range = part.removePrefix("trim=").split('~', limit = 2)
                    clipStart = normalizeTimestamp(range.getOrNull(0))
                    clipEnd = normalizeTimestamp(range.getOrNull(1))
                }
                part.startsWith("sub=") -> {
                    subfolder = runCatching {
                        URLDecoder.decode(part.removePrefix("sub="), "UTF-8")
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                }
            }
        }
        return SocialTaskOptions(formatId = fmt, clipStart = clipStart, clipEnd = clipEnd, subfolder = subfolder)
    }

    fun normalizeTimestamp(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val segments = trimmed.split(':')
        if (segments.size !in 1..3) return null
        val nums = segments.map { it.toIntOrNull() ?: return null }
        if (nums.any { it < 0 }) return null
        return when (nums.size) {
            1 -> {
                val totalSec = nums[0]
                val hrs = totalSec / 3600
                val rem = totalSec % 3600
                val mins = rem / 60
                val secs = rem % 60
                if (hrs > 0) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
                else String.format(Locale.US, "%02d:%02d", mins, secs)
            }
            2 -> {
                val mins = nums[0]
                val secs = nums[1]
                if (secs >= 60) return null
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
            else -> {
                val hrs = nums[0]
                val mins = nums[1]
                val secs = nums[2]
                if (mins >= 60 || secs >= 60) return null
                String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            }
        }
    }

    fun buildDownloadSectionArg(clipStart: String?, clipEnd: String?): String? {
        val s = normalizeTimestamp(clipStart)
        val e = normalizeTimestamp(clipEnd)
        if (s == null && e == null) return null
        return "*${s ?: "00:00"}-${e ?: "inf"}"
    }

    fun isPlaylistOrChannelUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.rawPath?.lowercase(Locale.ROOT).orEmpty()
        val query = uri.rawQuery?.lowercase(Locale.ROOT).orEmpty()
        if (!isSocialMediaUrl(rawUrl)) return false
        if (hasExplicitPlaylistPath(rawUrl)) return true
        return (host.contains("youtube") || host.endsWith("youtu.be")) &&
            (query.contains("list=") || path.startsWith("/watch")) &&
            query.contains("list=")
    }

    fun hasExplicitPlaylistPath(rawUrl: String): Boolean {
        val candidate = FormatUtils.extractFirstHttpUrl(rawUrl) ?: rawUrl.trim()
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.rawPath?.lowercase(Locale.ROOT).orEmpty()
        return when {
            host.contains("youtube") -> path.startsWith("/playlist") ||
                path.startsWith("/channel/") ||
                path.startsWith("/@") ||
                path.startsWith("/c/") ||
                path.startsWith("/user/")
            host.contains("soundcloud") -> path.contains("/sets/")
            host.contains("vimeo") -> path.contains("/showcase/")
            else -> path.contains("/playlist")
        }
    }

    internal fun extractYouTubePlaylistId(rawUrl: String): String? {
        val candidate = FormatUtils.extractFirstHttpUrl(rawUrl) ?: rawUrl.trim()
        val idPattern = Regex("^[A-Za-z0-9_-]{2,}$")
        fun String?.validListId(): String? = this?.trim()?.takeIf { idPattern.matches(it) }

        val uri = runCatching { URI(candidate) }.getOrNull()
        val isYtHost = isYouTubeUrl(candidate) || Regex(
            """^https?://(?:[\w-]+\.)?(?:youtube\.com|youtu\.be|youtube-nocookie\.com)(?:[/:?]|$)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(candidate)
        if (!isYtHost) return null

        if (uri != null) {
            val queryPairs = uri.rawQuery.orEmpty().split('&')
            for (pair in queryPairs) {
                if (pair.isBlank()) continue
                if (pair.substringBefore('=') == "list") {
                    val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
                    value.validListId()?.let { return it }
                }
            }
        }
        val regexMatch = Regex("""[?&]list=([A-Za-z0-9_-]{2,})""").find(candidate)
        return regexMatch?.groupValues?.getOrNull(1).validListId()
    }

    internal fun parseDurationTextToSeconds(raw: String?): Long? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = clean.split(':')
        if (parts.size !in 2..3) return null
        val nums = parts.map { it.trim().toLongOrNull() ?: return null }
        if (nums.any { it < 0L }) return null
        return when (nums.size) {
            2 -> nums[0] * 60L + nums[1]
            else -> nums[0] * 3600L + nums[1] * 60L + nums[2]
        }?.takeIf { it > 0L }
    }

    internal fun parseInnerTubePlaylistJson(rawJson: String, sourceUrl: String): PlaylistProbeResult? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null

        fun readTextObj(obj: JSONObject?): String? {
            if (obj == null) return null
            obj.optString("content", "").trim().takeIf { it.isNotEmpty() }?.let { return it }
            obj.optString("simpleText", "").trim().takeIf { it.isNotEmpty() }?.let { return it }
            val runs = obj.optJSONArray("runs") ?: return null
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            return sb.toString().trim().takeIf { it.isNotEmpty() }
        }

        val playlistTitle = root.optJSONObject("metadata")
            ?.optJSONObject("playlistMetadataRenderer")
            ?.optString("title", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: root.optJSONObject("header")
                ?.optJSONObject("pageHeaderRenderer")
                ?.optString("pageTitle", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: "Playlist"

        var uploader: String? = null
        val sidebarItems = root.optJSONObject("sidebar")
            ?.optJSONObject("playlistSidebarRenderer")
            ?.optJSONArray("items")
        if (sidebarItems != null) {
            for (i in 0 until sidebarItems.length()) {
                val sec = sidebarItems.optJSONObject(i)?.optJSONObject("playlistSidebarSecondaryInfoRenderer") ?: continue
                val ownerTitle = readTextObj(sec.optJSONObject("videoOwner")?.optJSONObject("videoOwnerRenderer")?.optJSONObject("title"))
                if (!ownerTitle.isNullOrBlank()) {
                    uploader = ownerTitle.replaceFirst(Regex("^by\\s+", RegexOption.IGNORE_CASE), "").trim()
                    break
                }
            }
        }
        if (uploader.isNullOrBlank()) {
            uploader = readTextObj(
                root.optJSONObject("header")?.optJSONObject("playlistHeaderRenderer")?.optJSONObject("ownerText")
            )?.replaceFirst(Regex("^by\\s+", RegexOption.IGNORE_CASE), "")?.trim()
        }

        val idPattern = Regex("^[A-Za-z0-9_-]{11}$")
        val entries = ArrayList<PlaylistEntry>()
        val seenIds = LinkedHashSet<String>()
        val stack = ArrayDeque<Any>()
        stack.addLast(root)

        fun pushChildrenReversed(node: Any) {
            when (node) {
                is JSONObject -> {
                    val keys = node.names() ?: return
                    for (i in keys.length() - 1 downTo 0) {
                        val key = keys.optString(i)
                        val child = node.opt(key)
                        if (child is JSONObject || child is JSONArray) {
                            stack.addLast(child)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in node.length() - 1 downTo 0) {
                        val child = node.opt(i)
                        if (child is JSONObject || child is JSONArray) {
                            stack.addLast(child)
                        }
                    }
                }
            }
        }

        fun extractLockupDuration(vm: JSONObject): Long? {
            val overlays = vm.optJSONObject("contentImage")
                ?.optJSONObject("thumbnailViewModel")
                ?.optJSONArray("overlays")
                ?: return null
            for (i in 0 until overlays.length()) {
                val badges = overlays.optJSONObject(i)
                    ?.optJSONObject("thumbnailBottomOverlayViewModel")
                    ?.optJSONArray("badges")
                    ?: continue
                for (b in 0 until badges.length()) {
                    val txt = badges.optJSONObject(b)?.optJSONObject("thumbnailBadgeViewModel")?.optString("text", "")
                    parseDurationTextToSeconds(txt)?.let { return it }
                }
            }
            return null
        }

        while (stack.isNotEmpty() && entries.size < 100) {
            val current = stack.removeLast()
            if (current is JSONObject) {
                val lockup = current.optJSONObject("lockupViewModel")
                if (lockup != null) {
                    val cType = lockup.optString("contentType", "")
                    val vid = lockup.optString("contentId", "").trim()
                    val title = readTextObj(
                        lockup.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")?.optJSONObject("title")
                    )
                    if ((cType.isEmpty() || cType.contains("VIDEO", ignoreCase = true)) &&
                        idPattern.matches(vid) &&
                        !title.isNullOrBlank() &&
                        title != "[Private video]" &&
                        title != "[Deleted video]" &&
                        seenIds.add(vid)
                    ) {
                        entries += PlaylistEntry(
                            id = vid,
                            title = title,
                            url = "https://www.youtube.com/watch?v=$vid",
                            durationSeconds = extractLockupDuration(lockup)
                        )
                    }
                    continue
                }
                val pvr = current.optJSONObject("playlistVideoRenderer")
                if (pvr != null) {
                    val vid = pvr.optString("videoId", "").trim()
                    val title = readTextObj(pvr.optJSONObject("title"))
                    if (idPattern.matches(vid) &&
                        !title.isNullOrBlank() &&
                        title != "[Private video]" &&
                        title != "[Deleted video]" &&
                        seenIds.add(vid)
                    ) {
                        val dur = pvr.optString("lengthSeconds", "").toLongOrNull()?.takeIf { it > 0L }
                            ?: parseDurationTextToSeconds(readTextObj(pvr.optJSONObject("lengthText")))
                        entries += PlaylistEntry(
                            id = vid,
                            title = title,
                            url = "https://www.youtube.com/watch?v=$vid",
                            durationSeconds = dur
                        )
                    }
                    continue
                }
            }
            pushChildrenReversed(current)
        }

        if (entries.isEmpty()) return null
        return PlaylistProbeResult(
            title = playlistTitle,
            uploader = uploader?.takeIf { it.isNotBlank() },
            sourceUrl = sourceUrl,
            entries = entries
        )
    }

    internal fun parsePlaylistJson(rawJson: String, sourceUrl: String): PlaylistProbeResult {
        val json = JSONObject(rawJson)
        val playlistTitle = json.optString("title", "").takeIf { it.isNotBlank() } ?: "Playlist"
        val uploader = json.optString("uploader", "").takeIf { it.isNotBlank() }
            ?: json.optString("channel", "").takeIf { it.isNotBlank() }
        val entriesArray = json.optJSONArray("entries")
        val entries = ArrayList<PlaylistEntry>()
        if (entriesArray != null) {
            for (i in 0 until entriesArray.length()) {
                val obj = entriesArray.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: "item_${i + 1}"
                val title = obj.optString("title", "").takeIf { it.isNotBlank() && it != "[Private video]" && it != "[Deleted video]" }
                    ?: continue
                val rawEntryUrl = obj.optString("webpage_url", "").takeIf { it.startsWith("http", true) }
                    ?: obj.optString("url", "").takeIf { it.isNotBlank() }
                    ?: id
                val resolvedUrl = when {
                    rawEntryUrl.startsWith("http://", true) || rawEntryUrl.startsWith("https://", true) -> rawEntryUrl
                    isYouTubeUrl(sourceUrl) -> "https://www.youtube.com/watch?v=$rawEntryUrl"
                    else -> rawEntryUrl
                }
                val dur = obj.optDouble("duration", 0.0).toLong().takeIf { it > 0L }
                entries.add(
                    PlaylistEntry(
                        id = id,
                        title = title,
                        url = resolvedUrl,
                        durationSeconds = dur
                    )
                )
            }
        }
        return PlaylistProbeResult(
            title = playlistTitle,
            uploader = uploader,
            sourceUrl = sourceUrl,
            entries = entries
        )
    }

    fun isYouTubeUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "youtu.be" ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    fun isInstagramUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "instagram.com" ||
            host.endsWith(".instagram.com") ||
            host == "instagr.am"
    }

    fun isFacebookUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return false
        return host == "facebook.com" ||
            host.endsWith(".facebook.com") ||
            host == "fb.watch" ||
            host == "fb.com" ||
            host.endsWith(".fb.com")
    }

    fun normalizeSocialUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val path = uri.rawPath.orEmpty()
        // Preserve Instagram and Facebook share redirect links as-is so server redirects retain all tokens.
        if ((isInstagramUrl(trimmed) || isFacebookUrl(trimmed)) && path.contains("/share/", ignoreCase = true)) {
            return trimmed
        }
        val query = uri.rawQuery ?: return trimmed
        val trackingKeys = setOf(
            "igsh",
            "igshid",
            "utm_source",
            "utm_medium",
            "utm_campaign",
            "utm_content",
            "utm_term",
            "fbclid",
            "si"
        )
        val kept = query.split("&").filter { param ->
            val key = param.substringBefore('=').lowercase(Locale.ROOT)
            key.isNotEmpty() && key !in trackingKeys
        }
        val cleanedQuery = kept.takeIf { it.isNotEmpty() }?.joinToString("&")
        return runCatching {
            URI(uri.scheme, uri.rawAuthority, uri.rawPath, cleanedQuery, uri.rawFragment).toASCIIString()
        }.getOrDefault(trimmed)
    }

    internal fun isRetryableExtractorError(message: String?): Boolean {
        val msg = message?.lowercase(Locale.ROOT).orEmpty()
        return msg.contains("403") ||
            msg.contains("forbidden") ||
            msg.contains("416") ||
            msg.contains("429") ||
            msg.contains("rate-limit") ||
            msg.contains("timed out") ||
            msg.contains("timeout") ||
            msg.contains("reset by peer") ||
            msg.contains("connection aborted") ||
            msg.contains("eof occurred") ||
            msg.contains("nsig") ||
            msg.contains("signature") ||
            msg.contains("unable to download video data") ||
            msg.contains("unable to extract") ||
            msg.contains("empty media") ||
            msg.contains("sign in") ||
            msg.contains("player response") ||
            msg.contains("requested format") ||
            msg.contains("failed to fetch video information") ||
            msg.contains("aria2c") ||
            msg.contains("external downloader")
    }

    private val ytDlpSpeedRegex = Regex(
        """at\s+([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)/s""",
        RegexOption.IGNORE_CASE
    )

    private val aria2cSpeedRegex = Regex(
        """DL:\s*([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)(?:/s)?""",
        RegexOption.IGNORE_CASE
    )

    private val ytDlpTotalSizeRegex = Regex(
        """of\s+~?\s*([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)\b""",
        RegexOption.IGNORE_CASE
    )

    private val aria2cTotalSizeRegex = Regex(
        """/\s*([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)\s*\(""",
        RegexOption.IGNORE_CASE
    )

    private val aria2cDownloadedRegex = Regex(
        """^\s*\[#[^\s]+\s+([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)\s*/""",
        RegexOption.IGNORE_CASE
    )

    private val ytDlpPercentRegex = Regex(
        """\[download\]\s+([0-9]+(?:\.[0-9]+)?)%""",
        RegexOption.IGNORE_CASE
    )

    private val ytDlpEtaRegex = Regex(
        """ETA\s+(?:(\d+):)?(\d+):(\d+)"""
    )

    private val aria2cEtaRegex = Regex(
        """ETA:\s*(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?"""
    )

    internal fun isTransferProgressLine(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.startsWith("[download]") || trimmed.startsWith("[#")
    }

    private fun parseSizeTokenBytes(valueStr: String, unitStr: String): Long? {
        val value = valueStr.toDoubleOrNull() ?: return null
        if (value <= 0.0) return null
        val multiplier = when (unitStr.lowercase(Locale.ROOT)) {
            "b" -> 1.0
            "kib" -> 1024.0
            "mib" -> 1024.0 * 1024.0
            "gib" -> 1024.0 * 1024.0 * 1024.0
            "kb" -> 1000.0
            "mb" -> 1_000_000.0
            "gb" -> 1_000_000_000.0
            else -> return null
        }
        return (value * multiplier).toLong().coerceAtLeast(1L)
    }

    internal fun parseYtDlpSpeedBytesPerSec(line: String): Long? {
        val trimmed = line.trimStart()
        val match = when {
            trimmed.startsWith("[download]") -> ytDlpSpeedRegex.find(trimmed)
            trimmed.startsWith("[#") -> aria2cSpeedRegex.find(trimmed)
            else -> null
        } ?: return null
        return parseSizeTokenBytes(match.groupValues[1], match.groupValues[2])
    }

    internal fun parseTotalBytesFromProgressLine(line: String): Long? {
        val trimmed = line.trimStart()
        val match = when {
            trimmed.startsWith("[download]") -> ytDlpTotalSizeRegex.find(trimmed)
            trimmed.startsWith("[#") -> aria2cTotalSizeRegex.find(trimmed)
            else -> null
        } ?: return null
        return parseSizeTokenBytes(match.groupValues[1], match.groupValues[2])
    }

    internal fun parseDownloadedBytesFromProgressLine(line: String): Long? {
        val trimmed = line.trimStart()
        return when {
            trimmed.startsWith("[#") -> {
                val m = aria2cDownloadedRegex.find(trimmed) ?: return null
                parseSizeTokenBytes(m.groupValues[1], m.groupValues[2])
            }
            trimmed.startsWith("[download]") -> {
                val pctMatch = ytDlpPercentRegex.find(trimmed) ?: return null
                val pct = pctMatch.groupValues[1].toDoubleOrNull() ?: return null
                val total = parseTotalBytesFromProgressLine(trimmed) ?: return null
                ((pct.coerceIn(0.0, 100.0) / 100.0) * total).toLong().coerceIn(0L, total)
            }
            else -> null
        }
    }

    private val knownMediaExtensions = setOf(
        "mp4", "mkv", "webm", "m4a", "mp3", "opus", "ogg",
        "mov", "avi", "flv", "ts", "m4v", "wav", "flac", "aac", "3gp"
    )

    fun hasKnownMediaExtension(name: String): Boolean {
        val clean = name.trim()
        val dot = clean.lastIndexOf('.')
        if (dot <= 0 || dot >= clean.length - 1) return false
        return clean.substring(dot + 1).lowercase(Locale.ROOT) in knownMediaExtensions
    }

    fun normalizeMediaFilename(rawName: String, targetExt: String): String {
        val cleanExt = targetExt.trim().trimStart('.').lowercase(Locale.ROOT).ifBlank { "mp4" }
        val cleanName = rawName.trim().ifBlank { "media" }
        if (cleanName.endsWith(".$cleanExt", ignoreCase = true)) return cleanName
        val dot = cleanName.lastIndexOf('.')
        return if (dot > 0 && dot < cleanName.length - 1 &&
            cleanName.substring(dot + 1).lowercase(Locale.ROOT) in knownMediaExtensions
        ) {
            "${cleanName.substring(0, dot)}.$cleanExt"
        } else {
            "$cleanName.$cleanExt"
        }
    }

    internal fun isSuspiciousDiskSpeedJump(
        deltaBytes: Long,
        dtMs: Long,
        previousSmoothedBps: Long
    ): Boolean = dtMs < 1_500L &&
        deltaBytes > 128L * 1024L * 1024L &&
        previousSmoothedBps < 32L * 1024L * 1024L

    internal class SocialProgressTracker(initialExpectedTotal: Long?) {
        private var completedStreamsBytes = 0L
        private var currentStreamDownloaded = 0L
        private var currentStreamTotal = 0L
        private var maxFractionSoFar = 0f
        private var stableExpectedTotal = initialExpectedTotal?.takeIf { it > 0L }
        private var lockedAtPostProcessing = false
        private var lastDestinationPath: String? = null

        @Synchronized
        fun onNewStreamDestination(destinationPath: String? = null) {
            val cleanDest = destinationPath?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanDest != null && cleanDest == lastDestinationPath) return
            if (cleanDest != null) {
                lastDestinationPath = cleanDest
            }
            if (currentStreamDownloaded > 0L || currentStreamTotal > 0L) {
                completedStreamsBytes += maxOf(currentStreamDownloaded, currentStreamTotal)
                currentStreamDownloaded = 0L
                currentStreamTotal = 0L
            }
        }

        @Synchronized
        fun onPostProcessingStarted() {
            lockedAtPostProcessing = true
        }

        @Synchronized
        fun sample(
            parsedDownloaded: Long?,
            parsedTotal: Long?,
            diskCompleted: Long,
            diskActivePart: Long
        ): Pair<Long, Long?> {
            if (parsedTotal != null && parsedTotal > 0L) {
                currentStreamTotal = maxOf(currentStreamTotal, parsedTotal)
            }
            if (parsedDownloaded != null && parsedDownloaded >= 0L) {
                currentStreamDownloaded = maxOf(currentStreamDownloaded, parsedDownloaded)
            }
            if (diskActivePart > currentStreamDownloaded) {
                currentStreamDownloaded = diskActivePart
            }

            val completedBase = when {
                completedStreamsBytes > 0L -> completedStreamsBytes
                diskActivePart > 0L && diskCompleted > 0L -> diskCompleted
                else -> 0L
            }
            val rawDownloaded = maxOf(
                completedStreamsBytes + currentStreamDownloaded,
                diskCompleted + diskActivePart
            )

            val sumKnownTotal = if (currentStreamTotal > 0L) {
                completedBase + currentStreamTotal
            } else {
                null
            }
            val knownTotal = listOfNotNull(stableExpectedTotal, sumKnownTotal)
                .maxOrNull()
                ?.takeIf { it > 0L }
            val effectiveTotal = when {
                knownTotal == null -> null
                sumKnownTotal != null -> maxOf(knownTotal, sumKnownTotal).also { stableExpectedTotal = it }
                rawDownloaded > knownTotal -> {
                    // Only an approximate initial estimate existed and actual bytes exceeded it;
                    // clear the stale estimate and report unknown total instead of faking 98%.
                    stableExpectedTotal = null
                    null
                }
                else -> knownTotal.also { stableExpectedTotal = it }
            }

            if (effectiveTotal == null) {
                return rawDownloaded.coerceAtLeast(0L) to null
            }

            val capBytes = ((effectiveTotal * 99L) / 100L).coerceAtLeast(1L)
            if (lockedAtPostProcessing) {
                maxFractionSoFar = maxOf(maxFractionSoFar, 0.99f)
                return capBytes to effectiveTotal
            }

            val rawFraction = (rawDownloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 0.99f)
            if (rawFraction > maxFractionSoFar) {
                maxFractionSoFar = rawFraction
            }
            val monotonicMinBytes = (maxFractionSoFar * effectiveTotal.toFloat()).toLong()
            val reportedBytes = maxOf(rawDownloaded, monotonicMinBytes).coerceIn(0L, capBytes)
            return reportedBytes to effectiveTotal
        }
    }

    internal fun selectDirectStreams(
        rawFormats: List<SocialRawFormat>,
        option: SocialMediaFormatOption
    ): DirectMediaPlan? {
        fun pickBestAudio(preferredExt: String = "m4a"): SocialRawFormat? {
            val audioCandidates = rawFormats.filter { !it.hasVideo && it.hasAudio && !it.directUrl.isNullOrBlank() }
            if (audioCandidates.isEmpty()) return null
            val preferred = audioCandidates.filter { it.ext.equals(preferredExt, true) }.ifEmpty { audioCandidates }
            return preferred.maxWithOrNull(
                compareBy<SocialRawFormat> { (it.fileSizeBytes ?: 0L) > 0L }
                    .thenBy { it.abrKbps }
                    .thenBy { it.fileSizeBytes ?: 0L }
            )
        }

        if (option.isAudioOnly) {
            val bestAudio = pickBestAudio("m4a")
                ?: rawFormats.firstOrNull { !it.directUrl.isNullOrBlank() }
                ?: return null
            val outExt = option.audioFormatArg?.takeIf { it.isNotBlank() } ?: bestAudio.ext
            return DirectMediaPlan(video = null, audio = bestAudio, outputExt = outExt)
        }

        val maxH = if (option.id == "best_hd") null else option.maxHeight
        val directVideos = rawFormats.filter {
            it.hasVideo && !it.directUrl.isNullOrBlank() && (maxH == null || it.height in 1..maxH)
        }
        if (directVideos.isEmpty()) return null

        val maxMatchedHeight = directVideos.maxOf { it.height }
        val atHeight = directVideos.filter { it.height == maxMatchedHeight }
        val mp4OrAny = atHeight.filter { it.ext.equals("mp4", true) }.ifEmpty { atHeight }
        val bestVideo = mp4OrAny.maxWithOrNull(
            compareBy<SocialRawFormat> { it.hasAudio }
                .thenBy { it.fps >= 60 }
                .thenBy { (it.fileSizeBytes ?: 0L) > 0L }
                .thenBy { it.fileSizeBytes ?: 0L }
                .thenBy { it.tbrKbps }
        ) ?: return null

        if (bestVideo.hasAudio) {
            val outExt = if (bestVideo.ext.equals("mp4", true)) "mp4" else bestVideo.ext
            return DirectMediaPlan(video = bestVideo, audio = null, outputExt = outExt)
        }

        val bestAudio = pickBestAudio("m4a") ?: return null
        return DirectMediaPlan(video = bestVideo, audio = bestAudio, outputExt = "mp4")
    }

    internal fun isDirectChunkAuthOrExpiryCode(code: Int): Boolean =
        code == 401 || code == 403 || code == 410

    internal fun isDirectChunkRateLimitCode(code: Int): Boolean =
        code == 429 || code == 503

    internal fun isValidDirectChunkResponseCode(
        code: Int,
        rangeStart: Long,
        rangeEnd: Long,
        totalSize: Long
    ): Boolean {
        if (code == 206) return true
        if (code == 200) {
            return rangeStart == 0L && totalSize > 0L && rangeEnd >= totalSize - 1L
        }
        return false
    }

    internal fun shouldUseAria2cForFallback(
        aria2cReady: Boolean,
        workerCount: Int,
        hasClipTrim: Boolean,
        url: String
    ): Boolean = aria2cReady && workerCount > 1 && !hasClipTrim && !isYouTubeUrl(url)

    internal fun computeDirectRateLimitWorkerCap(currentCap: Int): Int =
        (currentCap / 2).coerceAtLeast(1)

    internal fun parseEtaSecondsFromProgressLine(line: String): Long? {
        val trimmed = line.trimStart()
        return when {
            trimmed.startsWith("[download]") -> {
                val m = ytDlpEtaRegex.find(trimmed) ?: return null
                val hrs = m.groupValues[1].toLongOrNull() ?: 0L
                val mins = m.groupValues[2].toLongOrNull() ?: 0L
                val secs = m.groupValues[3].toLongOrNull() ?: 0L
                val total = (hrs * 3600L) + (mins * 60L) + secs
                total.takeIf { it > 0L }
            }
            trimmed.startsWith("[#") -> {
                val m = aria2cEtaRegex.find(trimmed) ?: return null
                val hStr = m.groupValues[1]
                val mStr = m.groupValues[2]
                val sStr = m.groupValues[3]
                if (hStr.isEmpty() && mStr.isEmpty() && sStr.isEmpty()) return null
                val hrs = hStr.toLongOrNull() ?: 0L
                val mins = mStr.toLongOrNull() ?: 0L
                val secs = sStr.toLongOrNull() ?: 0L
                val total = (hrs * 3600L) + (mins * 60L) + secs
                total.takeIf { it > 0L }
            }
            else -> null
        }
    }

    internal fun smoothSpeedBps(previousSmoothed: Long, rawSample: Long): Long {
        if (rawSample <= 0L) return 0L
        if (previousSmoothed <= 0L) return rawSample
        return ((previousSmoothed * 65L) + (rawSample * 35L)) / 100L
    }

    internal fun computeWindowSpeedBps(samples: List<Pair<Long, Long>>, previousSmoothed: Long): Long {
        if (samples.size < 2) return previousSmoothed.coerceAtLeast(0L)
        val first = samples.first()
        val last = samples.last()
        val dtMs = (last.first - first.first).coerceAtLeast(0L)
        if (dtMs < 150L) return previousSmoothed.coerceAtLeast(0L)
        val deltaBytes = (last.second - first.second).coerceAtLeast(0L)
        val windowBps = (deltaBytes * 1000L) / dtMs
        if (windowBps <= 0L) {
            return if (dtMs >= 2_000L) 0L else (previousSmoothed.coerceAtLeast(0L) * 60L) / 100L
        }
        if (previousSmoothed <= 0L) return windowBps
        return ((previousSmoothed * 70L) + (windowBps * 30L)) / 100L
    }

    fun resolveFormatOption(formatIdOrRef: String?): SocialMediaFormatOption {
        val raw = formatIdOrRef?.removePrefix(FORMAT_REF_PREFIX)?.substringBefore('|')?.trim().orEmpty()
        return defaultFormats.firstOrNull { it.id == raw } ?: defaultFormats.first()
    }

    internal fun buildFormatOptions(
        rawFormats: List<SocialRawFormat>,
        durationSeconds: Long? = null
    ): List<SocialMediaFormatOption> {
        if (rawFormats.isEmpty()) return defaultFormats.filter { it.maxHeight == null || it.maxHeight <= 1080 }

        val maxVideoHeight = rawFormats.filter { it.hasVideo && it.height > 0 }.maxOfOrNull { it.height } ?: 1080
        val dur = durationSeconds?.takeIf { it > 0L }

        fun estimateAudioSize(): Long? {
            val allAudio = rawFormats.filter { !it.hasVideo && it.hasAudio }
            val preferredAudio = allAudio.filter { it.ext.equals("m4a", true) }.ifEmpty { allAudio }
            val topAudio = preferredAudio
                .maxWithOrNull(
                    compareBy<SocialRawFormat> { (it.fileSizeBytes ?: 0L) > 0L }
                        .thenBy { it.abrKbps }
                        .thenBy { it.fileSizeBytes ?: 0L }
                )
                ?: return null
            val direct = topAudio.fileSizeBytes?.takeIf { it > 0L }
            if (direct != null) return direct
            val kbps = topAudio.abrKbps.takeIf { it > 0 } ?: topAudio.tbrKbps.takeIf { it > 0 } ?: return null
            return dur?.let { (kbps.toLong() * 125L) * it }
        }

        val bestAudioSize = estimateAudioSize()

        fun estimateForMaxHeight(maxH: Int?): Long? {
            val allCandidates = rawFormats.filter { it.hasVideo && (maxH == null || it.height in 1..maxH) }
            val candidates = allCandidates.filter { it.ext.equals("mp4", true) }.ifEmpty { allCandidates }
            val maxMatchedHeight = candidates.maxOfOrNull { it.height } ?: return null
            val topVideo = candidates
                .filter { it.height == maxMatchedHeight }
                .maxWithOrNull(
                    compareBy<SocialRawFormat> { (it.fileSizeBytes ?: 0L) > 0L }
                        .thenBy { it.fileSizeBytes ?: 0L }
                        .thenBy { it.tbrKbps }
                )
                ?: return null
            val vSize = topVideo.fileSizeBytes?.takeIf { it > 0L }
                ?: topVideo.tbrKbps.takeIf { it > 0 }?.let { kbps -> dur?.let { (kbps.toLong() * 125L) * it } }
                ?: return null
            return if (topVideo.hasAudio) vSize else vSize + (bestAudioSize ?: 0L)
        }

        fun maxFpsForTier(maxH: Int?): Int? {
            val candidates = rawFormats.filter { it.hasVideo && (maxH == null || it.height in 1..maxH) }
            val targetHeight = candidates.maxOfOrNull { it.height } ?: return null
            val maxFps = candidates
                .filter { it.height == targetHeight }
                .maxOfOrNull { it.fps }
                ?: 0
            return maxFps.takeIf { it > 0 }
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
            val resolvedFps = when {
                base.isAudioOnly -> null
                base.id == "best_hd" -> maxFpsForTier(null)
                else -> maxFpsForTier(base.maxHeight)
            }
            base.copy(approxSizeBytes = estSize, maxFps = resolvedFps)
        }
    }

    internal fun buildAria2cDownloaderArgs(workerCount: Int): String {
        val conns = workerCount.coerceIn(1, 16)
        return "aria2c:-x $conns -s $conns -k 1M"
    }

    internal fun extractYouTubeVideoId(rawUrl: String): String? {
        val candidate = FormatUtils.extractFirstHttpUrl(rawUrl) ?: rawUrl.trim()
        val idPattern = Regex("^[A-Za-z0-9_-]{11}$")
        fun String?.validVideoId(): String? = this?.trim()?.takeIf { idPattern.matches(it) }

        val uri = runCatching { URI(candidate) }.getOrNull()
        val isYtHost = isYouTubeUrl(candidate) || Regex("""^https?://(?:[\w-]+\.)?(?:youtube\.com|youtu\.be|youtube-nocookie\.com)(?:[/:?]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(candidate)
        if (!isYtHost) return null

        if (uri != null) {
            val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.")
            val path = uri.rawPath.orEmpty()
            if (host == "youtu.be") {
                path.trimStart('/').substringBefore('/').substringBefore('?').validVideoId()?.let { return it }
            }
            val segments = path.split('/').filter { it.isNotBlank() }
            if (segments.size >= 2 && segments[0] in setOf("shorts", "live", "embed", "v", "e")) {
                segments[1].validVideoId()?.let { return it }
            }
            if (segments.firstOrNull() == "playlist") {
                return null
            }
            val queryPairs = uri.rawQuery.orEmpty().split('&')
            for (pair in queryPairs) {
                if (pair.isBlank()) continue
                val key = pair.substringBefore('=')
                if (key == "v") {
                    val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
                    value.validVideoId()?.let { return it }
                }
            }
        }

        val regexMatch = Regex("""(?:[?&]v=|youtu\.be/|/(?:shorts|live|embed|v|e)/)([A-Za-z0-9_-]{11})""")
            .find(candidate)
        return regexMatch?.groupValues?.getOrNull(1).validVideoId()
    }

    private fun isDirectHttpStreamUrl(rawUrl: String?, protocol: String = ""): Boolean {
        val clean = rawUrl?.trim().orEmpty()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
        val p = protocol.lowercase(Locale.ROOT)
        if (p.contains("m3u8") || p.contains("dash") || p.contains("rtmp")) return false
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.contains(".m3u8") || lower.contains(".mpd") || lower.contains("/manifest/")) return false
        return true
    }

    private fun parseHttpHeadersMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k, "").trim()
            if (k.isNotBlank() && v.isNotBlank()) {
                out[k] = v
            }
        }
        return out
    }

    internal fun parseYtDlpInfoJson(rawJson: String): ExtractedSocialInfo {
        val json = JSONObject(rawJson)
        val rootHeaders = parseHttpHeadersMap(json.optJSONObject("http_headers"))
        val fmtArray = json.optJSONArray("formats")
        var parsedFormats = if (fmtArray != null) {
            List(fmtArray.length()) { idx ->
                val obj = fmtArray.optJSONObject(idx) ?: return@List null
                val exactSize = obj.optLong("filesize", -1L).takeIf { it > 0L }
                    ?: obj.optLong("filesize_approx", -1L).takeIf { it > 0L }
                val vCodec = obj.optString("vcodec", "")
                val aCodec = obj.optString("acodec", "")
                val fmtUrl = obj.optString("url", "").trim()
                val fmtProto = obj.optString("protocol", "")
                val direct = fmtUrl.takeIf { isDirectHttpStreamUrl(it, fmtProto) }
                val headers = parseHttpHeadersMap(obj.optJSONObject("http_headers")).ifEmpty { rootHeaders }
                SocialRawFormat(
                    height = obj.optInt("height", 0),
                    ext = obj.optString("ext", "mp4").ifBlank { "mp4" },
                    hasVideo = vCodec.isNotBlank() && vCodec != "none",
                    hasAudio = aCodec.isNotBlank() && aCodec != "none",
                    fileSizeBytes = exactSize,
                    tbrKbps = obj.optDouble("tbr", 0.0).toInt().coerceAtLeast(0),
                    abrKbps = obj.optDouble("abr", 0.0).toInt().coerceAtLeast(0),
                    fps = obj.optDouble("fps", 0.0).toInt().coerceAtLeast(0),
                    directUrl = direct,
                    httpHeaders = headers
                )
            }.filterNotNull()
        } else {
            emptyList()
        }
        if (parsedFormats.isEmpty()) {
            val rootUrl = json.optString("url", "").trim()
            val rootProto = json.optString("protocol", "")
            if (isDirectHttpStreamUrl(rootUrl, rootProto)) {
                val rootSize = json.optLong("filesize", -1L).takeIf { it > 0L }
                    ?: json.optLong("filesize_approx", -1L).takeIf { it > 0L }
                val vCodec = json.optString("vcodec", "")
                val aCodec = json.optString("acodec", "")
                val rootExt = json.optString("ext", "mp4").ifBlank { "mp4" }
                val isAudioExt = rootExt.equals("m4a", true) || rootExt.equals("mp3", true) || rootExt.equals("opus", true)
                parsedFormats = listOf(
                    SocialRawFormat(
                        height = json.optInt("height", if (isAudioExt) 0 else 720),
                        ext = rootExt,
                        hasVideo = if (vCodec.isNotBlank()) vCodec != "none" else !isAudioExt,
                        hasAudio = if (aCodec.isNotBlank()) aCodec != "none" else true,
                        fileSizeBytes = rootSize,
                        tbrKbps = json.optDouble("tbr", 0.0).toInt().coerceAtLeast(0),
                        abrKbps = json.optDouble("abr", 0.0).toInt().coerceAtLeast(0),
                        fps = json.optDouble("fps", 0.0).toInt().coerceAtLeast(0),
                        directUrl = rootUrl,
                        httpHeaders = rootHeaders
                    )
                )
            }
        }
        return ExtractedSocialInfo(
            title = json.optString("title", "").takeIf { it.isNotBlank() },
            uploader = json.optString("uploader", "").takeIf { it.isNotBlank() },
            durationSeconds = json.optDouble("duration", 0.0).toLong().takeIf { it > 0L },
            webpageUrl = json.optString("webpage_url", "").takeIf { it.isNotBlank() },
            extractor = json.optString("extractor", "").takeIf { it.isNotBlank() },
            thumbnail = json.optString("thumbnail", "").takeIf { it.isNotBlank() },
            formats = parsedFormats
        )
    }

    internal fun parseInnerTubePlayerJson(rawJson: String, userAgent: String = ""): ExtractedSocialInfo? {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val playability = json.optJSONObject("playabilityStatus")?.optString("status", "")
        if (!playability.equals("OK", ignoreCase = true)) return null

        val details = json.optJSONObject("videoDetails") ?: return null
        if (details.optBoolean("isLive", false)) return null
        val streaming = json.optJSONObject("streamingData") ?: return null
        val defaultHeaders = if (userAgent.isNotBlank()) mapOf("User-Agent" to userAgent) else emptyMap()

        val formats = mutableListOf<SocialRawFormat>()
        fun collectStreams(arr: JSONArray?, muxedDefault: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val mime = obj.optString("mimeType", "").lowercase(Locale.ROOT)
                val isVideoMime = mime.startsWith("video/")
                val isAudioMime = mime.startsWith("audio/")
                if (!muxedDefault && !isVideoMime && !isAudioMime) continue
                val hasVideo = muxedDefault || isVideoMime
                val hasAudio = muxedDefault || isAudioMime
                val ext = when {
                    mime.contains("webm") -> "webm"
                    !hasVideo && hasAudio && mime.contains("mp4") -> "m4a"
                    mime.contains("mp4") -> "mp4"
                    else -> mime.substringAfter('/', "").substringBefore(';').trim().ifBlank { if (hasVideo) "mp4" else "m4a" }
                }
                val contentLength = obj.optString("contentLength", "").toLongOrNull()?.takeIf { it > 0L }
                    ?: obj.optLong("contentLength", -1L).takeIf { it > 0L }
                val bitrateBps = obj.optLong("averageBitrate", 0L).takeIf { it > 0L }
                    ?: obj.optLong("bitrate", 0L).takeIf { it > 0L }
                    ?: 0L
                val kbps = (bitrateBps / 1000L).toInt().coerceAtLeast(0)
                val streamUrl = obj.optString("url", "").trim().takeIf { isDirectHttpStreamUrl(it) }
                formats += SocialRawFormat(
                    height = if (hasVideo) obj.optInt("height", 0).coerceAtLeast(0) else 0,
                    ext = ext,
                    hasVideo = hasVideo,
                    hasAudio = hasAudio,
                    fileSizeBytes = contentLength,
                    tbrKbps = if (hasVideo) kbps else 0,
                    abrKbps = if (!hasVideo && hasAudio) kbps else 0,
                    fps = if (hasVideo) obj.optInt("fps", 0).coerceAtLeast(0) else 0,
                    directUrl = streamUrl,
                    httpHeaders = if (streamUrl != null) defaultHeaders else emptyMap()
                )
            }
        }

        collectStreams(streaming.optJSONArray("formats"), muxedDefault = true)
        collectStreams(streaming.optJSONArray("adaptiveFormats"), muxedDefault = false)
        if (formats.none { it.hasVideo && it.height > 0 }) return null

        val thumbs = details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        var bestThumb: String? = null
        if (thumbs != null && thumbs.length() > 0) {
            for (idx in thumbs.length() - 1 downTo 0) {
                val u = thumbs.optJSONObject(idx)?.optString("url", "")?.trim()
                if (!u.isNullOrBlank()) {
                    bestThumb = u
                    break
                }
            }
        }
        val videoId = details.optString("videoId", "").trim().takeIf { it.isNotEmpty() }
        val duration = details.optString("lengthSeconds", "").toLongOrNull()?.takeIf { it > 0L }
            ?: details.optLong("lengthSeconds", 0L).takeIf { it > 0L }

        return ExtractedSocialInfo(
            title = details.optString("title", "").takeIf { it.isNotBlank() },
            uploader = details.optString("author", "").takeIf { it.isNotBlank() },
            durationSeconds = duration,
            webpageUrl = videoId?.let { "https://www.youtube.com/watch?v=$it" },
            extractor = "youtube",
            thumbnail = bestThumb,
            formats = formats
        )
    }

    private const val IG_SHORTCODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val igShortcodeRegex = Regex(
        """https?://(?:[\w-]+\.)?instagram\.com/(?:(?!share/)[^/?#]+/)?(?:p|tv|reels?(?!/audio/))/([A-Za-z0-9_-]{5,45})(?:[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val igShortHostRegex = Regex(
        """https?://instagr\.am/(?:p|tv|reels?(?!/audio/))/([A-Za-z0-9_-]{5,45})(?:[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val sjsScriptRegex = Regex("""<script\b[^>]+\bdata-sjs>(\{.+?\})</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val adaptationSetRegex = Regex("""<AdaptationSet\b([^>]*)>(.*?)</AdaptationSet>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val representationRegex = Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val baseUrlTagRegex = Regex("""<BaseURL>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)
    private val xmlAttrRegex = Regex("""\b([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*"([^"]*)"""")
    private val isoDurationRegex = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""", RegexOption.IGNORE_CASE)
    private val fbJsonStringFieldRegex = { key: String ->
        Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)+)"""")
    }

    internal fun extractInstagramShortcode(rawUrl: String): String? {
        val candidate = rawUrl.trim()
        val uri = runCatching { URI(candidate) }.getOrNull()
        val path = uri?.rawPath?.lowercase(Locale.ROOT).orEmpty()
        if (path.contains("/share/") || path.contains("/reels/audio/")) return null
        val match = igShortcodeRegex.find(candidate) ?: igShortHostRegex.find(candidate) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    internal fun instagramShortcodeToMediaId(shortcode: String): String? {
        val clean = shortcode.trim()
        if (clean.isEmpty()) return null
        val effective = if (clean.length > 28) clean.substring(0, clean.length - 28) else clean
        if (effective.isEmpty()) return null
        val base = BigInteger.valueOf(64L)
        var acc = BigInteger.ZERO
        for (ch in effective) {
            val digit = IG_SHORTCODE_ALPHABET.indexOf(ch)
            if (digit < 0) return null
            acc = acc.multiply(base).add(BigInteger.valueOf(digit.toLong()))
        }
        return acc.toString()
    }

    internal fun extractFacebookVideoId(rawUrl: String): String? {
        val candidate = rawUrl.trim()
        Regex("""[?&]v=(\d+)""").find(candidate)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""/(?:videos|reel|reels)/(\d+)""").find(candidate)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""story_fbid=(\d+)""").find(candidate)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    internal fun buildCookieHeaderForHost(
        cookiesFile: File?,
        host: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): String? {
        if (cookiesFile == null || !cookiesFile.isFile) return null
        val cleanHost = host.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (cleanHost.isEmpty()) return null
        val cookies = LinkedHashMap<String, String>()
        val lines = runCatching { cookiesFile.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val cols = line.split('\t')
            if (cols.size < 7) continue
            val rawDomain = cols[0].trim().lowercase(Locale.ROOT)
            val includeSubdomains = cols[1].trim().equals("TRUE", ignoreCase = true) || rawDomain.startsWith(".")
            val domain = rawDomain.trimStart('.')
            val expires = cols[4].trim().toLongOrNull() ?: 0L
            if (expires > 0L && expires < nowEpochSec) continue
            val matches = cleanHost == domain || (includeSubdomains && cleanHost.endsWith(".$domain"))
            if (!matches) continue
            val name = cols[5].trim()
            val value = cols[6].trim()
            if (name.isNotEmpty()) {
                cookies[name] = value
            }
        }
        if (cookies.isEmpty()) return null
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    internal fun parseIsoDurationSeconds(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val m = isoDurationRegex.find(iso.trim()) ?: return null
        val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val min = m.groupValues[2].toDoubleOrNull() ?: 0.0
        val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
        val total = (h * 3600.0) + (min * 60.0) + s
        if (total <= 0.0) return null
        return Math.round(total).coerceAtLeast(1L)
    }

    internal fun unescapeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var out = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        if (out.contains("&#")) {
            out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
            out = Regex("""&#(\d+);""").replace(out) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
        }
        return out
    }

    private fun parseXmlAttributes(attrText: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in xmlAttrRegex.findAll(attrText)) {
            out[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2]
        }
        return out
    }

    private fun parseFrameRateInt(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        val clean = raw.trim()
        if (clean.contains('/')) {
            val num = clean.substringBefore('/').toDoubleOrNull() ?: return 0
            val den = clean.substringAfter('/').toDoubleOrNull() ?: return 0
            if (den <= 0.0) return 0
            return Math.round(num / den).toInt().coerceAtLeast(0)
        }
        return Math.round(clean.toDoubleOrNull() ?: 0.0).toInt().coerceAtLeast(0)
    }

    private fun decodeJsonEscapedString(escaped: String): String {
        return runCatching {
            JSONObject("{\"v\":\"$escaped\"}").getString("v")
        }.getOrElse {
            escaped
                .replace("\\/", "/")
                .replace("\\u0025", "%")
                .replace("\\u0026", "&")
                .replace("\\u003C", "<")
                .replace("\\u003c", "<")
                .replace("\\u003E", ">")
                .replace("\\u003e", ">")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
    }

    private fun normalizeEffectiveHeight(width: Int, height: Int): Int {
        return when {
            width > 0 && height > 0 -> minOf(width, height)
            height > 0 -> height
            width > 0 -> width
            else -> 0
        }
    }

    internal fun parseDashManifestFormats(
        manifestXml: String,
        defaultHeaders: Map<String, String>
    ): Pair<List<SocialRawFormat>, Long?> {
        if (manifestXml.isBlank()) return emptyList<SocialRawFormat>() to null
        val durationSec = xmlAttrRegex.findAll(manifestXml)
            .firstOrNull { it.groupValues[1].equals("mediaPresentationDuration", ignoreCase = true) }
            ?.groupValues?.getOrNull(2)
            ?.let(::parseIsoDurationSeconds)

        val blocks = adaptationSetRegex.findAll(manifestXml).toList().map { match ->
            parseXmlAttributes(match.groupValues[1]) to match.groupValues[2]
        }.ifEmpty {
            listOf(emptyMap<String, String>() to manifestXml)
        }

        val formats = ArrayList<SocialRawFormat>()
        val seenUrls = HashSet<String>()
        for ((setAttrs, setBody) in blocks) {
            val parentMime = setAttrs["mimetype"].orEmpty().lowercase(Locale.ROOT)
            val parentFps = parseFrameRateInt(setAttrs["maxframerate"])
            for (repMatch in representationRegex.findAll(setBody)) {
                val repAttrs = parseXmlAttributes(repMatch.groupValues[1])
                val repBody = repMatch.groupValues[2]
                val rawUrl = baseUrlTagRegex.find(repBody)?.groupValues?.getOrNull(1) ?: continue
                val streamUrl = unescapeHtmlEntities(rawUrl).trim()
                if (!isDirectHttpStreamUrl(streamUrl) || !seenUrls.add(streamUrl)) continue

                val mime = repAttrs["mimetype"]?.lowercase(Locale.ROOT).takeIf { !it.isNullOrBlank() } ?: parentMime
                val isVideo = mime.startsWith("video/") || (!mime.startsWith("audio/") && repAttrs.containsKey("width"))
                val isAudio = mime.startsWith("audio/")
                if (!isVideo && !isAudio) continue

                val w = repAttrs["width"]?.toIntOrNull() ?: 0
                val h = repAttrs["height"]?.toIntOrNull() ?: 0
                val effectiveHeight = if (isVideo) normalizeEffectiveHeight(w, h) else 0
                val bwKbps = ((repAttrs["bandwidth"]?.toLongOrNull() ?: 0L) / 1000L).toInt().coerceAtLeast(0)
                val fbLen = repAttrs["fbcontentlength"]?.toLongOrNull()?.takeIf { it > 0L }
                val fps = if (isVideo) parseFrameRateInt(repAttrs["framerate"]).takeIf { it > 0 } ?: parentFps else 0
                val ext = when {
                    mime.contains("webm") -> "webm"
                    !isVideo && isAudio -> "m4a"
                    else -> "mp4"
                }
                formats += SocialRawFormat(
                    height = effectiveHeight,
                    ext = ext,
                    hasVideo = isVideo,
                    hasAudio = isAudio && !isVideo,
                    fileSizeBytes = fbLen,
                    tbrKbps = if (isVideo) bwKbps else 0,
                    abrKbps = if (isAudio && !isVideo) bwKbps else 0,
                    fps = fps,
                    directUrl = streamUrl,
                    httpHeaders = defaultHeaders
                )
            }
        }
        return formats to durationSec
    }

    internal fun parseInstagramMediaJson(
        mediaObj: JSONObject,
        sourceUrl: String,
        userAgent: String
    ): ExtractedSocialInfo? {
        val unwrapped = mediaObj.optJSONObject("if_not_gated_logged_out") ?: mediaObj
        var target = unwrapped
        if (target.optJSONArray("video_versions") == null && target.optString("video_dash_manifest", "").isBlank()) {
            val carousel = target.optJSONArray("carousel_media")
            if (carousel != null) {
                for (i in 0 until carousel.length()) {
                    val item = carousel.optJSONObject(i) ?: continue
                    if (item.optJSONArray("video_versions") != null || item.optString("video_dash_manifest", "").isNotBlank()) {
                        target = item
                        break
                    }
                }
            }
        }

        val defaultHeaders = buildMap {
            if (userAgent.isNotBlank()) put("User-Agent", userAgent)
            put("Referer", "https://www.instagram.com/")
        }

        val origW = target.optInt("original_width", 0).takeIf { it > 0 } ?: unwrapped.optInt("original_width", 0)
        val origH = target.optInt("original_height", 0).takeIf { it > 0 } ?: unwrapped.optInt("original_height", 0)
        val defaultHeight = normalizeEffectiveHeight(origW, origH).takeIf { it > 0 } ?: 720
        val hasAudio = target.optBoolean("has_audio", unwrapped.optBoolean("has_audio", true))

        val seenUrls = HashSet<String>()
        val progressiveFormats = ArrayList<SocialRawFormat>()
        val versions = target.optJSONArray("video_versions")
        if (versions != null) {
            for (i in 0 until versions.length()) {
                val vv = versions.optJSONObject(i) ?: continue
                val u = vv.optString("url", "").trim()
                if (!isDirectHttpStreamUrl(u) || !seenUrls.add(u)) continue
                val vw = vv.optInt("width", 0)
                val vh = vv.optInt("height", 0)
                val effH = normalizeEffectiveHeight(vw, vh).takeIf { it > 0 } ?: defaultHeight
                progressiveFormats += SocialRawFormat(
                    height = effH,
                    ext = "mp4",
                    hasVideo = true,
                    hasAudio = true,
                    fileSizeBytes = null,
                    directUrl = u,
                    httpHeaders = defaultHeaders
                )
            }
        }

        val dashManifest = target.optString("video_dash_manifest", "").trim()
        val (dashFormats, dashDuration) = if (dashManifest.isNotEmpty()) {
            parseDashManifestFormats(dashManifest, defaultHeaders)
        } else {
            emptyList<SocialRawFormat>() to null
        }

        val finalFormats = ArrayList<SocialRawFormat>(progressiveFormats)
        val dashHasAudio = dashFormats.any { !it.hasVideo && it.hasAudio }
        val dashVideo = dashFormats.filter { it.hasVideo }
        val dashAudio = dashFormats.filter { !it.hasVideo && it.hasAudio }
        if (dashHasAudio) {
            for (fmt in dashVideo + dashAudio) {
                val u = fmt.directUrl ?: continue
                if (seenUrls.add(u)) finalFormats += fmt
            }
        } else if (progressiveFormats.isEmpty() && dashVideo.isNotEmpty()) {
            for (fmt in dashVideo) {
                val u = fmt.directUrl ?: continue
                if (seenUrls.add(u)) {
                    finalFormats += if (!hasAudio) fmt.copy(hasAudio = true) else fmt
                }
            }
        }

        if (finalFormats.none { it.hasVideo }) return null

        val userObj = unwrapped.optJSONObject("user")
        val username = userObj?.optString("username", "")?.trim()?.takeIf { it.isNotEmpty() }
        val fullName = userObj?.optString("full_name", "")?.trim()?.takeIf { it.isNotEmpty() }
        val captionFirstLine = unwrapped.optJSONObject("caption")
            ?.optString("text", "")
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?.take(100)
        val title = captionFirstLine
            ?: unwrapped.optString("title", "").trim().takeIf { it.isNotEmpty() }
            ?: username?.let { "Instagram Video by @$it" }
            ?: "Instagram Video"

        val durSec = target.optDouble("video_duration", 0.0).takeIf { it > 0.0 }?.let { Math.round(it).coerceAtLeast(1L) }
            ?: unwrapped.optDouble("video_duration", 0.0).takeIf { it > 0.0 }?.let { Math.round(it).coerceAtLeast(1L) }
            ?: dashDuration

        val thumb = target.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url", "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: unwrapped.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url", "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: target.optString("display_uri", "").trim().takeIf { it.isNotEmpty() }
            ?: unwrapped.optString("display_uri", "").trim().takeIf { it.isNotEmpty() }

        return ExtractedSocialInfo(
            title = title,
            uploader = username ?: fullName,
            durationSeconds = durSec,
            webpageUrl = sourceUrl,
            extractor = "instagram",
            thumbnail = thumb,
            formats = finalFormats
        )
    }

    private fun findJsonObjectByKeyIterative(root: Any, targetKey: String): JSONObject? {
        val stack = ArrayDeque<Any>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            when (current) {
                is JSONObject -> {
                    val hit = current.optJSONObject(targetKey)
                    if (hit != null) return hit
                    val keys = current.names() ?: continue
                    for (i in keys.length() - 1 downTo 0) {
                        val child = current.opt(keys.optString(i))
                        if (child is JSONObject || child is JSONArray) stack.addLast(child)
                    }
                }
                is JSONArray -> {
                    for (i in current.length() - 1 downTo 0) {
                        val child = current.opt(i)
                        if (child is JSONObject || child is JSONArray) stack.addLast(child)
                    }
                }
            }
        }
        return null
    }

    private fun findJsonObjectWithNonEmptyArrayIterative(root: Any, arrayKey: String): JSONObject? {
        val stack = ArrayDeque<Any>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            when (current) {
                is JSONObject -> {
                    val arr = current.optJSONArray(arrayKey)
                    if (arr != null && arr.length() > 0) return current
                    val keys = current.names() ?: continue
                    for (i in keys.length() - 1 downTo 0) {
                        val child = current.opt(keys.optString(i))
                        if (child is JSONObject || child is JSONArray) stack.addLast(child)
                    }
                }
                is JSONArray -> {
                    for (i in current.length() - 1 downTo 0) {
                        val child = current.opt(i)
                        if (child is JSONObject || child is JSONArray) stack.addLast(child)
                    }
                }
            }
        }
        return null
    }

    private fun extractMetaContent(html: String, propertyName: String): String? {
        val escaped = Regex.escape(propertyName)
        val patterns = listOf(
            Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$escaped["'][^>]+content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["']$escaped["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(html) ?: continue
            val value = unescapeHtmlEntities(m.groupValues[1]).trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    internal fun parseInstagramHtml(
        htmlBody: String,
        sourceUrl: String,
        userAgent: String
    ): ExtractedSocialInfo? {
        if (htmlBody.isBlank()) return null
        for (match in sjsScriptRegex.findAll(htmlBody)) {
            val block = match.groupValues[1]
            if (!block.contains("xig_polaris_media") && !block.contains("video_versions")) continue
            val root = runCatching { JSONObject(block) }.getOrNull() ?: continue
            val mediaNode = findJsonObjectByKeyIterative(root, "xig_polaris_media")
                ?: findJsonObjectWithNonEmptyArrayIterative(root, "video_versions")
                ?: continue
            parseInstagramMediaJson(mediaNode, sourceUrl, userAgent)?.let { return it }
        }

        val ogVideo = extractMetaContent(htmlBody, "og:video:secure_url")
            ?: extractMetaContent(htmlBody, "og:video")
        if (ogVideo != null && isDirectHttpStreamUrl(ogVideo)) {
            val w = extractMetaContent(htmlBody, "og:video:width")?.toIntOrNull() ?: 0
            val h = extractMetaContent(htmlBody, "og:video:height")?.toIntOrNull() ?: 0
            val effH = normalizeEffectiveHeight(w, h).takeIf { it > 0 } ?: 720
            val defaultHeaders = buildMap {
                if (userAgent.isNotBlank()) put("User-Agent", userAgent)
                put("Referer", "https://www.instagram.com/")
            }
            return ExtractedSocialInfo(
                title = extractMetaContent(htmlBody, "og:title")?.take(100) ?: "Instagram Video",
                uploader = null,
                durationSeconds = null,
                webpageUrl = sourceUrl,
                extractor = "instagram",
                thumbnail = extractMetaContent(htmlBody, "og:image"),
                formats = listOf(
                    SocialRawFormat(
                        height = effH,
                        ext = "mp4",
                        hasVideo = true,
                        hasAudio = true,
                        fileSizeBytes = null,
                        directUrl = ogVideo,
                        httpHeaders = defaultHeaders
                    )
                )
            )
        }
        return null
    }

    private fun cleanFacebookTitle(raw: String?): String? {
        var t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        t = t.replace(Regex("""\s*\|\s*Facebook\s*$""", RegexOption.IGNORE_CASE), "").trim()
        t = t.replace(Regex("""^[\d.,KMB]+\s+views(?:\s*[·•]\s*[\d.,KMB]+\s+\w+)*\s*\|\s*""", RegexOption.IGNORE_CASE), "").trim()
        return t.takeIf { it.isNotEmpty() && !it.equals("Facebook", ignoreCase = true) }
    }

    internal fun parseFacebookHtml(
        htmlBody: String,
        sourceUrl: String,
        userAgent: String
    ): ExtractedSocialInfo? {
        if (htmlBody.isBlank()) return null
        val defaultHeaders = buildMap {
            if (userAgent.isNotBlank()) put("User-Agent", userAgent)
            put("Referer", "https://www.facebook.com/")
        }
        val targetVideoId = extractFacebookVideoId(sourceUrl)
        val fbMarkers = listOf(
            "browser_native_hd_url",
            "browser_native_sd_url",
            "playable_url",
            "progressive_url",
            "dash_manifest",
            "manifest_xml",
            "videoDeliveryResponseFragment"
        )
        val matchingBlocks = sjsScriptRegex.findAll(htmlBody)
            .map { it.groupValues[1] }
            .filter { blk -> fbMarkers.any { marker -> blk.contains(marker) } }
            .toList()

        val prioritizedBlocks = if (!targetVideoId.isNullOrBlank()) {
            val exact = matchingBlocks.filter { it.contains("\"$targetVideoId\"") || it.contains("/$targetVideoId") }
            exact.ifEmpty { matchingBlocks }
        } else {
            matchingBlocks
        }
        val searchTexts = prioritizedBlocks.ifEmpty { listOf(htmlBody) }

        val seenUrls = HashSet<String>()
        val progressiveFormats = ArrayList<SocialRawFormat>()
        val dashFormats = ArrayList<SocialRawFormat>()
        var dashDurationSec: Long? = null
        var durationSec: Long? = null
        var baseHeight = 0
        var jsonTitle: String? = null
        var uploader: String? = null
        var thumbnail: String? = null

        val hdRegex = Regex(""""(?:browser_native_hd_url|playable_url_quality_hd)"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val sdRegex = Regex(""""(?:browser_native_sd_url|playable_url)"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val progUrlRegex = Regex(""""progressive_url"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val manifestRegex = Regex(""""(?:dash_manifest|dash_manifest_xml_string|manifest_xml)"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val durMsRegex = Regex(""""playable_duration_in_ms"\s*:\s*(\d+)""")
        val durSecRegex = Regex(""""duration_s"\s*:\s*(\d+(?:\.\d+)?)""")
        val dimRegex = Regex(""""width"\s*:\s*(\d+)\s*,\s*"height"\s*:\s*(\d+)""")
        val titleObjRegex = Regex(""""title"\s*:\s*\{\s*"text"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val ownerRegex = Regex(""""(?:owner|actors)"\s*:\s*(?:\[)?\s*\{[^{}]{0,200}?"name"\s*:\s*"((?:[^"\\]|\\.)+)"""")
        val thumbObjRegex = Regex(""""preferred_thumbnail"\s*:\s*\{\s*"image"\s*:\s*\{\s*"uri"\s*:\s*"((?:[^"\\]|\\.)+)"""")

        for (chunk in searchTexts) {
            if (baseHeight <= 0) {
                val dimScope = if (!targetVideoId.isNullOrBlank()) {
                    val idIdx = chunk.indexOf("\"$targetVideoId\"")
                    if (idIdx >= 0) chunk.substring(idIdx, minOf(chunk.length, idIdx + 400)) else chunk
                } else {
                    chunk
                }
                val dm = dimRegex.find(dimScope) ?: dimRegex.find(chunk)
                if (dm != null) {
                    val w = dm.groupValues[1].toIntOrNull() ?: 0
                    val h = dm.groupValues[2].toIntOrNull() ?: 0
                    val eff = normalizeEffectiveHeight(w, h)
                    if (eff >= 144) baseHeight = eff
                }
            }
            if (durationSec == null) {
                durMsRegex.find(chunk)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }?.let {
                    durationSec = Math.round(it / 1000.0).coerceAtLeast(1L)
                } ?: durSecRegex.find(chunk)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let {
                    durationSec = Math.round(it).coerceAtLeast(1L)
                }
            }
            if (jsonTitle == null) {
                jsonTitle = titleObjRegex.find(chunk)?.groupValues?.getOrNull(1)?.let(::decodeJsonEscapedString)?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (uploader == null) {
                uploader = ownerRegex.find(chunk)?.groupValues?.getOrNull(1)?.let(::decodeJsonEscapedString)?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (thumbnail == null) {
                thumbnail = thumbObjRegex.find(chunk)?.groupValues?.getOrNull(1)?.let(::decodeJsonEscapedString)?.trim()?.takeIf { it.startsWith("http", true) }
            }

            for (m in manifestRegex.findAll(chunk)) {
                val rawXml = decodeJsonEscapedString(m.groupValues[1])
                if (!rawXml.contains("<Representation", ignoreCase = true)) continue
                val (parsedDash, parsedDur) = parseDashManifestFormats(rawXml, defaultHeaders)
                if (dashDurationSec == null && parsedDur != null) dashDurationSec = parsedDur
                dashFormats += parsedDash
            }

            for (m in progUrlRegex.findAll(chunk)) {
                val u = decodeJsonEscapedString(m.groupValues[1]).trim()
                if (!isDirectHttpStreamUrl(u) || !seenUrls.add(u)) continue
                val contextStart = (m.range.first - 120).coerceAtLeast(0)
                val contextEnd = (m.range.last + 220).coerceAtMost(chunk.length)
                val nearby = chunk.substring(contextStart, contextEnd).lowercase(Locale.ROOT)
                val isHd = nearby.contains("\"hd\"") || nearby.contains("quality\":\"hd")
                val h = if (isHd) (baseHeight.takeIf { it >= 480 } ?: 720) else minOf(480, baseHeight.takeIf { it > 0 } ?: 480)
                progressiveFormats += SocialRawFormat(
                    height = h,
                    ext = "mp4",
                    hasVideo = true,
                    hasAudio = true,
                    fileSizeBytes = null,
                    directUrl = u,
                    httpHeaders = defaultHeaders
                )
            }

            for (m in hdRegex.findAll(chunk)) {
                val u = decodeJsonEscapedString(m.groupValues[1]).trim()
                if (!isDirectHttpStreamUrl(u) || !seenUrls.add(u)) continue
                progressiveFormats += SocialRawFormat(
                    height = baseHeight.takeIf { it >= 480 } ?: 720,
                    ext = "mp4",
                    hasVideo = true,
                    hasAudio = true,
                    fileSizeBytes = null,
                    directUrl = u,
                    httpHeaders = defaultHeaders
                )
            }

            for (m in sdRegex.findAll(chunk)) {
                val u = decodeJsonEscapedString(m.groupValues[1]).trim()
                if (!isDirectHttpStreamUrl(u) || !seenUrls.add(u)) continue
                progressiveFormats += SocialRawFormat(
                    height = minOf(480, baseHeight.takeIf { it > 0 } ?: 480),
                    ext = "mp4",
                    hasVideo = true,
                    hasAudio = true,
                    fileSizeBytes = null,
                    directUrl = u,
                    httpHeaders = defaultHeaders
                )
            }
        }

        val finalFormats = ArrayList<SocialRawFormat>(progressiveFormats)
        val dashHasAudio = dashFormats.any { !it.hasVideo && it.hasAudio }
        val dashVideo = dashFormats.filter { it.hasVideo }
        val dashAudio = dashFormats.filter { !it.hasVideo && it.hasAudio }
        if (dashHasAudio) {
            for (fmt in dashVideo + dashAudio) {
                val u = fmt.directUrl ?: continue
                if (seenUrls.add(u)) finalFormats += fmt
            }
        } else if (progressiveFormats.isEmpty() && dashVideo.isNotEmpty()) {
            for (fmt in dashVideo) {
                val u = fmt.directUrl ?: continue
                if (seenUrls.add(u)) finalFormats += fmt.copy(hasAudio = true)
            }
        }

        if (finalFormats.none { it.hasVideo }) return null

        val htmlTitleTag = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(htmlBody)?.groupValues?.getOrNull(1)?.let(::unescapeHtmlEntities)
        val finalTitle = cleanFacebookTitle(jsonTitle)
            ?: cleanFacebookTitle(extractMetaContent(htmlBody, "og:title"))
            ?: cleanFacebookTitle(htmlTitleTag)
            ?: "Facebook Video"
        val finalThumb = thumbnail ?: extractMetaContent(htmlBody, "og:image")

        return ExtractedSocialInfo(
            title = finalTitle.take(120),
            uploader = uploader,
            durationSeconds = durationSec ?: dashDurationSec,
            webpageUrl = sourceUrl,
            extractor = "facebook",
            thumbnail = finalThumb,
            formats = finalFormats
        )
    }
}

class SocialMediaExtractor(private val context: Context) {

    companion object {
        private const val INFO_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val UPDATE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val PREFS_NAME = "fetchbird_social_prefs"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private data class CachedProbeEntry(
        val metadata: ProbeMetadata,
        val cachedAtMs: Long
    )

    private data class CachedPlaylistEntry(
        val result: PlaylistProbeResult,
        val cachedAtMs: Long
    )

    private data class CachedExtractedInfo(
        val info: ExtractedSocialInfo,
        val cachedAtMs: Long
    )

    private val ytDlpInitMutex = Mutex()
    private val ffmpegInitMutex = Mutex()
    private val toolsInitMutex = Mutex()
    private val updateMutex = Mutex()
    private val activeExecutions = AtomicInteger(0)
    private val autoUpdateAttempted = AtomicBoolean(false)
    private val infoCacheDir = File(context.cacheDir, "yt_info").apply { mkdirs() }
    private val probeMemoryCache = ConcurrentHashMap<String, CachedProbeEntry>()
    private val playlistMemoryCache = ConcurrentHashMap<String, CachedPlaylistEntry>()
    private val extractedInfoMemoryCache = ConcurrentHashMap<String, CachedExtractedInfo>()
    private val activeFfmpegProcesses = ConcurrentHashMap<String, Process>()
    private val activeDirectConnections = ConcurrentHashMap<String, MutableSet<HttpURLConnection>>()
    private val prefs by lazy { context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private class DirectStreamHttpException(
        val statusCode: Int,
        message: String
    ) : IllegalStateException(message)

    @Volatile
    private var cachedVisitorData: String? = null

    @Volatile
    private var visitorDataFetchedAtMs: Long = 0L

    @Volatile
    private var cachedIgLsd: String? = null

    @Volatile
    private var cachedIgCsrf: String? = null

    @Volatile
    private var cachedIgMid: String? = null

    @Volatile
    private var ytDlpInitialized = false

    @Volatile
    private var ffmpegInitialized = false

    @Volatile
    private var initialized = false

    @Volatile
    private var aria2cReady = false

    suspend fun ensureYtDlpInitialized() {
        if (ytDlpInitialized) return
        ytDlpInitMutex.withLock {
            if (ytDlpInitialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context.applicationContext)
                ytDlpInitialized = true
            }
        }
    }

    suspend fun ensureFfmpegInitialized() {
        if (ffmpegInitialized) return
        ffmpegInitMutex.withLock {
            if (ffmpegInitialized) return
            withContext(Dispatchers.IO) {
                FFmpeg.getInstance().init(context.applicationContext)
                ffmpegInitialized = true
            }
        }
    }

    suspend fun ensureInitialized() {
        ensureYtDlpInitialized()
        ensureFfmpegInitialized()
        if (initialized) return
        toolsInitMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                aria2cReady = runCatching {
                    Aria2c.getInstance().init(context.applicationContext)
                    true
                }.getOrDefault(false)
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
            withTimeoutOrNull(25_000L) {
                updateViaDirectGitHubRelease(context.applicationContext)
            }?.let {
                prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
            }
        }
    }

    fun invalidateCache(url: String) {
        val raw = url.trim()
        val normalized = SocialUrlClassifier.normalizeSocialUrl(raw)
        probeMemoryCache.keys.removeIf { it.startsWith("$normalized|") || it.startsWith("$raw|") }
        playlistMemoryCache.keys.removeIf { it.startsWith("$normalized|") || it.startsWith("$raw|") }
        extractedInfoMemoryCache.keys.removeIf { it.startsWith("$normalized|") || it.startsWith("$raw|") }
        runCatching { infoCacheFile(normalized).delete() }
        runCatching { infoCacheFile(raw).delete() }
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
        includeRemoteComponents: Boolean = false,
        allowPlaylist: Boolean = false,
        proxyUrl: String? = null,
        cookiesFile: File? = null,
        socketTimeoutSeconds: Int = 20,
        extractorRetries: Int = 3
    ) {
        request.apply {
            if (!allowPlaylist) {
                addOption("--no-playlist")
            }
            addOption("--no-warnings")
            addOption("--no-check-certificates")
            addOption("--no-check-formats")
            addOption("--socket-timeout", socketTimeoutSeconds.toString())
            addOption("--extractor-retries", extractorRetries.toString())
            if (!proxyUrl.isNullOrBlank()) {
                addOption("--proxy", proxyUrl.trim())
            }
            if (cookiesFile != null && cookiesFile.isFile && cookiesFile.length() > 32L) {
                addOption("--cookies", cookiesFile.absolutePath)
            }
            if (includeRemoteComponents && SocialUrlClassifier.isYouTubeUrl(url)) {
                addOption("--remote-components", "ejs:github")
            }
        }
    }

    private fun fetchVideoInfoAndCache(
        trimmed: String,
        request: YoutubeDLRequest,
        processId: String? = null
    ): ExtractedSocialInfo {
        request.addOption("--dump-json")
        val response = if (processId != null) {
            YoutubeDL.getInstance().execute(request, processId)
        } else {
            YoutubeDL.getInstance().execute(request)
        }
        val rawJson = response.out?.trim().orEmpty()
        if (!rawJson.startsWith("{")) {
            throw IllegalStateException("Failed to fetch video information")
        }
        val parsed = SocialUrlClassifier.parseYtDlpInfoJson(rawJson)
        runCatching {
            infoCacheDir.mkdirs()
            infoCacheFile(trimmed).writeText(rawJson)
        }
        return parsed
    }

    private fun getOrFetchVisitorData(proxyConfig: ProxyConfig?, forceFresh: Boolean = false): String? {
        if (forceFresh) {
            cachedVisitorData = null
            visitorDataFetchedAtMs = 0L
        }
        val fallbackExisting = if (forceFresh) null else cachedVisitorData
        val conn = (URL("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
            .openConnection(proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 3000
            readTimeout = 4000
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("User-Agent", MOBILE_CHROME_UA)
            proxyConfig?.toBasicProxyAuthHeader()?.let { setRequestProperty("Proxy-Authorization", it) }
        }
        return try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("hl", "en")
                        put("gl", "US")
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250301.00.00")
                    })
                })
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return fallbackExisting
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val fresh = JSONObject(body).optJSONObject("responseContext")?.optString("visitorData", "")?.trim()
            if (!fresh.isNullOrBlank()) {
                cachedVisitorData = fresh
                visitorDataFetchedAtMs = System.currentTimeMillis()
                fresh
            } else {
                fallbackExisting
            }
        } catch (_: Throwable) {
            fallbackExisting
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchInnerTubePlayerJson(
        videoId: String,
        clientObj: JSONObject,
        userAgent: String,
        clientNameHeader: String,
        clientVersionHeader: String,
        proxyConfig: ProxyConfig?,
        endpointUrl: String = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
        visitorData: String? = null
    ): ExtractedSocialInfo? {
        val conn = (URL(endpointUrl)
            .openConnection(proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4000
            readTimeout = 5000
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("X-YouTube-Client-Name", clientNameHeader)
            setRequestProperty("X-YouTube-Client-Version", clientVersionHeader)
            if (!visitorData.isNullOrBlank()) {
                setRequestProperty("X-Goog-Visitor-Id", visitorData)
            }
            setRequestProperty("User-Agent", userAgent)
            proxyConfig?.toBasicProxyAuthHeader()?.let { setRequestProperty("Proxy-Authorization", it) }
        }
        return try {
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put("context", JSONObject().apply {
                    put("client", clientObj)
                })
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            SocialUrlClassifier.parseInnerTubePlayerJson(body, userAgent)
        } catch (_: Throwable) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun tryFastYouTubeExtract(
        trimmed: String,
        proxyConfig: ProxyConfig?,
        forceFreshVisitorData: Boolean = false,
        skipVisionOs: Boolean = false
    ): ExtractedSocialInfo? {
        val videoId = SocialUrlClassifier.extractYouTubeVideoId(trimmed) ?: return null
        val visitorData = getOrFetchVisitorData(proxyConfig, forceFresh = forceFreshVisitorData)

        if (!skipVisionOs) {
            val visionOsUa = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
            val visionOsClient = JSONObject().apply {
                put("hl", "en")
                put("gl", "US")
                put("clientName", "VISIONOS")
                put("clientVersion", "1.02")
                put("deviceMake", "Apple")
                put("deviceModel", "RealityDevice17,1")
                put("osName", "visionOS")
                put("osVersion", "26.5.23O471")
                put("userAgent", visionOsUa)
                if (!visitorData.isNullOrBlank()) {
                    put("visitorData", visitorData)
                }
            }
            fetchInnerTubePlayerJson(
                videoId = videoId,
                clientObj = visionOsClient,
                userAgent = visionOsUa,
                clientNameHeader = "101",
                clientVersionHeader = "1.02",
                proxyConfig = proxyConfig,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                visitorData = visitorData
            )?.let { return it }
        }

        val androidClient = JSONObject().apply {
            put("hl", "en")
            put("gl", "US")
            put("clientName", "ANDROID")
            put("clientVersion", "20.10.38")
            put("androidSdkVersion", 30)
        }
        val androidUa = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
        fetchInnerTubePlayerJson(
            videoId = videoId,
            clientObj = androidClient,
            userAgent = androidUa,
            clientNameHeader = "3",
            clientVersionHeader = "20.10.38",
            proxyConfig = proxyConfig,
            endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
            visitorData = visitorData
        )?.let { return it }

        val iosClient = JSONObject().apply {
            put("hl", "en")
            put("gl", "US")
            put("clientName", "IOS")
            put("clientVersion", "20.10.4")
            put("deviceMake", "Apple")
            put("deviceModel", "iPhone16,2")
            put("osName", "iPhone")
            put("osVersion", "18.3.2.22D82")
        }
        fetchInnerTubePlayerJson(
            videoId = videoId,
            clientObj = iosClient,
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            clientNameHeader = "5",
            clientVersionHeader = "20.10.4",
            proxyConfig = proxyConfig,
            endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
            visitorData = visitorData
        )?.let { return it }

        return fetchInnerTubePlayerJson(
            videoId = videoId,
            clientObj = androidClient,
            userAgent = androidUa,
            clientNameHeader = "3",
            clientVersionHeader = "20.10.38",
            proxyConfig = proxyConfig,
            endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            visitorData = visitorData
        )
    }

    private data class FastHttpResponse(
        val statusCode: Int,
        val finalUrl: String,
        val body: String,
        val setCookies: Map<String, String>
    )

    private fun normalizeFacebookWebHost(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        return if (host in setOf("m.facebook.com", "mbasic.facebook.com", "mobile.facebook.com", "web.facebook.com")) {
            runCatching {
                URI(uri.scheme ?: "https", uri.rawUserInfo, "www.facebook.com", uri.port, uri.rawPath, uri.rawQuery, uri.rawFragment)
                    .toASCIIString()
            }.getOrDefault(rawUrl)
        } else {
            rawUrl
        }
    }

    private fun mergeCookieHeaders(vararg headers: String?): String? {
        val merged = LinkedHashMap<String, String>()
        for (hdr in headers) {
            if (hdr.isNullOrBlank()) continue
            for (part in hdr.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotEmpty()) merged[k] = v
            }
        }
        return merged.takeIf { it.isNotEmpty() }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun readResponseText(conn: HttpURLConnection): String {
        val rawStream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: return "")
        val encoding = conn.getHeaderField("Content-Encoding")?.lowercase(Locale.ROOT).orEmpty()
        val decodedStream = if (encoding.contains("gzip")) GZIPInputStream(rawStream) else rawStream
        return decodedStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun fetchFastPage(
        url: String,
        headers: Map<String, String>,
        cookiesFile: File?,
        proxyConfig: ProxyConfig?,
        connectTimeoutMs: Int = 4000,
        readTimeoutMs: Int = 6000,
        maxRedirects: Int = 5,
        rewriteFacebookMobileHost: Boolean = false
    ): FastHttpResponse? {
        var currentUrl = if (rewriteFacebookMobileHost) normalizeFacebookWebHost(url) else url
        val collectedCookies = LinkedHashMap<String, String>()
        val proxy = proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY
        val proxyAuth = proxyConfig?.toBasicProxyAuthHeader()

        for (hop in 0..maxRedirects) {
            val conn = (URL(currentUrl).openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept-Encoding", "gzip")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                val host = runCatching { URI(currentUrl).host.orEmpty() }.getOrDefault("")
                val fileCookies = SocialUrlClassifier.buildCookieHeaderForHost(cookiesFile, host)
                val hopCookies = collectedCookies.takeIf { it.isNotEmpty() }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }
                mergeCookieHeaders(fileCookies, hopCookies)?.let { setRequestProperty("Cookie", it) }
                proxyAuth?.let { setRequestProperty("Proxy-Authorization", it) }
            }
            try {
                val code = conn.responseCode
                conn.headerFields?.forEach { (headerName, values) ->
                    if (headerName.equals("Set-Cookie", ignoreCase = true)) {
                        values.forEach { sc ->
                            val firstPair = sc.substringBefore(';').trim()
                            val eq = firstPair.indexOf('=')
                            if (eq > 0) {
                                collectedCookies[firstPair.substring(0, eq).trim()] = firstPair.substring(eq + 1).trim()
                            }
                        }
                    }
                }
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (loc.isEmpty() || hop >= maxRedirects) return null
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    currentUrl = if (rewriteFacebookMobileHost) normalizeFacebookWebHost(nextUrl) else nextUrl
                    continue
                }
                val body = readResponseText(conn)
                return FastHttpResponse(code, currentUrl, body, collectedCookies)
            } catch (_: Throwable) {
                return null
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun headContentLengthFast(
        streamUrl: String,
        headers: Map<String, String>,
        proxyConfig: ProxyConfig?
    ): Long? {
        val conn = (URL(streamUrl).openConnection(proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = true
            connectTimeout = 2000
            readTimeout = 2500
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            proxyConfig?.toBasicProxyAuthHeader()?.let { setRequestProperty("Proxy-Authorization", it) }
        }
        return try {
            if (conn.responseCode !in 200..299) null
            else conn.contentLengthLong.takeIf { it > 0L }
        } catch (_: Throwable) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun enrichMissingFileSizesFast(
        info: ExtractedSocialInfo,
        proxyConfig: ProxyConfig?
    ): ExtractedSocialInfo {
        if (info.formats.any { it.hasVideo && (it.fileSizeBytes ?: 0L) > 0L }) {
            return info
        }
        val candidates = info.formats
            .filter { it.hasVideo && !it.directUrl.isNullOrBlank() }
            .sortedByDescending { it.height }
            .distinctBy { it.directUrl }
            .take(2)
        if (candidates.isEmpty()) return info

        val sizeByUrl = coroutineScope {
            candidates.map { fmt ->
                val url = fmt.directUrl!!
                async(Dispatchers.IO) {
                    url to headContentLengthFast(url, fmt.httpHeaders, proxyConfig)
                }
            }.awaitAll()
                .mapNotNull { (u, sz) -> sz?.let { u to it } }
                .toMap()
        }
        if (sizeByUrl.isEmpty()) return info
        return info.copy(
            formats = info.formats.map { fmt ->
                val sz = fmt.directUrl?.let { sizeByUrl[it] }
                if (sz != null && (fmt.fileSizeBytes ?: 0L) <= 0L) fmt.copy(fileSizeBytes = sz) else fmt
            }
        )
    }

    private fun buildChromeDocumentHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DESKTOP_CHROME_UA,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to "none",
        "Sec-Fetch-User" to "?1",
        "Upgrade-Insecure-Requests" to "1"
    )

    private fun isInstagramLoginRedirectUrl(rawUrl: String): Boolean {
        val path = runCatching { URI(rawUrl).rawPath?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return path.startsWith("/accounts/login") || path == "/"
    }

    private suspend fun tryFastInstagramExtract(
        trimmed: String,
        cookiesFile: File?,
        proxyConfig: ProxyConfig?
    ): ExtractedSocialInfo? {
        val proxy = proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY
        val proxyAuth = proxyConfig?.toBasicProxyAuthHeader()
        val igCookieHeader = SocialUrlClassifier.buildCookieHeaderForHost(cookiesFile, "www.instagram.com")
        val hasSessionId = igCookieHeader?.contains("sessionid=") == true

        // Path 1: Authenticated fast API when user exported Instagram session cookies
        if (hasSessionId) {
            val code = SocialUrlClassifier.extractInstagramShortcode(trimmed)
            val mediaId = code?.let(SocialUrlClassifier::instagramShortcodeToMediaId)
            if (mediaId != null) {
                val conn = (URL("https://www.instagram.com/api/v1/media/$mediaId/info/").openConnection(proxy) as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 3500
                    readTimeout = 5000
                    setRequestProperty("User-Agent", DESKTOP_CHROME_UA)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "gzip")
                    setRequestProperty("Origin", "https://www.instagram.com")
                    setRequestProperty("X-IG-App-ID", "936619743392459")
                    setRequestProperty("X-ASBD-ID", "359341")
                    setRequestProperty("X-IG-WWW-Claim", "0")
                    setRequestProperty("Cookie", igCookieHeader)
                    proxyAuth?.let { setRequestProperty("Proxy-Authorization", it) }
                }
                val parsed = try {
                    if (conn.responseCode in 200..299) {
                        val body = readResponseText(conn)
                        val item = JSONObject(body).optJSONArray("items")?.optJSONObject(0)
                        item?.let { SocialUrlClassifier.parseInstagramMediaJson(it, trimmed, DESKTOP_CHROME_UA) }
                    } else null
                } catch (_: Throwable) {
                    null
                } finally {
                    conn.disconnect()
                }
                if (parsed != null) {
                    return enrichMissingFileSizesFast(parsed, proxyConfig)
                }
            }
        }

        // Path 2: Direct HTML fetch (works for /reel/, /reels/, /p/, /tv/, /share/reel/, instagr.am)
        val htmlResp = fetchFastPage(
            url = trimmed,
            headers = buildChromeDocumentHeaders(),
            cookiesFile = cookiesFile,
            proxyConfig = proxyConfig,
            connectTimeoutMs = 4000,
            readTimeoutMs = 6000
        )
        if (htmlResp != null) {
            htmlResp.setCookies["csrftoken"]?.takeIf { it.isNotBlank() }?.let { cachedIgCsrf = it }
            htmlResp.setCookies["mid"]?.takeIf { it.isNotBlank() }?.let { cachedIgMid = it }
            Regex("""\["LSD",\[\],\{"token":"([^"]+)" """.trim()).find(htmlResp.body)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() }
                ?.let { cachedIgLsd = it }
            if (htmlResp.statusCode in 200..299 && !isInstagramLoginRedirectUrl(htmlResp.finalUrl)) {
                SocialUrlClassifier.parseInstagramHtml(htmlResp.body, htmlResp.finalUrl, DESKTOP_CHROME_UA)?.let {
                    return enrichMissingFileSizesFast(it, proxyConfig)
                }
            }
        }

        // Path 3: Polaris logged-out GraphQL query fallback
        val resolvedUrl = htmlResp?.finalUrl ?: trimmed
        val shortcode = SocialUrlClassifier.extractInstagramShortcode(resolvedUrl)
            ?: SocialUrlClassifier.extractInstagramShortcode(trimmed)
            ?: return null
        val mediaId = SocialUrlClassifier.instagramShortcodeToMediaId(shortcode) ?: return null
        val lsd = cachedIgLsd ?: "AVqbxe3J_YA"
        val csrf = htmlResp?.setCookies?.get("csrftoken") ?: cachedIgCsrf.orEmpty()
        val mid = htmlResp?.setCookies?.get("mid") ?: cachedIgMid.orEmpty()
        val sessionPairs = buildList {
            if (csrf.isNotBlank()) add("csrftoken=$csrf")
            if (mid.isNotBlank()) add("mid=$mid")
        }.joinToString("; ")
        val gqlCookies = mergeCookieHeaders(igCookieHeader, sessionPairs)

        val payload = listOf(
            "lsd" to lsd,
            "fb_api_caller_class" to "RelayModern",
            "fb_api_req_friendly_name" to "PolarisLoggedOutDesktopWWWPostRootContentQuery",
            "server_timestamps" to "true",
            "variables" to JSONObject().put("media_id", mediaId).toString(),
            "doc_id" to "27130156389949648"
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

        val gqlConn = (URL("https://www.instagram.com/api/graphql").openConnection(proxy) as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4000
            readTimeout = 5000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", DESKTOP_CHROME_UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Accept-Encoding", "gzip")
            setRequestProperty("X-IG-App-ID", "936619743392459")
            setRequestProperty("X-ASBD-ID", "359341")
            setRequestProperty("X-IG-WWW-Claim", "0")
            setRequestProperty("X-FB-Friendly-Name", "PolarisLoggedOutDesktopWWWPostRootContentQuery")
            setRequestProperty("X-FB-LSD", lsd)
            if (csrf.isNotBlank()) setRequestProperty("X-CSRFToken", csrf)
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            setRequestProperty("Origin", "https://www.instagram.com")
            setRequestProperty("Referer", "https://www.instagram.com/reel/$shortcode/")
            setRequestProperty("Sec-Fetch-Dest", "empty")
            setRequestProperty("Sec-Fetch-Mode", "cors")
            setRequestProperty("Sec-Fetch-Site", "same-origin")
            gqlCookies?.let { setRequestProperty("Cookie", it) }
            proxyAuth?.let { setRequestProperty("Proxy-Authorization", it) }
        }
        return try {
            gqlConn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (gqlConn.responseCode !in 200..299) return null
            val body = readResponseText(gqlConn)
            if (!body.trimStart().startsWith("{")) return null
            val mediaNode = JSONObject(body).optJSONObject("data")?.optJSONObject("xig_polaris_media") ?: return null
            val parsed = SocialUrlClassifier.parseInstagramMediaJson(mediaNode, resolvedUrl, DESKTOP_CHROME_UA) ?: return null
            enrichMissingFileSizesFast(parsed, proxyConfig)
        } catch (_: Throwable) {
            null
        } finally {
            gqlConn.disconnect()
        }
    }

    private suspend fun tryFastFacebookExtract(
        trimmed: String,
        cookiesFile: File?,
        proxyConfig: ProxyConfig?
    ): ExtractedSocialInfo? {
        val resp = fetchFastPage(
            url = trimmed,
            headers = buildChromeDocumentHeaders(),
            cookiesFile = cookiesFile,
            proxyConfig = proxyConfig,
            connectTimeoutMs = 4000,
            readTimeoutMs = 6000,
            rewriteFacebookMobileHost = true
        ) ?: return null
        if (resp.statusCode !in 200..299) return null
        val parsed = SocialUrlClassifier.parseFacebookHtml(resp.body, resp.finalUrl, DESKTOP_CHROME_UA) ?: return null
        return enrichMissingFileSizesFast(parsed, proxyConfig)
    }

    private fun buildProbeMetadata(trimmed: String, info: ExtractedSocialInfo, startNs: Long): ProbeMetadata {
        val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        val options = SocialUrlClassifier.buildFormatOptions(info.formats, info.durationSeconds)
        val platform = SocialUrlClassifier.detectPlatformLabel(trimmed, info.extractor)
        val cleanTitle = FormatUtils.sanitizeFilename(info.title ?: "${platform}_video")
        val suggestedFilename = if (SocialUrlClassifier.hasKnownMediaExtension(cleanTitle)) {
            cleanTitle
        } else {
            val defaultExt = info.formats.firstOrNull { !it.hasVideo && it.hasAudio }
                ?.takeIf { info.formats.none { f -> f.hasVideo } }
                ?.ext
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotBlank() }
                ?: "mp4"
            "$cleanTitle.$defaultExt"
        }
        return ProbeMetadata(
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

    private fun fetchInnerTubeBrowsePlaylist(
        playlistId: String,
        clientObj: JSONObject,
        userAgent: String,
        clientNameHeader: String,
        clientVersionHeader: String,
        sourceUrl: String,
        proxyConfig: ProxyConfig?
    ): PlaylistProbeResult? {
        val conn = (URL("https://youtubei.googleapis.com/youtubei/v1/browse?prettyPrint=false")
            .openConnection(proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4000
            readTimeout = 6000
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("X-YouTube-Client-Name", clientNameHeader)
            setRequestProperty("X-YouTube-Client-Version", clientVersionHeader)
            setRequestProperty("User-Agent", userAgent)
            proxyConfig?.toBasicProxyAuthHeader()?.let { setRequestProperty("Proxy-Authorization", it) }
        }
        return try {
            val payload = JSONObject().apply {
                put("browseId", "VL$playlistId")
                put("context", JSONObject().apply {
                    put("client", clientObj)
                })
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            SocialUrlClassifier.parseInnerTubePlaylistJson(body, sourceUrl)
        } catch (_: Throwable) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun tryFastYouTubePlaylistExtract(trimmed: String, proxyConfig: ProxyConfig?): PlaylistProbeResult? {
        val playlistId = SocialUrlClassifier.extractYouTubePlaylistId(trimmed) ?: return null
        val webClient = JSONObject().apply {
            put("hl", "en")
            put("gl", "US")
            put("clientName", "WEB")
            put("clientVersion", "2.20250301.00.00")
        }
        fetchInnerTubeBrowsePlaylist(
            playlistId = playlistId,
            clientObj = webClient,
            userAgent = DESKTOP_CHROME_UA,
            clientNameHeader = "1",
            clientVersionHeader = "2.20250301.00.00",
            sourceUrl = trimmed,
            proxyConfig = proxyConfig
        )?.let { return it }

        val androidClient = JSONObject().apply {
            put("hl", "en")
            put("gl", "US")
            put("clientName", "ANDROID")
            put("clientVersion", "20.10.38")
            put("androidSdkVersion", 30)
        }
        return fetchInnerTubeBrowsePlaylist(
            playlistId = playlistId,
            clientObj = androidClient,
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
            clientNameHeader = "3",
            clientVersionHeader = "20.10.38",
            sourceUrl = trimmed,
            proxyConfig = proxyConfig
        )
    }

    suspend fun extractPlaylist(
        url: String,
        proxyUrl: String? = null,
        cookiesFile: File? = null,
        proxyConfig: ProxyConfig? = null
    ): PlaylistProbeResult = withContext(Dispatchers.IO) {
        val trimmed = SocialUrlClassifier.normalizeSocialUrl(url)
        val cacheKey = "$trimmed|${proxyUrl.orEmpty()}"

        playlistMemoryCache[cacheKey]?.let { entry ->
            if ((System.currentTimeMillis() - entry.cachedAtMs) in 0L..INFO_CACHE_TTL_MS) {
                return@withContext entry.result
            }
            playlistMemoryCache.remove(cacheKey)
        }

        if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
            tryFastYouTubePlaylistExtract(trimmed, proxyConfig)?.let { fast ->
                playlistMemoryCache[cacheKey] = CachedPlaylistEntry(fast, System.currentTimeMillis())
                return@withContext fast
            }
        }

        ensureYtDlpInitialized()
        val request = YoutubeDLRequest(trimmed).apply {
            applyCommonOptions(
                this,
                trimmed,
                includeRemoteComponents = false,
                allowPlaylist = true,
                proxyUrl = proxyUrl,
                cookiesFile = cookiesFile,
                socketTimeoutSeconds = 10,
                extractorRetries = 1
            )
            addOption("--force-ipv4")
            addOption("--yes-playlist")
            addOption("--flat-playlist")
            addOption("--playlist-end", "100")
            addOption("--dump-single-json")
        }
        val probeProcessId = "pl_${UUID.randomUUID()}"
        val response = try {
            withTimeout(18_000L) {
                activeWithTracking {
                    YoutubeDL.getInstance().execute(request, probeProcessId)
                }
            }
        } catch (t: Throwable) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(probeProcessId) }
            throw t
        }
        val rawJson = response.out?.trim().orEmpty()
        if (!rawJson.startsWith("{")) {
            throw IllegalStateException("Could not load playlist entries from link")
        }
        val parsed = SocialUrlClassifier.parsePlaylistJson(rawJson, trimmed)
        if (parsed.entries.isEmpty()) {
            throw IllegalStateException("No playable items found in playlist")
        }
        playlistMemoryCache[cacheKey] = CachedPlaylistEntry(parsed, System.currentTimeMillis())
        parsed
    }

    suspend fun extractMetadata(
        url: String,
        proxyUrl: String? = null,
        cookiesFile: File? = null,
        proxyConfig: ProxyConfig? = null
    ): ProbeMetadata = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val trimmed = SocialUrlClassifier.normalizeSocialUrl(url)
        val cacheKey = "$trimmed|${proxyUrl.orEmpty()}"

        probeMemoryCache[cacheKey]?.let { entry ->
            if ((System.currentTimeMillis() - entry.cachedAtMs) in 0L..INFO_CACHE_TTL_MS) {
                return@withContext entry.metadata.copy(rttMs = 1L)
            }
            probeMemoryCache.remove(cacheKey)
        }

        getFreshInfoCacheFile(trimmed)?.let { cachedFile ->
            runCatching {
                val info = SocialUrlClassifier.parseYtDlpInfoJson(cachedFile.readText())
                val metadata = buildProbeMetadata(trimmed, info, startNs)
                probeMemoryCache[cacheKey] = CachedProbeEntry(metadata, System.currentTimeMillis())
                extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(info, System.currentTimeMillis())
                return@withContext metadata
            }
        }

        if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
            tryFastYouTubeExtract(trimmed, proxyConfig)?.let { fastInfo ->
                val metadata = buildProbeMetadata(trimmed, fastInfo, startNs)
                probeMemoryCache[cacheKey] = CachedProbeEntry(metadata, System.currentTimeMillis())
                extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(fastInfo, System.currentTimeMillis())
                return@withContext metadata
            }
        }
        if (SocialUrlClassifier.isInstagramUrl(trimmed)) {
            tryFastInstagramExtract(trimmed, cookiesFile, proxyConfig)?.let { fastInfo ->
                val metadata = buildProbeMetadata(trimmed, fastInfo, startNs)
                probeMemoryCache[cacheKey] = CachedProbeEntry(metadata, System.currentTimeMillis())
                extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(fastInfo, System.currentTimeMillis())
                return@withContext metadata
            }
        }
        if (SocialUrlClassifier.isFacebookUrl(trimmed)) {
            tryFastFacebookExtract(trimmed, cookiesFile, proxyConfig)?.let { fastInfo ->
                val metadata = buildProbeMetadata(trimmed, fastInfo, startNs)
                probeMemoryCache[cacheKey] = CachedProbeEntry(metadata, System.currentTimeMillis())
                extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(fastInfo, System.currentTimeMillis())
                return@withContext metadata
            }
        }

        ensureYtDlpInitialized()

        fun isAbortErr(t: Throwable): Boolean =
            t is YoutubeDL.CanceledException ||
                t is InterruptedException ||
                t is CancellationException

        fun buildStage2Request(): YoutubeDLRequest = YoutubeDLRequest(trimmed).apply {
            applyCommonOptions(
                this,
                trimmed,
                includeRemoteComponents = false,
                proxyUrl = proxyUrl,
                cookiesFile = cookiesFile,
                socketTimeoutSeconds = 8,
                extractorRetries = 1
            )
            addOption("--force-ipv4")
            if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                addOption("--extractor-args", "youtube:player_client=tv,mweb,web")
            } else {
                addOption("--user-agent", DESKTOP_CHROME_UA)
            }
        }

        val probeProcessId = "probe_${UUID.randomUUID()}"
        val info: ExtractedSocialInfo = try {
            withTimeout(15_000L) {
                activeWithTracking {
                    try {
                        val request = YoutubeDLRequest(trimmed).apply {
                            applyCommonOptions(
                                this,
                                trimmed,
                                includeRemoteComponents = false,
                                proxyUrl = proxyUrl,
                                cookiesFile = cookiesFile,
                                socketTimeoutSeconds = 8,
                                extractorRetries = 1
                            )
                            addOption("--force-ipv4")
                            if (SocialUrlClassifier.hasExplicitPlaylistPath(trimmed)) {
                                addOption("--playlist-items", "1")
                            }
                            if (SocialUrlClassifier.isYouTubeUrl(trimmed) && (cookiesFile == null || !cookiesFile.isFile || cookiesFile.length() <= 32L)) {
                                addOption("--extractor-args", "youtube:player_client=android,ios,web_safari")
                            }
                        }
                        fetchVideoInfoAndCache(trimmed, request, probeProcessId)
                    } catch (primaryErr: Throwable) {
                        if (isAbortErr(primaryErr)) throw primaryErr
                        fetchVideoInfoAndCache(trimmed, buildStage2Request(), probeProcessId)
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(probeProcessId) }
            throw t
        }
        val metadata = buildProbeMetadata(trimmed, info, startNs)
        probeMemoryCache[cacheKey] = CachedProbeEntry(metadata, System.currentTimeMillis())
        extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(info, System.currentTimeMillis())
        metadata
    }

    private fun buildLdLibraryPath(appCtx: Context): String {
        val packagesRoot = File(File(appCtx.noBackupFilesDir, YoutubeDL.baseName), "packages")
        return listOf("python", "ffmpeg", "aria2c")
            .map { File(File(packagesRoot, it), "usr/lib").absolutePath }
            .joinToString(":")
    }

    private suspend fun runFfmpeg(
        downloadId: String,
        args: List<String>,
        isCancelled: () -> Boolean
    ) {
        ensureFfmpegInitialized()
        if (isCancelled()) throw CancellationException("Canceled before muxing")
        val appCtx = context.applicationContext
        val ffmpegBin = File(appCtx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBin.isFile) {
            throw IllegalStateException("Bundled libffmpeg.so missing")
        }
        val pb = ProcessBuilder(listOf(ffmpegBin.absolutePath) + args).apply {
            redirectErrorStream(true)
            val existingLd = environment()["LD_LIBRARY_PATH"].orEmpty()
            val libPath = buildLdLibraryPath(appCtx)
            environment()["LD_LIBRARY_PATH"] = if (existingLd.isNotBlank()) "$libPath:$existingLd" else libPath
        }
        val proc = pb.start()
        activeFfmpegProcesses[downloadId] = proc
        try {
            val tailOutput = StringBuilder()
            proc.inputStream.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (isCancelled()) {
                        proc.destroyForcibly()
                        throw CancellationException("Canceled during muxing")
                    }
                    if (tailOutput.length > 2048) {
                        tailOutput.delete(0, tailOutput.length - 1024)
                    }
                    tailOutput.append(line).append('\n')
                    line = reader.readLine()
                }
            }
            val exitCode = proc.waitFor()
            if (isCancelled()) throw CancellationException("Canceled during muxing")
            if (exitCode != 0) {
                throw IllegalStateException("ffmpeg exited with $exitCode: ${tailOutput.toString().takeLast(300)}")
            }
        } finally {
            activeFfmpegProcesses.remove(downloadId, proc)
            runCatching { proc.destroyForcibly() }
        }
    }

    private fun registerDirectConn(downloadId: String, conn: HttpURLConnection) {
        activeDirectConnections.computeIfAbsent(downloadId) { ConcurrentHashMap.newKeySet() }.add(conn)
    }

    private fun unregisterDirectConn(downloadId: String, conn: HttpURLConnection) {
        activeDirectConnections[downloadId]?.remove(conn)
    }

    private suspend fun downloadDirectStreamToFile(
        downloadId: String,
        url: String,
        headers: Map<String, String>,
        targetFile: File,
        stateFile: File,
        knownLength: Long?,
        workerCount: Int,
        speedLimitBytesPerSec: Long,
        proxyConfig: ProxyConfig?,
        isCancelled: () -> Boolean,
        onDeltaBytes: (Long) -> Unit,
        onResetBytes: (Long) -> Unit = {},
        onTotalSizeDiscovered: (Long) -> Unit = {}
    ): Long {
        fun openConn(targetUrl: String, rangeHeader: String? = null): HttpURLConnection {
            val conn = (URL(targetUrl).openConnection(proxyConfig?.toJavaProxy() ?: java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 8000
                readTimeout = 15_000
                setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (!headers.keys.any { it.equals("User-Agent", true) }) {
                    setRequestProperty("User-Agent", MOBILE_CHROME_UA)
                }
                if (rangeHeader != null) {
                    setRequestProperty("Range", rangeHeader)
                }
                proxyConfig?.toBasicProxyAuthHeader()?.let { setRequestProperty("Proxy-Authorization", it) }
            }
            return conn
        }

        val conns = workerCount.coerceIn(1, 16)
        val bucketLock = Any()
        var bucketTokens = 0L
        var lastRefillNs = System.nanoTime()

        fun throttleRead(bytesRead: Int) {
            if (speedLimitBytesPerSec <= 0L || bytesRead <= 0) return
            while (!isCancelled()) {
                val sleepMs: Long
                synchronized(bucketLock) {
                    val nowNs = System.nanoTime()
                    val elapsedNs = (nowNs - lastRefillNs).coerceAtLeast(0L)
                    lastRefillNs = nowNs
                    val maxBurst = maxOf(speedLimitBytesPerSec / 2L, 65_536L)
                    bucketTokens = minOf(maxBurst, bucketTokens + (elapsedNs * speedLimitBytesPerSec) / 1_000_000_000L)
                    if (bucketTokens >= bytesRead) {
                        bucketTokens -= bytesRead
                        return
                    }
                    val deficit = bytesRead - bucketTokens
                    sleepMs = ((deficit * 1000L) / speedLimitBytesPerSec).coerceIn(5L, 250L)
                }
                Thread.sleep(sleepMs)
            }
        }

        suspend fun streamSequential(
            firstConn: HttpURLConnection,
            initialOffset: Long,
            knownTotal: Long
        ): Long {
            var useConn = firstConn
            var resumeOffset = initialOffset.coerceAtLeast(0L)
            var resolvedTotal = knownTotal.coerceAtLeast(0L)
            var currentPos = resumeOffset
            var lastSaveAt = SystemClock.elapsedRealtime()
            val ckpt = DirectStreamCheckpoint.createSequential(resolvedTotal, resumeOffset)
            try {
                registerDirectConn(downloadId, useConn)
                var code = useConn.responseCode
                if (code == 403 && resumeOffset == 0L) {
                    unregisterDirectConn(downloadId, useConn)
                    useConn.disconnect()
                    val rangeHdr = if (resolvedTotal > 0L) "bytes=0-${resolvedTotal - 1L}" else "bytes=0-"
                    useConn = openConn(url, rangeHdr)
                    registerDirectConn(downloadId, useConn)
                    code = useConn.responseCode
                }
                if (code !in 200..299) {
                    throw DirectStreamHttpException(code, "Direct HTTP $code for $url")
                }
                val append = code == 206 && resumeOffset > 0L
                if (resumeOffset > 0L && !append) {
                    onResetBytes(resumeOffset)
                    resumeOffset = 0L
                    currentPos = 0L
                }
                val crTotal = useConn.getHeaderField("Content-Range")
                    ?.substringAfter('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                val cl = useConn.contentLengthLong.takeIf { it > 0L }
                if (crTotal != null) {
                    resolvedTotal = crTotal
                } else if (resolvedTotal <= 0L && cl != null) {
                    resolvedTotal = if (append) cl + resumeOffset else cl
                }
                if (resolvedTotal > 0L) {
                    onTotalSizeDiscovered(resolvedTotal)
                }
                val activeCkpt = DirectStreamCheckpoint.createSequential(resolvedTotal, currentPos)
                ckpt.cursors[0] = currentPos
                RandomAccessFile(targetFile, "rw").use { raf ->
                    try {
                        raf.setLength(resumeOffset)
                        raf.seek(resumeOffset)
                        useConn.inputStream.use { input ->
                            val buf = ByteArray(65_536)
                            while (true) {
                                if (isCancelled()) throw CancellationException("Canceled direct stream")
                                val read = try {
                                    input.read(buf)
                                } catch (ioe: IOException) {
                                    if (isCancelled()) throw CancellationException("Canceled direct stream")
                                    throw ioe
                                }
                                if (read <= 0) break
                                raf.write(buf, 0, read)
                                currentPos += read
                                ckpt.cursors[0] = currentPos
                                activeCkpt.cursors[0] = currentPos
                                onDeltaBytes(read.toLong())
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastSaveAt >= 1_500L) {
                                    activeCkpt.save(stateFile)
                                    lastSaveAt = now
                                }
                                throttleRead(read)
                            }
                        }
                    } finally {
                        runCatching { raf.fd.sync() }
                        val finalTotal = if (resolvedTotal > 0L) resolvedTotal else currentPos
                        DirectStreamCheckpoint.createSequential(finalTotal, currentPos).save(stateFile)
                    }
                }
                if (isCancelled()) throw CancellationException("Canceled direct stream")
                if (resolvedTotal > 0L && currentPos < resolvedTotal) {
                    throw IllegalStateException("Short sequential read: $currentPos < $resolvedTotal")
                }
                return currentPos
            } finally {
                unregisterDirectConn(downloadId, useConn)
                runCatching { useConn.disconnect() }
            }
        }

        val expectedLen = knownLength?.takeIf { it > 0L }
        val existing = DirectStreamCheckpoint.load(stateFile)?.takeIf { it.canResumeWith(targetFile, expectedLen) }
        if (existing != null && existing.totalSize > 0L) {
            onTotalSizeDiscovered(existing.totalSize)
        }
        if (existing != null && existing.isComplete()) {
            return existing.totalSize
        }

        val forceSequential = existing?.isSequential == true ||
            (existing == null && (conns <= 1 || (expectedLen != null && expectedLen < 1_048_576L)))
        if (forceSequential) {
            val resumeOffset = existing?.cursors?.firstOrNull()?.coerceAtLeast(0L) ?: 0L
            val knownSeqTotal = existing?.totalSize?.takeIf { it > 0L } ?: expectedLen ?: 0L
            val rangeHdr = if (resumeOffset > 0L) "bytes=$resumeOffset-" else null
            return streamSequential(openConn(url, rangeHdr), resumeOffset, knownSeqTotal)
        }

        val checkpoint: DirectStreamCheckpoint
        val totalSize: Long
        if (existing != null) {
            checkpoint = existing
            totalSize = existing.totalSize
            if (totalSize > 0L) {
                onTotalSizeDiscovered(totalSize)
            }
        } else {
            val firstChunkSize = 1_048_576L
            val chunkSize = 4_194_304L
            val firstChunkEnd = ((expectedLen ?: firstChunkSize) - 1L).coerceAtMost(firstChunkSize - 1L)
            val firstConn = openConn(url, "bytes=0-$firstChunkEnd")
            registerDirectConn(downloadId, firstConn)
            var probeCloseHandled = false
            try {
                val code = firstConn.responseCode
                if (code == 200) {
                    probeCloseHandled = true
                    return streamSequential(firstConn, 0L, expectedLen ?: 0L)
                }
                if (code != 206) {
                    throw DirectStreamHttpException(code, "Direct ranged HTTP $code for $url")
                }
                val cr = firstConn.getHeaderField("Content-Range").orEmpty()
                totalSize = cr.substringAfter('/', "").trim().toLongOrNull()
                    ?: expectedLen
                    ?: throw IllegalStateException("Missing total size in Content-Range: $cr")
                if (totalSize > 0L) {
                    onTotalSizeDiscovered(totalSize)
                }

                checkpoint = DirectStreamCheckpoint.createParallel(totalSize, firstChunkSize, chunkSize)
                var firstWritten = 0L
                var lastFirstSaveAt = SystemClock.elapsedRealtime()
                RandomAccessFile(targetFile, "rw").use { raf ->
                    try {
                        raf.setLength(totalSize)
                        checkpoint.save(stateFile)
                        raf.seek(0L)
                        firstConn.inputStream.use { input ->
                            val buf = ByteArray(65_536)
                            while (true) {
                                if (isCancelled()) throw CancellationException("Canceled direct chunk")
                                val read = try {
                                    input.read(buf)
                                } catch (ioe: IOException) {
                                    if (isCancelled()) throw CancellationException("Canceled direct chunk")
                                    throw ioe
                                }
                                if (read <= 0) break
                                raf.write(buf, 0, read)
                                firstWritten += read
                                checkpoint.cursors[0] = firstWritten
                                onDeltaBytes(read.toLong())
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastFirstSaveAt >= 1_000L) {
                                    checkpoint.save(stateFile)
                                    lastFirstSaveAt = now
                                }
                                throttleRead(read)
                            }
                        }
                    } finally {
                        runCatching { raf.fd.sync() }
                        checkpoint.save(stateFile)
                    }
                }
            } finally {
                if (!probeCloseHandled) {
                    unregisterDirectConn(downloadId, firstConn)
                    runCatching { firstConn.disconnect() }
                }
            }
            if (isCancelled()) throw CancellationException("Canceled direct chunk")
        }

        val pendingChunks = checkpoint.incompleteChunkIndices()
        if (pendingChunks.isNotEmpty()) {
            val liveCursors = AtomicLongArray(checkpoint.cursors.size).apply {
                for (i in checkpoint.cursors.indices) set(i, checkpoint.cursors[i])
            }
            val stateLock = Any()
            val lastSavedAt = AtomicLong(SystemClock.elapsedRealtime())
            fun persistCheckpoint(force: Boolean) {
                val now = SystemClock.elapsedRealtime()
                synchronized(stateLock) {
                    if (!force && (now - lastSavedAt.get()) < 1_500L) return
                    val snap = LongArray(liveCursors.length()) { liveCursors.get(it) }
                    DirectStreamCheckpoint(
                        totalSize = totalSize,
                        firstChunkSize = checkpoint.firstChunkSize,
                        chunkSize = checkpoint.chunkSize,
                        isSequential = false,
                        cursors = snap
                    ).save(stateFile)
                    lastSavedAt.set(now)
                }
            }

            val nextTaskPos = AtomicInteger(0)
            val workers = minOf(conns, pendingChunks.size.coerceAtLeast(1))
            val streamAborted = AtomicBoolean(false)
            val streamConns = ConcurrentHashMap.newKeySet<HttpURLConnection>()
            val activeWorkerLimit = AtomicInteger(workers.coerceAtLeast(1))
            val activeWorkersRunning = AtomicInteger(0)
            val rateLimitedUntilMs = AtomicLong(0L)

            fun abortStreamConns() {
                streamAborted.set(true)
                streamConns.toList().forEach { runCatching { it.disconnect() } }
            }

            coroutineScope {
                val jobs = List(workers) {
                    async(Dispatchers.IO) {
                        RandomAccessFile(targetFile, "rw").use { raf ->
                            val buf = ByteArray(65_536)
                            try {
                                while (isActive && !isCancelled() && !streamAborted.get()) {
                                    val taskIdx = nextTaskPos.getAndIncrement()
                                    if (taskIdx >= pendingChunks.size) break
                                    val chunkIdx = pendingChunks[taskIdx]
                                    val end = checkpoint.chunkEnd(chunkIdx)
                                    var highWater = liveCursors.get(chunkIdx)
                                    if (highWater > end) continue
                                    var attempt = 0
                                    while (isActive && !isCancelled() && !streamAborted.get()) {
                                        val nowMs = SystemClock.elapsedRealtime()
                                        val limitUntil = rateLimitedUntilMs.get()
                                        if (nowMs < limitUntil) {
                                            delay((limitUntil - nowMs).coerceAtMost(5_000L))
                                            continue
                                        }
                                        val curRunning = activeWorkersRunning.get()
                                        if (curRunning >= activeWorkerLimit.get() ||
                                            !activeWorkersRunning.compareAndSet(curRunning, curRunning + 1)
                                        ) {
                                            delay(40L)
                                            continue
                                        }

                                        var retryDelayMs = 0L
                                        var completedChunk = false
                                        val chunkConn = openConn(url, "bytes=$highWater-$end")
                                        streamConns.add(chunkConn)
                                        registerDirectConn(downloadId, chunkConn)
                                        try {
                                            val code = chunkConn.responseCode
                                            if (!SocialUrlClassifier.isValidDirectChunkResponseCode(code, highWater, end, totalSize)) {
                                                throw DirectStreamHttpException(code, "Chunk HTTP $code at bytes=$highWater-$end")
                                            }
                                            var pos = highWater
                                            chunkConn.inputStream.use { input ->
                                                while (true) {
                                                    if (isCancelled() || streamAborted.get()) {
                                                        throw CancellationException("Canceled direct chunk")
                                                    }
                                                    val read = try {
                                                        input.read(buf)
                                                    } catch (ioe: IOException) {
                                                        if (isCancelled() || streamAborted.get()) {
                                                            throw CancellationException("Canceled direct chunk")
                                                        }
                                                        throw ioe
                                                    }
                                                    if (read <= 0) break
                                                    val remaining = (end - pos + 1L)
                                                    if (remaining <= 0L) break
                                                    val toWrite = minOf(read.toLong(), remaining).toInt()
                                                    raf.seek(pos)
                                                    raf.write(buf, 0, toWrite)
                                                    pos += toWrite
                                                    if (pos > highWater) {
                                                        val fresh = pos - highWater
                                                        highWater = pos
                                                        liveCursors.set(chunkIdx, highWater)
                                                        onDeltaBytes(fresh)
                                                        persistCheckpoint(force = false)
                                                    }
                                                    throttleRead(toWrite)
                                                    if (pos > end) break
                                                }
                                            }
                                            if (highWater <= end) {
                                                throw IllegalStateException("Short chunk read: $highWater <= $end")
                                            }
                                            completedChunk = true
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Throwable) {
                                            if (isCancelled() || streamAborted.get()) {
                                                throw CancellationException("Canceled direct chunk")
                                            }
                                            when {
                                                e is DirectStreamHttpException &&
                                                    SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(e.statusCode) -> {
                                                    if (attempt >= 1) {
                                                        abortStreamConns()
                                                        throw e
                                                    }
                                                    attempt++
                                                    retryDelayMs = 150L
                                                }
                                                e is DirectStreamHttpException &&
                                                    SocialUrlClassifier.isDirectChunkRateLimitCode(e.statusCode) -> {
                                                    activeWorkerLimit.updateAndGet { cur ->
                                                        SocialUrlClassifier.computeDirectRateLimitWorkerCap(cur)
                                                    }
                                                    val backoff = (1_000L shl attempt.coerceAtMost(4)).coerceAtMost(15_000L)
                                                    val targetUntil = SystemClock.elapsedRealtime() + backoff
                                                    rateLimitedUntilMs.updateAndGet { cur -> maxOf(cur, targetUntil) }
                                                    if (attempt >= 6) {
                                                        abortStreamConns()
                                                        throw e
                                                    }
                                                    attempt++
                                                    retryDelayMs = backoff
                                                }
                                                else -> {
                                                    if (attempt >= 3) {
                                                        abortStreamConns()
                                                        throw e
                                                    }
                                                    attempt++
                                                    retryDelayMs = 300L * attempt
                                                }
                                            }
                                        } finally {
                                            streamConns.remove(chunkConn)
                                            unregisterDirectConn(downloadId, chunkConn)
                                            runCatching { chunkConn.disconnect() }
                                            activeWorkersRunning.decrementAndGet()
                                        }
                                        if (completedChunk) break
                                        if (retryDelayMs > 0L) delay(retryDelayMs)
                                    }
                                }
                            } finally {
                                runCatching { raf.fd.sync() }
                                persistCheckpoint(force = true)
                            }
                        }
                    }
                }
                try {
                    jobs.awaitAll()
                } catch (t: Throwable) {
                    abortStreamConns()
                    throw t
                } finally {
                    persistCheckpoint(force = true)
                }
            }
        }
        if (isCancelled()) throw CancellationException("Canceled direct stream")
        return totalSize
    }

    private suspend fun tryDirectFastDownload(
        downloadId: String,
        trimmedUrl: String,
        formatOption: SocialMediaFormatOption,
        workDir: File,
        speedLimitBytesPerSec: Long,
        workerCount: Int,
        proxyUrl: String?,
        cookiesFile: File? = null,
        proxyConfig: ProxyConfig?,
        expectedTotalBytesHint: Long?,
        isCancelled: () -> Boolean,
        onProgress: suspend (progressPct: Float, downloadedBytes: Long, totalBytesHint: Long?, speedBps: Long, etaSeconds: Long?) -> Unit
    ): File? {
        val cacheKey = "$trimmedUrl|${proxyUrl.orEmpty()}"

        for (refreshPass in 0..2) {
            if (isCancelled()) throw CancellationException("Direct fast download canceled")

            var info: ExtractedSocialInfo? = if (refreshPass == 0) {
                extractedInfoMemoryCache[cacheKey]?.let { entry ->
                    if ((System.currentTimeMillis() - entry.cachedAtMs) in 0L..INFO_CACHE_TTL_MS) entry.info else null
                } ?: getFreshInfoCacheFile(trimmedUrl)?.let { cachedFile ->
                    runCatching { SocialUrlClassifier.parseYtDlpInfoJson(cachedFile.readText()) }.getOrNull()
                }
            } else {
                null
            }
            if (info == null) {
                info = when {
                    SocialUrlClassifier.isYouTubeUrl(trimmedUrl) -> tryFastYouTubeExtract(
                        trimmed = trimmedUrl,
                        proxyConfig = proxyConfig,
                        forceFreshVisitorData = refreshPass >= 1,
                        skipVisionOs = refreshPass >= 2
                    )
                    SocialUrlClassifier.isInstagramUrl(trimmedUrl) && refreshPass <= 1 ->
                        tryFastInstagramExtract(trimmedUrl, cookiesFile, proxyConfig)
                    SocialUrlClassifier.isFacebookUrl(trimmedUrl) && refreshPass <= 1 ->
                        tryFastFacebookExtract(trimmedUrl, cookiesFile, proxyConfig)
                    else -> null
                }?.also { fresh ->
                    extractedInfoMemoryCache[cacheKey] = CachedExtractedInfo(fresh, System.currentTimeMillis())
                }
            }
            val resolvedInfo = info ?: return null
            val plan = SocialUrlClassifier.selectDirectStreams(resolvedInfo.formats, formatOption) ?: return null

            val knownVideoBytes = plan.video?.fileSizeBytes?.takeIf { it > 0L }
            val knownAudioBytes = plan.audio?.fileSizeBytes?.takeIf { it > 0L }
            val videoTotalRef = AtomicLong(knownVideoBytes ?: 0L)
            val audioTotalRef = AtomicLong(knownAudioBytes ?: 0L)
            fun resolveCombinedTotal(): Long? = when {
                plan.video != null && plan.audio != null -> {
                    val v = videoTotalRef.get()
                    val a = audioTotalRef.get()
                    if (v > 0L && a > 0L) v + a else expectedTotalBytesHint
                }
                plan.video != null -> videoTotalRef.get().takeIf { it > 0L } ?: expectedTotalBytesHint
                else -> audioTotalRef.get().takeIf { it > 0L } ?: expectedTotalBytesHint
            }?.takeIf { it > 0L }

            val needsFfmpeg = (plan.video != null && plan.audio != null) ||
                (plan.video == null && plan.audio != null && !plan.outputExt.equals(plan.audio.ext, true))
            val videoFile = plan.video?.let { File(workDir, "direct_video.${it.ext}") }
            val audioFile = plan.audio?.let { File(workDir, "direct_audio.${it.ext}") }
            val videoStateFile = videoFile?.let { DirectStreamCheckpoint.stateFileFor(it) }
            val audioStateFile = audioFile?.let { DirectStreamCheckpoint.stateFileFor(it) }
            val finalPayload = File(workDir, "payload.${plan.outputExt}")

            val existingVideoBytes = if (plan.video != null && videoFile != null && videoStateFile != null) {
                DirectStreamCheckpoint.load(videoStateFile)
                    ?.takeIf { it.canResumeWith(videoFile, plan.video.fileSizeBytes) }
                    ?.committedBytes() ?: 0L
            } else 0L
            val existingAudioBytes = if (plan.audio != null && audioFile != null && audioStateFile != null) {
                DirectStreamCheckpoint.load(audioStateFile)
                    ?.takeIf { it.canResumeWith(audioFile, plan.audio.fileSizeBytes) }
                    ?.committedBytes() ?: 0L
            } else 0L
            val initialTransferred = existingVideoBytes + existingAudioBytes

            val transferred = AtomicLong(initialTransferred)
            val startNow = SystemClock.elapsedRealtime()
            val speedWindow = ArrayDeque<Pair<Long, Long>>().apply { addLast(startNow to initialTransferred) }
            val smoothedSpeed = AtomicLong(0L)
            val initialTotal = resolveCombinedTotal()
            val initialPct = if (initialTotal != null && initialTotal > 0L && initialTransferred > 0L) {
                ((initialTransferred.toFloat() / initialTotal.toFloat()) * 100f).coerceIn(0f, 99f)
            } else {
                0f
            }
            val maxPct = AtomicReference(initialPct)
            if (initialTransferred > 0L) {
                val clampedInit = initialTotal?.let { initialTransferred.coerceAtMost((it * 99L) / 100L) } ?: initialTransferred
                onProgress(initialPct, clampedInit, initialTotal, 0L, null)
            }

            try {
                coroutineScope {
                    val ticker = launch(Dispatchers.IO) {
                        while (isActive && !isCancelled()) {
                            delay(350L)
                            if (isCancelled()) break
                            val now = SystemClock.elapsedRealtime()
                            val currentBytes = transferred.get()
                            speedWindow.addLast(now to currentBytes)
                            while (speedWindow.size > 2 && (now - speedWindow.first.first) > 2_500L) {
                                speedWindow.removeFirst()
                            }
                            val smooth = SocialUrlClassifier.computeWindowSpeedBps(speedWindow.toList(), smoothedSpeed.get())
                            smoothedSpeed.set(smooth)
                            val total = resolveCombinedTotal()
                            val pctRaw = if (total != null && total > 0L) {
                                ((currentBytes.toFloat() / total.toFloat()) * 100f).coerceIn(0f, 99f)
                            } else {
                                0f
                            }
                            val monoPct = maxOf(maxPct.get(), pctRaw).also { maxPct.set(it) }
                            val clampedBytes = if (total != null && total > 0L) {
                                maxOf(currentBytes, ((monoPct / 100f) * total).toLong()).coerceAtMost((total * 99L) / 100L)
                            } else {
                                currentBytes
                            }
                            val eta = if (total != null && smooth > 0L) ((total - clampedBytes).coerceAtLeast(0L) / smooth) else null
                            onProgress(monoPct, clampedBytes, total, smooth, eta)
                        }
                    }

                    try {
                        val splitWorkers = if (plan.video != null && plan.audio != null) {
                            maxOf(1, (workerCount.coerceIn(1, 16) * 3) / 4) to maxOf(1, workerCount.coerceIn(1, 16) / 4)
                        } else {
                            workerCount.coerceIn(1, 16) to workerCount.coerceIn(1, 16)
                        }
                        val jobs = mutableListOf<kotlinx.coroutines.Deferred<Long>>()
                        if (plan.video != null && videoFile != null && videoStateFile != null && !plan.video.directUrl.isNullOrBlank()) {
                            jobs += async(Dispatchers.IO) {
                                downloadDirectStreamToFile(
                                    downloadId = downloadId,
                                    url = plan.video.directUrl,
                                    headers = plan.video.httpHeaders,
                                    targetFile = videoFile,
                                    stateFile = videoStateFile,
                                    knownLength = plan.video.fileSizeBytes,
                                    workerCount = splitWorkers.first,
                                    speedLimitBytesPerSec = speedLimitBytesPerSec,
                                    proxyConfig = proxyConfig,
                                    isCancelled = isCancelled,
                                    onDeltaBytes = { transferred.addAndGet(it) },
                                    onResetBytes = { drop -> transferred.updateAndGet { cur -> (cur - drop).coerceAtLeast(0L) } },
                                    onTotalSizeDiscovered = { sz -> if (sz > 0L) videoTotalRef.set(sz) }
                                )
                            }
                        }
                        if (plan.audio != null && audioFile != null && audioStateFile != null && !plan.audio.directUrl.isNullOrBlank()) {
                            jobs += async(Dispatchers.IO) {
                                downloadDirectStreamToFile(
                                    downloadId = downloadId,
                                    url = plan.audio.directUrl,
                                    headers = plan.audio.httpHeaders,
                                    targetFile = audioFile,
                                    stateFile = audioStateFile,
                                    knownLength = plan.audio.fileSizeBytes,
                                    workerCount = splitWorkers.second,
                                    speedLimitBytesPerSec = speedLimitBytesPerSec,
                                    proxyConfig = proxyConfig,
                                    isCancelled = isCancelled,
                                    onDeltaBytes = { transferred.addAndGet(it) },
                                    onResetBytes = { drop -> transferred.updateAndGet { cur -> (cur - drop).coerceAtLeast(0L) } },
                                    onTotalSizeDiscovered = { sz -> if (sz > 0L) audioTotalRef.set(sz) }
                                )
                            }
                        }
                        jobs.awaitAll()
                    } finally {
                        ticker.cancel()
                    }
                }

                if (isCancelled()) throw CancellationException("Direct fast download canceled")

                val doneTotal = resolveCombinedTotal() ?: transferred.get().takeIf { it > 0L }
                if (doneTotal != null && doneTotal > 0L) {
                    onProgress(99f, (doneTotal * 99L) / 100L, doneTotal, 0L, 0L)
                }

                when {
                    videoFile != null && audioFile != null -> {
                        val aacCompatible = videoFile.extension.equals("mp4", true) &&
                            (audioFile.extension.equals("m4a", true) || audioFile.extension.equals("mp4", true))
                        val args = if (aacCompatible) {
                            listOf(
                                "-y", "-i", videoFile.absolutePath, "-i", audioFile.absolutePath,
                                "-c:v", "copy", "-c:a", "copy", "-movflags", "+faststart",
                                finalPayload.absolutePath
                            )
                        } else {
                            listOf(
                                "-y", "-i", videoFile.absolutePath, "-i", audioFile.absolutePath,
                                "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart",
                                finalPayload.absolutePath
                            )
                        }
                        runFfmpeg(downloadId, args, isCancelled)
                        runCatching { videoFile.delete() }
                        runCatching { audioFile.delete() }
                    }
                    videoFile != null -> {
                        if (!videoFile.renameTo(finalPayload)) {
                            videoFile.copyTo(finalPayload, overwrite = true)
                            videoFile.delete()
                        }
                    }
                    audioFile != null && !needsFfmpeg -> {
                        if (!audioFile.renameTo(finalPayload)) {
                            audioFile.copyTo(finalPayload, overwrite = true)
                            audioFile.delete()
                        }
                    }
                    audioFile != null -> {
                        val bitrate = formatOption.audioQualityArg?.takeIf { it.isNotBlank() } ?: "320K"
                        val codec = when (plan.outputExt.lowercase(Locale.ROOT)) {
                            "mp3" -> "libmp3lame"
                            "opus" -> "libopus"
                            else -> "aac"
                        }
                        val args = listOf(
                            "-y", "-i", audioFile.absolutePath, "-vn",
                            "-c:a", codec, "-b:a", bitrate.lowercase(Locale.ROOT),
                            finalPayload.absolutePath
                        )
                        runFfmpeg(downloadId, args, isCancelled)
                        runCatching { audioFile.delete() }
                    }
                }

                videoStateFile?.let { runCatching { it.delete() } }
                audioStateFile?.let { runCatching { it.delete() } }
                return if (finalPayload.isFile && finalPayload.length() > 0L) finalPayload else null
            } catch (t: Throwable) {
                if (isCancelled() || t is CancellationException || t is InterruptedException) {
                    throw t
                }
                android.util.Log.w(
                    "FetchBirdDirect",
                    "Direct pass $refreshPass failed for $downloadId: ${t.javaClass.simpleName}: ${t.message}"
                )
                val canRefresh = (refreshPass < 2 && SocialUrlClassifier.isYouTubeUrl(trimmedUrl)) ||
                    (refreshPass == 0 && (SocialUrlClassifier.isInstagramUrl(trimmedUrl) || SocialUrlClassifier.isFacebookUrl(trimmedUrl)))
                if (canRefresh) {
                    // Preserve partial files and .fbstate checkpoints while refreshing expired CDN URLs / session tokens
                    if (SocialUrlClassifier.isYouTubeUrl(trimmedUrl)) {
                        cachedVisitorData = null
                        visitorDataFetchedAtMs = 0L
                    }
                    extractedInfoMemoryCache.remove(cacheKey)
                    runCatching { infoCacheFile(trimmedUrl).delete() }
                    delay(300L * (refreshPass + 1))
                    continue
                }
                android.util.Log.w(
                    "FetchBirdDirect",
                    "Falling back to yt-dlp for $downloadId after exhausting direct passes"
                )
                // Fallback cleanly to yt-dlp if direct stream extraction/muxing fails permanently
                workDir.listFiles()?.forEach { runCatching { it.delete() } }
                return null
            }
        }
        return null
    }

    suspend fun downloadMedia(
        downloadId: String,
        url: String,
        formatOption: SocialMediaFormatOption,
        workDir: File,
        speedLimitBytesPerSec: Long,
        workerCount: Int = 16,
        taskOptions: SocialTaskOptions = SocialTaskOptions(),
        embedMetadata: Boolean = true,
        embedSubtitles: Boolean = false,
        sponsorBlockEnabled: Boolean = false,
        proxyUrl: String? = null,
        cookiesFile: File? = null,
        proxyConfig: ProxyConfig? = null,
        expectedTotalBytesHint: Long? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (progressPct: Float, downloadedBytes: Long, totalBytesHint: Long?, speedBps: Long, etaSeconds: Long?) -> Unit
    ): File = withContext(Dispatchers.IO) {
        workDir.mkdirs()

        val trimmed = SocialUrlClassifier.normalizeSocialUrl(url)
        val sectionArg = SocialUrlClassifier.buildDownloadSectionArg(taskOptions.clipStart, taskOptions.clipEnd)
        val hasClipTrim = sectionArg != null

        if (!hasClipTrim && !embedSubtitles && !sponsorBlockEnabled) {
            tryDirectFastDownload(
                downloadId = downloadId,
                trimmedUrl = trimmed,
                formatOption = formatOption,
                workDir = workDir,
                speedLimitBytesPerSec = speedLimitBytesPerSec,
                workerCount = workerCount,
                proxyUrl = proxyUrl,
                cookiesFile = cookiesFile,
                proxyConfig = proxyConfig,
                expectedTotalBytesHint = expectedTotalBytesHint,
                isCancelled = isCancelled,
                onProgress = onProgress
            )?.let { directFile ->
                return@withContext directFile
            }
        }

        ensureInitialized()
        val multiConnEnabled = SocialUrlClassifier.shouldUseAria2cForFallback(
            aria2cReady = aria2cReady,
            workerCount = workerCount,
            hasClipTrim = hasClipTrim,
            url = trimmed
        )

        fun clearTransientFiles(includeParts: Boolean) {
            workDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val isAriaMeta = file.name.endsWith(".aria2", true)
                val isPartOrYtdl = file.name.contains(".part", true) || file.name.endsWith(".ytdl", true)
                if (isAriaMeta || (includeParts && isPartOrYtdl)) {
                    file.delete()
                }
            }
        }

        suspend fun runAttempt(
            infoJsonFile: File? = null,
            extraArgs: Map<String, String> = emptyMap(),
            forceIpv4: Boolean = false,
            includeRemoteComponents: Boolean = false,
            useAria2c: Boolean = multiConnEnabled
        ) {
            val request = if (infoJsonFile != null) {
                YoutubeDLRequest(emptyList()).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = false, proxyUrl = proxyUrl, cookiesFile = cookiesFile)
                    addOption("--load-info-json", infoJsonFile.absolutePath)
                }
            } else {
                YoutubeDLRequest(trimmed).apply {
                    applyCommonOptions(this, trimmed, includeRemoteComponents = includeRemoteComponents, proxyUrl = proxyUrl, cookiesFile = cookiesFile)
                }
            }
            val conns = workerCount.coerceIn(1, 16)
            request.apply {
                addOption("--continue")
                addOption("--newline")
                addOption("--no-mtime")
                addOption("--retries", "3")
                addOption("--concurrent-fragments", conns.toString())
                if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    addOption("--http-chunk-size", "10M")
                }
                if (useAria2c) {
                    addOption("--downloader", "libaria2c.so")
                    addOption("--downloader-args", SocialUrlClassifier.buildAria2cDownloaderArgs(conns))
                }
                if (sectionArg != null) {
                    addOption("--download-sections", sectionArg)
                    addOption("--force-keyframes-at-cuts")
                }
                if (embedMetadata) {
                    addOption("--embed-metadata")
                    addOption("--embed-chapters")
                    if (!formatOption.isAudioOnly || formatOption.audioFormatArg != null || formatOption.ext == "m4a") {
                        addOption("--embed-thumbnail")
                    }
                }
                if (embedSubtitles && !formatOption.isAudioOnly) {
                    addOption("--write-subs")
                    addOption("--write-auto-subs")
                    addOption("--embed-subs")
                    addOption("--sub-langs", "en.*,en")
                }
                if (sponsorBlockEnabled && SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    addOption("--sponsorblock-remove", "sponsor,intro,outro,selfpromo")
                }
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

            val startNow = SystemClock.elapsedRealtime()
            val initialBytes = getWorkDirBytes(workDir)
            val speedLock = Any()
            val diskSpeedWindow = ArrayDeque<Pair<Long, Long>>().apply { addLast(startNow to initialBytes) }
            val lastCallbackAt = AtomicLong(startNow)
            val lastTickAt = AtomicLong(startNow)
            val lastTickBytes = AtomicLong(initialBytes)
            val smoothedSpeedRef = AtomicLong(0L)
            val lastPctRef = AtomicReference(0f)
            val lastEtaRef = AtomicReference<Long?>(null)
            val progressTracker = SocialUrlClassifier.SocialProgressTracker(expectedTotalBytesHint)

            activeWithTracking {
                coroutineScope {
                    val progressTicker = launch(Dispatchers.IO) {
                        while (isActive && !isCancelled()) {
                            delay(500L)
                            if (isCancelled()) break
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastCallbackAt.get() < 750L) continue
                            val activePartBytes = getActivePartBytes(workDir)
                            val completedDiskBytes = getCompletedMediaBytes(workDir)
                            val (reportedBytes, totalHint) = progressTracker.sample(
                                parsedDownloaded = null,
                                parsedTotal = null,
                                diskCompleted = completedDiskBytes,
                                diskActivePart = activePartBytes
                            )
                            if (reportedBytes <= 0L) continue
                            val smoothed = synchronized(speedLock) {
                                if (now - lastCallbackAt.get() < 750L) return@synchronized null
                                val dt = now - lastTickAt.get()
                                if (dt < 400L) return@synchronized null
                                val delta = (reportedBytes - lastTickBytes.get()).coerceAtLeast(0L)
                                val nextSpeed = if (SocialUrlClassifier.isSuspiciousDiskSpeedJump(delta, dt, smoothedSpeedRef.get())) {
                                    diskSpeedWindow.clear()
                                    diskSpeedWindow.addLast(now to reportedBytes)
                                    smoothedSpeedRef.get()
                                } else {
                                    diskSpeedWindow.addLast(now to reportedBytes)
                                    while (diskSpeedWindow.size > 2 && (now - diskSpeedWindow.first.first) > 2_500L) {
                                        diskSpeedWindow.removeFirst()
                                    }
                                    SocialUrlClassifier.computeWindowSpeedBps(diskSpeedWindow.toList(), smoothedSpeedRef.get())
                                }
                                lastTickAt.set(now)
                                lastTickBytes.set(reportedBytes)
                                smoothedSpeedRef.set(nextSpeed)
                                nextSpeed
                            } ?: continue
                            val reportedPct = if (totalHint != null && totalHint > 0L) lastPctRef.get() else 0f
                            onProgress(reportedPct, reportedBytes, totalHint, smoothed, lastEtaRef.get())
                        }
                    }
                    try {
                        YoutubeDL.getInstance().execute(request, downloadId) { progress, etaInSeconds, line ->
                            val rawLine = line.orEmpty().trim()
                            val lowerLine = rawLine.lowercase(Locale.ROOT)
                            if (lowerLine.startsWith("[download] destination:")) {
                                val destPath = rawLine.substringAfter(':', "").trim()
                                progressTracker.onNewStreamDestination(destPath)
                                return@execute
                            }
                            if (lowerLine.startsWith("[merger]") ||
                                lowerLine.startsWith("[ffmpeg]") ||
                                lowerLine.startsWith("[extractaudio]") ||
                                lowerLine.startsWith("[embedthumbnail]") ||
                                lowerLine.startsWith("[metadata]")
                            ) {
                                progressTracker.onPostProcessingStarted()
                                return@execute
                            }
                            if (!SocialUrlClassifier.isTransferProgressLine(rawLine)) {
                                return@execute
                            }
                            val parsedLineSpeed = SocialUrlClassifier.parseYtDlpSpeedBytesPerSec(rawLine)
                            if (parsedLineSpeed == null && rawLine.startsWith("[download]") && !rawLine.contains("%")) {
                                return@execute
                            }
                            val parsedTotal = SocialUrlClassifier.parseTotalBytesFromProgressLine(rawLine)
                            val parsedDownloaded = SocialUrlClassifier.parseDownloadedBytesFromProgressLine(rawLine)
                            val now = SystemClock.elapsedRealtime()
                            val (reportedBytes, combinedTotalHint) = progressTracker.sample(
                                parsedDownloaded = parsedDownloaded,
                                parsedTotal = parsedTotal,
                                diskCompleted = getCompletedMediaBytes(workDir),
                                diskActivePart = getActivePartBytes(workDir)
                            )
                            val clampedPct = if (combinedTotalHint != null && combinedTotalHint > 0L) {
                                ((reportedBytes.toFloat() / combinedTotalHint.toFloat()) * 100f).coerceIn(0f, 99f)
                            } else {
                                0f
                            }
                            val cleanEta = SocialUrlClassifier.parseEtaSecondsFromProgressLine(rawLine)
                                ?: etaInSeconds.takeIf { it > 0L }
                            lastPctRef.set(clampedPct)
                            lastEtaRef.set(cleanEta)
                            val smoothedToEmit = synchronized(speedLock) {
                                val dt = now - lastTickAt.get()
                                if (dt < 500L) return@synchronized null
                                val rawSample = parsedLineSpeed ?: run {
                                    val delta = (reportedBytes - lastTickBytes.get()).coerceAtLeast(0L)
                                    if (SocialUrlClassifier.isSuspiciousDiskSpeedJump(delta, dt, smoothedSpeedRef.get())) {
                                        smoothedSpeedRef.get()
                                    } else {
                                        (delta * 1000L) / dt.coerceAtLeast(1L)
                                    }
                                }
                                val smoothed = SocialUrlClassifier.smoothSpeedBps(smoothedSpeedRef.get(), rawSample)
                                smoothedSpeedRef.set(smoothed)
                                lastCallbackAt.set(now)
                                lastTickAt.set(now)
                                lastTickBytes.set(reportedBytes)
                                diskSpeedWindow.clear()
                                diskSpeedWindow.addLast(now to reportedBytes)
                                smoothed
                            }
                            if (smoothedToEmit != null) {
                                runBlocking {
                                    onProgress(clampedPct, reportedBytes, combinedTotalHint, smoothedToEmit, cleanEta)
                                }
                            }
                        }
                    } finally {
                        progressTicker.cancel()
                    }
                }
            }
        }

        val cachedInfoFile = getFreshInfoCacheFile(trimmed)
        val attempt1Args = if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
            mapOf("--extractor-args" to "youtube:player_client=android_vr,tv,web_safari")
        } else {
            emptyMap()
        }
        try {
            if (cachedInfoFile != null) {
                try {
                    runAttempt(infoJsonFile = cachedInfoFile, forceIpv4 = true)
                } catch (cacheErr: Throwable) {
                    if (isCancelled() ||
                        cacheErr is YoutubeDL.CanceledException ||
                        cacheErr is InterruptedException ||
                        cacheErr is CancellationException
                    ) {
                        throw cacheErr
                    }
                    val isAriaErr = cacheErr.message?.lowercase(Locale.ROOT)?.let {
                        it.contains("aria2c") || it.contains("external downloader")
                    } == true
                    if (isAriaErr) {
                        clearTransientFiles(includeParts = true)
                        try {
                            runAttempt(infoJsonFile = cachedInfoFile, forceIpv4 = true, useAria2c = false)
                            cachedInfoFile.let {}
                        } catch (plainCacheErr: Throwable) {
                            if (isCancelled() ||
                                plainCacheErr is YoutubeDL.CanceledException ||
                                plainCacheErr is InterruptedException ||
                                plainCacheErr is CancellationException
                            ) {
                                throw plainCacheErr
                            }
                            runCatching { cachedInfoFile.delete() }
                            runAttempt(extraArgs = attempt1Args, forceIpv4 = true, includeRemoteComponents = false, useAria2c = false)
                        }
                    } else {
                        runCatching { cachedInfoFile.delete() }
                        runAttempt(extraArgs = attempt1Args, forceIpv4 = true, includeRemoteComponents = false, useAria2c = multiConnEnabled)
                    }
                }
            } else {
                runAttempt(extraArgs = attempt1Args, forceIpv4 = true, includeRemoteComponents = false)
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
            val isAriaErr = primaryErr.message?.lowercase(Locale.ROOT)?.let {
                it.contains("aria2c") || it.contains("external downloader")
            } == true
            if (isAriaErr) {
                clearTransientFiles(includeParts = true)
            }
            if (isCancelled()) throw CancellationException("Download paused or canceled")
            try {
                val args = if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    mapOf("--extractor-args" to "youtube:player_client=android_vr,tv,web_safari")
                } else {
                    mapOf("--user-agent" to MOBILE_CHROME_UA)
                }
                runAttempt(
                    extraArgs = args,
                    forceIpv4 = true,
                    includeRemoteComponents = false,
                    useAria2c = multiConnEnabled && !isAriaErr
                )
            } catch (fallbackErr: Throwable) {
                if (isCancelled() ||
                    fallbackErr is YoutubeDL.CanceledException ||
                    fallbackErr is InterruptedException ||
                    fallbackErr is CancellationException ||
                    !SocialUrlClassifier.isRetryableExtractorError(fallbackErr.message)
                ) {
                    throw fallbackErr
                }
                // Stale expired fragment/URL or aria2c control state can trigger HTTP 403/416 on resume; retry via native yt-dlp cleanly.
                clearTransientFiles(includeParts = true)
                val args = if (SocialUrlClassifier.isYouTubeUrl(trimmed)) {
                    mapOf("--extractor-args" to "youtube:player_client=tv,mweb,android_sdkless,web")
                } else {
                    mapOf("--user-agent" to DESKTOP_CHROME_UA)
                }
                runAttempt(
                    extraArgs = args,
                    forceIpv4 = true,
                    includeRemoteComponents = false,
                    useAria2c = false
                )
            }
        }

        val produced = workDir.listFiles()
            ?.filter {
                it.isFile &&
                    !it.name.endsWith(".part", true) &&
                    !it.name.endsWith(".ytdl", true) &&
                    !it.name.endsWith(".temp", true) &&
                    !it.name.endsWith(".aria2", true) &&
                    !isAuxiliaryArtifact(it.name) &&
                    it.length() > 0L
            }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Social extractor finished without producing a playable media file.")

        produced
    }

    fun cancelProcess(downloadId: String) {
        activeFfmpegProcesses.remove(downloadId)?.let { proc ->
            runCatching { proc.destroyForcibly() }
        }
        activeDirectConnections.remove(downloadId)?.toList()?.takeIf { it.isNotEmpty() }?.let { conns ->
            CoroutineScope(Dispatchers.IO).launch {
                conns.forEach { runCatching { it.disconnect() } }
            }
        }
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(downloadId)
        }
    }

    suspend fun updateExtractors(): String = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (activeExecutions.get() > 0) {
            return@withContext "Cannot update extractors while a media transfer is active"
        }
        updateViaDirectGitHubRelease(context.applicationContext)
    }

    private suspend fun updateViaDirectGitHubRelease(appCtx: Context): String {
        val headConn = (URL("https://github.com/yt-dlp/yt-dlp/releases/latest").openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "FetchBird/0.1.8 (Android)")
        }
        val tag = try {
            val code = headConn.responseCode
            val loc = headConn.getHeaderField("Location").orEmpty()
            if (code !in 300..399 || !loc.contains("/releases/tag/")) {
                throw IllegalStateException("Release lookup failed (HTTP $code)")
            }
            loc.substringAfterLast("/releases/tag/").substringBefore('?').substringBefore('#').trim()
        } finally {
            headConn.disconnect()
        }
        if (tag.isBlank()) {
            throw IllegalStateException("Empty yt-dlp release tag")
        }
        val currentVersion = runCatching { YoutubeDL.getInstance().version(appCtx) }.getOrNull()
        if (currentVersion == tag) {
            return "Extractors are already up to date ($tag)"
        }

        val ytdlpDir = File(File(appCtx.noBackupFilesDir, YoutubeDL.baseName), YoutubeDL.ytdlpDirName).apply {
            mkdirs()
        }
        val targetFile = File(ytdlpDir, YoutubeDL.ytdlpBin)
        val tmpFile = File(ytdlpDir, ".yt-dlp.tmp")
        val dlUrl = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag/yt-dlp"
        val dlConn = (URL(dlUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "FetchBird/0.1.8 (Android)")
        }
        try {
            val code = dlConn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Binary download failed (HTTP $code)")
            }
            dlConn.inputStream.use { input ->
                tmpFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            }
            if (tmpFile.length() < 100 * 1024L) {
                throw IllegalStateException("Downloaded yt-dlp binary incomplete (${tmpFile.length()} bytes)")
            }
            val headerBytes = ByteArray(256)
            val headerRead = tmpFile.inputStream().use { it.read(headerBytes) }
            val hasZipMagic = (0 until (headerRead - 3).coerceAtLeast(0)).any { idx ->
                headerBytes[idx] == 0x50.toByte() &&
                    headerBytes[idx + 1] == 0x4B.toByte() &&
                    headerBytes[idx + 2] == 0x03.toByte() &&
                    headerBytes[idx + 3] == 0x04.toByte()
            }
            if (!hasZipMagic) {
                throw IllegalStateException("Downloaded yt-dlp archive failed signature check")
            }
            updateMutex.withLock {
                if (activeExecutions.get() > 0) {
                    runCatching { tmpFile.delete() }
                    return "Cannot update extractors while a media transfer is active"
                }
                if (targetFile.exists() && !tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                } else if (!targetFile.exists() && !tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                targetFile.setExecutable(true, false)
            }
            appCtx.getSharedPreferences(YoutubeDL.baseName, Context.MODE_PRIVATE)
                .edit()
                .putString("dlpVersion", tag)
                .putString("dlpVersionName", "yt-dlp $tag")
                .apply()
            return "Extractors updated to $tag"
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        } finally {
            dlConn.disconnect()
        }
    }

    private fun actualDiskBytes(file: File): Long {
        return runCatching {
            val st = Os.stat(file.absolutePath)
            val allocated = st.st_blocks * 512L
            minOf(file.length(), allocated).coerceAtLeast(0L)
        }.getOrElse { file.length() }
    }

    private fun isAuxiliaryArtifact(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".webp") ||
            lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".vtt") ||
            lower.endsWith(".srt") ||
            lower.endsWith(DirectStreamCheckpoint.STATE_SUFFIX) ||
            lower.endsWith("${DirectStreamCheckpoint.STATE_SUFFIX}.tmp")
    }

    fun getWorkDirBytes(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        val coveredTargets = HashSet<String>()
        for (f in files) {
            if (f.isFile && f.name.endsWith(DirectStreamCheckpoint.STATE_SUFFIX, ignoreCase = true)) {
                val targetName = f.name.dropLast(DirectStreamCheckpoint.STATE_SUFFIX.length)
                val targetFile = File(dir, targetName)
                val ckpt = DirectStreamCheckpoint.load(f)
                if (ckpt != null && ckpt.canResumeWith(targetFile, null)) {
                    total += ckpt.committedBytes()
                    coveredTargets.add(targetFile.absolutePath)
                }
            }
        }
        for (f in files) {
            if (f.isFile && !isAuxiliaryArtifact(f.name) && f.absolutePath !in coveredTargets) {
                total += actualDiskBytes(f)
            }
        }
        return total
    }

    private fun getActivePartBytes(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (f in files) {
            if (f.isFile &&
                !f.name.endsWith(".aria2", true) &&
                !f.name.endsWith(".ytdl", true) &&
                f.name.contains(".part", true)
            ) {
                total += actualDiskBytes(f)
            }
        }
        return total
    }

    private fun getCompletedMediaBytes(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (f in files) {
            if (f.isFile &&
                !f.name.contains(".part", true) &&
                !f.name.endsWith(".aria2", true) &&
                !f.name.endsWith(".ytdl", true) &&
                !f.name.contains(".temp", true) &&
                !isAuxiliaryArtifact(f.name)
            ) {
                total += actualDiskBytes(f)
            }
        }
        return total
    }

    private suspend fun <T> activeWithTracking(block: suspend () -> T): T {
        updateMutex.withLock {
            activeExecutions.incrementAndGet()
        }
        return try {
            block()
        } finally {
            activeExecutions.decrementAndGet()
        }
    }
}
