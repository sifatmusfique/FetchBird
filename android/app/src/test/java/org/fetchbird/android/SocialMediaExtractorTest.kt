package org.fetchbird.android

import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.DirectStreamCheckpoint
import org.fetchbird.android.engine.SocialRawFormat
import org.fetchbird.android.engine.SocialUrlClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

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

    @Test
    fun `parses innertube direct stream urls and selects direct plans cleanly`() {
        val rawInnerTube = """
            {
              "playabilityStatus": {"status": "OK"},
              "videoDetails": {"videoId": "dQw4w9WgXcQ", "title": "Sample Clip", "author": "Tester", "lengthSeconds": "100"},
              "streamingData": {
                "formats": [
                  {"height": 360, "mimeType": "video/mp4; codecs=\"avc1\"", "contentLength": "8000000", "fps": 30, "url": "https://cdn.example.com/360_muxed.mp4"}
                ],
                "adaptiveFormats": [
                  {"height": 720, "mimeType": "video/mp4; codecs=\"avc1\"", "contentLength": "18000000", "fps": 60, "url": "https://cdn.example.com/720_v.mp4"},
                  {"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "contentLength": "4000000", "averageBitrate": 128000, "url": "https://cdn.example.com/a.m4a"}
                ]
              }
            }
        """.trimIndent()

        val parsed = SocialUrlClassifier.parseInnerTubePlayerJson(rawInnerTube, userAgent = "TestAgent/1.0")
        assertTrue(parsed != null)
        assertEquals("https://cdn.example.com/720_v.mp4", parsed!!.formats.first { it.height == 720 }.directUrl)
        assertEquals("TestAgent/1.0", parsed.formats.first { it.height == 720 }.httpHeaders["User-Agent"])

        val plan720 = SocialUrlClassifier.selectDirectStreams(parsed.formats, SocialUrlClassifier.resolveFormatOption("720p"))
        assertEquals("https://cdn.example.com/720_v.mp4", plan720?.video?.directUrl)
        assertEquals("https://cdn.example.com/a.m4a", plan720?.audio?.directUrl)
        assertEquals("mp4", plan720?.outputExt)

        val planM4a = SocialUrlClassifier.selectDirectStreams(parsed.formats, SocialUrlClassifier.resolveFormatOption("audio_m4a"))
        assertEquals(null, planM4a?.video)
        assertEquals("https://cdn.example.com/a.m4a", planM4a?.audio?.directUrl)
        assertEquals("m4a", planM4a?.outputExt)

        val planMp3 = SocialUrlClassifier.selectDirectStreams(parsed.formats, SocialUrlClassifier.resolveFormatOption("audio_mp3_320"))
        assertEquals(null, planMp3?.video)
        assertEquals("mp3", planMp3?.outputExt)

        val igProgressive = listOf(
            SocialRawFormat(height = 1080, ext = "mp4", hasVideo = true, hasAudio = true, fileSizeBytes = 12_000_000L, directUrl = "https://ig.example.com/reel.mp4")
        )
        val planIg = SocialUrlClassifier.selectDirectStreams(igProgressive, SocialUrlClassifier.resolveFormatOption("best_hd"))
        assertEquals("https://ig.example.com/reel.mp4", planIg?.video?.directUrl)
        assertEquals(null, planIg?.audio)
        assertEquals("mp4", planIg?.outputExt)
    }

    @Test
    fun `parses downloaded bytes and keeps multi-stream progress strictly monotonic`() {
        assertEquals(
            (14.3 * 1024 * 1024).toLong(),
            SocialUrlClassifier.parseDownloadedBytesFromProgressLine("[#1a2b3c 14.3MiB/18.6MiB(76%) CN:8 DL:7.3MiB ETA:0s]")
        )
        assertEquals(
            12_300_000L,
            SocialUrlClassifier.parseDownloadedBytesFromProgressLine("[download]  12.3% of  100.00MB at  5.00MB/s ETA 00:18")
        )

        val tracker = SocialUrlClassifier.SocialProgressTracker(initialExpectedTotal = 28_500_000L)
        val pcts = mutableListOf<Int>()
        fun record(sample: Pair<Long, Long?>) {
            val tot = sample.second ?: return
            pcts += ((sample.first.toDouble() / tot.toDouble()) * 100.0).toInt()
        }

        // Stream 1 (video ~18.6MB) progresses cleanly against 28.5MB estimate
        record(tracker.sample(14_300_000L, 18_600_000L, diskCompleted = 0L, diskActivePart = 14_300_000L))
        record(tracker.sample(18_400_000L, 18_600_000L, diskCompleted = 18_400_000L, diskActivePart = 0L))

        // Stream 2 (audio ~14.2MB) starts, raising combined total above initial estimate -> % must NOT drop
        tracker.onNewStreamDestination()
        record(tracker.sample(100_000L, 14_200_000L, diskCompleted = 18_400_000L, diskActivePart = 100_000L))
        record(tracker.sample(10_000_000L, 14_200_000L, diskCompleted = 18_400_000L, diskActivePart = 10_000_000L))

        // Muxing phase freezes cleanly at 99%
        tracker.onPostProcessingStarted()
        val post = tracker.sample(null, null, diskCompleted = 32_600_000L, diskActivePart = 0L)
        record(post)

        for (i in 1 until pcts.size) {
            assertTrue("Expected monotonic progress, got $pcts", pcts[i] >= pcts[i - 1])
        }
        assertEquals(99, pcts.last())
    }

    @Test
    fun `computeWindowSpeedBps stays stable across quiet ticks and drops on full stall`() {
        val burstThenQuiet = listOf(
            0L to 0L,
            350L to 2_000_000L,
            700L to 2_000_000L,
            1_050L to 2_000_000L
        )
        val steadySpeed = SocialUrlClassifier.computeWindowSpeedBps(burstThenQuiet, previousSmoothed = 1_500_000L)
        assertTrue("Quiet boundary ticks inside window should not snap speed to 0, got $steadySpeed", steadySpeed > 1_000_000L)

        // Sudden huge burst should be damped by EMA rather than jumping 1:1
        val spikeSamples = listOf(
            0L to 0L,
            1_000L to 10_000_000L
        )
        val damped = SocialUrlClassifier.computeWindowSpeedBps(spikeSamples, previousSmoothed = 2_000_000L)
        assertEquals(4_400_000L, damped)

        // Full 2+ second stall with zero delta across the whole window resets cleanly to 0
        val stalledSamples = listOf(
            1_000L to 5_000_000L,
            3_100L to 5_000_000L
        )
        assertEquals(0L, SocialUrlClassifier.computeWindowSpeedBps(stalledSamples, previousSmoothed = 2_000_000L))
    }

    @Test
    fun `DirectStreamCheckpoint parallel roundtrip and resume validation work accurately`() {
        val tempDir = Files.createTempDirectory("fb_ckpt_par").toFile()
        try {
            val totalSize = 10_000_000L
            val target = File(tempDir, "direct_video.mp4")
            RandomAccessFile(target, "rw").use { it.setLength(totalSize) }
            val stateFile = DirectStreamCheckpoint.stateFileFor(target)

            val ckpt = DirectStreamCheckpoint.createParallel(
                totalSize = totalSize,
                firstChunkSize = 1_048_576L,
                chunkSize = 4_194_304L
            )
            // Chunk layout: [0..1_048_575], [1_048_576..5_242_879], [5_242_880..9_437_183], [9_437_184..9_999_999]
            assertEquals(4, ckpt.cursors.size)
            assertEquals(0L, ckpt.committedBytes())
            assertFalse(ckpt.isComplete())

            // Complete chunk 0 and partially write chunks 1 & 2
            ckpt.cursors[0] = 1_048_576L
            ckpt.cursors[1] = 2_048_576L // +1,000,000 into chunk 1
            ckpt.cursors[2] = 6_242_880L // +1,000,000 into chunk 2
            ckpt.save(stateFile)

            val loaded = DirectStreamCheckpoint.load(stateFile)
            assertNotNull(loaded)
            loaded!!
            assertEquals(3_048_576L, loaded.committedBytes())
            assertEquals(listOf(1, 2, 3), loaded.incompleteChunkIndices())
            assertFalse(loaded.isComplete())
            assertTrue(loaded.canResumeWith(target, totalSize))
            assertTrue(loaded.canResumeWith(target, null))
            assertFalse(loaded.canResumeWith(target, totalSize + 1024L))

            val truncated = File(tempDir, "truncated.mp4").apply { writeBytes(ByteArray(128)) }
            assertFalse(loaded.canResumeWith(truncated, totalSize))

            // Complete remaining chunks
            loaded.cursors[1] = loaded.chunkEnd(1) + 1L
            loaded.cursors[2] = loaded.chunkEnd(2) + 1L
            loaded.cursors[3] = loaded.chunkEnd(3) + 1L
            assertEquals(totalSize, loaded.committedBytes())
            assertTrue(loaded.incompleteChunkIndices().isEmpty())
            assertTrue(loaded.isComplete())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `DirectStreamCheckpoint sequential roundtrip and canResumeWith validate cleanly`() {
        val tempDir = Files.createTempDirectory("fb_ckpt_seq").toFile()
        try {
            val totalSize = 512_000L
            val target = File(tempDir, "direct_audio.m4a")
            target.writeBytes(ByteArray(200_000))
            val stateFile = DirectStreamCheckpoint.stateFileFor(target)

            val seq = DirectStreamCheckpoint.createSequential(totalSize = totalSize, initialOffset = 200_000L)
            seq.save(stateFile)

            val loaded = DirectStreamCheckpoint.load(stateFile)
            assertNotNull(loaded)
            loaded!!
            assertTrue(loaded.isSequential)
            assertEquals(200_000L, loaded.committedBytes())
            assertFalse(loaded.isComplete())
            assertTrue(loaded.canResumeWith(target, totalSize))
            assertFalse(loaded.canResumeWith(target, 600_000L))

            target.writeBytes(ByteArray(100_000))
            assertFalse(loaded.canResumeWith(target, totalSize))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `validates direct chunk status codes rate limit backoff and youtube aria2c guard`() {
        assertTrue(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(401))
        assertTrue(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(403))
        assertTrue(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(410))
        assertFalse(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(206))
        assertFalse(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(429))
        assertFalse(SocialUrlClassifier.isDirectChunkAuthOrExpiryCode(500))

        assertTrue(SocialUrlClassifier.isDirectChunkRateLimitCode(429))
        assertTrue(SocialUrlClassifier.isDirectChunkRateLimitCode(503))
        assertFalse(SocialUrlClassifier.isDirectChunkRateLimitCode(403))
        assertFalse(SocialUrlClassifier.isDirectChunkRateLimitCode(200))

        assertTrue(SocialUrlClassifier.isValidDirectChunkResponseCode(206, 1_048_576L, 5_242_879L, 10_000_000L))
        assertTrue(SocialUrlClassifier.isValidDirectChunkResponseCode(200, 0L, 9_999_999L, 10_000_000L))
        assertFalse(SocialUrlClassifier.isValidDirectChunkResponseCode(200, 1_048_576L, 5_242_879L, 10_000_000L))
        assertFalse(SocialUrlClassifier.isValidDirectChunkResponseCode(200, 0L, 1_048_575L, 10_000_000L))
        assertFalse(SocialUrlClassifier.isValidDirectChunkResponseCode(403, 1_048_576L, 5_242_879L, 10_000_000L))

        assertFalse(SocialUrlClassifier.shouldUseAria2cForFallback(aria2cReady = true, workerCount = 16, hasClipTrim = false, url = "https://youtu.be/m4RzzpXAJwY"))
        assertFalse(SocialUrlClassifier.shouldUseAria2cForFallback(aria2cReady = true, workerCount = 16, hasClipTrim = false, url = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"))
        assertTrue(SocialUrlClassifier.shouldUseAria2cForFallback(aria2cReady = true, workerCount = 8, hasClipTrim = false, url = "https://www.instagram.com/reel/ABC123/"))
        assertFalse(SocialUrlClassifier.shouldUseAria2cForFallback(aria2cReady = true, workerCount = 8, hasClipTrim = true, url = "https://www.instagram.com/reel/ABC123/"))
        assertFalse(SocialUrlClassifier.shouldUseAria2cForFallback(aria2cReady = true, workerCount = 1, hasClipTrim = false, url = "https://www.instagram.com/reel/ABC123/"))

        assertEquals(8, SocialUrlClassifier.computeDirectRateLimitWorkerCap(16))
        assertEquals(4, SocialUrlClassifier.computeDirectRateLimitWorkerCap(8))
        assertEquals(2, SocialUrlClassifier.computeDirectRateLimitWorkerCap(4))
        assertEquals(1, SocialUrlClassifier.computeDirectRateLimitWorkerCap(2))
        assertEquals(1, SocialUrlClassifier.computeDirectRateLimitWorkerCap(1))
    }

    @Test
    fun `SocialProgressTracker never fabricates total size for unknown-size streams`() {
        val tracker = SocialUrlClassifier.SocialProgressTracker(initialExpectedTotal = null)
        val first = tracker.sample(
            parsedDownloaded = null,
            parsedTotal = null,
            diskCompleted = 0L,
            diskActivePart = 30_000_000L
        )
        assertEquals(30_000_000L, first.first)
        assertEquals(null, first.second)

        val second = tracker.sample(
            parsedDownloaded = null,
            parsedTotal = null,
            diskCompleted = 0L,
            diskActivePart = 1_200_000_000L
        )
        assertEquals(1_200_000_000L, second.first)
        assertEquals(null, second.second)

        tracker.onPostProcessingStarted()
        val post = tracker.sample(
            parsedDownloaded = null,
            parsedTotal = null,
            diskCompleted = 1_300_000_000L,
            diskActivePart = 0L
        )
        assertEquals(1_300_000_000L, post.first)
        assertEquals(null, post.second)
    }

    @Test
    fun `SocialProgressTracker does not double count on single stream completion rename or duplicate destination`() {
        val tracker = SocialUrlClassifier.SocialProgressTracker(initialExpectedTotal = null)
        tracker.onNewStreamDestination("/tmp/yt/payload.mkv")
        val inFlight = tracker.sample(
            parsedDownloaded = 1_000_000_000L,
            parsedTotal = 1_200_000_000L,
            diskCompleted = 0L,
            diskActivePart = 1_000_000_000L
        )
        assertEquals(1_000_000_000L, inFlight.first)
        assertEquals(1_200_000_000L, inFlight.second)

        // Duplicate destination line for same path must be ignored
        tracker.onNewStreamDestination("/tmp/yt/payload.mkv")
        // File finishes and renames from .part -> completed file
        val completed = tracker.sample(
            parsedDownloaded = 1_200_000_000L,
            parsedTotal = 1_200_000_000L,
            diskCompleted = 1_200_000_000L,
            diskActivePart = 0L
        )
        assertEquals(1_200_000_000L, completed.second)
        assertEquals((1_200_000_000L * 99L) / 100L, completed.first)
    }

    @Test
    fun `SocialProgressTracker drops stale initial estimate when exceeded without parsedTotal`() {
        val tracker = SocialUrlClassifier.SocialProgressTracker(initialExpectedTotal = 10_000_000L)
        val initial = tracker.sample(
            parsedDownloaded = null,
            parsedTotal = null,
            diskCompleted = 0L,
            diskActivePart = 5_000_000L
        )
        assertEquals(5_000_000L, initial.first)
        assertEquals(10_000_000L, initial.second)

        val exceeded = tracker.sample(
            parsedDownloaded = null,
            parsedTotal = null,
            diskCompleted = 0L,
            diskActivePart = 15_000_000L
        )
        assertEquals(15_000_000L, exceeded.first)
        assertEquals(null, exceeded.second)
    }

    @Test
    fun `normalizeMediaFilename prevents double extensions and preserves dotted titles`() {
        assertTrue(SocialUrlClassifier.hasKnownMediaExtension("Deva 2025 Hindi WEB-DL 720p.mkv"))
        assertFalse(SocialUrlClassifier.hasKnownMediaExtension("Movie v1.2"))
        assertEquals("Deva 2025 Hindi WEB-DL 720p.mp4", SocialUrlClassifier.normalizeMediaFilename("Deva 2025 Hindi WEB-DL 720p.mkv", "mp4"))
        assertEquals("Deva 2025 Hindi WEB-DL 720p.mkv", SocialUrlClassifier.normalizeMediaFilename("Deva 2025 Hindi WEB-DL 720p.mkv", "mkv"))
        assertEquals("Movie v1.2.mp4", SocialUrlClassifier.normalizeMediaFilename("Movie v1.2", "mp4"))
        assertEquals("Movie v1.2.mkv", SocialUrlClassifier.normalizeMediaFilename("Movie v1.2.mp4", "mkv"))
    }

    @Test
    fun `isSuspiciousDiskSpeedJump flags sparse allocation spikes and allows real speed ramps`() {
        assertTrue(
            SocialUrlClassifier.isSuspiciousDiskSpeedJump(
                deltaBytes = 900L * 1024L * 1024L,
                dtMs = 500L,
                previousSmoothedBps = 5L * 1024L * 1024L
            )
        )
        assertFalse(
            SocialUrlClassifier.isSuspiciousDiskSpeedJump(
                deltaBytes = 10L * 1024L * 1024L,
                dtMs = 500L,
                previousSmoothedBps = 5L * 1024L * 1024L
            )
        )
        assertFalse(
            SocialUrlClassifier.isSuspiciousDiskSpeedJump(
                deltaBytes = 150L * 1024L * 1024L,
                dtMs = 1_000L,
                previousSmoothedBps = 80L * 1024L * 1024L
            )
        )
        assertFalse(
            SocialUrlClassifier.isSuspiciousDiskSpeedJump(
                deltaBytes = 200L * 1024L * 1024L,
                dtMs = 2_000L,
                previousSmoothedBps = 5L * 1024L * 1024L
            )
        )
    }

    @Test
    fun `extracts instagram shortcodes media ids and preserves facebook share urls`() {
        assertTrue(SocialUrlClassifier.isFacebookUrl("https://www.facebook.com/watch/?v=10153231379946729"))
        assertTrue(SocialUrlClassifier.isFacebookUrl("https://m.facebook.com/reel/1234567890"))
        assertTrue(SocialUrlClassifier.isFacebookUrl("https://fb.watch/abcd1234/"))
        assertFalse(SocialUrlClassifier.isFacebookUrl("https://youtu.be/abc"))

        assertEquals(
            "https://www.facebook.com/share/r/1AbCdEf/?mibextid=wwXIfr",
            SocialUrlClassifier.normalizeSocialUrl("https://www.facebook.com/share/r/1AbCdEf/?mibextid=wwXIfr")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=10153231379946729",
            SocialUrlClassifier.normalizeSocialUrl("https://www.facebook.com/watch/?v=10153231379946729&fbclid=xyz123&utm_source=fb")
        )

        assertEquals("10153231379946729", SocialUrlClassifier.extractFacebookVideoId("https://www.facebook.com/watch/?v=10153231379946729"))
        assertEquals("3676516585958356", SocialUrlClassifier.extractFacebookVideoId("https://www.facebook.com/radiokicksfm/videos/3676516585958356/"))
        assertEquals("9988776655", SocialUrlClassifier.extractFacebookVideoId("https://www.facebook.com/reel/9988776655/"))
        assertEquals("1035862816472149", SocialUrlClassifier.extractFacebookVideoId("https://m.facebook.com/story.php?story_fbid=1035862816472149&id=116132035111903"))

        assertEquals("Chunk8-jurw", SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/reel/Chunk8-jurw/?igsh=abc"))
        assertEquals("Chunk8-jurw", SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/instagram/reel/Chunk8-jurw/"))
        assertEquals("aye83DjauH", SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/p/aye83DjauH/"))
        assertEquals("Cop84x6u7CP", SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/reels/Cop84x6u7CP/"))
        assertEquals("BkfuX9UB-eK", SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/tv/BkfuX9UB-eK/"))
        assertEquals("aye83DjauH", SocialUrlClassifier.extractInstagramShortcode("https://instagr.am/p/aye83DjauH/"))
        assertEquals(null, SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/share/reel/ABC123/"))
        assertEquals(null, SocialUrlClassifier.extractInstagramShortcode("https://www.instagram.com/reels/audio/123456789/"))

        assertEquals("2913440072144448240", SocialUrlClassifier.instagramShortcodeToMediaId("Chunk8-jurw"))
        assertEquals("482584233761418119", SocialUrlClassifier.instagramShortcodeToMediaId("aye83DjauH"))
        assertEquals("2913440072144448240", SocialUrlClassifier.instagramShortcodeToMediaId("Chunk8-jurw" + "a".repeat(28)))
        assertEquals(null, SocialUrlClassifier.instagramShortcodeToMediaId("bad!code"))
    }

    @Test
    fun `builds scoped non-expired cookie header from netscape cookie file`() {
        val tmp = Files.createTempFile("fb_cookies_", ".txt").toFile()
        try {
            tmp.writeText(
                """
                # Netscape HTTP Cookie File
                .instagram.com	TRUE	/	TRUE	2000000000	sessionid	old_sess
                .instagram.com	TRUE	/	TRUE	2000000000	sessionid	new_sess
                www.instagram.com	FALSE	/	TRUE	2000000000	csrftoken	abc123
                .instagram.com	TRUE	/	TRUE	1000	expired_tok	dead
                .facebook.com	TRUE	/	TRUE	2000000000	c_user	99999
                """.trimIndent()
            )
            val igHdr = SocialUrlClassifier.buildCookieHeaderForHost(tmp, "www.instagram.com", nowEpochSec = 1_700_000_000L)
            assertEquals("sessionid=new_sess; csrftoken=abc123", igHdr)
            val fbHdr = SocialUrlClassifier.buildCookieHeaderForHost(tmp, "www.facebook.com", nowEpochSec = 1_700_000_000L)
            assertEquals("c_user=99999", fbHdr)
            assertEquals(null, SocialUrlClassifier.buildCookieHeaderForHost(tmp, "youtube.com", nowEpochSec = 1_700_000_000L))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `parses iso duration and dash manifest with portrait normalization and html unescaping`() {
        assertEquals(5L, SocialUrlClassifier.parseIsoDurationSeconds("PT0H0M4.967S"))
        assertEquals(84L, SocialUrlClassifier.parseIsoDurationSeconds("PT1M23.5S"))
        assertEquals(45L, SocialUrlClassifier.parseIsoDurationSeconds("PT45S"))
        assertEquals(null, SocialUrlClassifier.parseIsoDurationSeconds("invalid"))

        val xml = """
            <MPD mediaPresentationDuration="PT0H0M12.4S">
              <Period>
                <AdaptationSet mimeType="video/mp4" maxFrameRate="30">
                  <Representation id="v1" width="1080" height="1920" frameRate="30000/1001" bandwidth="3140618" FBContentLength="4800000">
                    <BaseURL>https://video.cdn.example.com/v1080.mp4?a=1&amp;b=2</BaseURL>
                  </Representation>
                  <Representation id="v2" width="720" height="1280" bandwidth="1500000" FBContentLength="2200000">
                    <BaseURL>https://video.cdn.example.com/v720.mp4?x=1&amp;y=2</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4">
                  <Representation id="a1" bandwidth="128000" FBContentLength="195000">
                    <BaseURL>https://video.cdn.example.com/a.m4a?k=1&amp;t=2</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val (formats, dur) = SocialUrlClassifier.parseDashManifestFormats(xml, mapOf("User-Agent" to "UA"))
        assertEquals(12L, dur)
        assertEquals(3, formats.size)
        val v1080 = formats.first { it.height == 1080 }
        assertEquals("https://video.cdn.example.com/v1080.mp4?a=1&b=2", v1080.directUrl)
        assertEquals(4_800_000L, v1080.fileSizeBytes)
        assertEquals(30, v1080.fps)
        assertTrue(v1080.hasVideo && !v1080.hasAudio)
        val audio = formats.first { !it.hasVideo && it.hasAudio }
        assertEquals("m4a", audio.ext)
        assertEquals(195_000L, audio.fileSizeBytes)
    }

    @Test
    fun `parses instagram data-sjs html silent dash guard and og-video fallback`() {
        val sjsHtml = """
            <html><head><title>IG</title></head><body>
            <script type="application/json" data-sjs>{"require":[["RelayPrefetchedStreamCache",[],{"__bbox":{"result":{"data":{"xig_polaris_media":{"if_not_gated_logged_out":{"user":{"username":"nasa"},"caption":{"text":"Rocket launch\nMore details"},"original_width":720,"original_height":1280,"has_audio":true,"image_versions2":{"candidates":[{"url":"https://scontent.example.com/thumb.jpg"}]},"video_versions":[{"type":101,"url":"https://scontent.example.com/prog_720.mp4"}],"video_dash_manifest":"<MPD mediaPresentationDuration=\"PT0H0M10S\"><AdaptationSet mimeType=\"video/mp4\"><Representation width=\"720\" height=\"1280\" bandwidth=\"2000000\" FBContentLength=\"2500000\"><BaseURL>https://scontent.example.com/dash_only.mp4</BaseURL></Representation></AdaptationSet></MPD>"}}}}}}]]}</script>
            </body></html>
        """.trimIndent()
        val parsed = SocialUrlClassifier.parseInstagramHtml(sjsHtml, "https://www.instagram.com/reel/Chunk8-jurw/", "TestUA")
        assertNotNull(parsed)
        assertEquals("Rocket launch", parsed!!.title)
        assertEquals("nasa", parsed.uploader)
        assertEquals(10L, parsed.durationSeconds)
        assertEquals("https://scontent.example.com/thumb.jpg", parsed.thumbnail)
        // Silent video-only DASH must NOT drop or override progressive video_versions
        val plan = SocialUrlClassifier.selectDirectStreams(parsed.formats, SocialUrlClassifier.resolveFormatOption("best_hd"))
        assertEquals("https://scontent.example.com/prog_720.mp4", plan?.video?.directUrl)
        assertEquals(null, plan?.audio)

        val ogHtml = """
            <html><head>
            <meta property="og:title" content="Classic Clip" />
            <meta property="og:video:secure_url" content="https://scontent.example.com/og.mp4?foo=1&amp;bar=2" />
            <meta property="og:video:width" content="640" />
            <meta property="og:video:height" content="640" />
            </head></html>
        """.trimIndent()
        val ogParsed = SocialUrlClassifier.parseInstagramHtml(ogHtml, "https://www.instagram.com/p/aye83DjauH/", "TestUA")
        assertNotNull(ogParsed)
        assertEquals("https://scontent.example.com/og.mp4?foo=1&bar=2", ogParsed!!.formats.first().directUrl)
        assertEquals(640, ogParsed.formats.first().height)
    }

    @Test
    fun `parses facebook data-sjs progressive and videoDeliveryResponseFragment dash html`() {
        val fbProgHtml = """
            <html><head>
            <meta property="og:title" content="64K views · 1.3K reactions | How to share with friends | Facebook" />
            <meta property="og:image" content="https://scontent.example.com/fb_thumb.jpg" />
            </head><body>
            <script type="application/json" data-sjs>{"id":"9999999","width":640,"height":360,"browser_native_sd_url":"https:\/\/video.example.com\/wrong_sidebar.mp4"}</script>
            <script type="application/json" data-sjs>{"id":"10153231379946729","width":1920,"height":1080,"playable_duration_in_ms":74304,"owner":{"name":"Facebook"},"browser_native_sd_url":"https:\/\/video.example.com\/sd.mp4","browser_native_hd_url":"https:\/\/video.example.com\/hd.mp4"}</script>
            </body></html>
        """.trimIndent()
        val parsedProg = SocialUrlClassifier.parseFacebookHtml(fbProgHtml, "https://www.facebook.com/watch/?v=10153231379946729", "TestUA")
        assertNotNull(parsedProg)
        assertEquals("How to share with friends", parsedProg!!.title)
        assertEquals("Facebook", parsedProg.uploader)
        assertEquals(74L, parsedProg.durationSeconds)
        assertEquals("https://scontent.example.com/fb_thumb.jpg", parsedProg.thumbnail)
        val hdPlan = SocialUrlClassifier.selectDirectStreams(parsedProg.formats, SocialUrlClassifier.resolveFormatOption("best_hd"))
        assertEquals("https://video.example.com/hd.mp4", hdPlan?.video?.directUrl)
        assertEquals(1080, hdPlan?.video?.height)
        assertFalse(parsedProg.formats.any { it.directUrl?.contains("wrong_sidebar") == true })

        val fbDashHtml = """
            <html><head><title>Clip Title | Facebook</title></head><body>
            <script type="application/json" data-sjs>{"videoDeliveryResponseFragment":{"videoDeliveryResponseResult":{"dash_manifests":[{"manifest_xml":"<MPD mediaPresentationDuration=\"PT0H0M20S\"><AdaptationSet mimeType=\"video/mp4\"><Representation width=\"1280\" height=\"720\" bandwidth=\"2500000\" FBContentLength=\"6000000\"><BaseURL>https://video.example.com/v720.mp4?a=1&amp;b=2</BaseURL></Representation></AdaptationSet><AdaptationSet mimeType=\"audio/mp4\"><Representation bandwidth=\"128000\" FBContentLength=\"320000\"><BaseURL>https://video.example.com/a.m4a</BaseURL></Representation></AdaptationSet></MPD>"}],"progressive_urls":[{"progressive_url":"https:\/\/video.example.com\/prog_sd.mp4","metadata":{"quality":"SD"}}]}}}</script>
            </body></html>
        """.trimIndent()
        val parsedDash = SocialUrlClassifier.parseFacebookHtml(fbDashHtml, "https://www.facebook.com/reel/555123456/", "TestUA")
        assertNotNull(parsedDash)
        assertEquals("Clip Title", parsedDash!!.title)
        assertEquals(20L, parsedDash.durationSeconds)
        val opts = SocialUrlClassifier.buildFormatOptions(parsedDash.formats, parsedDash.durationSeconds)
        assertTrue(opts.any { it.id == "720p" && it.approxSizeBytes != null })
        val dashPlan = SocialUrlClassifier.selectDirectStreams(parsedDash.formats, SocialUrlClassifier.resolveFormatOption("720p"))
        assertEquals("https://video.example.com/v720.mp4?a=1&b=2", dashPlan?.video?.directUrl)
        assertEquals("https://video.example.com/a.m4a", dashPlan?.audio?.directUrl)
    }
}
