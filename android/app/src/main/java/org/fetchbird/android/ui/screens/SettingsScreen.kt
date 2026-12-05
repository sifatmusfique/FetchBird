package org.fetchbird.android.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.BuildConfig
import org.fetchbird.android.R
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
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
)

private val appearanceOptions = listOf(
    ThemeMode.SYSTEM to R.string.settings_appearance_system,
    ThemeMode.LIGHT to R.string.settings_appearance_light,
    ThemeMode.DARK to R.string.settings_appearance_dark
)

private val speedLimitOptions = listOf(
    SpeedLimitOption(0L, R.string.settings_speed_unlimited, R.string.settings_speed_unlimited_desc),
    SpeedLimitOption(1024L * 1024L, R.string.settings_speed_1m_label, R.string.settings_speed_1m_desc),
    SpeedLimitOption(5L * 1024L * 1024L, R.string.settings_speed_5m_label, R.string.settings_speed_5m_desc),
    SpeedLimitOption(10L * 1024L * 1024L, R.string.settings_speed_10m_label, R.string.settings_speed_10m_desc),
    SpeedLimitOption(25L * 1024L * 1024L, R.string.settings_speed_25m_label, R.string.settings_speed_25m_desc)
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
    var extractorStatus by remember { mutableStateOf(context.getString(R.string.settings_extractors_default)) }
    var updatingExtractors by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateStatusText by remember {
        mutableStateOf(context.getString(R.string.settings_update_installed_status, BuildConfig.VERSION_NAME))
    }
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
                    Toast.makeText(
                        context,
                        context.getString(R.string.toast_backup_exported, count),
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.message ?: context.getString(R.string.toast_backup_export_failed),
                        Toast.LENGTH_SHORT
                    ).show()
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
                    Toast.makeText(
                        context,
                        context.getString(R.string.toast_backup_imported, dlCount, hdrCount),
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.message ?: context.getString(R.string.toast_backup_import_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val appearanceLabel = when (settingsState.themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.settings_appearance_system)
        ThemeMode.LIGHT -> stringResource(R.string.settings_appearance_light)
        ThemeMode.DARK -> stringResource(R.string.settings_appearance_dark)
    }

    val speedLimitLabel = speedLimitOptions.firstOrNull {
        it.bytesPerSec == settingsState.speedLimitBytesPerSec
    }?.let { stringResource(it.labelRes) }
        ?: if (settingsState.speedLimitBytesPerSec <= 0L) stringResource(R.string.settings_speed_unlimited)
        else FormatUtils.formatSpeed(settingsState.speedLimitBytesPerSec)

    val scheduleSummary = if (settingsState.scheduleRules.enabled) {
        "${FormatUtils.formatHour(settingsState.scheduleRules.startHour)} – ${FormatUtils.formatHour(settingsState.scheduleRules.endHour)}"
    } else {
        stringResource(R.string.settings_schedule_off)
    }

    if (showAppearanceDialog) {
        AlertDialog(
            onDismissRequest = { showAppearanceDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = {
                Text(stringResource(R.string.settings_appearance_title), style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)) {
                    appearanceOptions.forEach { (mode, labelRes) ->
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
                            Text(stringResource(labelRes), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAppearanceDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = FetchBirdDimensions.MinTouchTarget)
                ) {
                    Text(stringResource(R.string.action_close), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            }
        )
    }

    if (showSpeedLimitDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedLimitDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = {
                Text(stringResource(R.string.settings_speed_limit_title), style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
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
                                Text(stringResource(option.labelRes), style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                Text(stringResource(option.descriptionRes), style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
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
                    Text(stringResource(R.string.action_close), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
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
        var proxyError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = { Text(stringResource(R.string.settings_proxy_dialog_title), style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.settings_proxy_use), style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                        Switch(
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                proxyError = null
                            },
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
                    ProxyInputField(
                        value = host,
                        onValueChange = {
                            host = it
                            proxyError = null
                        },
                        placeholder = stringResource(R.string.settings_proxy_host_hint)
                    )
                    ProxyInputField(
                        value = portText,
                        onValueChange = {
                            portText = it.filter(Char::isDigit).take(5)
                            proxyError = null
                        },
                        placeholder = stringResource(R.string.settings_proxy_port_hint),
                        keyboardType = KeyboardType.Number
                    )
                    ProxyInputField(value = username, onValueChange = { username = it }, placeholder = stringResource(R.string.settings_proxy_username_hint))
                    ProxyInputField(value = password, onValueChange = { password = it }, placeholder = stringResource(R.string.settings_proxy_password_hint), isPassword = true)
                    if (proxyError != null) {
                        Text(
                            text = proxyError!!,
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.Error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmedHost = host.trim()
                        val parsedPort = portText.toIntOrNull()
                        if (enabled && trimmedHost.isEmpty()) {
                            proxyError = context.getString(R.string.settings_proxy_error_host)
                            return@TextButton
                        }
                        if (enabled && (parsedPort == null || parsedPort !in 1..65535)) {
                            proxyError = context.getString(R.string.settings_proxy_error_port)
                            return@TextButton
                        }
                        val safePort = (parsedPort ?: 8080).coerceIn(1, 65535)
                        onUpdateProxy(
                            ProxyConfig(
                                enabled = enabled,
                                type = proxyType,
                                host = trimmedHost,
                                port = safePort,
                                username = username.trim(),
                                password = password
                            )
                        )
                        showProxyDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showProxyDialog = false }) {
                    Text(stringResource(R.string.action_cancel), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
                }
            }
        )
    }

    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = { Text(stringResource(R.string.settings_backup_title), style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface) },
            text = {
                Text(
                    stringResource(R.string.settings_backup_dialog_desc),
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
                    Text(stringResource(R.string.settings_backup_export_json), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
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
                        Text(stringResource(R.string.settings_backup_import_json), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                    }
                    TextButton(onClick = { showBackupDialog = false }) {
                        Text(stringResource(R.string.action_close), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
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
                    text = if (info.isUpdateAvailable) {
                        stringResource(R.string.settings_update_available_title, info.latestVersion)
                    } else {
                        stringResource(R.string.settings_update_uptodate_title)
                    },
                    style = FetchbirdType.SectionHeading,
                    color = FetchbirdTokens.OnSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    Text(
                        text = stringResource(R.string.settings_update_versions_line, info.currentVersion, info.latestVersion),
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
                            color = FetchbirdTokens.Primary,
                            drawStopIndicator = {}
                        )
                        Text(
                            stringResource(R.string.settings_update_downloading_pct, downloadingUpdatePct),
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.Primary
                        )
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
                                    Toast.makeText(
                                        context,
                                        err.message ?: context.getString(R.string.toast_update_download_failed),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    ) {
                        Text(
                            text = stringResource(
                                if (downloadingUpdatePct >= 0) R.string.settings_update_downloading
                                else R.string.settings_update_download_install
                            ),
                            style = FetchbirdType.ButtonLabel,
                            color = FetchbirdTokens.Primary
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = downloadingUpdatePct < 0, onClick = { showUpdateDialog = false }) {
                    Text(stringResource(R.string.action_close), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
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
            SettingsGroup(title = stringResource(R.string.settings_group_general)) {
                SettingsRow(
                    title = stringResource(R.string.settings_appearance_title),
                    subtitle = stringResource(R.string.settings_appearance_subtitle),
                    valueText = appearanceLabel,
                    icon = Icons.Outlined.BrightnessMedium,
                    onClick = { showAppearanceDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_folder_title),
                    subtitle = settingsState.defaultSafDisplayPath,
                    valueText = stringResource(R.string.settings_change),
                    icon = Icons.Outlined.FolderOpen,
                    onClick = onPickSafDirectory
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_permissions_title),
                    subtitle = stringResource(R.string.settings_permissions_subtitle),
                    icon = Icons.Outlined.NotificationsActive,
                    onClick = onOpenOnboarding
                )
            }
        }

        // Downloads
        item(key = "sec_downloads", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_downloads)) {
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
                                text = stringResource(R.string.settings_connections_title),
                                style = FetchbirdType.ItemTitle,
                                color = FetchbirdTokens.OnSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_connections_subtitle),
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
                                    contentDescription = stringResource(R.string.cd_decrease_connections),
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
                                    contentDescription = stringResource(R.string.cd_increase_connections),
                                    tint = if (settingsState.defaultThreadsPerTask < 16) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                                )
                            }
                        }
                    }
                }

                SettingsDivider()

                SettingsToggleRow(
                    title = stringResource(R.string.settings_dynamic_balance_title),
                    subtitle = stringResource(R.string.settings_dynamic_balance_subtitle),
                    icon = Icons.Outlined.Tune,
                    checked = settingsState.dynamicRangeReallocation,
                    onCheckedChange = onToggleDynamicRealloc
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = stringResource(R.string.settings_prealloc_title),
                    subtitle = stringResource(R.string.settings_prealloc_subtitle),
                    icon = Icons.Outlined.SdStorage,
                    checked = settingsState.preallocateDiskSpace,
                    onCheckedChange = onTogglePrealloc
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = stringResource(R.string.settings_auto_categorize_title),
                    subtitle = stringResource(R.string.settings_auto_categorize_subtitle),
                    icon = Icons.Outlined.Category,
                    checked = settingsState.autoCategorizeByType,
                    onCheckedChange = onToggleAutoCategorize
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = stringResource(R.string.settings_auto_extract_title),
                    subtitle = stringResource(R.string.settings_auto_extract_subtitle),
                    icon = Icons.Outlined.FolderZip,
                    checked = settingsState.autoExtractArchives,
                    onCheckedChange = onToggleAutoExtractArchives
                )

                SettingsDivider()

                SettingsToggleRow(
                    title = stringResource(R.string.settings_sha256_sidecar_title),
                    subtitle = stringResource(R.string.settings_sha256_sidecar_subtitle),
                    icon = Icons.Outlined.Tag,
                    checked = settingsState.autoGenerateSha256Manifest,
                    onCheckedChange = onToggleSha256Sidecar
                )

                SettingsDivider()

                SettingsRow(
                    title = stringResource(R.string.settings_extractors_title),
                    subtitle = extractorStatus,
                    valueText = stringResource(if (updatingExtractors) R.string.settings_updating else R.string.settings_update_action),
                    icon = Icons.Outlined.VideoLibrary,
                    enabled = !updatingExtractors,
                    showChevron = false,
                    onClick = {
                        scope.launch {
                            updatingExtractors = true
                            extractorStatus = runCatching { onUpdateExtractors() }
                                .getOrElse { err ->
                                    val hint = err.message?.trim()?.take(48)?.takeIf { it.isNotBlank() }
                                        ?: context.getString(R.string.settings_extractors_network_hint)
                                    context.getString(R.string.settings_extractors_failed, hint)
                                }
                            updatingExtractors = false
                        }
                    }
                )
            }
        }

        // Media & social
        item(key = "sec_media_social", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_media_social)) {
                SettingsToggleRow(
                    title = stringResource(R.string.settings_embed_metadata_title),
                    subtitle = stringResource(R.string.settings_embed_metadata_subtitle),
                    icon = Icons.Outlined.VideoLibrary,
                    checked = settingsState.embedMediaMetadata,
                    onCheckedChange = onToggleEmbedMetadata
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.settings_embed_subtitles_title),
                    subtitle = stringResource(R.string.settings_embed_subtitles_subtitle),
                    icon = Icons.Outlined.Subtitles,
                    checked = settingsState.embedSubtitles,
                    onCheckedChange = onToggleEmbedSubtitles
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.settings_sponsorblock_title),
                    subtitle = stringResource(R.string.settings_sponsorblock_subtitle),
                    icon = Icons.Outlined.Tune,
                    checked = settingsState.sponsorBlockEnabled,
                    onCheckedChange = onToggleSponsorBlock
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_social_cookies_title),
                    subtitle = stringResource(R.string.settings_social_cookies_subtitle),
                    valueText = if (savedCookiesCount > 0) {
                        stringResource(R.string.settings_cookies_saved, savedCookiesCount)
                    } else {
                        stringResource(R.string.settings_action_open)
                    },
                    icon = Icons.Outlined.Key,
                    onClick = onOpenSocialCookies
                )
            }
        }

        // Network & scheduling
        item(key = "sec_network", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_network)) {
                SettingsRow(
                    title = stringResource(R.string.settings_speed_limit_title),
                    subtitle = stringResource(R.string.settings_speed_limit_subtitle),
                    valueText = speedLimitLabel,
                    icon = Icons.Outlined.Speed,
                    onClick = { showSpeedLimitDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_proxy_title),
                    subtitle = stringResource(R.string.settings_proxy_subtitle),
                    valueText = if (settingsState.proxyConfig.isActive) {
                        settingsState.proxyConfig.summaryLabel()
                    } else {
                        stringResource(R.string.settings_schedule_off)
                    },
                    icon = Icons.Outlined.VpnLock,
                    onClick = { showProxyDialog = true }
                )
                SettingsDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.settings_wifi_large_title),
                    subtitle = stringResource(R.string.settings_wifi_large_subtitle),
                    icon = Icons.Outlined.Wifi,
                    checked = settingsState.wifiOnlyLargeFiles,
                    onCheckedChange = onToggleWifiOnlyLarge
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_scheduled_title),
                    subtitle = stringResource(R.string.settings_scheduled_subtitle),
                    valueText = scheduleSummary,
                    icon = Icons.Outlined.Schedule,
                    onClick = onOpenScheduledRules
                )
            }
        }

        // Privacy & security
        item(key = "sec_privacy", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_privacy)) {
                SettingsRow(
                    title = stringResource(R.string.settings_saved_logins_title),
                    subtitle = stringResource(R.string.settings_saved_logins_subtitle),
                    icon = Icons.Outlined.VpnKey,
                    onClick = onOpenAuthVault
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_custom_headers_title),
                    subtitle = stringResource(R.string.settings_custom_headers_subtitle),
                    icon = Icons.Outlined.Http,
                    onClick = onOpenBearerHeaders
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_offline_privacy_title),
                    subtitle = stringResource(R.string.settings_offline_privacy_subtitle),
                    icon = Icons.Outlined.VerifiedUser,
                    showChevron = false
                )
            }
        }

        // Advanced
        item(key = "sec_advanced", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_advanced)) {
                SettingsRow(
                    title = stringResource(R.string.settings_global_conn_title),
                    subtitle = stringResource(R.string.settings_global_conn_subtitle),
                    valueText = stringResource(R.string.settings_global_conn_value, settingsState.globalConnectionCap),
                    icon = Icons.Outlined.Security,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_staging_title),
                    subtitle = stringResource(R.string.settings_staging_subtitle),
                    icon = Icons.Outlined.SdStorage,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_backup_title),
                    subtitle = stringResource(R.string.settings_backup_subtitle),
                    icon = Icons.Outlined.Backup,
                    onClick = { showBackupDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_diag_export_title),
                    subtitle = stringResource(R.string.settings_diag_export_subtitle),
                    icon = Icons.Outlined.Terminal,
                    onClick = onOpenDiagnostics
                )
            }
        }

        // About
        item(key = "sec_about", contentType = "settings_group") {
            SettingsGroup(title = stringResource(R.string.settings_group_about)) {
                SettingsRow(
                    title = stringResource(R.string.app_name),
                    subtitle = stringResource(R.string.settings_about_license_line, rustEngineVersion),
                    valueText = stringResource(R.string.settings_version_tag, BuildConfig.VERSION_NAME),
                    icon = Icons.Outlined.Info,
                    showChevron = false
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(R.string.settings_check_updates_title),
                    subtitle = updateStatusText,
                    valueText = stringResource(if (checkingUpdate) R.string.settings_checking else R.string.settings_check_action),
                    icon = Icons.Outlined.SystemUpdate,
                    enabled = !checkingUpdate,
                    showChevron = false,
                    onClick = {
                        scope.launch {
                            checkingUpdate = true
                            updateStatusText = context.getString(R.string.settings_update_checking_github)
                            AppUpdateChecker.checkForUpdate(
                                currentVersion = BuildConfig.VERSION_NAME,
                                proxy = settingsState.proxyConfig.toJavaProxy()
                            ).onSuccess { info ->
                                updateInfo = info
                                updateStatusText = if (info.isUpdateAvailable) {
                                    context.getString(R.string.settings_update_available_status, info.latestVersion)
                                } else {
                                    context.getString(R.string.settings_update_uptodate_status, info.currentVersion)
                                }
                                showUpdateDialog = true
                            }.onFailure { err ->
                                updateStatusText = context.getString(
                                    R.string.settings_update_check_failed,
                                    err.message?.take(36) ?: context.getString(R.string.settings_offline)
                                )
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
