package org.fetchbird.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SnippetFolder
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.FetchbirdToggleRow
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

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
    onUpdateExtractors: suspend () -> String = { "Ready" }
) {
    val scope = rememberCoroutineScope()
    var extractorStatus by remember { mutableStateOf("YouTube, IG, TikTok, FB & 1000+ sites") }
    var updatingExtractors by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Surface),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Subheader
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Core Engine Configuration", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StatusBadge("RUST-CORE v0.1", FetchbirdTokens.OnPrimaryContainer, FetchbirdTokens.PrimaryContainer.copy(alpha = 0.6f))
                }
                Text(
                    text = "Calibrate multi-threaded sockets, atomic disk writes, and native Android IPC pipeline.",
                    style = FetchbirdType.BodySm,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
            }
        }

        // Engine Pulse Card
        item {
            Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.TealBase.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Speed, contentDescription = null, tint = FetchbirdTokens.Primary)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Throughput Architecture", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rustEngineVersion, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("ENGINE STATE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                        Text("SYNCHRONIZED", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Primary, maxLines = 1)
                    }
                }
            }
        }

        // SECTION 1: Engine & Concurrency
        item {
            SectionTitle(icon = Icons.Outlined.Hub, title = "ENGINE & CONCURRENCY")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Default connections per task", style = FetchbirdType.BodyLg, color = FetchbirdTokens.OnSurface)
                            Text("Worker threads per download task (Range 1–16)", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHigh).padding(4.dp)
                        ) {
                            CompactIconAction(
                                onClick = { if (settingsState.defaultThreadsPerTask > 1) onChangeThreadsPerTask(settingsState.defaultThreadsPerTask - 1) },
                                contentDescription = "Decrease",
                                icon = Icons.Outlined.Remove,
                                tint = FetchbirdTokens.OnSurfaceVariant,
                                size = 30.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                containerColor = FetchbirdTokens.SurfaceContainer
                            )
                            Text(
                                text = "${settingsState.defaultThreadsPerTask} conn",
                                style = FetchbirdType.LabelMd,
                                color = FetchbirdTokens.Primary,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            CompactIconAction(
                                onClick = { if (settingsState.defaultThreadsPerTask < 16) onChangeThreadsPerTask(settingsState.defaultThreadsPerTask + 1) },
                                contentDescription = "Increase",
                                icon = Icons.Outlined.Add,
                                tint = FetchbirdTokens.OnSurfaceVariant,
                                size = 30.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                containerColor = FetchbirdTokens.SurfaceContainer
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Global connection cap", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                            Text("Hard limit across all active queues", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        StatusBadge("${settingsState.globalConnectionCap} connections", FetchbirdTokens.SkyAccent, FetchbirdTokens.SurfaceContainerHighest)
                    }

                    FetchbirdToggleRow(
                        title = "Dynamic range reallocation",
                        subtitle = "Automatically splits slow or idle segments across active sockets",
                        checked = settingsState.dynamicRangeReallocation,
                        onCheckedChange = onToggleDynamicRealloc
                    )
                }
            }
        }

        // SECTION 2: Storage & File Safety (SAF)
        item {
            SectionTitle(icon = Icons.Outlined.FolderSpecial, title = "STORAGE & FILE SAFETY (SAF)")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Default download directory", style = FetchbirdType.BodyLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                        Button(
                            onClick = onPickSafDirectory,
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Primary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("CHANGE", style = FetchbirdType.LabelMd)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.SnippetFolder, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = settingsState.defaultSafDisplayPath,
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Two-tier atomic staging", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                            Text(
                                "App-private staging journal + SAF commit on completion to prevent half-written byte corruption.",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }

                    FetchbirdToggleRow(
                        title = "Preallocate disk space",
                        subtitle = "Checks available storage and reserves blocks up-front",
                        checked = settingsState.preallocateDiskSpace,
                        onCheckedChange = onTogglePrealloc
                    )
                }
            }
        }

        // SECTION 3: Network, Bandwidth & Lifecycle
        item {
            SectionTitle(icon = Icons.Outlined.NotificationsActive, title = "NETWORK, SCHEDULER & LIFECYCLE")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onCycleSpeedLimit() },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("Global download speed limit", style = FetchbirdType.BodyLg, color = FetchbirdTokens.OnSurface)
                            Text("Tap to cycle token bucket limiter", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHigh).padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.AllInclusive, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (settingsState.speedLimitBytesPerSec <= 0L) "Unlimited"
                                else FormatUtils.formatSpeed(settingsState.speedLimitBytesPerSec),
                                style = FetchbirdType.LabelMd,
                                color = FetchbirdTokens.Primary
                            )
                        }
                    }

                    FetchbirdToggleRow(
                        title = "Require Wi-Fi for large files",
                        subtitle = "Require unmetered Wi-Fi for files > 50 MB",
                        checked = settingsState.wifiOnlyLargeFiles,
                        onCheckedChange = onToggleWifiOnlyLarge
                    )

                    FetchbirdToggleRow(
                        title = "Dark / White Mode",
                        subtitle = if (settingsState.darkThemeEnabled) {
                            "Dark mode active (#101414) — toggle off for White mode"
                        } else {
                            "White mode active (#FFFFFF) — toggle on for Dark mode"
                        },
                        checked = settingsState.darkThemeEnabled,
                        onCheckedChange = onToggleDarkTheme
                    )

                    SettingsLinkRow(
                        icon = Icons.Outlined.NightsStay,
                        title = "Scheduled Transfers & Off-Peak Rules",
                        subtitle = "UIDT JobScheduler window (${FormatUtils.formatHour(settingsState.scheduleRules.startHour)}–${FormatUtils.formatHour(settingsState.scheduleRules.endHour)})",
                        onClick = onOpenScheduledRules
                    )
                    SettingsLinkRow(
                        icon = Icons.Outlined.Android,
                        title = "Permissions & Android 15 UIDT Setup",
                        subtitle = "Notifications, SAF Tree, Battery Doze exemption",
                        onClick = onOpenOnboarding
                    )
                }
            }
        }

        // SECTION 4: Security, Auth Vault & Diagnostics
        item {
            SectionTitle(icon = Icons.Outlined.Security, title = "SECURITY, PRIVACY & DIAGNOSTICS")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("No telemetry or analytics", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, fontWeight = FontWeight.Medium)
                            Text("Zero remote logging, 100% offline-first.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }

                    SettingsLinkRow(
                        icon = Icons.Outlined.Key,
                        title = "Authentication & Cookie Vault",
                        subtitle = "Android Keystore AES-256-GCM + RFC 6265 cookies",
                        onClick = onOpenAuthVault
                    )
                    SettingsLinkRow(
                        icon = Icons.Outlined.Hub,
                        title = "Bearer Token & Custom Headers",
                        subtitle = "JWT decoder, origin-locked header matrix",
                        onClick = onOpenBearerHeaders
                    )
                    SettingsLinkRow(
                        icon = Icons.Outlined.Terminal,
                        title = "Export redacted diagnostic logs",
                        subtitle = "Sanitized SQLite event bus & ZIP exporter",
                        onClick = onOpenDiagnostics
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .clickable(enabled = !updatingExtractors) {
                                scope.launch {
                                    updatingExtractors = true
                                    extractorStatus = "Checking for latest yt-dlp update..."
                                    extractorStatus = runCatching { onUpdateExtractors() }
                                        .getOrElse { err -> "Update failed: ${err.message}" }
                                    updatingExtractors = false
                                }
                            }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = FetchbirdTokens.SkyAccent, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Social Media Extractors", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, fontWeight = FontWeight.Medium)
                                Text(extractorStatus, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        StatusBadge(
                            text = if (updatingExtractors) "UPDATING" else "UPDATE",
                            textColor = FetchbirdTokens.Primary,
                            containerColor = FetchbirdTokens.SurfaceContainerHighest
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text("About Fetchbird", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, fontWeight = FontWeight.SemiBold)
                            Text("v0.1.0-alpha (Rust Engine + Compose)", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                        StatusBadge("Apache-2.0", FetchbirdTokens.Primary, FetchbirdTokens.SurfaceContainerHighest)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(title, style = FetchbirdType.LabelLg, color = FetchbirdTokens.Secondary)
    }
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(FetchbirdTokens.SurfaceContainerLow)
            .clickable { onClick() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, fontWeight = FontWeight.Medium)
                Text(subtitle, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}
