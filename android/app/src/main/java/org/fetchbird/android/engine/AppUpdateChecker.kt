package org.fetchbird.android.engine

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

@Immutable
data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isUpdateAvailable: Boolean,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long?,
    val expectedSha256: String?,
    val releaseNotes: String,
    val htmlUrl: String
)

object AppUpdateChecker {

    private const val LATEST_API_URL = "https://api.github.com/repos/sifatmusfique/FetchBird/releases/latest"
    private const val LATEST_WEB_URL = "https://github.com/sifatmusfique/FetchBird/releases/latest"

    fun compareSemVer(current: String, latest: String): Int {
        val (curNums, curPre) = parseVersion(current)
        val (latNums, latPre) = parseVersion(latest)
        val maxLen = maxOf(curNums.size, latNums.size)
        for (i in 0 until maxLen) {
            val a = curNums.getOrElse(i) { 0 }
            val b = latNums.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return when {
            curPre == null && latPre == null -> 0
            curPre == null && latPre != null -> 1
            curPre != null && latPre == null -> -1
            else -> (curPre ?: "").compareTo(latPre ?: "", ignoreCase = true)
        }
    }

    private fun parseVersion(raw: String): Pair<List<Int>, String?> {
        val clean = raw.trim().removePrefix("v").removePrefix("V")
        val dashIdx = clean.indexOf('-')
        val core = if (dashIdx >= 0) clean.substring(0, dashIdx) else clean
        val pre = if (dashIdx >= 0) clean.substring(dashIdx + 1).takeIf { it.isNotBlank() } else null
        val nums = core.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        return nums to pre
    }

    fun extractSha256FromText(text: String): String? {
        if (text.isBlank()) return null
        val labeled = Regex(
            """sha[-_ ]?256[^\n\r]{0,32}?([a-fA-F0-9]{64})""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (labeled != null) return labeled.groupValues[1].lowercase(Locale.ROOT)
        return Regex("""\b([a-fA-F0-9]{64})\b""").find(text)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
    }

    suspend fun checkForUpdate(
        currentVersion: String,
        proxy: Proxy = Proxy.NO_PROXY
    ): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_API_URL).openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FetchBird/$currentVersion (Android)")
            }
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "").trim()
                    val latestVer = tag.removePrefix("v").removePrefix("V").ifBlank { currentVersion }
                    val notes = json.optString("body", "").trim()
                    val htmlUrl = json.optString("html_url", LATEST_WEB_URL).ifBlank { LATEST_WEB_URL }
                    val assets = json.optJSONArray("assets")
                    var apkUrl: String? = null
                    var apkSize: Long? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                                apkSize = asset.optLong("size", 0L).takeIf { it > 0L }
                                break
                            }
                        }
                    }
                    return@runCatching AppUpdateInfo(
                        currentVersion = currentVersion.removePrefix("v"),
                        latestVersion = latestVer,
                        isUpdateAvailable = compareSemVer(currentVersion, latestVer) < 0,
                        apkDownloadUrl = apkUrl,
                        apkSizeBytes = apkSize,
                        expectedSha256 = extractSha256FromText(notes),
                        releaseNotes = notes,
                        htmlUrl = htmlUrl
                    )
                }
                checkViaRedirectFallback(currentVersion, proxy)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun checkViaRedirectFallback(currentVersion: String, proxy: Proxy): AppUpdateInfo {
        val headConn = (URL(LATEST_WEB_URL).openConnection(proxy) as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "FetchBird/$currentVersion (Android)")
        }
        try {
            val code = headConn.responseCode
            val loc = headConn.getHeaderField("Location").orEmpty()
            if (code !in 300..399 || !loc.contains("/releases/tag/")) {
                throw IllegalStateException("GitHub release check returned HTTP $code")
            }
            val tag = loc.substringAfterLast("/releases/tag/").substringBefore('?').substringBefore('#').trim()
            val latestVer = tag.removePrefix("v").removePrefix("V")
            val apkUrl = "https://github.com/sifatmusfique/FetchBird/releases/download/$tag/FetchBird-$latestVer-release.apk"
            return AppUpdateInfo(
                currentVersion = currentVersion.removePrefix("v"),
                latestVersion = latestVer,
                isUpdateAvailable = compareSemVer(currentVersion, latestVer) < 0,
                apkDownloadUrl = apkUrl,
                apkSizeBytes = null,
                expectedSha256 = null,
                releaseNotes = "",
                htmlUrl = loc
            )
        } finally {
            headConn.disconnect()
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        info: AppUpdateInfo,
        proxy: Proxy = Proxy.NO_PROXY,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val url = info.apkDownloadUrl ?: throw IllegalStateException("No APK asset attached to release")
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
            val outFile = File(updatesDir, "FetchBird-${info.latestVersion}.apk")

            val conn = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "FetchBird/${info.currentVersion} (Android)")
            }
            val md = MessageDigest.getInstance("SHA-256")
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("APK download failed (HTTP $code)")
                }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes ?: 0L
                var written = 0L
                var lastPct = -1
                val buf = ByteArray(64 * 1024)
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            md.update(buf, 0, read)
                            written += read
                            if (total > 0L) {
                                val pct = ((written * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            val actualSha = md.digest().joinToString("") { "%02x".format(it) }
            val expected = info.expectedSha256?.trim()?.lowercase(Locale.ROOT)
            if (!expected.isNullOrBlank() && actualSha != expected) {
                runCatching { outFile.delete() }
                throw IllegalStateException("Update APK checksum verification failed")
            }
            outFile
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
