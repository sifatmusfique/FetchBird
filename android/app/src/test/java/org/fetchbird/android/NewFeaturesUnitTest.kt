package org.fetchbird.android

import org.fetchbird.android.core.security.CookieExportManager
import org.fetchbird.android.data.backup.BackupManager
import org.fetchbird.android.data.local.DownloadEntity
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.CustomHeaderEntry
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.AppUpdateChecker
import org.fetchbird.android.engine.ReleaseApkAsset
import org.fetchbird.android.engine.SocialTaskOptions
import org.fetchbird.android.engine.SocialUrlClassifier
import org.fetchbird.android.engine.TorrentUrlClassifier
import org.fetchbird.android.network.ProxyConfig
import org.fetchbird.android.storage.ArchiveInspector
import org.fetchbird.android.storage.saf.SafManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Proxy

class NewFeaturesUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun safCategorizationMapsExtensionsAndMimesCorrectly() {
        assertEquals("Video", SafManager.resolveCategorySubfolder("clip.mp4", null))
        assertEquals("Audio", SafManager.resolveCategorySubfolder("song.m4a", null))
        assertEquals("APKs", SafManager.resolveCategorySubfolder("FetchBird-0.1.5.apk", null))
        assertEquals("Archives", SafManager.resolveCategorySubfolder("bundle.zip", null))
        assertEquals("Documents", SafManager.resolveCategorySubfolder("manual.pdf", null))
        assertEquals("Images", SafManager.resolveCategorySubfolder("cover.webp", null))
        assertEquals("Other", SafManager.resolveCategorySubfolder("blob.dat", "application/octet-stream"))
        assertEquals("Sub/Dir", SafManager.sanitizeRelativeSubfolder("/../Sub\\Dir/"))
    }

    @Test
    fun proxyConfigBuildsJavaProxyUrlAndAuthHeader() {
        val disabled = ProxyConfig(enabled = false, host = "127.0.0.1", port = 8080)
        assertEquals(Proxy.NO_PROXY, disabled.toJavaProxy())
        assertNull(disabled.toProxyUrl())
        assertEquals("Off", disabled.summaryLabel())

        val httpWithAuth = ProxyConfig(
            enabled = true,
            type = ProxyConfig.TYPE_HTTP,
            host = "10.0.0.2",
            port = 3128,
            username = "alice",
            password = "secret"
        )
        assertEquals(Proxy.Type.HTTP, httpWithAuth.toJavaProxy().type())
        assertEquals("http://alice:secret@10.0.0.2:3128", httpWithAuth.toProxyUrl())
        assertNotNull(httpWithAuth.toBasicProxyAuthHeader())
        assertEquals("HTTP · 10.0.0.2:3128", httpWithAuth.summaryLabel())

        val socks = ProxyConfig(enabled = true, type = ProxyConfig.TYPE_SOCKS5, host = "127.0.0.1", port = 1080)
        assertEquals(Proxy.Type.SOCKS, socks.toJavaProxy().type())
        assertEquals("socks5://127.0.0.1:1080", socks.toProxyUrl())
        assertNull(socks.toBasicProxyAuthHeader())
    }

    @Test
    fun torrentClassifierDetectsMagnetNamesAndParsesAria2cStatus() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Ubuntu+24.04+Desktop.iso&tr=https://tracker.example"
        assertTrue(TorrentUrlClassifier.isMagnetUri(magnet))
        assertTrue(TorrentUrlClassifier.isTorrentTask(magnet, null, null))
        assertEquals("Ubuntu 24.04 Desktop.iso", TorrentUrlClassifier.extractDisplayNameFromMagnet(magnet))
        assertEquals(magnet, FormatUtils.extractFirstDownloadableUrl("Get this: $magnet now"))

        val fallbackMagnet = "magnet:?xt=urn:btih:ABCDEF0123456789"
        assertEquals("torrent_abcdef012345", TorrentUrlClassifier.extractDisplayNameFromMagnet(fallbackMagnet))
        assertTrue(TorrentUrlClassifier.isTorrentUrl("https://releases.ubuntu.com/24.04/ubuntu.torrent?mirror=1"))

        val parsed = TorrentUrlClassifier.parseAria2cStatusLine(
            "[#2089b0 12.5MiB/100.0MiB(12%) CN:14 SD:3 DL:4.2MiB ETA:21s]"
        )
        assertNotNull(parsed)
        assertEquals(12, parsed!!.percent)
        assertEquals(14, parsed.connections)
        assertEquals(21L, parsed.etaSeconds)
        assertTrue((parsed.speedBps ?: 0L) > 4_000_000L)
        assertTrue((parsed.totalBytes ?: 0L) >= 100L * 1024L * 1024L)
    }

    @Test
    fun socialClassifierHandlesPlaylistsTrimsAndTaskOptions() {
        assertTrue(SocialUrlClassifier.isPlaylistOrChannelUrl("https://www.youtube.com/playlist?list=PL123"))
        assertTrue(SocialUrlClassifier.hasExplicitPlaylistPath("https://www.youtube.com/@mkbhd"))
        assertTrue(SocialUrlClassifier.isPlaylistOrChannelUrl("https://www.youtube.com/watch?v=abc&list=PL123"))
        assertFalse(SocialUrlClassifier.hasExplicitPlaylistPath("https://www.youtube.com/watch?v=abc&list=PL123"))

        assertEquals("00:45", SocialUrlClassifier.normalizeTimestamp("45"))
        assertEquals("01:30", SocialUrlClassifier.normalizeTimestamp("1:30"))
        assertEquals("1:05:09", SocialUrlClassifier.normalizeTimestamp("1:05:09"))
        assertNull(SocialUrlClassifier.normalizeTimestamp("01:99"))
        assertEquals("*00:10-01:45", SocialUrlClassifier.buildDownloadSectionArg("10", "1:45"))
        assertNull(SocialUrlClassifier.buildDownloadSectionArg("", ""))

        val plainRef = SocialUrlClassifier.encodeTaskOptions(SocialTaskOptions(formatId = "1080p"))
        assertEquals("social_fmt:1080p", plainRef)

        val richRef = SocialUrlClassifier.encodeTaskOptions(
            SocialTaskOptions(formatId = "720p", clipStart = "00:15", clipEnd = "02:30", subfolder = "Mix Tape")
        )
        val decoded = SocialUrlClassifier.decodeTaskOptions(richRef)
        assertEquals("720p", decoded.formatId)
        assertEquals("00:15", decoded.clipStart)
        assertEquals("02:30", decoded.clipEnd)
        assertEquals("Mix Tape", decoded.subfolder)
        assertEquals("720p", SocialUrlClassifier.resolveFormatOption(richRef).id)

        val plJson = """
            {
              "title": "Sample Mix",
              "uploader": "Creator",
              "entries": [
                {"id": "vid1", "title": "First Track", "url": "vid1", "duration": 185},
                {"id": "vid2", "title": "[Private video]", "url": "vid2"},
                {"id": "vid3", "title": "Second Track", "webpage_url": "https://www.youtube.com/watch?v=vid3", "duration": 240}
              ]
            }
        """.trimIndent()
        val parsedPl = SocialUrlClassifier.parsePlaylistJson(plJson, "https://www.youtube.com/playlist?list=PL123")
        assertEquals("Sample Mix", parsedPl.title)
        assertEquals(2, parsedPl.entries.size)
        assertEquals("https://www.youtube.com/watch?v=vid1", parsedPl.entries[0].url)
        assertEquals("https://www.youtube.com/watch?v=vid3", parsedPl.entries[1].url)
    }

    @Test
    fun cookieExportFormatsValidNetscapeFile() {
        val lines = CookieExportManager.parseCookieHeaderToNetscapeLines(
            host = "https://www.youtube.com",
            cookieHeader = "SID=abc123; HSID=def=456; SID=duplicate",
            expiresEpochSec = 1900000000L
        )
        assertEquals(2, lines.size)
        val txt = CookieExportManager.formatNetscapeCookies(lines)
        assertTrue(txt.startsWith("# Netscape HTTP Cookie File"))
        assertTrue(txt.contains(".youtube.com\tTRUE\t/\tTRUE\t1900000000\tSID\tabc123"))
        assertTrue(txt.contains(".youtube.com\tTRUE\t/\tTRUE\t1900000000\tHSID\tdef=456"))
    }

    @Test
    fun archiveInspectorBlocksZipSlipAndAllowsSafeEntries() {
        val root = tempFolder.newFolder("extract")
        val safe = ArchiveInspector.resolveSafeExtractPath(root, "docs/readme.txt")
        assertNotNull(safe)
        assertEquals(File(root, "docs/readme.txt").canonicalPath, safe!!.canonicalPath)

        assertNull(ArchiveInspector.resolveSafeExtractPath(root, "../../etc/passwd"))
        assertNull(ArchiveInspector.resolveSafeExtractPath(root, "/absolute/path.txt"))
        assertNull(ArchiveInspector.resolveSafeExtractPath(root, "sub/../../escape.txt"))
        assertTrue(ArchiveInspector.isInspectableArchive("bundle.ZIP"))
        assertFalse(ArchiveInspector.isInspectableArchive("video.mp4"))
    }

    @Test
    fun appUpdateCheckerComparesVersionsAndParsesSha256() {
        assertTrue(AppUpdateChecker.compareSemVer("0.1.4", "0.1.5") < 0)
        assertTrue(AppUpdateChecker.compareSemVer("0.1.5", "v0.1.5") == 0)
        assertTrue(AppUpdateChecker.compareSemVer("0.2.0", "0.1.9") > 0)
        assertTrue(AppUpdateChecker.compareSemVer("0.1.5-alpha", "0.1.5") < 0)

        val body = "Release notes\nSHA-256: `2AD88E369047F065AB465A451CBB4B4D83C3293A43E19CF1E4C8FBCEB68684F0`"
        assertEquals(
            "2ad88e369047f065ab465a451cbb4b4d83c3293a43e19cf1e4c8fbceb68684f0",
            AppUpdateChecker.extractSha256FromText(body)
        )

        val multiAbiBody = """
            - `FetchBird-v0.1.6-arm64-v8a.apk` (`66000000` bytes) · SHA-256: `1111111111111111111111111111111111111111111111111111111111111111`
            - `FetchBird-v0.1.6-x86_64.apk` (`69000000` bytes) · SHA-256: `2222222222222222222222222222222222222222222222222222222222222222`
        """.trimIndent()
        assertEquals(
            "1111111111111111111111111111111111111111111111111111111111111111",
            AppUpdateChecker.extractSha256FromText(multiAbiBody, "FetchBird-v0.1.6-arm64-v8a.apk")
        )
        assertEquals(
            "2222222222222222222222222222222222222222222222222222222222222222",
            AppUpdateChecker.extractSha256FromText(multiAbiBody, "FetchBird-v0.1.6-x86_64.apk")
        )

        val assets = listOf(
            ReleaseApkAsset("FetchBird-v0.1.6-x86_64.apk", "https://example.com/x86_64.apk", 69_000_000L),
            ReleaseApkAsset("FetchBird-v0.1.6-arm64-v8a.apk", "https://example.com/arm64.apk", 66_000_000L)
        )
        assertEquals(
            "FetchBird-v0.1.6-arm64-v8a.apk",
            AppUpdateChecker.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name
        )
        assertEquals(
            "FetchBird-v0.1.6-x86_64.apk",
            AppUpdateChecker.selectBestApkAsset(assets, listOf("x86_64"))?.name
        )
    }

    @Test
    fun backupRoundtripPreservesConfigAndStripsSecrets() {
        val originalSettings = AppSettingsState(
            autoCategorizeByType = true,
            autoExtractArchives = true,
            autoGenerateSha256Manifest = false,
            embedMediaMetadata = false,
            embedSubtitles = true,
            sponsorBlockEnabled = true,
            proxyConfig = ProxyConfig(
                enabled = true,
                type = ProxyConfig.TYPE_SOCKS5,
                host = "127.0.0.1",
                port = 10808,
                username = "u",
                password = "top-secret-password"
            )
        )
        val headers = listOf(
            CustomHeaderEntry("h1", "example.com", "X-Custom", "value1", isSecret = false),
            CustomHeaderEntry("h2", "api.example.com", "Authorization", "Bearer secret-tok", isSecret = true)
        )
        val downloads = listOf(
            DownloadEntity(
                id = "dl1",
                sourceUrl = "https://example.com/file.zip",
                displayName = "file.zip",
                state = "COMPLETED",
                expectedBytes = 1024L,
                downloadedBytes = 1024L,
                stagingKey = "dl1.fbstaging",
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )

        val json = BackupManager.exportBackupJson(originalSettings, downloads, headers, exportedAt = 5000L)
        assertFalse(json.contains("top-secret-password"))
        assertFalse(json.contains("secret-tok"))

        val parsed = BackupManager.parseBackupJson(json, AppSettingsState()).getOrThrow()
        assertTrue(parsed.settings.autoCategorizeByType)
        assertTrue(parsed.settings.autoExtractArchives)
        assertFalse(parsed.settings.autoGenerateSha256Manifest)
        assertTrue(parsed.settings.embedSubtitles)
        assertTrue(parsed.settings.sponsorBlockEnabled)
        assertEquals(ProxyConfig.TYPE_SOCKS5, parsed.settings.proxyConfig.normalizedType)
        assertEquals(10808, parsed.settings.proxyConfig.port)
        assertEquals(1, parsed.customHeaders.size)
        assertEquals(1, parsed.downloads.size)
        assertEquals("file.zip", parsed.downloads.first().displayName)
    }
}
