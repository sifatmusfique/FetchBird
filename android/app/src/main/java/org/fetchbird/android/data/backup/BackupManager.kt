package org.fetchbird.android.data.backup

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fetchbird.android.data.local.DownloadEntity
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.fetchbird.android.domain.model.CustomHeaderEntry
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.network.ProxyConfig
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val version: Int,
    val exportedAt: Long,
    val settings: AppSettingsState,
    val downloads: List<DownloadEntity>,
    val customHeaders: List<CustomHeaderEntry>
)

object BackupManager {

    const val BACKUP_SCHEMA_VERSION = 1

    fun exportBackupJson(
        settings: AppSettingsState,
        downloads: List<DownloadEntity>,
        customHeaders: List<CustomHeaderEntry>,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject()
        root.put("version", BACKUP_SCHEMA_VERSION)
        root.put("exportedAt", exportedAt)

        val settingsJson = JSONObject().apply {
            put("defaultThreadsPerTask", settings.defaultThreadsPerTask)
            put("maxConcurrentTasks", settings.maxConcurrentTasks)
            put("dynamicRangeReallocation", settings.dynamicRangeReallocation)
            put("preallocateDiskSpace", settings.preallocateDiskSpace)
            put("speedLimitBytesPerSec", settings.speedLimitBytesPerSec)
            put("wifiOnlyLargeFiles", settings.wifiOnlyLargeFiles)
            put("pauseQueueOnCellular", settings.pauseQueueOnCellular)
            put("pauseIfBatteryLow", settings.pauseIfBatteryLow)
            put("autoScheduleEnabled", settings.autoScheduleEnabled)
            put("strictSafCommitGate", settings.strictSafCommitGate)
            put("autoGenerateSha256Manifest", settings.autoGenerateSha256Manifest)
            put("autoCategorizeByType", settings.autoCategorizeByType)
            put("autoExtractArchives", settings.autoExtractArchives)
            put("embedMediaMetadata", settings.embedMediaMetadata)
            put("embedSubtitles", settings.embedSubtitles)
            put("sponsorBlockEnabled", settings.sponsorBlockEnabled)
            put("themeMode", settings.themeMode.name)
            put("redactBearerTokens", settings.redactBearerTokens)
            put("maskHostIpAndSignatures", settings.maskHostIpAndSignatures)
            put("anonymizeFilePaths", settings.anonymizeFilePaths)
            put("snifferAutoDetectPlaylists", settings.snifferAutoDetectPlaylists)
            put("snifferInterceptDirectFiles", settings.snifferInterceptDirectFiles)
            put("snifferStripCrossOriginReferer", settings.snifferStripCrossOriginReferer)

            put(
                "proxy",
                JSONObject().apply {
                    put("enabled", settings.proxyConfig.enabled)
                    put("type", settings.proxyConfig.normalizedType)
                    put("host", settings.proxyConfig.host)
                    put("port", settings.proxyConfig.port)
                    put("username", settings.proxyConfig.username)
                }
            )

            put(
                "scheduleRules",
                JSONObject().apply {
                    put("enabled", settings.scheduleRules.enabled)
                    put("startHour", settings.scheduleRules.startHour)
                    put("endHour", settings.scheduleRules.endHour)
                    put("activeDaysMask", settings.scheduleRules.activeDaysMask)
                    put("unmeteredWifiOnly", settings.scheduleRules.unmeteredWifiOnly)
                    put("ssidWhitelist", JSONArray(settings.scheduleRules.ssidWhitelist))
                    put("roamVpnGuard", settings.scheduleRules.roamVpnGuard)
                    put("requireCharging", settings.scheduleRules.requireCharging)
                    put("minBatteryPercent", settings.scheduleRules.minBatteryPercent)
                    put("thermalProtection", settings.scheduleRules.thermalProtection)
                }
            )
        }
        root.put("settings", settingsJson)

        val headersJson = JSONArray()
        for (h in customHeaders) {
            if (h.isSecret) continue
            headersJson.put(
                JSONObject().apply {
                    put("id", h.id)
                    put("host", h.host)
                    put("name", h.name)
                    put("value", h.value)
                    put("originLocked", h.originLocked)
                    put("isSpoofRule", h.isSpoofRule)
                }
            )
        }
        root.put("customHeaders", headersJson)

        val downloadsJson = JSONArray()
        for (d in downloads) {
            downloadsJson.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("sourceUrl", d.sourceUrl)
                    put("displayName", d.displayName)
                    put("state", d.state)
                    if (d.expectedBytes != null) put("expectedBytes", d.expectedBytes)
                    put("downloadedBytes", d.downloadedBytes)
                    if (d.contentType != null) put("contentType", d.contentType)
                    if (d.finalFileUri != null) put("finalFileUri", d.finalFileUri)
                    put("stagingKey", d.stagingKey)
                    if (d.checksumAlgorithm != null) put("checksumAlgorithm", d.checksumAlgorithm)
                    if (d.checksumExpected != null) put("checksumExpected", d.checksumExpected)
                    if (d.checksumComputed != null) put("checksumComputed", d.checksumComputed)
                    put("priority", d.priority)
                    put("workerCount", d.workerCount)
                    put("supportsRange", d.supportsRange)
                    put("wifiOnly", d.wifiOnly)
                    put("createdAt", d.createdAt)
                    put("updatedAt", d.updatedAt)
                    if (d.completedAt != null) put("completedAt", d.completedAt)
                    if (d.credentialRef != null) put("credentialRef", d.credentialRef)
                }
            )
        }
        root.put("downloads", downloadsJson)

        return root.toString(2)
    }

    fun parseBackupJson(rawJson: String, currentSettings: AppSettingsState): Result<BackupPayload> = runCatching {
        val root = JSONObject(rawJson)
        val version = root.optInt("version", 1)
        val exportedAt = root.optLong("exportedAt", System.currentTimeMillis())

        val sObj = root.optJSONObject("settings")
        val parsedSettings = if (sObj != null) {
            val mode = ThemeMode.fromStored(sObj.optString("themeMode", "").ifBlank { null }, null)
            val pObj = sObj.optJSONObject("proxy")
            val proxy = if (pObj != null) {
                ProxyConfig(
                    enabled = pObj.optBoolean("enabled", currentSettings.proxyConfig.enabled),
                    type = pObj.optString("type", ProxyConfig.TYPE_HTTP),
                    host = pObj.optString("host", ""),
                    port = pObj.optInt("port", 8080).coerceIn(1, 65535),
                    username = pObj.optString("username", ""),
                    password = currentSettings.proxyConfig.password
                )
            } else {
                currentSettings.proxyConfig
            }
            val rObj = sObj.optJSONObject("scheduleRules")
            val rules = if (rObj != null) {
                val ssidsArr = rObj.optJSONArray("ssidWhitelist")
                val ssids = if (ssidsArr != null) {
                    List(ssidsArr.length()) { ssidsArr.optString(it, "").trim() }.filter { it.isNotEmpty() }
                } else {
                    currentSettings.scheduleRules.ssidWhitelist
                }
                ScheduleRules(
                    enabled = rObj.optBoolean("enabled", true),
                    startHour = rObj.optInt("startHour", 2).coerceIn(0, 23),
                    endHour = rObj.optInt("endHour", 6).coerceIn(0, 23),
                    activeDaysMask = rObj.optInt("activeDaysMask", 0b1111111),
                    unmeteredWifiOnly = rObj.optBoolean("unmeteredWifiOnly", true),
                    ssidWhitelist = ssids,
                    roamVpnGuard = rObj.optBoolean("roamVpnGuard", false),
                    requireCharging = rObj.optBoolean("requireCharging", true),
                    minBatteryPercent = rObj.optInt("minBatteryPercent", 25).coerceIn(5, 95),
                    thermalProtection = rObj.optBoolean("thermalProtection", true)
                )
            } else {
                currentSettings.scheduleRules
            }
            currentSettings.copy(
                defaultThreadsPerTask = sObj.optInt("defaultThreadsPerTask", currentSettings.defaultThreadsPerTask).coerceIn(1, 16),
                maxConcurrentTasks = sObj.optInt("maxConcurrentTasks", currentSettings.maxConcurrentTasks).coerceIn(1, 4),
                dynamicRangeReallocation = sObj.optBoolean("dynamicRangeReallocation", currentSettings.dynamicRangeReallocation),
                preallocateDiskSpace = sObj.optBoolean("preallocateDiskSpace", currentSettings.preallocateDiskSpace),
                speedLimitBytesPerSec = sObj.optLong("speedLimitBytesPerSec", currentSettings.speedLimitBytesPerSec),
                wifiOnlyLargeFiles = sObj.optBoolean("wifiOnlyLargeFiles", currentSettings.wifiOnlyLargeFiles),
                pauseQueueOnCellular = sObj.optBoolean("pauseQueueOnCellular", currentSettings.pauseQueueOnCellular),
                pauseIfBatteryLow = sObj.optBoolean("pauseIfBatteryLow", currentSettings.pauseIfBatteryLow),
                autoScheduleEnabled = sObj.optBoolean("autoScheduleEnabled", currentSettings.autoScheduleEnabled),
                strictSafCommitGate = sObj.optBoolean("strictSafCommitGate", currentSettings.strictSafCommitGate),
                autoGenerateSha256Manifest = sObj.optBoolean("autoGenerateSha256Manifest", currentSettings.autoGenerateSha256Manifest),
                autoCategorizeByType = sObj.optBoolean("autoCategorizeByType", currentSettings.autoCategorizeByType),
                autoExtractArchives = sObj.optBoolean("autoExtractArchives", currentSettings.autoExtractArchives),
                embedMediaMetadata = sObj.optBoolean("embedMediaMetadata", currentSettings.embedMediaMetadata),
                embedSubtitles = sObj.optBoolean("embedSubtitles", currentSettings.embedSubtitles),
                sponsorBlockEnabled = sObj.optBoolean("sponsorBlockEnabled", currentSettings.sponsorBlockEnabled),
                themeMode = mode,
                darkThemeEnabled = mode != ThemeMode.LIGHT,
                redactBearerTokens = sObj.optBoolean("redactBearerTokens", currentSettings.redactBearerTokens),
                maskHostIpAndSignatures = sObj.optBoolean("maskHostIpAndSignatures", currentSettings.maskHostIpAndSignatures),
                anonymizeFilePaths = sObj.optBoolean("anonymizeFilePaths", currentSettings.anonymizeFilePaths),
                snifferAutoDetectPlaylists = sObj.optBoolean("snifferAutoDetectPlaylists", currentSettings.snifferAutoDetectPlaylists),
                snifferInterceptDirectFiles = sObj.optBoolean("snifferInterceptDirectFiles", currentSettings.snifferInterceptDirectFiles),
                snifferStripCrossOriginReferer = sObj.optBoolean("snifferStripCrossOriginReferer", currentSettings.snifferStripCrossOriginReferer),
                proxyConfig = proxy,
                scheduleRules = rules
            )
        } else {
            currentSettings
        }

        val headers = ArrayList<CustomHeaderEntry>()
        val hArr = root.optJSONArray("customHeaders")
        if (hArr != null) {
            for (i in 0 until hArr.length()) {
                val h = hArr.optJSONObject(i) ?: continue
                val id = h.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val host = h.optString("host", "").takeIf { it.isNotBlank() } ?: continue
                val name = h.optString("name", "").takeIf { it.isNotBlank() } ?: continue
                headers.add(
                    CustomHeaderEntry(
                        id = id,
                        host = host,
                        name = name,
                        value = h.optString("value", ""),
                        isSecret = false,
                        originLocked = h.optBoolean("originLocked", true),
                        isSpoofRule = h.optBoolean("isSpoofRule", false)
                    )
                )
            }
        }

        val downloads = ArrayList<DownloadEntity>()
        val dArr = root.optJSONArray("downloads")
        if (dArr != null) {
            for (i in 0 until dArr.length()) {
                val d = dArr.optJSONObject(i) ?: continue
                val id = d.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val url = d.optString("sourceUrl", "").takeIf { it.isNotBlank() } ?: continue
                val name = d.optString("displayName", "").takeIf { it.isNotBlank() } ?: continue
                val rawState = d.optString("state", DownloadStatus.PAUSED.name)
                val safeState = when (rawState) {
                    DownloadStatus.RUNNING.name, DownloadStatus.PROBING.name, DownloadStatus.VERIFYING.name, DownloadStatus.COMMITTING.name ->
                        DownloadStatus.PAUSED.name
                    else -> rawState
                }
                downloads.add(
                    DownloadEntity(
                        id = id,
                        sourceUrl = url,
                        displayName = name,
                        state = safeState,
                        expectedBytes = if (d.has("expectedBytes")) d.optLong("expectedBytes") else null,
                        downloadedBytes = d.optLong("downloadedBytes", 0L),
                        contentType = if (d.has("contentType")) d.optString("contentType") else null,
                        finalFileUri = if (d.has("finalFileUri")) d.optString("finalFileUri") else null,
                        stagingKey = d.optString("stagingKey", "$id.fbstaging"),
                        checksumAlgorithm = if (d.has("checksumAlgorithm")) d.optString("checksumAlgorithm") else null,
                        checksumExpected = if (d.has("checksumExpected")) d.optString("checksumExpected") else null,
                        checksumComputed = if (d.has("checksumComputed")) d.optString("checksumComputed") else null,
                        priority = d.optInt("priority", 1).coerceIn(0, 2),
                        workerCount = d.optInt("workerCount", 16).coerceIn(1, 32),
                        supportsRange = d.optBoolean("supportsRange", false),
                        wifiOnly = d.optBoolean("wifiOnly", false),
                        createdAt = d.optLong("createdAt", exportedAt),
                        updatedAt = d.optLong("updatedAt", exportedAt),
                        completedAt = if (d.has("completedAt")) d.optLong("completedAt") else null,
                        credentialRef = if (d.has("credentialRef")) d.optString("credentialRef") else null
                    )
                )
            }
        }

        BackupPayload(
            version = version,
            exportedAt = exportedAt,
            settings = parsedSettings,
            downloads = downloads,
            customHeaders = headers
        )
    }

    suspend fun writeBackupToUri(context: Context, uri: Uri, json: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: throw IllegalStateException("Unable to open backup destination")
                Unit
            }
        }

    suspend fun readBackupFromUri(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Unable to read backup file")
            }
        }
}
