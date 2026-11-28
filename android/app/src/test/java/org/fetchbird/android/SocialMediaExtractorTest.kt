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
        assertFalse(SocialUrlClassifier.isRetryableExtractorError("Video unavailable"))
    }
}
