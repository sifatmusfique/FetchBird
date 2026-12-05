package org.fetchbird.android.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.ScheduleRules
import org.fetchbird.android.network.NetworkStatus
import java.util.Calendar

data class DeviceConditions(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = true,
    val temperatureC: Float = 28f,
    val isConnected: Boolean = true,
    val isWifi: Boolean = true,
    val isMetered: Boolean = false,
    val isVpn: Boolean = false,
    val currentSsid: String? = null,
    val dayOfWeekBit: Int = 1,
    val hourOfDay: Int = 2
)

data class ScheduleDecision(
    val allowed: Boolean,
    val reasonCode: String? = null,
    val reasonMessage: String? = null,
    val thermalThrottle: Boolean = false,
    val requireUnmetered: Boolean = false,
    val requireCharging: Boolean = false,
    val minDelayMs: Long = 0L
)

object SchedulePolicyEvaluator {

    const val LARGE_FILE_THRESHOLD_BYTES = 50L * 1024L * 1024L
    const val LOW_BATTERY_THRESHOLD_PERCENT = 15
    const val THERMAL_THROTTLE_CELSIUS = 40f

    fun isWithinHourWindow(hour: Int, startHour: Int, endHour: Int): Boolean {
        val h = ((hour % 24) + 24) % 24
        val s = ((startHour % 24) + 24) % 24
        val e = ((endHour % 24) + 24) % 24
        return when {
            s == e -> true
            s < e -> h in s until e
            else -> h >= s || h < e
        }
    }

    fun calendarDayToBitMask(calendarDayOfWeek: Int): Int {
        // ScheduleRules encodes 0=Mon .. 6=Sun; Calendar.SUNDAY=1 .. SATURDAY=7
        val idx = when (calendarDayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
        return 1 shl idx
    }

    fun computeMsUntilNextWindow(rules: ScheduleRules, nowCal: Calendar = Calendar.getInstance()): Long {
        if (!rules.enabled || rules.activeDaysMask == 0) return 0L
        val currentHour = nowCal.get(Calendar.HOUR_OF_DAY)
        val currentDayBit = calendarDayToBitMask(nowCal.get(Calendar.DAY_OF_WEEK))
        if ((rules.activeDaysMask and currentDayBit) != 0 &&
            isWithinHourWindow(currentHour, rules.startHour, rules.endHour)
        ) {
            return 0L
        }
        val probe = nowCal.clone() as Calendar
        probe.set(Calendar.MINUTE, 0)
        probe.set(Calendar.SECOND, 0)
        probe.set(Calendar.MILLISECOND, 0)
        for (hourOffset in 1..(7 * 24 + 1)) {
            probe.add(Calendar.HOUR_OF_DAY, 1)
            val h = probe.get(Calendar.HOUR_OF_DAY)
            val dayBit = calendarDayToBitMask(probe.get(Calendar.DAY_OF_WEEK))
            if ((rules.activeDaysMask and dayBit) != 0 &&
                isWithinHourWindow(h, rules.startHour, rules.endHour)
            ) {
                return (probe.timeInMillis - nowCal.timeInMillis).coerceAtLeast(60_000L)
            }
        }
        return 15L * 60_000L
    }

    fun evaluate(
        settings: AppSettingsState,
        itemWifiOnly: Boolean,
        expectedBytes: Long?,
        conditions: DeviceConditions,
        isManualStart: Boolean = false
    ): ScheduleDecision {
        val thermalActive = settings.scheduleRules.thermalProtection &&
            conditions.temperatureC >= THERMAL_THROTTLE_CELSIUS

        if (!conditions.isConnected) {
            return ScheduleDecision(
                allowed = false,
                reasonCode = "ERR_OFFLINE",
                reasonMessage = "No active network connection. Waiting to resume.",
                thermalThrottle = thermalActive,
                requireUnmetered = itemWifiOnly || settings.pauseQueueOnCellular
            )
        }

        if ((itemWifiOnly || (!isManualStart && settings.pauseQueueOnCellular)) && !conditions.isWifi && conditions.isMetered) {
            return ScheduleDecision(
                allowed = false,
                reasonCode = "WAIT_WIFI",
                reasonMessage = "Waiting for unmetered Wi-Fi connection.",
                thermalThrottle = thermalActive,
                requireUnmetered = true
            )
        }

        if (settings.wifiOnlyLargeFiles &&
            expectedBytes != null &&
            expectedBytes >= LARGE_FILE_THRESHOLD_BYTES &&
            !conditions.isWifi &&
            conditions.isMetered
        ) {
            return ScheduleDecision(
                allowed = false,
                reasonCode = "WAIT_WIFI_LARGE",
                reasonMessage = "Large file (>= 50 MB) waiting for Wi-Fi.",
                thermalThrottle = thermalActive,
                requireUnmetered = true
            )
        }

        if (settings.pauseIfBatteryLow &&
            !conditions.isCharging &&
            conditions.batteryPercent in 1 until LOW_BATTERY_THRESHOLD_PERCENT
        ) {
            return ScheduleDecision(
                allowed = false,
                reasonCode = "WAIT_BATTERY",
                reasonMessage = "Paused while battery is low (${conditions.batteryPercent}%).",
                thermalThrottle = thermalActive,
                requireCharging = true
            )
        }

        if (!isManualStart && settings.scheduleRules.enabled) {
            val rules = settings.scheduleRules
            if (rules.activeDaysMask != 0 && (rules.activeDaysMask and conditions.dayOfWeekBit) == 0) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_SCHEDULE",
                    reasonMessage = "Scheduled off-peak day not active yet.",
                    thermalThrottle = thermalActive,
                    requireUnmetered = rules.unmeteredWifiOnly,
                    requireCharging = rules.requireCharging,
                    minDelayMs = computeMsUntilNextWindow(rules)
                )
            }
            if (!isWithinHourWindow(conditions.hourOfDay, rules.startHour, rules.endHour)) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_SCHEDULE",
                    reasonMessage = "Waiting for scheduled window (${rules.startHour}:00–${rules.endHour}:00).",
                    thermalThrottle = thermalActive,
                    requireUnmetered = rules.unmeteredWifiOnly,
                    requireCharging = rules.requireCharging,
                    minDelayMs = computeMsUntilNextWindow(rules)
                )
            }
            if (rules.unmeteredWifiOnly && !conditions.isWifi && conditions.isMetered) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_WIFI",
                    reasonMessage = "Scheduled rule requires unmetered Wi-Fi.",
                    thermalThrottle = thermalActive,
                    requireUnmetered = true
                )
            }
            val cleanSsid = conditions.currentSsid?.trim()?.trim('"')
            if (conditions.isWifi &&
                rules.ssidWhitelist.isNotEmpty() &&
                !cleanSsid.isNullOrBlank() &&
                !cleanSsid.equals("<unknown ssid>", ignoreCase = true) &&
                rules.ssidWhitelist.none { it.equals(cleanSsid, ignoreCase = true) }
            ) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_WIFI_SSID",
                    reasonMessage = "Wi-Fi '$cleanSsid' is not in allowed schedule SSIDs.",
                    thermalThrottle = thermalActive,
                    requireUnmetered = true
                )
            }
            if (rules.roamVpnGuard && !conditions.isVpn) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_VPN",
                    reasonMessage = "VPN protection enabled: connect VPN to run scheduled queue.",
                    thermalThrottle = thermalActive
                )
            }
            if (rules.requireCharging && !conditions.isCharging) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_CHARGING",
                    reasonMessage = "Scheduled downloads require charger connected.",
                    thermalThrottle = thermalActive,
                    requireCharging = true
                )
            }
            if (!conditions.isCharging && conditions.batteryPercent in 1 until rules.minBatteryPercent) {
                return ScheduleDecision(
                    allowed = false,
                    reasonCode = "WAIT_BATTERY",
                    reasonMessage = "Battery (${conditions.batteryPercent}%) is below scheduled minimum (${rules.minBatteryPercent}%).",
                    thermalThrottle = thermalActive,
                    requireCharging = true
                )
            }
        }

        return ScheduleDecision(
            allowed = true,
            thermalThrottle = thermalActive
        )
    }

    @Suppress("DEPRECATION")
    fun readDeviceConditions(context: Context, networkStatus: NetworkStatus): DeviceConditions {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
        val tempC = tempTenths / 10f

        val ssid = if (networkStatus.isWifi) {
            runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.connectionInfo?.ssid?.trim()?.trim('"')
                    ?.takeIf { it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true) }
            }.getOrNull()
        } else null

        val nowCal = Calendar.getInstance()
        return DeviceConditions(
            batteryPercent = batteryPct,
            isCharging = isCharging,
            temperatureC = tempC,
            isConnected = networkStatus.isConnected,
            isWifi = networkStatus.isWifi,
            isMetered = networkStatus.isMetered,
            isVpn = networkStatus.isVpn,
            currentSsid = ssid,
            dayOfWeekBit = calendarDayToBitMask(nowCal.get(Calendar.DAY_OF_WEEK)),
            hourOfDay = nowCal.get(Calendar.HOUR_OF_DAY)
        )
    }

    fun describeLiveStatus(
        context: Context,
        settings: AppSettingsState,
        networkStatus: NetworkStatus,
        candidateRules: ScheduleRules = settings.scheduleRules
    ): String {
        val cond = readDeviceConditions(context, networkStatus)
        val previewSettings = settings.copy(scheduleRules = candidateRules)
        val dec = evaluate(previewSettings, itemWifiOnly = false, expectedBytes = null, conditions = cond, isManualStart = false)
        return if (dec.allowed) {
            val tempNote = if (dec.thermalThrottle) " (thermal throttle active at ${cond.temperatureC}°C)" else ""
            "All conditions met (${cond.batteryPercent}% battery, ${networkStatus.displayLabel})$tempNote"
        } else {
            dec.reasonMessage ?: "Waiting on schedule condition"
        }
    }
}
