package org.fetchbird.android.engine

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.system.Os
import com.yausername.aria2c.Aria2c
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.fetchbird.android.domain.util.FormatUtils
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

object TorrentUrlClassifier {
    const val TORRENT_CREDENTIAL_REF = "torrent:aria2c"
    const val TORRENT_MIME_TYPE = "application/x-bittorrent"

    private val progressLineRegex = Regex(
        """\[#\S+\s+([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)/([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)\((\d+)%\).*?CN:(\d+).*?DL:\s*([0-9]+(?:\.[0-9]+)?)\s*(B|KiB|MiB|GiB|KB|MB|GB)(?:\s+ETA:\s*(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?)?""",
        RegexOption.IGNORE_CASE
    )

    data class Aria2cProgress(
        val downloadedBytes: Long?,
        val totalBytes: Long?,
        val percent: Int?,
        val speedBps: Long?,
        val etaSeconds: Long?,
        val connections: Int?
    )

    fun isMagnetUri(raw: String?): Boolean =
        raw?.trim()?.startsWith("magnet:?", ignoreCase = true) == true

    fun isTorrentUrl(raw: String?): Boolean {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val pathOnly = trimmed.substringBefore('?').substringBefore('#')
        return pathOnly.endsWith(".torrent", ignoreCase = true)
    }

    fun isTorrentTask(url: String, contentType: String?, credentialRef: String?): Boolean {
        if (credentialRef == TORRENT_CREDENTIAL_REF) return true
        if (contentType.equals(TORRENT_MIME_TYPE, ignoreCase = true)) return true
        return isMagnetUri(url) || isTorrentUrl(url)
    }

    fun extractDisplayNameFromMagnet(magnetUri: String): String {
        val query = magnetUri.substringAfter('?', "")
        if (query.isNotEmpty()) {
            for (part in query.split('&')) {
                val eq = part.indexOf('=')
                if (eq > 0 && part.substring(0, eq).equals("dn", ignoreCase = true)) {
                    val decoded = runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrNull()
                    if (!decoded.isNullOrBlank()) {
                        return FormatUtils.sanitizeFilename(decoded)
                    }
                }
            }
            for (part in query.split('&')) {
                val eq = part.indexOf('=')
                if (eq > 0 && part.substring(0, eq).equals("xt", ignoreCase = true)) {
                    val valPart = part.substring(eq + 1)
                    val btih = valPart.substringAfter("urn:btih:", "").trim()
                    if (btih.isNotBlank()) {
                        return "torrent_${btih.take(12).lowercase(Locale.ROOT)}"
                    }
                }
            }
        }
        return "torrent_${System.currentTimeMillis() % 10000}"
    }

    fun parseAria2cStatusLine(line: String): Aria2cProgress? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("[#")) return null
        val match = progressLineRegex.find(trimmed)
        if (match != null) {
            val downBytes = parseSizeBytes(match.groupValues[1], match.groupValues[2])
            val totalBytes = parseSizeBytes(match.groupValues[3], match.groupValues[4])?.takeIf { it > 0L }
            val pct = match.groupValues[5].toIntOrNull()?.coerceIn(0, 100)
            val conns = match.groupValues[6].toIntOrNull()
            val speed = parseSizeBytes(match.groupValues[7], match.groupValues[8]) ?: 0L
            val h = match.groupValues[9].toLongOrNull() ?: 0L
            val m = match.groupValues[10].toLongOrNull() ?: 0L
            val s = match.groupValues[11].toLongOrNull() ?: 0L
            val hasEta = match.groupValues[9].isNotEmpty() || match.groupValues[10].isNotEmpty() || match.groupValues[11].isNotEmpty()
            val eta = if (hasEta) ((h * 3600L) + (m * 60L) + s).takeIf { it > 0L } else null
            return Aria2cProgress(
                downloadedBytes = downBytes,
                totalBytes = totalBytes,
                percent = pct,
                speedBps = speed,
                etaSeconds = eta,
                connections = conns
            )
        }
        val speed = SocialUrlClassifier.parseYtDlpSpeedBytesPerSec(trimmed)
        val total = SocialUrlClassifier.parseTotalBytesFromProgressLine(trimmed)
        val eta = SocialUrlClassifier.parseEtaSecondsFromProgressLine(trimmed)
        if (speed == null && total == null && eta == null) return null
        return Aria2cProgress(
            downloadedBytes = null,
            totalBytes = total,
            percent = null,
            speedBps = speed,
            etaSeconds = eta,
            connections = null
        )
    }

    private fun parseSizeBytes(valueStr: String, unitStr: String): Long? {
        val value = valueStr.toDoubleOrNull() ?: return null
        if (value < 0.0) return null
        if (value == 0.0) return 0L
        val mult = when (unitStr.lowercase(Locale.ROOT)) {
            "b" -> 1.0
            "kib" -> 1024.0
            "mib" -> 1024.0 * 1024.0
            "gib" -> 1024.0 * 1024.0 * 1024.0
            "kb" -> 1000.0
            "mb" -> 1_000_000.0
            "gb" -> 1_000_000_000.0
            else -> return null
        }
        return (value * mult).toLong().coerceAtLeast(0L)
    }
}

class TorrentEngine(private val context: Context) {

    private val initMutex = Mutex()
    private val activeProcesses = ConcurrentHashMap<String, Process>()

    @Volatile
    private var initialized = false

    suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                val appCtx = context.applicationContext
                YoutubeDL.getInstance().init(appCtx)
                Aria2c.getInstance().init(appCtx)
                initialized = true
            }
        }
    }

    suspend fun downloadTorrent(
        downloadId: String,
        sourceUrlOrUri: String,
        workDir: File,
        speedLimitBytesPerSec: Long,
        proxyUrl: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?, speedBps: Long, etaSeconds: Long?, connections: Int) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        ensureInitialized()
        workDir.mkdirs()

        val appCtx = context.applicationContext
        val aria2cBin = File(appCtx.applicationInfo.nativeLibraryDir, "libaria2c.so")
        if (!aria2cBin.isFile) {
            throw IllegalStateException("Built-in aria2c binary is missing from native libraries")
        }

        val packagesRoot = File(File(appCtx.noBackupFilesDir, "youtubedl-android"), "packages")
        val ldLibPath = listOf(
            File(packagesRoot, "python/usr/lib"),
            File(packagesRoot, "ffmpeg/usr/lib"),
            File(packagesRoot, "aria2c/usr/lib")
        ).joinToString(":") { it.absolutePath }
        val certFile = File(packagesRoot, "python/usr/etc/tls/cert.pem")
        val dhtDir = File(appCtx.noBackupFilesDir, "fetchbird-bt").apply { mkdirs() }
        val dhtFile = File(dhtDir, "dht.dat")

        val resolvedTarget = prepareTorrentTarget(appCtx, sourceUrlOrUri.trim(), workDir)

        val args = mutableListOf(
            aria2cBin.absolutePath,
            "--dir=${workDir.absolutePath}",
            "--summary-interval=1",
            "--console-log-level=notice",
            "--file-allocation=none",
            "--continue=true",
            "--seed-time=0",
            "--bt-stop-timeout=300",
            "--enable-dht=true",
            "--dht-file-path=${dhtFile.absolutePath}",
            "--bt-enable-lpd=true",
            "--enable-peer-exchange=true",
            "--follow-torrent=true",
            "--allow-overwrite=true",
            "--max-connection-per-server=16",
            "--split=16",
            "--min-split-size=1M"
        )
        if (certFile.isFile) {
            args.add("--ca-certificate=${certFile.absolutePath}")
        }
        if (speedLimitBytesPerSec > 0L) {
            val kbps = (speedLimitBytesPerSec / 1024L).coerceAtLeast(32L)
            args.add("--max-overall-download-limit=${kbps}K")
        }
        if (!proxyUrl.isNullOrBlank()) {
            args.add("--all-proxy=${proxyUrl.trim()}")
        }
        args.add(resolvedTarget)

        val pb = ProcessBuilder(args).apply {
            directory(workDir)
            redirectErrorStream(true)
            environment()["LD_LIBRARY_PATH"] = ldLibPath
            if (certFile.isFile) {
                environment()["SSL_CERT_FILE"] = certFile.absolutePath
            }
        }

        val process = pb.start()
        activeProcesses[downloadId] = process

        val lastErrorLine = AtomicReference<String?>(null)
        val totalExpectedRef = AtomicLong(0L)
        val smoothedSpeedRef = AtomicLong(0L)
        val connectionsRef = AtomicLong(0L)
        val etaRef = AtomicReference<Long?>(null)
        val lastCallbackAt = AtomicLong(SystemClock.elapsedRealtime())
        val lastDiskBytesRef = AtomicLong(getPayloadDiskBytes(workDir))
        val lastDiskAtRef = AtomicLong(SystemClock.elapsedRealtime())

        try {
            coroutineScope {
                val tickerJob = launch(Dispatchers.IO) {
                    while (isActive) {
                        if (isCancelled()) {
                            runCatching { process.destroy() }
                            break
                        }
                        delay(500L)
                        if (isCancelled()) {
                            runCatching { process.destroy() }
                            break
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastCallbackAt.get() < 750L) continue
                        val diskBytes = getPayloadDiskBytes(workDir)
                        val dt = (now - lastDiskAtRef.get()).coerceAtLeast(1L)
                        val delta = (diskBytes - lastDiskBytesRef.get()).coerceAtLeast(0L)
                        lastDiskAtRef.set(now)
                        lastDiskBytesRef.set(diskBytes)
                        val sampleSpeed = (delta * 1000L) / dt
                        val smoothed = SocialUrlClassifier.smoothSpeedBps(smoothedSpeedRef.get(), sampleSpeed)
                        smoothedSpeedRef.set(smoothed)
                        lastCallbackAt.set(now)
                        val totalHint = totalExpectedRef.get().takeIf { it > 0L }
                        onProgress(
                            diskBytes,
                            totalHint,
                            smoothed,
                            etaRef.get(),
                            connectionsRef.get().toInt().coerceAtLeast(1)
                        )
                    }
                }

                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        while (true) {
                            if (isCancelled()) {
                                runCatching { process.destroy() }
                                break
                            }
                            val line = reader.readLine() ?: break
                            val trimmed = line.trim()
                            if (trimmed.isEmpty()) continue
                            val parsed = TorrentUrlClassifier.parseAria2cStatusLine(trimmed)
                            if (parsed != null) {
                                val parsedTotal = parsed.totalBytes
                                if (parsedTotal != null && parsedTotal > 0L) {
                                    totalExpectedRef.set(parsedTotal)
                                }
                                if (parsed.connections != null) {
                                    connectionsRef.set(parsed.connections.toLong())
                                }
                                etaRef.set(parsed.etaSeconds)
                                val now = SystemClock.elapsedRealtime()
                                val diskBytes = getPayloadDiskBytes(workDir)
                                val reportedBytes = maxOf(diskBytes, parsed.downloadedBytes ?: 0L)
                                val rawSpeed = parsed.speedBps ?: run {
                                    val dt = (now - lastDiskAtRef.get()).coerceAtLeast(1L)
                                    val delta = (diskBytes - lastDiskBytesRef.get()).coerceAtLeast(0L)
                                    (delta * 1000L) / dt
                                }
                                val smoothed = SocialUrlClassifier.smoothSpeedBps(smoothedSpeedRef.get(), rawSpeed)
                                smoothedSpeedRef.set(smoothed)
                                lastDiskAtRef.set(now)
                                lastDiskBytesRef.set(diskBytes)
                                lastCallbackAt.set(now)
                                onProgress(
                                    reportedBytes,
                                    totalExpectedRef.get().takeIf { it > 0L },
                                    smoothed,
                                    parsed.etaSeconds,
                                    connectionsRef.get().toInt().coerceAtLeast(1)
                                )
                            } else if (trimmed.contains("errorCode=", ignoreCase = true) ||
                                trimmed.contains("ERR", ignoreCase = false)
                            ) {
                                lastErrorLine.set(trimmed)
                            }
                        }
                    }
                } finally {
                    tickerJob.cancel()
                }
            }

            val exitCode = process.waitFor()
            if (isCancelled()) {
                throw IllegalStateException("Torrent transfer paused or canceled")
            }
            if (exitCode != 0) {
                val hint = lastErrorLine.get()?.take(140) ?: "exit code $exitCode"
                throw IllegalStateException("Torrent transfer failed ($hint)")
            }
        } finally {
            activeProcesses.remove(downloadId, process)
            runCatching { process.destroy() }
        }

        val outputs = collectDownloadedFiles(workDir)
        if (outputs.isEmpty()) {
            throw IllegalStateException("Torrent finished without producing downloadable files")
        }
        outputs
    }

    fun cancelProcess(downloadId: String) {
        activeProcesses.remove(downloadId)?.let { proc ->
            runCatching { proc.destroyForcibly() }
        }
    }

    fun getWorkDirBytes(workDir: File): Long = getPayloadDiskBytes(workDir)

    private fun prepareTorrentTarget(appCtx: Context, source: String, workDir: File): String {
        if (TorrentUrlClassifier.isMagnetUri(source) ||
            source.startsWith("http://", true) ||
            source.startsWith("https://", true)
        ) {
            return source
        }
        val uri = Uri.parse(source)
        val localTorrent = File(workDir, "source.torrent")
        when (uri.scheme?.lowercase(Locale.ROOT)) {
            "content" -> {
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    localTorrent.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Unable to read selected .torrent file")
                return localTorrent.absolutePath
            }
            "file" -> {
                val f = File(uri.path ?: throw IllegalStateException("Invalid torrent file path"))
                if (!f.isFile) throw IllegalStateException("Torrent file no longer exists")
                return f.absolutePath
            }
            else -> {
                val directFile = File(source)
                if (directFile.isFile) return directFile.absolutePath
                return source
            }
        }
    }

    private fun collectDownloadedFiles(workDir: File): List<File> {
        val result = ArrayList<File>()
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.isDirectory) {
                    walk(f)
                } else if (f.isFile &&
                    !f.name.endsWith(".aria2", ignoreCase = true) &&
                    f.name != "source.torrent" &&
                    f.length() > 0L
                ) {
                    result.add(f)
                }
            }
        }
        walk(workDir)
        return result
    }

    private fun getPayloadDiskBytes(workDir: File): Long {
        var total = 0L
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.isDirectory) {
                    walk(f)
                } else if (f.isFile &&
                    !f.name.endsWith(".aria2", ignoreCase = true) &&
                    f.name != "source.torrent"
                ) {
                    total += actualDiskBytes(f)
                }
            }
        }
        walk(workDir)
        return total
    }

    private fun actualDiskBytes(file: File): Long {
        return runCatching {
            val st = Os.stat(file.absolutePath)
            val allocated = st.st_blocks * 512L
            if (allocated > 0L) minOf(file.length(), allocated) else file.length()
        }.getOrElse { file.length() }
    }
}
