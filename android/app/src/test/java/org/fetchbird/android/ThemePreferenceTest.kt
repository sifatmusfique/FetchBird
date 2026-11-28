package org.fetchbird.android

import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePreferenceTest {

    @Test
    fun `fresh install defaults to system theme mode`() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(null, null))
    }

    @Test
    fun `migrates legacy dark_theme preference when theme_mode is absent`() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored(null, true))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored(null, false))
    }

    @Test
    fun `prefers explicit stored theme_mode and ignores invalid strings gracefully`() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored("LIGHT", true))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored("dark", false))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("SYSTEM", true))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored("UNKNOWN_VALUE", true))
    }

    @Test
    fun `resolveDarkTheme follows system setting only in SYSTEM mode`() {
        val systemState = AppSettingsState(themeMode = ThemeMode.SYSTEM)
        assertTrue(systemState.resolveDarkTheme(systemIsDark = true))
        assertFalse(systemState.resolveDarkTheme(systemIsDark = false))

        val lightState = AppSettingsState(themeMode = ThemeMode.LIGHT)
        assertFalse(lightState.resolveDarkTheme(systemIsDark = true))

        val darkState = AppSettingsState(themeMode = ThemeMode.DARK)
        assertTrue(darkState.resolveDarkTheme(systemIsDark = false))
    }
}
