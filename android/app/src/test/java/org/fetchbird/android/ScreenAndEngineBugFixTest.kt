package org.fetchbird.android

import org.fetchbird.android.data.backup.BackupManager
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.fetchbird.android.engine.TransferResumePlanner
import org.fetchbird.android.ui.screens.BrowserSnifferUrlClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAndEngineBugFixTest {

    @Test
    fun effectiveWorkerBudgetRespectsGlobalCapAndOtherActiveTasks() {
        assertEquals(16, TransferResumePlanner.computeEffectiveWorkerBudget(requestedWorkers = 16, globalCap = 32, otherActiveWorkers = 16))
        assertEquals(8, TransferResumePlanner.computeEffectiveWorkerBudget(requestedWorkers = 16, globalCap = 32, otherActiveWorkers = 24))
        assertEquals(1, TransferResumePlanner.computeEffectiveWorkerBudget(requestedWorkers = 16, globalCap = 32, otherActiveWorkers = 32))
        assertEquals(4, TransferResumePlanner.computeEffectiveWorkerBudget(requestedWorkers = 4, globalCap = 32, otherActiveWorkers = 0))
    }

    @Test
    fun browserSnifferClassifierHandlesQueryStringsAndPolicies() {
        val signedVideo = BrowserSnifferUrlClassifier.classify(
            url = "https://cdn.example.com/media/clip.mp4?token=abc&expires=123",
            mime = null,
            detectPlaylists = true,
            interceptDirectFiles = true
        )
        assertNotNull(signedVideo)
        assertEquals("RAW MP4", signedVideo!!.category)
        assertEquals("clip.mp4", signedVideo.filename)

        val blockedVideo = BrowserSnifferUrlClassifier.classify(
            url = "https://cdn.example.com/media/clip.mp4?token=abc",
            mime = null,
            detectPlaylists = true,
            interceptDirectFiles = false
        )
        assertNull(blockedVideo)

        val signedAudio = BrowserSnifferUrlClassifier.classify(
            url = "https://cdn.example.com/audio/track.mp3?sig=1",
            mime = null,
            detectPlaylists = true,
            interceptDirectFiles = false
        )
        assertNull(signedAudio)

        val playlist = BrowserSnifferUrlClassifier.classify(
            url = "https://edge.example.com/live/master.m3u8?hdnea=exp=999",
            mime = null,
            detectPlaylists = true,
            interceptDirectFiles = false
        )
        assertNotNull(playlist)
        assertEquals("HLS/M3U8", playlist!!.category)

        assertTrue(BrowserSnifferUrlClassifier.isCrossOrigin("https://archive.org/details/vid", "https://cdn.other.net/file.mp4"))
        assertFalse(BrowserSnifferUrlClassifier.isCrossOrigin("https://archive.org/a", "https://archive.org/b"))
    }

    @Test
    fun backupImportHandlesMissingOrBlankThemeModeCleanly() {
        val raw = """{"version":1,"exportedAt":1700000000000,"settings":{"maxConcurrentTasks":3},"downloads":[],"customHeaders":[]}"""
        val parsed = BackupManager.parseBackupJson(raw, AppSettingsState()).getOrThrow()
        assertEquals(3, parsed.settings.maxConcurrentTasks)
        assertEquals(ThemeMode.SYSTEM, parsed.settings.themeMode)
    }
}
