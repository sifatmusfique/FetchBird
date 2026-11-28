package org.fetchbird.android.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun OnboardingPermissionsScreen(
    settingsState: AppSettingsState,
    onPickSafTree: () -> Unit,
    onCompleteSetup: (wifiOnly: Boolean, workerCount: Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var notifyGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val powerManager = context.getSystemService(PowerManager::class.java)
    var batteryExempt by remember {
        mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true)
    }
    var wifiOnly by remember { mutableStateOf(settingsState.wifiOnlyLargeFiles) }
    var workerCount by remember { mutableIntStateOf(settingsState.defaultThreadsPerTask.coerceIn(1, 8)) }

    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifyGranted = granted
    }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(title = "Permissions & Setup", onBack = onBack)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Stepper
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("INITIALIZATION PROTOCOL", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Permissions & Runtime", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StatusBadge("SYS_CONFIG", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
                    }
                    Row(modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(FetchbirdTokens.SurfaceContainerHighest)) {
                        Box(modifier = Modifier.weight(1f).height(4.dp).background(FetchbirdTokens.Primary))
                    }
                }
            }

            // Hero Identity Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                    Text("CORE DAEMON INIT", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("Fetchbird Engine", style = FetchbirdType.HeadlineMd, color = FetchbirdTokens.OnSurface)
                                Spacer(modifier = Modifier.height(2.dp))
                                StatusBadge("v0.1.0-alpha • APACHE-2.0", FetchbirdTokens.TealBase, FetchbirdTokens.SurfaceContainerHighest)
                            }
                            Box(
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(FetchbirdTokens.SurfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.FlightTakeoff, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(28.dp))
                            }
                        }

                        Text(
                            "Engineered for zero-loss telemetry, continuous byte-stream concurrency, and crash resilience. No accounts, no analytic telemetry, strictly offline-first.",
                            style = FetchbirdType.BodyMd,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(16.dp))
                                Text("ZERO TELEMETRY & KEYSTORE SCOPE", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface)
                            }
                            Text(
                                "All URI handles, authorization headers, and task matrices are sealed inside the hardware-backed Android Keystore and stored locally via SQLite WAL mode.",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Permissions Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(20.dp))
                        Text("Android Runtime Permissions", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("ADR-004 BOUND", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                }
            }

            // Card 1: Notifications
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = FetchbirdTokens.SkyAccent)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Foreground Live Telemetry", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("POST_NOTIFICATIONS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            StatusBadge(
                                if (notifyGranted) "GRANTED" else "REQUIRED",
                                if (notifyGranted) FetchbirdTokens.StatusSuccess else FetchbirdTokens.StatusWarning,
                                FetchbirdTokens.SurfaceContainerHigh
                            )
                        }
                        Text(
                            "Android 13+ requires explicit authorization to stream byte throughput and lockscreen pause/abort controls.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                enabled = !notifyGranted,
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (notifyGranted) FetchbirdTokens.SurfaceContainerHighest else FetchbirdTokens.Primary,
                                    contentColor = if (notifyGranted) FetchbirdTokens.TealBase else FetchbirdTokens.OnPrimary
                                )
                            ) {
                                Icon(if (notifyGranted) Icons.Outlined.Check else Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (notifyGranted) "Granted" else "Grant Access", style = FetchbirdType.LabelMd)
                            }
                        }
                    }
                }
            }

            // Card 2: SAF Scoped Tree
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.FolderSpecial, contentDescription = null, tint = FetchbirdTokens.Primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Storage Access Framework (SAF)", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("ACTION_OPEN_DOCUMENT_TREE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            StatusBadge(
                                if (settingsState.defaultSafTreeUri != null) "BOUND TREE" else "APP-PRIVATE",
                                FetchbirdTokens.StatusSuccess,
                                FetchbirdTokens.StatusSuccess.copy(alpha = 0.12f)
                            )
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp)
                        ) {
                            Text(settingsState.defaultSafDisplayPath, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface)
                        }
                        Text(
                            "No broad filesystem MANAGE_EXTERNAL_STORAGE requested. Only user-selected SAF trees are granted.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = onPickSafTree,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHighest, contentColor = FetchbirdTokens.OnSurface)
                            ) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pick SAF Tree", style = FetchbirdType.LabelMd)
                            }
                        }
                    }
                }
            }

            // Card 3: Battery Optimization
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.Bolt, contentDescription = null, tint = FetchbirdTokens.Tertiary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Doze Exemption & Battery Life", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("IGNORE_BATTERY_OPTIMIZATIONS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            StatusBadge(
                                if (batteryExempt) "EXEMPT" else "RECOMMENDED",
                                FetchbirdTokens.Secondary,
                                FetchbirdTokens.Secondary.copy(alpha = 0.12f)
                            )
                        }
                        Text(
                            "Prevents OS Doze drops during deep sleep on multi-gigabyte transfers.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        context.startActivity(intent)
                                    }
                                    batteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHighest, contentColor = FetchbirdTokens.OnSurface)
                            ) {
                                Text("Configure Battery Policy", style = FetchbirdType.LabelMd)
                            }
                        }
                    }
                }
            }

            // Android 15 ADR-005 Notice
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Memory, contentDescription = null, tint = FetchbirdTokens.Primary)
                            Column {
                                Text("Android 15 dataSync Execution", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface)
                                Text("SPECIFICATION ADR-005", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                            }
                        }
                        Text(
                            "Under Android 15, dataSync Foreground Services have a 6-hour ceiling per 24h cycle. Fetchbird seamlessly transitions long-running transfers into User-Initiated Data Transfer (UIDT) JobScheduler windows.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            // Initial Tuning Defaults
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.TealBase)
                            Text("Engine Tuning Defaults", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("Download over Wi-Fi Only", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                                Text("Pause tasks automatically on metered cellular", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            Switch(
                                checked = wifiOnly,
                                onCheckedChange = { wifiOnly = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = FetchbirdTokens.OnPrimary, checkedTrackColor = FetchbirdTokens.Primary)
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Automatic Multipart Chunk Slicing", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            Text("${workerCount} WORKERS", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Primary, maxLines = 1)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1 to "1x", 2 to "2x", 4 to "4x Auto", 8 to "8x Max").forEach { (cnt, label) ->
                                val active = workerCount == cnt
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainerHighest)
                                        .clickable { workerCount = cnt }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, style = FetchbirdType.LabelMd, color = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Complete CTA
            item {
                Button(
                    onClick = { onCompleteSetup(wifiOnly, workerCount) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.Primary, contentColor = FetchbirdTokens.OnPrimary),
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Text("Complete Setup & Launch Home", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Outlined.RocketLaunch, contentDescription = null)
                }
            }
        }
    }
}
