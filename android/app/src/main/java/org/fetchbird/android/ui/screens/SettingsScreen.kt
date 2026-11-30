package org.fetchbird.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsRow
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

private data class SpeedLimitOption(
    val bytesPerSec: Long,
    val label: String,
    val description: String
)

private val appearanceOptions = listOf(
    ThemeMode.SYSTEM to "System default",
    ThemeMode.LIGHT to "Light",
    ThemeMode.DARK to "Dark"
)

private val speedLimitOptions = listOf(
    SpeedLimitOption(0L, "Unlimited", "Use full available bandwidth"),
    SpeedLimitOption(1024L * 1024L, "1 MB/s", "Gentle background transfers"),
    SpeedLimitOption(5L * 1024L * 1024L, "5 MB/s", "Balanced for browsing and video calls"),
    SpeedLimitOption(10L * 1024L * 1024L, "10 MB/s", "Fast transfers with mild headroom"),
    SpeedLimitOption(25L * 1024L * 1024L, "25 MB/s", "High-speed wired or Wi-Fi cap")
)

@Composable
fun SettingsScreen(
    settingsState: AppSettingsState,
    rustEngineVersion: String,
    onChangeThreadsPerTask: (Int) -> Unit,
    onToggleDynamicRealloc: (Boolean) -> Unit,
    onTogglePrealloc: (Boolean) -> Unit,
    onToggleWifiOnlyLarge: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onCycleSpeedLimit: () -> Unit,
    onPickSafDirectory: () -> Unit,
    onOpenScheduledRules: () -> Unit,
    onOpenAuthVault: () -> Unit,
    onOpenBearerHeaders: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onUpdateExtractors: suspend () -> String = { "Ready" },
    onSelectThemeMode: (ThemeMode) -> Unit = { mode -> onToggleDarkTheme(mode == ThemeMode.DARK) },
    onSelectSpeedLimit: (Long) -> Unit = { onCycleSpeedLimit() },
    listState: LazyListState = rememberLazyListState()
) {
    val scope = rememberCoroutineScope()
    var extractorStatus by remember { mutableStateOf("YouTube, Instagram, TikTok, Facebook & more") }
    var updatingExtractors by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }

    val appearanceLabel = when (settingsState.themeMode) {
        ThemeMode.SYSTEM -> "System default"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }

    val speedLimitLabel = speedLimitOptions.firstOrNull {
        it.bytesPerSec == settingsState.speedLimitBytesPerSec
    }?.label ?: if (settingsState.speedLimitBytesPerSec <= 0L) "Unlimited"
    else FormatUtils.formatSpeed(settingsState.speedLimitBytesPerSec)

    val scheduleSummary = if (settingsState.scheduleRules.enabled) {
        "${FormatUtils.formatHour(settingsState.scheduleRules.startHour)} – ${FormatUtils.formatHour(settingsState.scheduleRules.endHour)}"
    } else {
        "Off"
    }

    if (showAppearanceDialog) {
        AlertDialog(
            onDismissRequest = { showAppearanceDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = {
                Text("Appearance", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)) {
                    appearanceOptions.forEach { (mode, label) ->
                        val selected = settingsState.themeMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                                .clip(FetchBirdShapes.Chip)
                                .clickable(role = Role.RadioButton) {
                                    onSelectThemeMode(mode)
                                    showAppearanceDialog = false
                                }
                                .padding(horizontal = FetchBirdSpacing.Sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = FetchbirdTokens.Primary,
                                    unselectedColor = FetchbirdTokens.OnSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                            Text(label, style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAppearanceDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
                ) {
                    Text("Close", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            }
        )
    }

    if (showSpeedLimitDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedLimitDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = {
                Text("Download speed limit", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)) {
                    speedLimitOptions.forEach { option ->
                        val selected = settingsState.speedLimitBytesPerSec == option.bytesPerSec
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(FetchBirdShapes.Chip)
                                .clickable(role = Role.RadioButton) {
                                    onSelectSpeedLimit(option.bytesPerSec)
                                    showSpeedLimitDialog = false
                                }
                                .padding(horizontal = FetchBirdSpacing.Sm, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = FetchbirdTokens.Primary,
                                    unselectedColor = FetchbirdTokens.OnSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                            Column {
                                Text(option.label, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                Text(option.description, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showSpeedLimitDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
                ) {
                    Text("Close", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            }
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Background),
        contentPadding = PaddingValues(
            start = FetchBirdSpacing.ScreenHorizontal,
            end = FetchBirdSpacing.ScreenHorizontal,
            top = FetchBirdSpacing.Sm,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Lg)
    ) {
        // General
        item(key = "sec_general", contentType = "settings_group") {
            SettingsGroup(title = "General") {
                SettingsRow(
                    title = "Appearance",
                    subtitle = "Choose light, dark, or match your system",
                    valueText = appearanceLabel,
                    icon = Icons.Outlined.BrightnessMedium,
                    onClick = { showAppearanceDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    title = "Download folder",
                    subtitle = settingsState.defaultSafDisplayPath,
                    valueText = "Change",
                    icon = Icons.Outlined.FolderOpen,
                    onClick = onPickSafDirectory
                )
                SettingsDivider()
                SettingsRow(
                    title = "Permissions & background setup",
                    subtitle = "Notifications, folder access, and battery optimization",
                    icon = Icons.Outlined.NotificationsActive,
                    onClick = onOpenOnboarding
                )
            }
        }

        // Downloads
        item(key = "sec_downloads", contentType = "settings_group") {
            SettingsGroup(title = "Downloads") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = FetchBirdSpacing.Md)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Hub,
                            contentDescription = null,
                            tint = FetchbirdTokens.Primary,
                            modifier = Modifier.size(FetchBirdIconSizes.Md)
                        )
                        Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
                        Column {
                            Text(
                                text = "Connections per download",
                                style = FetchbirdType.ItemTitle,
                                color = FetchbirdTokens.OnSurface
                            )
                            Text(
                                text = "Parallel connections (1–16)",
                                style = FetchbirdType.Supporting,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(FetchBirdShapes.Chip)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                        ) {
                            IconButton(
                                onClick = {
                                    if (settingsState.defaultThreadsPerTask > 1) {
                                        onChangeThreadsPerTask(settingsState.defaultThreadsPerTask - 1)
                                    }
                                },
                                enabled = settingsState.defaultThreadsPerTask > 1,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Decrease connections per download",
                                    tint = if (settingsState.defaultThreadsPerTask > 1) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                                )
                            }
                        }

                        Text(
                            text = "${settingsState.defaultThreadsPerTask}",
                            style = FetchbirdType.MonoMetricMd,
                            color = FetchbirdTokens.Primary,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )

                        Box(
                            modifier = Modifier
                                .clip(FetchBirdShapes.Chip)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                        ) {
                            IconButton(
                                onClick = {
                                    if (settingsState.defaultThreadsPerTask < 16) {
                                        onChangeThreadsPerTask(settingsState.defaultThreadsPerTask + 1)
                                    }
                                },
                                enabled = settingsState.defaultThreadsPerTask < 16,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Increase connections per download",
                                    tint = if (settingsState.defaultThreadsPerTask < 16) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                SettingsToggleRow(
                    title = "Dynamic segment balancing",
                    subtitle = "Automatically split slow or idle segments across active connections",
                    icon = Icons.Outlined.Tune,
                    checked = settingsState.dynamicRangeReallocation,
                    onCheckedChange = onToggleDynamicRealloc
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = "Preallocate disk space",
                    subtitle = "Check storage availability and reserve file size before starting",
                    icon = Icons.Outlined.SdStorage,
                    checked = settingsState.preallocateDiskSpace,
                    onCheckedChange = onTogglePrealloc
                )

                SettingsDivider()

                SettingsRow(
                    title = "Social media extractors",
                    subtitle = extractorStatus,
                    valueText = if (updatingExtractors) "Updating..." else "Update",
                    icon = Icons.Outlined.VideoLibrary,
                    enabled = !updatingExtractors,
                    showChevron = false,
                    onClick = {
                        scope.launch {
                            updatingExtractors = true
                            extractorStatus = runCatching { onUpdateExtractors() }
                                .getOrElse { err ->
                                    val hint = err.message?.trim()?.take(48)?.takeIf { it.isNotBlank() } ?: "check network"
                                    "Update failed ($hint); using built-in version"
                                }
                            updatingExtractors = false
                        }
                    }
                )
            }
        }

        // Network & scheduling
        item(key = "sec_network", contentType = "settings_group") {
            SettingsGroup(title = "Network & scheduling") {
                SettingsRow(
                    title = "Download speed limit",
                    subtitle = "Cap total download speed across active tasks",
                    valueText = speedLimitLabel,
                    icon = Icons.Outlined.Speed,
                    onClick = { showSpeedLimitDialog = true }
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = "Require Wi-Fi for large files",
                    subtitle = "Pause files larger than 50 MB when on mobile data",
                    icon = Icons.Outlined.Wifi,
                    checked = settingsState.wifiOnlyLargeFiles,
                    onCheckedChange = onToggleWifiOnlyLarge
                )
                SettingsDivider()
                SettingsRow(
                    title = "Scheduled downloads",
                    subtitle = "Off-peak window and charging rules",
                    valueText = scheduleSummary,
                    icon = Icons.Outlined.Schedule,
                    onClick = onOpenScheduledRules
                )
            }
        }

        // Privacy & security
        item(key = "sec_privacy", contentType = "settings_group") {
            SettingsGroup(title = "Privacy & security") {
                SettingsRow(
                    title = "Saved logins & cookies",
                    subtitle = "Encrypted credentials for protected downloads",
                    icon = Icons.Outlined.VpnKey,
                    onClick = onOpenAuthVault
                )
                SettingsDivider()
                SettingsRow(
                    title = "Custom headers & tokens",
                    subtitle = "Origin-scoped authorization headers",
                    icon = Icons.Outlined.Http,
                    onClick = onOpenBearerHeaders
                )
                SettingsDivider()
                SettingsRow(
                    title = "Offline-first privacy",
                    subtitle = "No analytics, tracking, or remote telemetry",
                    icon = Icons.Outlined.VerifiedUser,
                    showChevron = false
                )
            }
        }

        // Advanced
        item(key = "sec_advanced", contentType = "settings_group") {
            SettingsGroup(title = "Advanced") {
                SettingsRow(
                    title = "Global connection limit",
                    subtitle = "Managed automatically by the download engine",
                    valueText = "${settingsState.globalConnectionCap} max",
                    icon = Icons.Outlined.Security,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = "Two-tier atomic staging",
                    subtitle = "Stages downloads privately before saving to your folder",
                    icon = Icons.Outlined.SdStorage,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = "Diagnostic logs & export",
                    subtitle = "Inspect engine events and export redacted bundles",
                    icon = Icons.Outlined.Terminal,
                    onClick = onOpenDiagnostics
                )
            }
        }

        // About
        item(key = "sec_about", contentType = "settings_group") {
            SettingsGroup(title = "About") {
                SettingsRow(
                    title = "FetchBird",
                    subtitle = "$rustEngineVersion · Apache-2.0 license",
                    valueText = "v0.1.0-alpha",
                    icon = Icons.Outlined.Info,
                    showChevron = false
                )
            }
        }
    }
}
