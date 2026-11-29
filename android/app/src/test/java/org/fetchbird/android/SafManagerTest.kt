package org.fetchbird.android

import org.fetchbird.android.storage.saf.SafManager
import org.junit.Assert.assertEquals
import org.junit.Test

class SafManagerTest {

    @Test
    fun `describeTreeUri returns canonical public FetchBird folder when null`() {
        assertEquals("/storage/emulated/0/Download/FetchBird", SafManager.describeTreeUri(null))
        assertEquals(SafManager.DEFAULT_PUBLIC_DISPLAY_PATH, SafManager.describeTreeUri(null))
    }

    @Test
    fun `resolveMimeType honors declared non-generic MIME and extension fallbacks`() {
        assertEquals("video/webm", SafManager.resolveMimeType("clip.bin", "video/webm; codecs=vp9"))
        assertEquals("video/mp4", SafManager.resolveMimeType("movie.mp4", "application/octet-stream"))
        assertEquals("video/x-matroska", SafManager.resolveMimeType("movie.mkv", null))
        assertEquals("audio/mpeg", SafManager.resolveMimeType("song.mp3", null))
        assertEquals("audio/mp4", SafManager.resolveMimeType("track.m4a", null))
        assertEquals("application/vnd.android.package-archive", SafManager.resolveMimeType("app.apk", null))
        assertEquals("application/zip", SafManager.resolveMimeType("bundle.zip", null))
        assertEquals("application/pdf", SafManager.resolveMimeType("doc.pdf", null))
        assertEquals("application/octet-stream", SafManager.resolveMimeType("archive.unknownext", null))
    }
}
