package org.fetchbird.android

import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.SocialRawFormat
import org.fetchbird.android.engine.SocialUrlClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialMediaExtractorTest {

    @Test
    fun `extracts first http url from social share captions`() {
        val ytShare = "Check out this video https://youtu.be/GS8AqRQ9RZ8!"
        val igShare = "Reel by creator\nhttps://www.instagram.com/reel/ABC123xyz/?igsh=123"
        val fbShare = "https://fb.watch/abcd1234/"
        assertEquals("https://youtu.be/GS8AqRQ9RZ8", FormatUtils.extractFirstHttpUrl(ytShare))
        assertEquals("https://www.instagram.com/reel/ABC123xyz/?igsh=123", FormatUtils.extractFirstHttpUrl(igShare))
        assertEquals("https://fb.watch/abcd1234/", FormatUtils.extractFirstHttpUrl(fbShare))
    }

    @Test
    fun `detects supported social media platforms and rejects direct binary hosts`() {
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://youtu.be/GS8AqRQ9RZ8"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://www.facebook.com/reel/123456"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://fb.watch/xyz987/"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://www.instagram.com/reel/C1234/"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://vm.tiktok.com/ZM8abc/"))
        assertTrue(SocialUrlClassifier.isSocialMediaUrl("https://x.com/user/status/123456"))
        assertFalse(SocialUrlClassifier.isSocialMediaUrl("https://proof.ovh.net/files/10Mb.dat"))

        assertEquals("YouTube", SocialUrlClassifier.detectPlatformLabel("https://youtu.be/abc"))
        assertEquals("Facebook", SocialUrlClassifier.detectPlatformLabel("https://fb.watch/xyz"))
        assertEquals("Instagram", SocialUrlClassifier.detectPlatformLabel("https://www.instagram.com/reel/xyz"))
        assertEquals("TikTok", SocialUrlClassifier.detectPlatformLabel("https://vm.tiktok.com/abc"))
    }

    @Test
    fun `estimates combined video and audio sizes across quality presets`() {
        val raw = listOf(
            SocialRawFormat(height = 1080, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 20_000_000L),
            SocialRawFormat(height = 720, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 10_000_000L),
            SocialRawFormat(height = 0, ext = "m4a", hasVideo = false, hasAudio = true, fileSizeBytes = 2_500_000L)
        )
        val options = SocialUrlClassifier.buildFormatOptions(raw, durationSeconds = 100L)
        assertEquals(22_500_000L, options.first { it.id == "best_hd" }.approxSizeBytes)
        assertEquals(22_500_000L, options.first { it.id == "1080p" }.approxSizeBytes)
        assertEquals(12_500_000L, options.first { it.id == "720p" }.approxSizeBytes)
        assertEquals(2_500_000L, options.first { it.id == "audio_m4a" }.approxSizeBytes)
        assertEquals(4_000_000L, options.first { it.id == "audio_mp3_320" }.approxSizeBytes)
        assertEquals("mp3", SocialUrlClassifier.resolveFormatOption(SocialUrlClassifier.encodeCredentialRef("audio_mp3_320")).audioFormatArg)
        assertEquals("1080p", SocialUrlClassifier.resolveFormatOption(SocialUrlClassifier.encodeCredentialRef("1080p")).id)
    }

    @Test
    fun `detects youtube hosts and retryable extractor errors`() {
        assertTrue(SocialUrlClassifier.isYouTubeUrl("https://youtu.be/GS8AqRQ9RZ8"))
        assertTrue(SocialUrlClassifier.isYouTubeUrl("https://m.youtube.com/watch?v=GS8AqRQ9RZ8"))
        assertFalse(SocialUrlClassifier.isYouTubeUrl("https://www.instagram.com/reel/C1234/"))

        assertTrue(SocialUrlClassifier.isRetryableExtractorError("ERROR: unable to download video data: HTTP Error 403: Forbidden"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("Failed to decrypt nsig"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("HTTP Error 429: Too Many Requests"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("Read timed out"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("empty media response"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("Sign in to confirm you're not a bot"))
        assertTrue(SocialUrlClassifier.isRetryableExtractorError("aria2c exited with code 22"))
        assertFalse(SocialUrlClassifier.isRetryableExtractorError("Video unavailable"))
    }

    @Test
    fun `normalizes social urls and preserves youtube query and instagram share links`() {
        assertEquals(
            "https://www.instagram.com/reel/ABC123xyz/",
            SocialUrlClassifier.normalizeSocialUrl("https://www.instagram.com/reel/ABC123xyz/?igsh=xyz&utm_source=ig_web")
        )
        assertEquals(
            "https://www.instagram.com/share/reel/ABC123?igsh=keepme",
            SocialUrlClassifier.normalizeSocialUrl("https://www.instagram.com/share/reel/ABC123?igsh=keepme")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42",
            SocialUrlClassifier.normalizeSocialUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracking&t=42")
        )
        assertTrue(SocialUrlClassifier.isInstagramUrl("https://www.instagram.com/reel/xyz"))
        assertTrue(SocialUrlClassifier.isInstagramUrl("https://instagr.am/p/xyz"))
        assertFalse(SocialUrlClassifier.isInstagramUrl("https://youtu.be/xyz"))
    }

    @Test
    fun `parses yt-dlp download speed lines and ignores ffmpeg merger lines`() {
        assertEquals(
            (2.5 * 1024 * 1024).toLong(),
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[download]  12.3% of  100.00MiB at    2.50MiB/s ETA 00:35")
        )
        assertEquals(
            (512.0 * 1024).toLong(),
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[download]   1.0% of ~ 50.00MiB at  512.00KiB/s ETA 01:40 (frag 1/20)")
        )
        assertEquals(
            2_000_000L,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[download] 100% of 20.00MB in 00:10 at 2.00MB/s")
        )
        assertEquals(
            null,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[download]  10.0% of  100.00MiB at Unknown speed ETA Unknown")
        )
        assertEquals(
            null,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[Merger] Merging formats into \"payload.mp4\"")
        )
        assertEquals(
            null,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[ExtractAudio] Destination: payload.mp3 at 65.00MiB/s")
        )
        assertEquals(
            null,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[ffmpeg] Writing file at 90.00MB/s")
        )
    }

    @Test
    fun `smooths download speed so transient burst does not spike to 65 MBs`() {
        val baseline = 2_000_000L
        var current = SocialUrlClassifier.smoothSpeedBps(0L, baseline)
        assertEquals(baseline, current)
        current = SocialUrlClassifier.smoothSpeedBps(current, 2_100_000L)
        assertTrue(current in 1_900_000L..2_150_000L)
        val afterOneBurst = SocialUrlClassifier.smoothSpeedBps(current, 65_000_000L)
        assertTrue("Expected smoothed burst far below 65MB/s, got $afterOneBurst", afterOneBurst < 26_000_000L)
        assertEquals(0L, SocialUrlClassifier.smoothSpeedBps(current, 0L))
    }

    @Test
    fun `parses aria2c multi-connection speed lines and guards progress filter`() {
        assertTrue(SocialUrlClassifier.isTransferProgressLine("[download]  12.3% of 100MiB at 2.50MiB/s ETA 00:35"))
        assertTrue(SocialUrlClassifier.isTransferProgressLine("[#1a2b3c 12MiB/100MiB(12%) CN:16 DL:14.2MiB ETA:6s]"))
        assertFalse(SocialUrlClassifier.isTransferProgressLine("[Merger] Merging formats into \"payload.mp4\""))
        assertFalse(SocialUrlClassifier.isTransferProgressLine("[ffmpeg] Writing file at 90.00MB/s"))
        assertFalse(SocialUrlClassifier.isTransferProgressLine("[info] 12345: Downloading 1 format(s)"))

        assertEquals(
            (14.2 * 1024 * 1024).toLong(),
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[#1a2b3c 12MiB/100MiB(12%) CN:16 DL:14.2MiB ETA:6s]")
        )
        assertEquals(
            (850.0 * 1024).toLong(),
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[#a1b2c3 4MiB/20MiB(20%) CN:8 DL:850KiB/s ETA:18s]")
        )
        assertEquals(
            null,
            SocialUrlClassifier.parseYtDlpSpeedBytesPerSec("[#a1b2c3 0B/20MiB(0%) CN:1 DL:0B]")
        )
    }

    @Test
    fun `parses real total bytes and eta from yt-dlp and aria2c lines`() {
        assertEquals(
            (336.9 * 1024 * 1024).toLong(),
            SocialUrlClassifier.parseTotalBytesFromProgressLine("[download]  12.3% of ~ 336.9MiB at 10.0MiB/s ETA 00:30")
        )
        assertEquals(
            (336.9 * 1024 * 1024).toLong(),
            SocialUrlClassifier.parseTotalBytesFromProgressLine("[#1a2b3c 12MiB/336.9MiB(3%) CN:16 DL:14.2MiB ETA:23s]")
        )
        assertEquals(30L, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[download]  12.3% of 100MiB at 2.5MiB/s ETA 00:30"))
        assertEquals(3725L, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[download]  1.0% of 1GiB at 100KiB/s ETA 1:02:05"))
        assertEquals(3723L, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[#1a2b3c 1MiB/20MiB(5%) CN:8 DL:1MiB ETA:1h2m3s]"))
        assertEquals(45L, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[#1a2b3c 1MiB/20MiB(5%) CN:8 DL:1MiB ETA:45s]"))
        assertEquals(null, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[#1a2b3c 20MiB/20MiB(100%) CN:1 DL:1MiB ETA:0s]"))
        assertEquals(null, SocialUrlClassifier.parseTotalBytesFromProgressLine("[Merger] Merging formats into \"payload.mp4\""))
        assertEquals(null, SocialUrlClassifier.parseEtaSecondsFromProgressLine("[ffmpeg] Writing file at 90.00MB/s ETA 00:05"))
    }

    @Test
    fun `prefers mp4 exact file size over inflated non-mp4 bitrate estimates`() {
        val raw = listOf(
            SocialRawFormat(height = 1080, ext = "webm", hasVideo = true, hasAudio = false, fileSizeBytes = null, tbrKbps = 12_000),
            SocialRawFormat(height = 1080, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 25_000_000L, tbrKbps = 2_000),
            SocialRawFormat(height = 0, ext = "opus", hasVideo = false, hasAudio = true, fileSizeBytes = 8_000_000L, abrKbps = 160),
            SocialRawFormat(height = 0, ext = "m4a", hasVideo = false, hasAudio = true, fileSizeBytes = 3_000_000L, abrKbps = 128)
        )
        val options = SocialUrlClassifier.buildFormatOptions(raw, durationSeconds = 1000L)
        assertEquals(28_000_000L, options.first { it.id == "1080p" }.approxSizeBytes)
        assertEquals(3_000_000L, options.first { it.id == "audio_m4a" }.approxSizeBytes)
    }

    @Test
    fun `assigns maxFps per video resolution tier and leaves audio fps null`() {
        val raw = listOf(
            SocialRawFormat(height = 2160, ext = "webm", hasVideo = true, hasAudio = false, fileSizeBytes = 120_000_000L, fps = 60),
            SocialRawFormat(height = 1080, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 40_000_000L, fps = 60),
            SocialRawFormat(height = 720, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 20_000_000L, fps = 60),
            SocialRawFormat(height = 480, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 10_000_000L, fps = 30),
            SocialRawFormat(height = 360, ext = "mp4", hasVideo = true, hasAudio = false, fileSizeBytes = 6_000_000L, fps = 30),
            SocialRawFormat(height = 0, ext = "m4a", hasVideo = false, hasAudio = true, fileSizeBytes = 2_000_000L, abrKbps = 128)
        )
        val options = SocialUrlClassifier.buildFormatOptions(raw, durationSeconds = 120L)
        assertEquals(60, options.first { it.id == "best_hd" }.maxFps)
        assertEquals(60, options.first { it.id == "2160p" }.maxFps)
        assertEquals(60, options.first { it.id == "1080p" }.maxFps)
        assertEquals(60, options.first { it.id == "720p" }.maxFps)
        assertEquals(30, options.first { it.id == "480p" }.maxFps)
        assertEquals(30, options.first { it.id == "360p" }.maxFps)
        assertEquals(null, options.first { it.id == "audio_m4a" }.maxFps)
        assertEquals(null, options.first { it.id == "audio_mp3_320" }.maxFps)
    }

    @Test
    fun `extracts youtube video ids from watch short shorts live embed and rejects playlist only urls`() {
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://www.youtube.com/watch?v=LXb3EKWsInQ&feature=share"))
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://youtu.be/LXb3EKWsInQ?si=abc"))
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://youtube.com/shorts/LXb3EKWsInQ"))
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://m.youtube.com/live/LXb3EKWsInQ"))
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://www.youtube-nocookie.com/embed/LXb3EKWsInQ"))
        assertEquals("LXb3EKWsInQ", SocialUrlClassifier.extractYouTubeVideoId("https://www.youtube.com/watch?v=LXb3EKWsInQ&list=PL12345 | extra text"))
        assertEquals(null, SocialUrlClassifier.extractYouTubeVideoId("https://www.youtube.com/playlist?list=PL1234567890"))
        assertEquals(null, SocialUrlClassifier.extractYouTubeVideoId("https://vimeo.com/123456"))
    }

    @Test
    fun `builds bounded aria2c connection arguments matching user worker count`() {
        assertEquals("aria2c:-x 8 -s 8 -k 1M", SocialUrlClassifier.buildAria2cDownloaderArgs(8))
        assertEquals("aria2c:-x 1 -s 1 -k 1M", SocialUrlClassifier.buildAria2cDownloaderArgs(0))
        assertEquals("aria2c:-x 16 -s 16 -k 1M", SocialUrlClassifier.buildAria2cDownloaderArgs(32))
    }

    @Test
    fun `extracts youtube playlist ids parses duration strings and detects explicit playlist urls`() {
        assertEquals(
            "PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj",
            SocialUrlClassifier.extractYouTubePlaylistId("https://youtube.com/playlist?list=PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj&si=abc123")
        )
        assertEquals(
            "PL12345_abc-XYZ",
            SocialUrlClassifier.extractYouTubePlaylistId("https://music.youtube.com/playlist?list=PL12345_abc-XYZ")
        )
        assertEquals(
            "PL987654321",
            SocialUrlClassifier.extractYouTubePlaylistId("https://m.youtube.com/watch?v=LXb3EKWsInQ&list=PL987654321&index=2")
        )
        assertEquals(null, SocialUrlClassifier.extractYouTubePlaylistId("https://youtu.be/LXb3EKWsInQ"))
        assertEquals(null, SocialUrlClassifier.extractYouTubePlaylistId("https://vimeo.com/showcase/12345"))

        assertEquals(253L, SocialUrlClassifier.parseDurationTextToSeconds("4:13"))
        assertEquals(3725L, SocialUrlClassifier.parseDurationTextToSeconds("1:02:05"))
        assertEquals(45L, SocialUrlClassifier.parseDurationTextToSeconds("0:45"))
        assertEquals(null, SocialUrlClassifier.parseDurationTextToSeconds("LIVE"))
        assertEquals(null, SocialUrlClassifier.parseDurationTextToSeconds(null))

        assertTrue(SocialUrlClassifier.hasExplicitPlaylistPath("https://youtube.com/playlist?list=PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj&si=abc"))
        assertTrue(SocialUrlClassifier.hasExplicitPlaylistPath("Check this list https://m.youtube.com/playlist?list=PL123456!"))
        assertFalse(SocialUrlClassifier.hasExplicitPlaylistPath("https://www.youtube.com/watch?v=LXb3EKWsInQ&list=PL123456"))
    }
}
