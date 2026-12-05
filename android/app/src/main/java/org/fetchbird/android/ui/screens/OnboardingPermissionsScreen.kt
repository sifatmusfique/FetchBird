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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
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
    var workerCount by remember { mutableIntStateOf(settingsState.defaultThreadsPerTask.coerceIn(1, 16)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifyGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifyGranted = granted
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(title = "Permissions & setup", onBack = onBack)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = FetchBirdSpacing.ScreenHorizontal,
                vertical = FetchBirdSpacing.Md
            ),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {
            // Welcome & Privacy Overview
            item(key = "onb_intro", contentType = "intro") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                            Text("Private, fast, and reliable", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
                        }
                        Text(
                            text = "FetchBird runs locally with no accounts or analytics. Grant only the permissions you want for background downloads and your preferred folder.",
                            style = FetchbirdType.Body,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            // Notifications
            item(key = "onb_notif", contentType = "perm") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Text("Download notifications", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                            }
                            StatusIndicator(
                                text = if (notifyGranted) "Granted" else "Needed",
                                textColor = if (notifyGranted) FetchbirdTokens.StatusSuccess else FetchbirdTokens.StatusWarning,
                                containerColor = if (notifyGranted) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.StatusWarning.copy(alpha = 0.14f)
                            )
                        }
                        Text(
                            text = "Shows live transfer progress and pause controls in your notification shade.",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        if (!notifyGranted) {
                            PrimaryButton(
                                text = "Allow notifications",
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Folder Access
            item(key = "onb_saf", contentType = "perm") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Text("Download folder", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                            }
                            StatusIndicator(
                                text = if (settingsState.defaultSafTreeUri != null) "Selected" else "Default",
                                textColor = FetchbirdTokens.Primary,
                                containerColor = FetchbirdTokens.PrimaryContainer
                            )
                        }
                        Text(
                            text = settingsState.defaultSafDisplayPath,
                            style = FetchbirdType.MonoLog,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        SecondaryButton(
                            text = "Choose folder",
                            onClick = onPickSafTree,
                            icon = Icons.Outlined.FolderOpen,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Battery Exemption
            item(key = "onb_battery", contentType = "perm") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                Icon(Icons.Outlined.Bolt, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Text("Unrestricted background battery", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                            }
                            StatusIndicator(
                                text = if (batteryExempt) "Enabled" else "Recommended",
                                textColor = if (batteryExempt) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                containerColor = if (batteryExempt) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.SurfaceContainer
                            )
                        }
                        Text(
                            text = "Helps large multi-gigabyte downloads finish reliably when the screen is off.",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        SecondaryButton(
                            text = if (batteryExempt) "Battery optimization configured" else "Open battery settings",
                            onClick = {
                                runCatching {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                }
                                batteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Initial Download Defaults
            item(key = "onb_defaults", contentType = "defaults") {
                SettingsGroup(title = "Default download behavior") {
                    SettingsToggleRow(
                        title = "Require Wi-Fi for large files",
                        subtitle = "Pause transfers larger than 50 MB on mobile data",
                        checked = wifiOnly,
                        onCheckedChange = { wifiOnly = it }
                    )
                    SettingsDivider()
                    Column(
                        modifier = Modifier.padding(FetchBirdSpacing.Lg),
                        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Text("Parallel connections", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                            }
                            Text("$workerCount", style = FetchbirdType.MonoMetricMd, color = FetchbirdTokens.Primary)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                            listOf(4 to "4", 8 to "8 (Fast)", 12 to "12", 16 to "16 (Max)").forEach { (cnt, label) ->
                                val active = workerCount == cnt
                                Surface(
                                    color = if (active) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, if (active) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .clip(FetchBirdShapes.Chip)
                                        .clickable { workerCount = cnt }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = FetchbirdType.Supporting,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (active) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "onb_android15", contentType = "info") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Icon(Icons.Outlined.Memory, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Long background transfers automatically use Android User-Initiated Data Transfer jobs for OS compliance.",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            item(key = "onb_done", contentType = "cta") {
                PrimaryButton(
                    text = "Done",
                    onClick = { onCompleteSetup(wifiOnly, workerCount) },
                    icon = Icons.Outlined.Check,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
