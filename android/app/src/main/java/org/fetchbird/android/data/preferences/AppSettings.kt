package org.fetchbird.android.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.fetchbird.android.core.security.AuthVault
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.network.ProxyConfig
import org.fetchbird.android.storage.saf.SafManager

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromStored(storedMode: String?, legacyDarkTheme: Boolean?): ThemeMode {
            val parsed = storedMode?.let { raw ->
                entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            }
            if (parsed != null) return parsed
            return when (legacyDarkTheme) {
                true -> DARK
                false -> LIGHT
                null -> SYSTEM
            }
        }
    }
}

@Immutable
data class AppSettingsState(
    val onboardingCompleted: Boolean = false,
    val defaultThreadsPerTask: Int = 16,
    val maxConcurrentTasks: Int = 2,
    val globalConnectionCap: Int = 32,
    val dynamicRangeReallocation: Boolean = true,
    val preallocateDiskSpace: Boolean = true,
    val speedLimitBytesPerSec: Long = 0L, // 0 = Unlimited
    val wifiOnlyLargeFiles: Boolean = false,
    val pauseQueueOnCellular: Boolean = true,
    val pauseIfBatteryLow: Boolean = true,
    val autoScheduleEnabled: Boolean = true,
    val defaultSafTreeUri: String? = null,
    val defaultSafDisplayPath: String = SafManager.DEFAULT_PUBLIC_DISPLAY_PATH,
    val strictSafCommitGate: Boolean = true,
    val autoGenerateSha256Manifest: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val darkThemeEnabled: Boolean = true,
    val redactBearerTokens: Boolean = true,
    val maskHostIpAndSignatures: Boolean = true,
    val anonymizeFilePaths: Boolean = false,
    val snifferAutoDetectPlaylists: Boolean = true,
    val snifferInterceptDirectFiles: Boolean = true,
    val snifferStripCrossOriginReferer: Boolean = true,
    val shareBrowserCookies: Boolean = true,
    val autoCategorizeByType: Boolean = false,
    val autoExtractArchives: Boolean = false,
    val embedMediaMetadata: Boolean = true,
    val embedSubtitles: Boolean = false,
    val sponsorBlockEnabled: Boolean = false,
    val proxyConfig: ProxyConfig = ProxyConfig(),
    val scheduleRules: ScheduleRules = ScheduleRules()
) {
    fun resolveDarkTheme(systemIsDark: Boolean): Boolean = when (themeMode) {
        ThemeMode.SYSTEM -> systemIsDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}

class AppSettings(
    context: Context,
    private val authVault: AuthVault? = null
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("fetchbird_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettingsState> = _state.asStateFlow()

    private fun loadProxyPassword(): String {
        val enc = prefs.getString("proxy_password_enc", null)
        if (!enc.isNullOrBlank()) {
            val decrypted = authVault?.let { vault ->
                runCatching { vault.decryptString(enc) }.getOrNull()
            }
            if (decrypted != null) return decrypted
        }
        val legacyPlain = prefs.getString("proxy_password", "") ?: ""
        val vault = authVault
        if (legacyPlain.isNotEmpty() && vault != null) {
            runCatching {
                val migrated = vault.encryptString(legacyPlain)
                prefs.edit()
                    .putString("proxy_password_enc", migrated)
                    .remove("proxy_password")
                    .apply()
            }
        }
        return legacyPlain
    }

    private fun load(): AppSettingsState {
        val ssidRaw = prefs.getString("sched_ssids", "") ?: ""
        val ssids = ssidRaw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "Home_5G_Fiber" && it != "Office_Corp" }
        val legacyDark = if (prefs.contains("dark_theme")) prefs.getBoolean("dark_theme", true) else null
        val resolvedMode = ThemeMode.fromStored(prefs.getString("theme_mode", null), legacyDark)
        val defaultTreeUri = prefs.getString("saf_tree_uri", null)
        val rawDisplayPath = prefs.getString("saf_display_path", SafManager.DEFAULT_PUBLIC_DISPLAY_PATH)
        val normalizedDisplayPath = if (
            defaultTreeUri == null &&
            (rawDisplayPath.isNullOrBlank() || rawDisplayPath.equals("/storage/emulated/0/Download/Fetchbird", ignoreCase = true))
        ) {
            SafManager.DEFAULT_PUBLIC_DISPLAY_PATH
        } else {
            rawDisplayPath ?: SafManager.DEFAULT_PUBLIC_DISPLAY_PATH
        }
        return AppSettingsState(
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            defaultThreadsPerTask = prefs.getInt("default_threads", 16).coerceIn(1, 16),
            maxConcurrentTasks = prefs.getInt("max_concurrent_tasks", 2).coerceIn(1, 4),
            dynamicRangeReallocation = prefs.getBoolean("dynamic_realloc", true),
            preallocateDiskSpace = prefs.getBoolean("prealloc_disk", true),
            speedLimitBytesPerSec = prefs.getLong("speed_limit_bps", 0L),
            wifiOnlyLargeFiles = prefs.getBoolean("wifi_only_large", false),
            pauseQueueOnCellular = prefs.getBoolean("pause_cellular", true),
            pauseIfBatteryLow = prefs.getBoolean("pause_low_battery", true),
            autoScheduleEnabled = prefs.getBoolean("auto_schedule", true),
            defaultSafTreeUri = defaultTreeUri,
            defaultSafDisplayPath = normalizedDisplayPath,
            strictSafCommitGate = prefs.getBoolean("strict_saf_gate", true),
            autoGenerateSha256Manifest = prefs.getBoolean("auto_sha256_manifest", true),
            themeMode = resolvedMode,
            darkThemeEnabled = resolvedMode != ThemeMode.LIGHT,
            redactBearerTokens = prefs.getBoolean("redact_tokens", true),
            maskHostIpAndSignatures = prefs.getBoolean("mask_ips_sigs", true),
            anonymizeFilePaths = prefs.getBoolean("anonymize_paths", false),
            snifferAutoDetectPlaylists = prefs.getBoolean("sniffer_playlists", true),
            snifferInterceptDirectFiles = prefs.getBoolean("sniffer_direct", true),
            snifferStripCrossOriginReferer = prefs.getBoolean("sniffer_strip_ref", true),
            shareBrowserCookies = prefs.getBoolean("share_browser_cookies", true),
            autoCategorizeByType = prefs.getBoolean("auto_categorize", false),
            autoExtractArchives = prefs.getBoolean("auto_extract_archives", false),
            embedMediaMetadata = prefs.getBoolean("embed_media_metadata", true),
            embedSubtitles = prefs.getBoolean("embed_subtitles", false),
            sponsorBlockEnabled = prefs.getBoolean("sponsorblock_enabled", false),
            proxyConfig = ProxyConfig(
                enabled = prefs.getBoolean("proxy_enabled", false),
                type = prefs.getString("proxy_type", ProxyConfig.TYPE_HTTP) ?: ProxyConfig.TYPE_HTTP,
                host = prefs.getString("proxy_host", "") ?: "",
                port = prefs.getInt("proxy_port", 8080).coerceIn(1, 65535),
                username = prefs.getString("proxy_username", "") ?: "",
                password = loadProxyPassword()
            ),
            scheduleRules = ScheduleRules(
                enabled = prefs.getBoolean("sched_enabled", false),
                startHour = prefs.getInt("sched_start_hour", 2),
                endHour = prefs.getInt("sched_end_hour", 6),
                activeDaysMask = prefs.getInt("sched_days_mask", 0b1111111),
                unmeteredWifiOnly = prefs.getBoolean("sched_wifi_only", true),
                ssidWhitelist = ssids,
                roamVpnGuard = prefs.getBoolean("sched_vpn_guard", false),
                requireCharging = prefs.getBoolean("sched_charging", false),
                minBatteryPercent = prefs.getInt("sched_min_battery", 25),
                thermalProtection = prefs.getBoolean("sched_thermal", true)
            )
        )
    }

    fun update(transform: (AppSettingsState) -> AppSettingsState) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit().apply {
            putBoolean("onboarding_completed", next.onboardingCompleted)
            putInt("default_threads", next.defaultThreadsPerTask)
            putInt("max_concurrent_tasks", next.maxConcurrentTasks)
            putBoolean("dynamic_realloc", next.dynamicRangeReallocation)
            putBoolean("prealloc_disk", next.preallocateDiskSpace)
            putLong("speed_limit_bps", next.speedLimitBytesPerSec)
            putBoolean("wifi_only_large", next.wifiOnlyLargeFiles)
            putBoolean("pause_cellular", next.pauseQueueOnCellular)
            putBoolean("pause_low_battery", next.pauseIfBatteryLow)
            putBoolean("auto_schedule", next.autoScheduleEnabled)
            putString("saf_tree_uri", next.defaultSafTreeUri)
            putString("saf_display_path", next.defaultSafDisplayPath)
            putBoolean("strict_saf_gate", next.strictSafCommitGate)
            putBoolean("auto_sha256_manifest", next.autoGenerateSha256Manifest)
            putString("theme_mode", next.themeMode.name)
            putBoolean("dark_theme", next.themeMode != ThemeMode.LIGHT)
            putBoolean("redact_tokens", next.redactBearerTokens)
            putBoolean("mask_ips_sigs", next.maskHostIpAndSignatures)
            putBoolean("anonymize_paths", next.anonymizeFilePaths)
            putBoolean("sniffer_playlists", next.snifferAutoDetectPlaylists)
            putBoolean("sniffer_direct", next.snifferInterceptDirectFiles)
            putBoolean("sniffer_strip_ref", next.snifferStripCrossOriginReferer)
            putBoolean("share_browser_cookies", next.shareBrowserCookies)
            putBoolean("auto_categorize", next.autoCategorizeByType)
            putBoolean("auto_extract_archives", next.autoExtractArchives)
            putBoolean("embed_media_metadata", next.embedMediaMetadata)
            putBoolean("embed_subtitles", next.embedSubtitles)
            putBoolean("sponsorblock_enabled", next.sponsorBlockEnabled)
            putBoolean("proxy_enabled", next.proxyConfig.enabled)
            putString("proxy_type", next.proxyConfig.normalizedType)
            putString("proxy_host", next.proxyConfig.host.trim())
            putInt("proxy_port", next.proxyConfig.port.coerceIn(1, 65535))
            putString("proxy_username", next.proxyConfig.username.trim())
            val pwd = next.proxyConfig.password
            if (pwd.isEmpty()) {
                remove("proxy_password_enc")
                remove("proxy_password")
            } else if (authVault != null) {
                val enc = runCatching { authVault.encryptString(pwd) }.getOrNull()
                if (enc != null) {
                    putString("proxy_password_enc", enc)
                    remove("proxy_password")
                } else {
                    putString("proxy_password", pwd)
                }
            } else {
                putString("proxy_password", pwd)
            }
            putBoolean("sched_enabled", next.scheduleRules.enabled)
            putInt("sched_start_hour", next.scheduleRules.startHour)
            putInt("sched_end_hour", next.scheduleRules.endHour)
            putInt("sched_days_mask", next.scheduleRules.activeDaysMask)
            putBoolean("sched_wifi_only", next.scheduleRules.unmeteredWifiOnly)
            putString("sched_ssids", next.scheduleRules.ssidWhitelist.joinToString(","))
            putBoolean("sched_vpn_guard", next.scheduleRules.roamVpnGuard)
            putBoolean("sched_charging", next.scheduleRules.requireCharging)
            putInt("sched_min_battery", next.scheduleRules.minBatteryPercent)
            putBoolean("sched_thermal", next.scheduleRules.thermalProtection)
            apply()
        }
    }
}
