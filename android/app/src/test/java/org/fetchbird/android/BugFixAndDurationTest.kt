package org.fetchbird.android

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.fetchbird.android.core.security.DiagnosticsRedactor
import org.fetchbird.android.core.security.ScopedCookie
import org.fetchbird.android.core.security.ScopedCookieStore
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.engine.DeviceConditions
import org.fetchbird.android.engine.SchedulePolicyEvaluator
import org.fetchbird.android.engine.TokenBucketRateLimiter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class BugFixAndDurationTest {

    @Test
    fun completedDurationMsUsesActiveElapsedBeforeCreatedAtFallback() {
        val pausedResumed = DownloadItem(
            id = "dl1",
            sourceUrl = "https://example.com/a.zip",
            displayName = "a.zip",
            status = DownloadStatus.COMPLETED,
            createdAt = 1_000L,
            completedAt = 500_000L,
            elapsedMs = 14_200L
        )
        assertEquals(14_200L, pausedResumed.completedDurationMs)

        val legacyItem = DownloadItem(
            id = "dl2",
            sourceUrl = "https://example.com/b.zip",
            displayName = "b.zip",
            status = DownloadStatus.COMPLETED,
            createdAt = 10_000L,
            completedAt = 45_000L,
            elapsedMs = 0L
        )
        assertEquals(35_000L, legacyItem.completedDurationMs)

        val runningItem = legacyItem.copy(status = DownloadStatus.RUNNING)
        assertNull(runningItem.completedDurationMs)
    }

    @Test
    fun diagnosticsRedactorStripsProxyCredentialsAndProducesValidEscapedJson() {
        val raw = "Failed via http://alice:superSecret123@proxy.local:8080\nLine 2 with \"quotes\" and C:\\path\\file"
        val redacted = DiagnosticsRedactor.redact(raw, redactTokens = true, maskHostIpAndSignatures = true, anonymizePaths = false)
        assertFalse(redacted.contains("superSecret123"))
        assertTrue(redacted.contains("http://alice:[REDACTED_SECRET]@proxy.local:8080"))

        val singleJson = DiagnosticsRedactor.formatEventJson(
            id = 42L,
            ts = 1700000000000L,
            level = "ERROR",
            domain = "HTTP/TLS",
            type = "PROXY_ERR",
            code = "HTTP_407",
            msg = raw
        )
        val parsedObj = JSONObject(singleJson)
        assertEquals(42L, parsedObj.getLong("id"))
        assertFalse(parsedObj.getString("msg").contains("superSecret123"))

        val arrayJson = DiagnosticsRedactor.formatEventsJsonArray(
            events = listOf(
                DiagnosticsRedactor.RedactedEventRecord(
                    id = 1L,
                    occurredAt = 100L,
                    level = "WARN",
                    domain = "HTTP/TLS",
                    eventType = "TEST",
                    errorCode = null,
                    message = "Tab\tand \"quote\"\nand \\backslash"
                )
            ),
            redactTokens = true,
            maskHostIpAndSignatures = true,
            anonymizePaths = false
        )
        val parsedArr = JSONArray(arrayJson)
        assertEquals(1, parsedArr.length())
    }

    @Test
    fun scopedCookieStoreSerializesRestoresAndUpdatesFlow() {
        val store = ScopedCookieStore()
        store.add(ScopedCookie("session", "xyz987", "cdn.example.org", "/dl", isSecure = true, isHttpOnly = true))
        assertEquals(1, store.cookiesFlow.value.size)

        val json = store.toJson()
        val restored = ScopedCookieStore()
        restored.loadFromJson(json)
        assertEquals("session=xyz987", restored.getCookieHeaderValue(URI("https://cdn.example.org/dl/file.bin")))
        assertEquals(1, restored.cookiesFlow.value.size)

        restored.removeForDomain("cdn.example.org")
        assertTrue(restored.cookiesFlow.value.isEmpty())
    }

    @Test
    fun schedulePolicyEvaluatorEnforcesWindowWraparoundLargeFilesBatteryAndThermal() {
        assertTrue(SchedulePolicyEvaluator.isWithinHourWindow(23, startHour = 22, endHour = 6))
        assertTrue(SchedulePolicyEvaluator.isWithinHourWindow(3, startHour = 22, endHour = 6))
        assertFalse(SchedulePolicyEvaluator.isWithinHourWindow(14, startHour = 22, endHour = 6))

        val baseSettings = AppSettingsState(
            wifiOnlyLargeFiles = true,
            pauseQueueOnCellular = false,
            pauseIfBatteryLow = true,
            scheduleRules = ScheduleRules(
                enabled = true,
                startHour = 22,
                endHour = 6,
                activeDaysMask = 0b1111111,
                unmeteredWifiOnly = true,
                ssidWhitelist = listOf("HomeWiFi"),
                roamVpnGuard = true,
                requireCharging = true,
                minBatteryPercent = 30,
                thermalProtection = true
            )
        )

        // Large file >= 50 MB on metered cellular -> blocked even on manual start
        val largeCellular = SchedulePolicyEvaluator.evaluate(
            settings = baseSettings,
            itemWifiOnly = false,
            expectedBytes = 80L * 1024L * 1024L,
            conditions = DeviceConditions(isConnected = true, isWifi = false, isMetered = true, isCharging = true, batteryPercent = 90),
            isManualStart = true
        )
        assertFalse(largeCellular.allowed)
        assertEquals("WAIT_WIFI_LARGE", largeCellular.reasonCode)

        // Scheduled check outside hours -> blocked for auto dispatch, allowed for manual start (if Wi-Fi/battery ok)
        val daytimeCond = DeviceConditions(
            isConnected = true,
            isWifi = true,
            isMetered = false,
            isVpn = true,
            isCharging = true,
            batteryPercent = 80,
            temperatureC = 42.5f,
            currentSsid = "HomeWiFi",
            dayOfWeekBit = 1,
            hourOfDay = 14
        )
        val autoDay = SchedulePolicyEvaluator.evaluate(baseSettings, itemWifiOnly = false, expectedBytes = null, conditions = daytimeCond, isManualStart = false)
        assertFalse(autoDay.allowed)
        assertEquals("WAIT_SCHEDULE", autoDay.reasonCode)
        assertTrue(autoDay.thermalThrottle)

        val manualDay = SchedulePolicyEvaluator.evaluate(baseSettings, itemWifiOnly = false, expectedBytes = null, conditions = daytimeCond, isManualStart = true)
        assertTrue(manualDay.allowed)
        assertTrue(manualDay.thermalThrottle)

        // pauseQueueOnCellular blocks queued items on cellular, but allows manual small downloads when itemWifiOnly=false
        val smallCellularSettings = AppSettingsState(pauseQueueOnCellular = true, wifiOnlyLargeFiles = false)
        val cellularCond = DeviceConditions(isConnected = true, isWifi = false, isMetered = true, isCharging = false, batteryPercent = 80)
        assertFalse(SchedulePolicyEvaluator.evaluate(smallCellularSettings, itemWifiOnly = false, expectedBytes = 1024L * 1024L, conditions = cellularCond, isManualStart = false).allowed)
        assertTrue(SchedulePolicyEvaluator.evaluate(smallCellularSettings, itemWifiOnly = false, expectedBytes = 1024L * 1024L, conditions = cellularCond, isManualStart = true).allowed)
    }

    @Test
    fun tokenBucketRateLimiterThrottlesConcurrentWorkersCumulatively() = runBlocking {
        val limiter = TokenBucketRateLimiter()
        val startMs = System.currentTimeMillis()
        // 4 concurrent workers each acquiring 128 KB (512 KB total) under 256 KB/s global cap -> ~1s+ elapsed after first burst
        val jobs = (0 until 4).map {
            async {
                repeat(2) {
                    limiter.acquire(bytes = 64 * 1024, limitBytesPerSec = 256 * 1024L)
                }
            }
        }
        jobs.awaitAll()
        val elapsedMs = System.currentTimeMillis() - startMs
        // First 64 KB starts at t=0; remaining 448 KB at 256 KB/s requires ~1750 ms
        assertTrue("Expected rate limiting across concurrent coroutines, took ${elapsedMs}ms", elapsedMs >= 1200L)
    }
}
