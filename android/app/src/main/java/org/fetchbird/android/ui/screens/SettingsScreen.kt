package org.fetchbird.android.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.BuildConfig
import org.fetchbird.android.core.security.CookieExportManager
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.AppUpdateChecker
import org.fetchbird.android.engine.AppUpdateInfo
import org.fetchbird.android.network.ProxyConfig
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
    onToggleAutoCategorize: (Boolean) -> Unit = {},
    onToggleAutoExtractArchives: (Boolean) -> Unit = {},
    onToggleSha256Sidecar: (Boolean) -> Unit = {},
    onToggleEmbedMetadata: (Boolean) -> Unit = {},
    onToggleEmbedSubtitles: (Boolean) -> Unit = {},
    onToggleSponsorBlock: (Boolean) -> Unit = {},
    onUpdateProxy: (ProxyConfig) -> Unit = {},
    onOpenSocialCookies: () -> Unit = {},
    onExportBackup: suspend (Uri) -> Result<Int> = { Result.success(0) },
    onImportBackup: suspend (Uri) -> Result<Pair<Int, Int>> = { Result.success(0 to 0) },
    listState: LazyListState = rememberLazyListState(),
    isVisible: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var extractorStatus by remember { mutableStateOf("YouTube, Instagram, TikTok, Facebook & more") }
    var updatingExtractors by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateStatusText by remember { mutableStateOf("Installed: v${BuildConfig.VERSION_NAME}") }
    var downloadingUpdatePct by remember { mutableIntStateOf(-1) }
    var savedCookiesCount by remember { mutableIntStateOf(CookieExportManager.getSavedCookieCount(context)) }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            savedCookiesCount = CookieExportManager.getSavedCookieCount(context)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                savedCookiesCount = CookieExportManager.getSavedCookieCount(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                onExportBackup(uri).onSuccess { count ->
                    Toast.makeText(context, "Exported backup ($count transfers)", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Backup export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                onImportBackup(uri).onSuccess { (dlCount, hdrCount) ->
                    Toast.makeText(context, "Restored settings, $dlCount items & $hdrCount headers", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Backup import failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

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

    if (showProxyDialog) {
        var enabled by remember { mutableStateOf(settingsState.proxyConfig.enabled) }
        var proxyType by remember { mutableStateOf(settingsState.proxyConfig.normalizedType) }
        var host by remember { mutableStateOf(settingsState.proxyConfig.host) }
        var portText by remember { mutableStateOf(settingsState.proxyConfig.port.toString()) }
        var username by remember { mutableStateOf(settingsState.proxyConfig.username) }
        var password by remember { mutableStateOf(settingsState.proxyConfig.password) }

        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = { Text("Proxy settings", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Use proxy", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                        Switch(
                            checked = enabled,
                            onCheckedChange = { enabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = FetchbirdTokens.OnPrimary, checkedTrackColor = FetchbirdTokens.Primary)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        listOf(ProxyConfig.TYPE_HTTP, ProxyConfig.TYPE_SOCKS5).forEach { typeOpt ->
                            val selected = proxyType == typeOpt
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(FetchBirdShapes.Chip)
                                    .background(if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer)
                                    .border(1.dp, if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                                    .clickable { proxyType = typeOpt }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(typeOpt, style = FetchbirdType.ButtonLabel, color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurface)
                            }
                        }
                    }
                    ProxyInputField(value = host, onValueChange = { host = it }, placeholder = "Host (e.g. 127.0.0.1)")
                    ProxyInputField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        placeholder = "Port (e.g. 8080)",
                        keyboardType = KeyboardType.Number
                    )
                    ProxyInputField(value = username, onValueChange = { username = it }, placeholder = "Username (optional)")
                    ProxyInputField(value = password, onValueChange = { password = it }, placeholder = "Password (optional)", isPassword = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val port = (portText.toIntOrNull() ?: 8080).coerceIn(1, 65535)
                        onUpdateProxy(
                            ProxyConfig(
                                enabled = enabled,
                                type = proxyType,
                                host = host.trim(),
                                port = port,
                                username = username.trim(),
                                password = password
                            )
                        )
                        showProxyDialog = false
                    }
                ) {
                    Text("Save", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showProxyDialog = false }) {
                    Text("Cancel", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
                }
            }
        )
    }

    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = { Text("Backup & restore", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface) },
            text = {
                Text(
                    "Export settings, transfer history, schedules, and non-secret headers to a portable JSON file, or restore from an existing backup.",
                    style = FetchbirdType.BodySm,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackupDialog = false
                        exportBackupLauncher.launch("fetchbird-backup-${System.currentTimeMillis() / 1000}.json")
                    }
                ) {
                    Text("Export JSON", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showBackupDialog = false
                            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    ) {
                        Text("Import JSON", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                    }
                    TextButton(onClick = { showBackupDialog = false }) {
                        Text("Close", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
                    }
                }
            }
        )
    }

    if (showUpdateDialog && updateInfo != null) {
        val info = updateInfo!!
        AlertDialog(
            onDismissRequest = { if (downloadingUpdatePct < 0) showUpdateDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = {
                Text(
                    text = if (info.isUpdateAvailable) "Update v${info.latestVersion} available" else "You're up to date",
                    style = FetchbirdType.SectionHeading,
                    color = FetchbirdTokens.OnSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    Text(
                        text = "Installed: v${info.currentVersion} · Latest: v${info.latestVersion}",
                        style = FetchbirdType.MonoMetricSm,
                        color = FetchbirdTokens.OnSurfaceVariant
                    )
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes.take(400),
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                    if (downloadingUpdatePct in 0..100) {
                        LinearProgressIndicator(
                            progress = { downloadingUpdatePct / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = FetchbirdTokens.Primary
                        )
                        Text("Downloading APK ($downloadingUpdatePct%)...", style = FetchbirdType.Supporting, color = FetchbirdTokens.Primary)
                    }
                }
            },
            confirmButton = {
                if (info.isUpdateAvailable && info.apkDownloadUrl != null) {
                    TextButton(
                        enabled = downloadingUpdatePct < 0,
                        onClick = {
                            scope.launch {
                                downloadingUpdatePct = 0
                                AppUpdateChecker.downloadAndVerifyApk(
                                    context = context,
                                    info = info,
                                    proxy = settingsState.proxyConfig.toJavaProxy(),
                                    onProgress = { pct -> downloadingUpdatePct = pct }
                                ).onSuccess { apkFile ->
                                    downloadingUpdatePct = -1
                                    showUpdateDialog = false
                                    AppUpdateChecker.launchApkInstaller(context, apkFile)
                                }.onFailure { err ->
                                    downloadingUpdatePct = -1
                                    Toast.makeText(context, err.message ?: "Update download failed", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (downloadingUpdatePct >= 0) "Downloading..." else "Download & install",
                            style = FetchbirdType.ButtonLabel,
                            color = FetchbirdTokens.Primary
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = downloadingUpdatePct < 0, onClick = { showUpdateDialog = false }) {
                    Text("Close", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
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

                SettingsToggleRow(
                    title = "Auto-categorize by file type",
                    subtitle = "Sort Video, Audio, APKs, Archives & Documents into subfolders",
                    icon = Icons.Outlined.Category,
                    checked = settingsState.autoCategorizeByType,
                    onCheckedChange = onToggleAutoCategorize
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = "Auto-extract ZIP archives",
                    subtitle = "Unpack completed .zip files cleanly into FetchBird folders",
                    icon = Icons.Outlined.FolderZip,
                    checked = settingsState.autoExtractArchives,
                    onCheckedChange = onToggleAutoExtractArchives
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = "Generate .sha256 sidecar files",
                    subtitle = "Save a checksum manifest alongside completed downloads",
                    icon = Icons.Outlined.Tag,
                    checked = settingsState.autoGenerateSha256Manifest,
                    onCheckedChange = onToggleSha256Sidecar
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

        // Media & social
        item(key = "sec_media_social", contentType = "settings_group") {
            SettingsGroup(title = "Media & social") {
                SettingsToggleRow(
                    title = "Embed metadata & cover art",
                    subtitle = "Attach title tags, chapters, and album/video thumbnail",
                    icon = Icons.Outlined.VideoLibrary,
                    checked = settingsState.embedMediaMetadata,
                    onCheckedChange = onToggleEmbedMetadata
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = "Embed subtitles",
                    subtitle = "Download and mux available captions into MP4/MKV videos",
                    icon = Icons.Outlined.Subtitles,
                    checked = settingsState.embedSubtitles,
                    onCheckedChange = onToggleEmbedSubtitles
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = "Skip YouTube sponsors",
                    subtitle = "Remove sponsor, intro, outro & self-promo segments",
                    icon = Icons.Outlined.Tune,
                    checked = settingsState.sponsorBlockEnabled,
                    onCheckedChange = onToggleSponsorBlock
                )
                SettingsDivider()
                SettingsRow(
                    title = "Social sign-in cookies",
                    subtitle = "Authenticate YouTube/Instagram/X for private downloads",
                    valueText = if (savedCookiesCount > 0) "$savedCookiesCount saved" else "Open",
                    icon = Icons.Outlined.Key,
                    onClick = onOpenSocialCookies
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
                SettingsRow(
                    title = "Proxy (HTTP / SOCKS5)",
                    subtitle = "Route direct, yt-dlp & torrent traffic through a proxy",
                    valueText = settingsState.proxyConfig.summaryLabel(),
                    icon = Icons.Outlined.VpnLock,
                    onClick = { showProxyDialog = true }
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
                    title = "Backup & restore",
                    subtitle = "Export or import settings and download history JSON",
                    icon = Icons.Outlined.Backup,
                    onClick = { showBackupDialog = true }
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
                    valueText = "v${BuildConfig.VERSION_NAME}",
                    icon = Icons.Outlined.Info,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = "Check for updates",
                    subtitle = updateStatusText,
                    valueText = if (checkingUpdate) "Checking..." else "Check",
                    icon = Icons.Outlined.SystemUpdate,
                    enabled = !checkingUpdate,
                    showChevron = false,
                    onClick = {
                        scope.launch {
                            checkingUpdate = true
                            updateStatusText = "Checking GitHub releases..."
                            AppUpdateChecker.checkForUpdate(
                                currentVersion = BuildConfig.VERSION_NAME,
                                proxy = settingsState.proxyConfig.toJavaProxy()
                            ).onSuccess { info ->
                                updateInfo = info
                                updateStatusText = if (info.isUpdateAvailable) {
                                    "Update available: v${info.latestVersion}"
                                } else {
                                    "Up to date (v${info.currentVersion})"
                                }
                                showUpdateDialog = true
                            }.onFailure { err ->
                                updateStatusText = "Check failed (${err.message?.take(36) ?: "offline"})"
                            }
                            checkingUpdate = false
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ProxyInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FetchBirdDimensions.MinTouchTarget)
            .clip(FetchBirdShapes.Input)
            .background(FetchbirdTokens.SurfaceContainer)
            .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Input)
            .padding(horizontal = FetchBirdSpacing.Md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(placeholder, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
