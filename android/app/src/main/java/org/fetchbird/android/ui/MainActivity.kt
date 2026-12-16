package org.fetchbird.android.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Scaffold
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.fetchbird.android.ui.theme.FetchBirdMotion
import kotlin.math.abs
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.R
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.data.preferences.ThemeMode
import org.fetchbird.android.engine.LiveTaskTelemetry
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchbirdAddFab
import org.fetchbird.android.ui.components.FetchbirdBottomNavBar
import org.fetchbird.android.ui.components.FetchbirdMainTopBar
import org.fetchbird.android.ui.components.FetchbirdNavigationRail
import org.fetchbird.android.ui.layout.classifyWidthClass
import org.fetchbird.android.ui.navigation.FetchbirdRoutes
import org.fetchbird.android.ui.screens.ActivityHistoryScreen
import org.fetchbird.android.ui.screens.AddDownloadScreen
import org.fetchbird.android.ui.screens.AuthVaultScreen
import org.fetchbird.android.ui.screens.BatchImportScreen
import org.fetchbird.android.ui.screens.BearerHeadersScreen
import org.fetchbird.android.ui.screens.BrowserSnifferScreen
import org.fetchbird.android.ui.screens.DiagnosticsViewerScreen
import org.fetchbird.android.ui.screens.DownloadDetailScreen
import org.fetchbird.android.ui.screens.DownloadsHomeScreen
import org.fetchbird.android.ui.screens.IntegrityVerificationScreen
import org.fetchbird.android.ui.screens.OnboardingPermissionsScreen
import org.fetchbird.android.ui.screens.QueueManagementScreen
import org.fetchbird.android.ui.screens.ScheduledRulesScreen
import org.fetchbird.android.ui.screens.SettingsScreen
import org.fetchbird.android.ui.screens.StorageConflictScreen
import org.fetchbird.android.ui.theme.FetchbirdTheme
import org.fetchbird.android.ui.theme.FetchbirdTokens
import java.net.URLDecoder

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TARGET_URL = "org.fetchbird.android.EXTRA_TARGET_URL"
        const val EXTRA_OPEN_ADD = "org.fetchbird.android.EXTRA_OPEN_ADD"
    }

    private var sharedUrlState = mutableStateOf<String?>(null)
    private var openAddTriggerState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestMaxRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        val app = application as FetchBirdApp
        setContent {
            val settingsState by app.settings.state.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = settingsState.resolveDarkTheme(systemDark)
            LaunchedEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            FetchbirdTheme(darkTheme = useDarkTheme) {
                FetchbirdAppRoot(
                    app = app,
                    settingsState = settingsState,
                    useDarkTheme = useDarkTheme,
                    incomingSharedUrl = sharedUrlState.value,
                    openAddRequested = openAddTriggerState.value,
                    onConsumeSharedUrl = { sharedUrlState.value = null },
                    onConsumeOpenAdd = { openAddTriggerState.value = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        (application as FetchBirdApp).networkMonitor.refresh()
    }

    @Suppress("DEPRECATION")
    private fun requestMaxRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
            val currentMode = activeDisplay?.mode ?: return@runCatching
            val bestMode = activeDisplay.supportedModes
                .filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: return@runCatching
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
                preferredRefreshRate = bestMode.refreshRate
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val directExtra = intent?.getStringExtra(EXTRA_TARGET_URL)
        if (!directExtra.isNullOrBlank()) {
            sharedUrlState.value = FormatUtils.extractFirstDownloadableUrl(directExtra) ?: directExtra.trim()
            return
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            val url = FormatUtils.extractFirstDownloadableUrl(shared)
            if (!url.isNullOrBlank()) {
                sharedUrlState.value = url
            }
            return
        }
        if (intent?.action == Intent.ACTION_VIEW) {
            val dataUri = intent.dataString
            if (!dataUri.isNullOrBlank()) {
                sharedUrlState.value = FormatUtils.extractFirstDownloadableUrl(dataUri) ?: dataUri.trim()
                return
            }
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_ADD, false) == true) {
            openAddTriggerState.value = true
        }
    }
}

private val MainTabRoutes = listOf(
    FetchbirdRoutes.DOWNLOADS_HOME,
    FetchbirdRoutes.QUEUE_MANAGEMENT,
    FetchbirdRoutes.ACTIVITY_HISTORY,
    FetchbirdRoutes.SETTINGS
)

@Composable
private fun FetchbirdAppRoot(
    app: FetchBirdApp,
    settingsState: AppSettingsState,
    useDarkTheme: Boolean,
    incomingSharedUrl: String?,
    openAddRequested: Boolean,
    onConsumeSharedUrl: () -> Unit,
    onConsumeOpenAdd: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { MainTabRoutes.size })
    val currentPageState = remember(pagerState) {
        derivedStateOf { pagerState.currentPage.coerceIn(0, MainTabRoutes.lastIndex) }
    }
    val downloadsListState = rememberLazyListState()
    val queueListState = rememberLazyListState()
    val activityListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()

    var pendingAddUrl by remember { mutableStateOf<String?>(null) }
    var clipboardUrl by remember { mutableStateOf<String?>(null) }
    var dismissedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumeTick) {
        withFrameNanos { }
        kotlinx.coroutines.delay(150L)
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
            val extracted = FormatUtils.extractFirstDownloadableUrl(text)
            if (!extracted.isNullOrBlank() && extracted != dismissedClipboardUrl) {
                clipboardUrl = extracted
            }
        }
    }

    LaunchedEffect(incomingSharedUrl, openAddRequested) {
        if (!incomingSharedUrl.isNullOrBlank()) {
            pendingAddUrl = incomingSharedUrl
            onConsumeSharedUrl()
            navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
        } else if (openAddRequested) {
            pendingAddUrl = null
            onConsumeOpenAdd()
            navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
        }
    }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            SafManager.persistUriPermission(context, uri)
            val display = SafManager.describeTreeUri(uri)
            app.settings.update {
                it.copy(defaultSafTreeUri = uri.toString(), defaultSafDisplayPath = display)
            }
        }
    }

    val startDest = remember(settingsState.onboardingCompleted) {
        if (settingsState.onboardingCompleted) {
            FetchbirdRoutes.DOWNLOADS_HOME
        } else {
            FetchbirdRoutes.ONBOARDING_PERMISSIONS
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: startDest
    val isMainTabsActive = currentRoute == FetchbirdRoutes.DOWNLOADS_HOME
    val overlayProgress by animateFloatAsState(
        targetValue = if (isMainTabsActive) 0f else 1f,
        animationSpec = tween(
            durationMillis = if (isMainTabsActive) FetchBirdMotion.NavExitMs else FetchBirdMotion.NavEnterMs,
            easing = FetchBirdMotion.EmphasizedDecelerate
        ),
        label = "main_layer_depth"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = overlayProgress
                    if (p > 0.001f) {
                        val s = 1f - (0.032f * p)
                        scaleX = s
                        scaleY = s
                        alpha = 1f - (0.14f * p)
                    }
                }
        ) {
            MainTabsLayer(
                app = app,
                settingsState = settingsState,
                isMainTabsActive = isMainTabsActive,
                pagerState = pagerState,
                currentPageState = currentPageState,
                scope = scope,
                navController = navController,
                downloadsListState = downloadsListState,
                queueListState = queueListState,
                activityListState = activityListState,
                settingsListState = settingsListState,
                clipboardUrl = clipboardUrl,
                onClearClipboardUrl = {
                    dismissedClipboardUrl = clipboardUrl
                    clipboardUrl = null
                },
                onPrepareAddDownload = { url -> pendingAddUrl = url },
                onPickSafDirectory = { safTreeLauncher.launch(null) }
            )
        }

        NavHost(
            navController = navController,
            startDestination = startDest,
            enterTransition = {
                slideInHorizontally(
                    initialOffsetX = { it / 5 },
                    animationSpec = tween(durationMillis = FetchBirdMotion.NavEnterMs, easing = FetchBirdMotion.EmphasizedDecelerate)
                ) + fadeIn(animationSpec = tween(durationMillis = 180, easing = FetchBirdMotion.StandardEasing))
            },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { it / 5 },
                    animationSpec = tween(durationMillis = FetchBirdMotion.NavExitMs, easing = FetchBirdMotion.EmphasizedAccelerate)
                ) + fadeOut(animationSpec = tween(durationMillis = 150))
            }
        ) {
            composable(
                route = FetchbirdRoutes.DOWNLOADS_HOME,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) {
                // Rendered persistently in MainTabsLayer underneath NavHost.
            }

            composable(
                route = FetchbirdRoutes.ADD_DOWNLOAD,
                enterTransition = {
                    slideInVertically(
                        initialOffsetY = { fullHeight -> fullHeight / 3 },
                        animationSpec = tween(durationMillis = FetchBirdMotion.NavEnterMs, easing = FetchBirdMotion.EmphasizedDecelerate)
                    ) + fadeIn(animationSpec = tween(durationMillis = 170, easing = FetchBirdMotion.StandardEasing))
                },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = {
                    slideOutVertically(
                        targetOffsetY = { fullHeight -> fullHeight / 3 },
                        animationSpec = tween(durationMillis = FetchBirdMotion.NavExitMs, easing = FetchBirdMotion.EmphasizedAccelerate)
                    ) + fadeOut(animationSpec = tween(durationMillis = 140))
                }
            ) {
                    AddDownloadScreen(
                        initialUrl = pendingAddUrl,
                        settingsState = settingsState,
                        onProbeUrl = { url -> app.transferEngine.probeUrl(url) },
                        onProbePlaylist = { url -> app.transferEngine.probePlaylist(url) },
                        onPickSafDirectory = { safTreeLauncher.launch(null) },
                        onOpenBatchImport = { navController.navigate(FetchbirdRoutes.BATCH_IMPORT) },
                        onOpenBrowserSniffer = { navController.navigate(FetchbirdRoutes.BROWSER_SNIFFER) },
                        onOpenBearerHeaders = { host -> navController.navigate(FetchbirdRoutes.bearerHeaders(host)) },
                        onSubmit = { url, name, workers, checksum, wifiOnly, startNow, probed, trimStart, trimEnd ->
                            scope.launch {
                                app.transferEngine.enqueueDownload(
                                    url = url,
                                    customName = name,
                                    workerCount = workers,
                                    checksumExpected = checksum,
                                    wifiOnly = wifiOnly,
                                    startImmediately = startNow,
                                    probed = probed,
                                    clipStart = trimStart,
                                    clipEnd = trimEnd
                                )
                            }
                            navController.popBackStack()
                        },
                        onSubmitPlaylist = { plTitle, entries, fmtId, saveSubfolder, workers, wifiOnly ->
                            scope.launch {
                                app.transferEngine.enqueuePlaylistEntries(
                                    playlistTitle = plTitle,
                                    entries = entries,
                                    formatId = fmtId,
                                    saveInSubfolder = saveSubfolder,
                                    workerCount = workers,
                                    wifiOnly = wifiOnly,
                                    startImmediately = true
                                )
                            }
                            navController.popBackStack()
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(FetchbirdRoutes.BATCH_IMPORT) {
                    BatchImportScreen(
                        settingsState = settingsState,
                        onPickSafDirectory = { safTreeLauncher.launch(null) },
                        onImportUrls = { urls, wifiOnly, dispatchMode ->
                            scope.launch {
                                app.transferEngine.enqueueBatchUrls(
                                    urls = urls,
                                    wifiOnly = wifiOnly,
                                    dispatchMode = dispatchMode
                                )
                            }
                            navController.popBackStack(FetchbirdRoutes.DOWNLOADS_HOME, inclusive = false)
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = FetchbirdRoutes.DOWNLOAD_DETAIL,
                    arguments = listOf(navArgument("downloadId") { type = NavType.StringType })
                ) { entry ->
                    val downloadId = entry.arguments?.getString("downloadId") ?: ""
                    DownloadDetailPaneHost(
                        app = app,
                        downloadId = downloadId,
                        safTreeUri = settingsState.defaultSafTreeUri,
                        isEmbeddedPane = false,
                        onBack = { navController.popBackStack() },
                        scope = scope,
                        navController = navController
                    )
                }

                composable(FetchbirdRoutes.BROWSER_SNIFFER) {
                    val sniffedMedia by app.transferEngine.sniffedMedia.collectAsState()
                    BrowserSnifferScreen(
                        sniffedItems = sniffedMedia,
                        settingsState = settingsState,
                        onRecordMedia = { m -> app.transferEngine.recordSniffedMedia(m) },
                        onSendToEngine = { m ->
                            scope.launch {
                                app.transferEngine.enqueueDownload(
                                    url = m.url,
                                    customName = m.filename,
                                    startImmediately = true
                                )
                            }
                            navController.popBackStack(FetchbirdRoutes.DOWNLOADS_HOME, inclusive = false)
                        },
                        onSniffAll = { list ->
                            scope.launch {
                                list.forEach { m ->
                                    app.transferEngine.enqueueDownload(url = m.url, customName = m.filename, startImmediately = true)
                                }
                            }
                            navController.popBackStack(FetchbirdRoutes.DOWNLOADS_HOME, inclusive = false)
                        },
                        onUpdateSnifferPolicy = { p, d, s ->
                            app.settings.update {
                                it.copy(
                                    snifferAutoDetectPlaylists = p,
                                    snifferInterceptDirectFiles = d,
                                    snifferStripCrossOriginReferer = s
                                )
                            }
                        },
                        onClearMedia = { app.transferEngine.clearSniffedMedia() },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = FetchbirdRoutes.AUTH_VAULT,
                    arguments = listOf(
                        navArgument("host") { type = NavType.StringType },
                        navArgument("downloadId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val host = URLDecoder.decode(entry.arguments?.getString("host") ?: "default", "UTF-8")
                    val downloadId = entry.arguments?.getString("downloadId") ?: "none"
                    val cookies by app.cookieStore.cookiesFlow.collectAsState()
                    AuthVaultScreen(
                        initialHost = host,
                        downloadId = downloadId,
                        cookies = cookies,
                        shareBrowserCookies = settingsState.shareBrowserCookies,
                        onToggleShareBrowserCookies = { enabled ->
                            app.settings.update { it.copy(shareBrowserCookies = enabled) }
                        },
                        onSaveCredential = { h, r, s, sec -> app.transferEngine.saveCredential(h, r, s, sec) },
                        onAddCookie = { c -> app.transferEngine.addCookie(c) },
                        onPurgeDomain = { h -> app.transferEngine.purgeDomainSecrets(h) },
                        onResumeTransfer = { id -> app.transferEngine.resumeDownload(id) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = FetchbirdRoutes.BEARER_HEADERS,
                    arguments = listOf(
                        navArgument("host") { type = NavType.StringType },
                        navArgument("downloadId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val host = URLDecoder.decode(entry.arguments?.getString("host") ?: "default", "UTF-8")
                    val downloadId = entry.arguments?.getString("downloadId") ?: "none"
                    val customHeaders by app.transferEngine.customHeaders.collectAsState()
                    BearerHeadersScreen(
                        initialHost = host,
                        downloadId = downloadId,
                        customHeaders = customHeaders,
                        decodeJwt = { tok -> app.transferEngine.decodeJwtSummary(tok) },
                        onAddHeader = { h -> app.transferEngine.addCustomHeader(h) },
                        onRemoveHeader = { id -> app.transferEngine.removeCustomHeader(id) },
                        onTestProbe = { url, hdrs -> app.transferEngine.probeUrl(url, hdrs) },
                        onApplyAndResume = { id -> app.transferEngine.resumeDownload(id) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = FetchbirdRoutes.STORAGE_CONFLICT,
                    arguments = listOf(navArgument("downloadId") { type = NavType.StringType })
                ) { entry ->
                    val downloadId = entry.arguments?.getString("downloadId") ?: ""
                    val item by app.transferEngine.observeDownload(downloadId).collectAsState(initial = null)
                    StorageConflictScreen(
                        item = item,
                        onResolve = { id, policy, tree ->
                            scope.launch { app.transferEngine.resolveConflict(id, policy, tree) }
                        },
                        onDiscardCache = { id -> app.transferEngine.cancelDownload(id, deletePartial = true) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(FetchbirdRoutes.ONBOARDING_PERMISSIONS) {
                    OnboardingPermissionsScreen(
                        settingsState = settingsState,
                        onPickSafTree = { safTreeLauncher.launch(null) },
                        onCompleteSetup = { wifiOnly, workers ->
                            app.settings.update {
                                it.copy(
                                    onboardingCompleted = true,
                                    wifiOnlyLargeFiles = wifiOnly,
                                    defaultThreadsPerTask = workers
                                )
                            }
                            navController.navigate(FetchbirdRoutes.DOWNLOADS_HOME) {
                                popUpTo(FetchbirdRoutes.ONBOARDING_PERMISSIONS) { inclusive = true }
                            }
                        },
                        onBack = {
                            if (navController.previousBackStackEntry != null) {
                                navController.popBackStack()
                            } else {
                                app.settings.update { it.copy(onboardingCompleted = true) }
                                navController.navigate(FetchbirdRoutes.DOWNLOADS_HOME) {
                                    popUpTo(FetchbirdRoutes.ONBOARDING_PERMISSIONS) { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable(FetchbirdRoutes.SCHEDULED_RULES) {
                    ScheduledRulesScreen(
                        initialRules = settingsState.scheduleRules,
                        onSaveRules = { updated ->
                            app.settings.update { it.copy(scheduleRules = updated) }
                        },
                        onCheckRules = { candidate ->
                            app.transferEngine.evaluateSchedulePreview(candidate)
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = FetchbirdRoutes.INTEGRITY_VERIFICATION,
                    arguments = listOf(navArgument("downloadId") { type = NavType.StringType })
                ) { entry ->
                    val downloadId = entry.arguments?.getString("downloadId") ?: ""
                    val item by app.transferEngine.observeDownload(downloadId).collectAsState(initial = null)
                    val segments by app.transferEngine.observeSegments(downloadId).collectAsState(initial = emptyList())
                    IntegrityVerificationScreen(
                        item = item,
                        segments = segments,
                        settingsState = settingsState,
                        onVerifyDigest = { id, algo, exp -> app.transferEngine.verifyIntegrity(id, algo, exp) },
                        onRefetchSegment = { id, idx -> app.transferEngine.refetchCorruptedSegment(id, idx) },
                        onUpdateCommitPolicies = { strictGate, autoSidecar ->
                            app.settings.update {
                                it.copy(strictSafCommitGate = strictGate, autoGenerateSha256Manifest = autoSidecar)
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(FetchbirdRoutes.DIAGNOSTICS_VIEWER) {
                    val events by app.transferEngine.eventsState.collectAsState()
                    val eventCount by app.transferEngine.eventCountState.collectAsState()
                    DiagnosticsViewerScreen(
                        events = events,
                        totalCount = eventCount,
                        settingsState = settingsState,
                        onUpdateRedaction = { tok, ips, paths ->
                            app.settings.update {
                                it.copy(
                                    redactBearerTokens = tok,
                                    maskHostIpAndSignatures = ips,
                                    anonymizeFilePaths = paths
                                )
                            }
                        },
                        onExportZip = { tok, ips, paths -> app.transferEngine.exportDiagnosticZip(tok, ips, paths) },
                        onBuildRedactedJson = { tok, ips, paths -> app.transferEngine.buildRedactedEventsJson(tok, ips, paths) },
                        onPurgeEvents = { app.transferEngine.purgeEvents() },
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
}

@Composable
private fun DownloadDetailPaneHost(
    app: FetchBirdApp,
    downloadId: String,
    safTreeUri: String?,
    isEmbeddedPane: Boolean,
    onBack: () -> Unit,
    scope: CoroutineScope,
    navController: NavController
) {
    val item by app.transferEngine.observeDownload(downloadId).collectAsState(initial = null)
    val segments by app.transferEngine.observeSegments(downloadId).collectAsState(initial = emptyList())
    val telemetry by app.transferEngine.getTelemetryFor(downloadId).collectAsState(initial = LiveTaskTelemetry())

    if (isEmbeddedPane && item == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(FetchbirdTokens.Background),
            contentAlignment = Alignment.Center
        ) {
            EmptyState(
                title = stringResource(R.string.detail_pane_empty_title),
                description = stringResource(R.string.detail_pane_empty_description),
                icon = Icons.Outlined.Info
            )
        }
        return
    }

    DownloadDetailScreen(
        item = item,
        segments = segments,
        telemetry = telemetry,
        onBack = onBack,
        onPause = { id -> app.transferEngine.pauseDownload(id) },
        onResume = { id -> app.transferEngine.resumeDownload(id) },
        onRefreshLink = { id, newUrl ->
            scope.launch { app.transferEngine.refreshDownloadUrl(id, newUrl) }
        },
        safTreeUri = safTreeUri,
        onCancel = { id, del -> app.transferEngine.cancelDownload(id, del) },
        onOpenIntegrity = { id -> navController.navigate(FetchbirdRoutes.integrity(id)) },
        onOpenAuthVault = { host, id -> navController.navigate(FetchbirdRoutes.authVault(host, id)) },
        onOpenBearerHeaders = { host, id -> navController.navigate(FetchbirdRoutes.bearerHeaders(host, id)) },
        onOpenConflict = { id -> navController.navigate(FetchbirdRoutes.storageConflict(id)) },
        isEmbeddedPane = isEmbeddedPane
    )
}

@Composable
private fun AdaptiveTwoPaneContent(
    useTwoPane: Boolean,
    selectedDetailId: String?,
    onClearDetail: () -> Unit,
    app: FetchBirdApp,
    settingsState: AppSettingsState,
    scope: CoroutineScope,
    navController: NavController,
    listContent: @Composable () -> Unit
) {
    if (!useTwoPane) {
        listContent()
        return
    }
    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
            listContent()
        }
        VerticalDivider(
            thickness = 1.dp,
            color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f)
        )
        Box(
            modifier = Modifier
                .weight(0.54f)
                .fillMaxHeight()
                .background(FetchbirdTokens.Background)
        ) {
            if (selectedDetailId != null) {
                DownloadDetailPaneHost(
                    app = app,
                    downloadId = selectedDetailId,
                    safTreeUri = settingsState.defaultSafTreeUri,
                    isEmbeddedPane = true,
                    onBack = onClearDetail,
                    scope = scope,
                    navController = navController
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = stringResource(R.string.detail_pane_empty_title),
                        description = stringResource(R.string.detail_pane_empty_description),
                        icon = Icons.Outlined.Info
                    )
                }
            }
        }
    }
}

private fun scrollMainPagerTo(
    currentPage: Int,
    targetIdx: Int,
    pagerState: PagerState,
    scope: CoroutineScope
) {
    if (currentPage == targetIdx) return
    scope.launch {
        if (abs(currentPage - targetIdx) == 1) {
            pagerState.animateScrollToPage(
                targetIdx,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            )
        } else {
            pagerState.animateScrollToPage(
                targetIdx,
                animationSpec = tween(durationMillis = FetchBirdMotion.TabSwitchMs, easing = FetchBirdMotion.EmphasizedDecelerate)
            )
        }
    }
}

@Composable
private fun MainTabsLayer(
    app: FetchBirdApp,
    settingsState: AppSettingsState,
    isMainTabsActive: Boolean,
    pagerState: PagerState,
    currentPageState: State<Int>,
    scope: CoroutineScope,
    navController: NavController,
    downloadsListState: androidx.compose.foundation.lazy.LazyListState,
    queueListState: androidx.compose.foundation.lazy.LazyListState,
    activityListState: androidx.compose.foundation.lazy.LazyListState,
    settingsListState: androidx.compose.foundation.lazy.LazyListState,
    clipboardUrl: String?,
    onClearClipboardUrl: () -> Unit,
    onPrepareAddDownload: (String?) -> Unit,
    onPickSafDirectory: () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthClass = classifyWidthClass(maxWidth.value.toInt())
        var selectedDetailId by rememberSaveable { mutableStateOf<String?>(null) }
        val currentPage = currentPageState.value
        val onNavigateTab: (String) -> Unit = { route ->
            val idx = MainTabRoutes.indexOf(route).coerceAtLeast(0)
            scrollMainPagerTo(currentPage, idx, pagerState, scope)
        }

        BackHandler(enabled = isMainTabsActive && currentPage != 0) {
            scrollMainPagerTo(currentPage, 0, pagerState, scope)
        }
        BackHandler(
            enabled = isMainTabsActive &&
                widthClass.useTwoPaneDetail &&
                selectedDetailId != null &&
                (currentPage == 0 || currentPage == 2)
        ) {
            selectedDetailId = null
        }

        val pagerBody: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit = { innerPadding ->
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = isMainTabsActive,
                beyondViewportPageCount = 3,
                key = { it },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) { page ->
                val isPageVisible = isMainTabsActive && currentPageState.value == page
                when (page) {
                    0 -> {
                        val downloadsFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.downloadsState
                            else MutableStateFlow(app.transferEngine.downloadsState.value)
                        }
                        val networkStatusFlow = remember(isPageVisible) {
                            if (isPageVisible) app.networkMonitor.status
                            else MutableStateFlow(app.networkMonitor.status.value)
                        }
                        val speedHistoryFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.aggregateSpeedHistory
                            else MutableStateFlow(app.transferEngine.aggregateSpeedHistory.value)
                        }
                        val peakSpeedFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.peakSpeedFlow
                            else MutableStateFlow(app.transferEngine.peakSpeedFlow.value)
                        }
                        val downloads by downloadsFlow.collectAsState()
                        val networkStatus by networkStatusFlow.collectAsState()
                        val speedHistory by speedHistoryFlow.collectAsState()
                        val peakSpeedBps by peakSpeedFlow.collectAsState()

                        AdaptiveTwoPaneContent(
                            useTwoPane = widthClass.useTwoPaneDetail,
                            selectedDetailId = selectedDetailId,
                            onClearDetail = { selectedDetailId = null },
                            app = app,
                            settingsState = settingsState,
                            scope = scope,
                            navController = navController
                        ) {
                            DownloadsHomeScreen(
                                downloads = downloads,
                                networkStatus = networkStatus,
                                speedHistory = speedHistory,
                                peakSpeedBps = peakSpeedBps,
                                clipboardUrl = clipboardUrl,
                                onCaptureClipboard = { url ->
                                    onPrepareAddDownload(url)
                                    onClearClipboardUrl()
                                    navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
                                },
                                onOpenDetail = { id ->
                                    if (widthClass.useTwoPaneDetail) selectedDetailId = id
                                    else navController.navigate(FetchbirdRoutes.detail(id))
                                },
                                onOpenConflict = { id -> navController.navigate(FetchbirdRoutes.storageConflict(id)) },
                                onPause = { id -> app.transferEngine.pauseDownload(id) },
                                onResume = { id -> app.transferEngine.resumeDownload(id) },
                                onRedownload = { id -> app.transferEngine.redownload(id) },
                                onRefreshLink = { id, newUrl ->
                                    scope.launch { app.transferEngine.refreshDownloadUrl(id, newUrl) }
                                },
                                safTreeUri = settingsState.defaultSafTreeUri,
                                onCancel = { id -> app.transferEngine.cancelDownload(id, deletePartial = false) },
                                onDelete = { id -> app.transferEngine.deleteDownload(id, deleteFile = true) },
                                onAddClick = {
                                    onPrepareAddDownload(null)
                                    navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
                                },
                                onBatchImportClick = { navController.navigate(FetchbirdRoutes.BATCH_IMPORT) },
                                listState = downloadsListState,
                                onBatchDelete = { ids -> app.transferEngine.deleteDownloads(ids, deleteFile = true) },
                                onCancelAll = { app.transferEngine.cancelAllActive(deletePartial = true) },
                                onClearHistory = { app.transferEngine.clearHistory() }
                            )
                        }
                    }

                    1 -> {
                        val downloadsFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.downloadsState
                            else MutableStateFlow(app.transferEngine.downloadsState.value)
                        }
                        val downloads by downloadsFlow.collectAsState()
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Box(
                                modifier = if (widthClass.useTwoPaneDetail) {
                                    Modifier.widthIn(max = 840.dp).fillMaxHeight()
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            ) {
                                QueueManagementScreen(
                                    downloads = downloads,
                                    settingsState = settingsState,
                                    onToggleAutoSchedule = { v ->
                                        app.settings.update { it.copy(autoScheduleEnabled = v) }
                                        if (v) app.transferEngine.onQueueSettingsChanged()
                                    },
                                    onChangeMaxConcurrent = { v ->
                                        app.settings.update { it.copy(maxConcurrentTasks = v) }
                                        app.transferEngine.onQueueSettingsChanged()
                                    },
                                    onTogglePauseCellular = { v -> app.settings.update { it.copy(pauseQueueOnCellular = v) } },
                                    onTogglePauseBatteryLow = { v -> app.settings.update { it.copy(pauseIfBatteryLow = v) } },
                                    onPromotePriority = { id, p -> app.transferEngine.updatePriority(id, p) },
                                    onPauseItem = { id -> app.transferEngine.pauseDownload(id) },
                                    onResumeItem = { id -> app.transferEngine.resumeDownload(id) },
                                    onRemoveItem = { id -> app.transferEngine.cancelDownload(id, deletePartial = true) },
                                    onStartQueue = { app.transferEngine.startQueue() },
                                    onPauseAll = { app.transferEngine.pauseAllActive() },
                                    onClearCompleted = { app.transferEngine.clearCompleted() },
                                    onOpenScheduleRules = { navController.navigate(FetchbirdRoutes.SCHEDULED_RULES) },
                                    onOpenDetail = { id -> navController.navigate(FetchbirdRoutes.detail(id)) },
                                    listState = queueListState
                                )
                            }
                        }
                    }

                    2 -> {
                        val downloadsFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.downloadsState
                            else MutableStateFlow(app.transferEngine.downloadsState.value)
                        }
                        val eventsFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.eventsState
                            else MutableStateFlow(app.transferEngine.eventsState.value)
                        }
                        val eventCountFlow = remember(isPageVisible) {
                            if (isPageVisible) app.transferEngine.eventCountState
                            else MutableStateFlow(app.transferEngine.eventCountState.value)
                        }
                        val downloads by downloadsFlow.collectAsState()
                        val events by eventsFlow.collectAsState()
                        val totalEventCount by eventCountFlow.collectAsState()

                        AdaptiveTwoPaneContent(
                            useTwoPane = widthClass.useTwoPaneDetail,
                            selectedDetailId = selectedDetailId,
                            onClearDetail = { selectedDetailId = null },
                            app = app,
                            settingsState = settingsState,
                            scope = scope,
                            navController = navController
                        ) {
                            ActivityHistoryScreen(
                                downloads = downloads,
                                events = events,
                                onOpenDetail = { id ->
                                    if (widthClass.useTwoPaneDetail) selectedDetailId = id
                                    else navController.navigate(FetchbirdRoutes.detail(id))
                                },
                                onRetryItem = { id -> app.transferEngine.resumeDownload(id) },
                                onDeleteItem = { id -> app.transferEngine.deleteDownload(id, deleteFile = true) },
                                onOpenDiagnostics = { navController.navigate(FetchbirdRoutes.DIAGNOSTICS_VIEWER) },
                                onPurgeEvents = { app.transferEngine.purgeEvents() },
                                listState = activityListState,
                                totalEventCount = totalEventCount,
                                settingsState = settingsState,
                                onBatchDelete = { ids -> app.transferEngine.deleteDownloads(ids, deleteFile = true) }
                            )
                        }
                    }

                    else -> {
                        val rustEngineVersion by app.transferEngine.rustEngineVersionState.collectAsState()
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Box(
                                modifier = if (widthClass.useTwoPaneDetail) {
                                    Modifier.widthIn(max = 840.dp).fillMaxHeight()
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            ) {
                                SettingsScreen(
                                    settingsState = settingsState,
                                    rustEngineVersion = rustEngineVersion,
                                    onChangeThreadsPerTask = { v -> app.settings.update { it.copy(defaultThreadsPerTask = v) } },
                                    onToggleDynamicRealloc = { v -> app.settings.update { it.copy(dynamicRangeReallocation = v) } },
                                    onTogglePrealloc = { v -> app.settings.update { it.copy(preallocateDiskSpace = v) } },
                                    onToggleWifiOnlyLarge = { v -> app.settings.update { it.copy(wifiOnlyLargeFiles = v) } },
                                    onToggleDarkTheme = { v ->
                                        val nextMode = if (v) ThemeMode.DARK else ThemeMode.LIGHT
                                        app.settings.update { it.copy(themeMode = nextMode, darkThemeEnabled = v) }
                                    },
                                    onSelectThemeMode = { mode ->
                                        app.settings.update {
                                            it.copy(
                                                themeMode = mode,
                                                darkThemeEnabled = mode == ThemeMode.DARK
                                            )
                                        }
                                    },
                                    onCycleSpeedLimit = {
                                        val steps = listOf(0L, 1024L * 1024L, 5L * 1024L * 1024L, 10L * 1024L * 1024L, 25L * 1024L * 1024L)
                                        val curIdx = steps.indexOf(settingsState.speedLimitBytesPerSec)
                                        val nextLimit = steps[(curIdx + 1) % steps.size]
                                        app.settings.update { it.copy(speedLimitBytesPerSec = nextLimit) }
                                    },
                                    onSelectSpeedLimit = { limitBps ->
                                        app.settings.update { it.copy(speedLimitBytesPerSec = limitBps) }
                                    },
                                    onPickSafDirectory = onPickSafDirectory,
                                    onOpenScheduledRules = { navController.navigate(FetchbirdRoutes.SCHEDULED_RULES) },
                                    onOpenAuthVault = { navController.navigate(FetchbirdRoutes.authVault("default")) },
                                    onOpenBearerHeaders = { navController.navigate(FetchbirdRoutes.bearerHeaders("default")) },
                                    onOpenDiagnostics = { navController.navigate(FetchbirdRoutes.DIAGNOSTICS_VIEWER) },
                                    onOpenOnboarding = { navController.navigate(FetchbirdRoutes.ONBOARDING_PERMISSIONS) },
                                    onUpdateExtractors = { app.transferEngine.updateSocialExtractors() },
                                    onToggleAutoCategorize = { v -> app.settings.update { it.copy(autoCategorizeByType = v) } },
                                    onToggleAutoExtractArchives = { v -> app.settings.update { it.copy(autoExtractArchives = v) } },
                                    onToggleSha256Sidecar = { v -> app.settings.update { it.copy(autoGenerateSha256Manifest = v) } },
                                    onToggleEmbedMetadata = { v -> app.settings.update { it.copy(embedMediaMetadata = v) } },
                                    onToggleEmbedSubtitles = { v -> app.settings.update { it.copy(embedSubtitles = v) } },
                                    onToggleSponsorBlock = { v -> app.settings.update { it.copy(sponsorBlockEnabled = v) } },
                                    onUpdateProxy = { cfg -> app.settings.update { it.copy(proxyConfig = cfg) } },
                                    onOpenSocialCookies = { navController.navigate(FetchbirdRoutes.BROWSER_SNIFFER) },
                                    onExportBackup = { uri -> app.transferEngine.exportBackupToUri(uri) },
                                    onImportBackup = { uri -> app.transferEngine.importBackupFromUri(uri) },
                                    listState = settingsListState,
                                    isVisible = isPageVisible && isMainTabsActive
                                )
                            }
                        }
                    }
                }
            }
        }

        if (widthClass.useNavigationRail) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FetchbirdTokens.Background)
            ) {
                FetchbirdNavigationRail(
                    currentRoute = MainTabRoutes[currentPage],
                    onNavigate = onNavigateTab,
                    onAddClick = {
                        onPrepareAddDownload(null)
                        navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
                    }
                )
                VerticalDivider(
                    thickness = 1.dp,
                    color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f)
                )
                Scaffold(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    containerColor = FetchbirdTokens.Background,
                    topBar = {
                        MainTopBarSlot(
                            app = app,
                            isMainTabsActive = isMainTabsActive,
                            currentPageState = currentPageState,
                            navController = navController
                        )
                    },
                    content = pagerBody
                )
            }
        } else {
            Scaffold(
                containerColor = FetchbirdTokens.Background,
                topBar = {
                    MainTopBarSlot(
                        app = app,
                        isMainTabsActive = isMainTabsActive,
                        currentPageState = currentPageState,
                        navController = navController
                    )
                },
                bottomBar = {
                    FetchbirdBottomNavBar(
                        currentRoute = MainTabRoutes[currentPage],
                        onNavigate = onNavigateTab
                    )
                },
                floatingActionButton = {
                    MainFabSlot(
                        app = app,
                        isMainTabsActive = isMainTabsActive,
                        currentPageState = currentPageState,
                        onAddClick = {
                            onPrepareAddDownload(null)
                            navController.navigate(FetchbirdRoutes.ADD_DOWNLOAD)
                        }
                    )
                },
                content = pagerBody
            )
        }
    }
}

@Composable
private fun MainTopBarSlot(
    app: FetchBirdApp,
    isMainTabsActive: Boolean,
    currentPageState: State<Int>,
    navController: NavController
) {
    val activeMainRoute = MainTabRoutes[currentPageState.value]
    val tabSubtitle = when (activeMainRoute) {
        FetchbirdRoutes.DOWNLOADS_HOME -> stringResource(R.string.nav_downloads)
        FetchbirdRoutes.QUEUE_MANAGEMENT -> stringResource(R.string.nav_queue)
        FetchbirdRoutes.ACTIVITY_HISTORY -> stringResource(R.string.nav_activity)
        FetchbirdRoutes.SETTINGS -> stringResource(R.string.nav_settings)
        else -> stringResource(R.string.app_name)
    }
    val isOnlineFlow = remember(isMainTabsActive) {
        if (isMainTabsActive) app.networkMonitor.isConnected
        else MutableStateFlow(app.networkMonitor.isConnected.value)
    }
    val isOnline by isOnlineFlow.collectAsState()

    FetchbirdMainTopBar(
        activeRoute = activeMainRoute,
        screenTitle = tabSubtitle,
        isOnline = isOnline,
        onOpenBrowser = { navController.navigate(FetchbirdRoutes.BROWSER_SNIFFER) },
        onOpenBatchImport = { navController.navigate(FetchbirdRoutes.BATCH_IMPORT) },
        onOpenScheduledRules = { navController.navigate(FetchbirdRoutes.SCHEDULED_RULES) },
        onOpenAuthVault = { navController.navigate(FetchbirdRoutes.authVault("default")) },
        onOpenDiagnostics = { navController.navigate(FetchbirdRoutes.DIAGNOSTICS_VIEWER) },
        onOpenOnboarding = { navController.navigate(FetchbirdRoutes.ONBOARDING_PERMISSIONS) }
    )
}

@Composable
private fun MainFabSlot(
    app: FetchBirdApp,
    isMainTabsActive: Boolean,
    currentPageState: State<Int>,
    onAddClick: () -> Unit
) {
    val hasDownloads by remember(isMainTabsActive) {
        if (isMainTabsActive) {
            app.transferEngine.downloadsState.map { it.isNotEmpty() }.distinctUntilChanged()
        } else {
            MutableStateFlow(app.transferEngine.downloadsState.value.isNotEmpty())
        }
    }.collectAsState(initial = app.transferEngine.downloadsState.value.isNotEmpty())

    if (currentPageState.value == 0 && hasDownloads) {
        FetchbirdAddFab(onClick = onAddClick)
    }
}
