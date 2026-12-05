package org.fetchbird.android.ui.screens

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.fetchbird.android.R
import org.fetchbird.android.core.security.CookieExportManager
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.SniffedMediaItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FilterChipGroup
import org.fetchbird.android.ui.components.FilterChipItem
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType
import java.net.URI
import java.util.Locale
import java.util.UUID

private enum class BrowserTab {
    BROWSER,
    MEDIA,
    COOKIES
}

internal object BrowserSnifferUrlClassifier {
    private val playlistExts = listOf(".m3u8", ".mpd")
    private val videoExts = listOf(".mp4", ".mkv", ".webm", ".mov", ".m4v")
    private val audioExts = listOf(".wav", ".mp3", ".flac", ".m4a", ".ogg", ".vtt", ".srt")
    private val archiveExts = listOf(".iso", ".zip", ".tar.gz", ".tar.xz", ".apk", ".bin", ".7z")

    fun classify(
        url: String,
        mime: String?,
        detectPlaylists: Boolean,
        interceptDirectFiles: Boolean
    ): SniffedMediaItem? {
        val cleanPath = url.substringBefore('#').substringBefore('?').lowercase(Locale.US)
        val m = mime?.lowercase(Locale.US) ?: ""
        val isPlaylist = playlistExts.any { cleanPath.endsWith(it) } ||
            m.contains("mpegurl") ||
            m.contains("dash+xml")
        val isVideo = videoExts.any { cleanPath.endsWith(it) } || m.startsWith("video/")
        val isAudioOrSub = audioExts.any { cleanPath.endsWith(it) } || m.startsWith("audio/")
        val isArchive = archiveExts.any { cleanPath.endsWith(it) }

        if (isPlaylist && !detectPlaylists) return null
        val isDirectMedia = isVideo || isAudioOrSub || isArchive
        if (isDirectMedia && !interceptDirectFiles && mime == null) return null
        if (!isPlaylist && !isDirectMedia && mime == null) return null

        val cat = when {
            isPlaylist -> "HLS/M3U8"
            isVideo -> "RAW MP4"
            isAudioOrSub -> "AUDIO/VTT"
            else -> "ARCHIVE"
        }
        return SniffedMediaItem(
            id = UUID.randomUUID().toString(),
            url = url,
            filename = FormatUtils.extractFilenameFromUrl(url),
            mimeType = mime ?: when (cat) {
                "HLS/M3U8" -> "application/x-mpegURL"
                "RAW MP4" -> "video/mp4"
                "AUDIO/VTT" -> "audio/mpeg"
                else -> "application/octet-stream"
            },
            category = cat,
            qualityLabel = if (isPlaylist) "Adaptive stream" else "Direct link"
        )
    }

    fun isCrossOrigin(currentUrl: String, targetUrl: String): Boolean {
        val fromHost = runCatching { URI(currentUrl).host?.lowercase(Locale.US) }.getOrNull() ?: return false
        val toHost = runCatching { URI(targetUrl).host?.lowercase(Locale.US) }.getOrNull() ?: return false
        return fromHost != toHost
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun BrowserSnifferScreen(
    sniffedItems: List<SniffedMediaItem>,
    settingsState: AppSettingsState,
    onRecordMedia: (SniffedMediaItem) -> Unit,
    onSendToEngine: (SniffedMediaItem) -> Unit,
    onSniffAll: (List<SniffedMediaItem>) -> Unit,
    onUpdateSnifferPolicy: (playlists: Boolean, direct: Boolean, stripRef: Boolean) -> Unit,
    onClearMedia: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var activeTab by remember { mutableStateOf(BrowserTab.BROWSER) }
    var addressUrl by remember { mutableStateOf("https://archive.org/") }
    var activePageUrl by remember { mutableStateOf("https://archive.org/") }
    var pageProgress by remember { mutableIntStateOf(100) }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var mountWebView by remember { mutableStateOf(false) }
    var savedCookieCount by remember { mutableIntStateOf(CookieExportManager.getSavedCookieCount(context)) }

    val latestSettings = rememberUpdatedState(settingsState)
    val latestOnRecordMedia = rememberUpdatedState(onRecordMedia)
    val latestActivePageUrl = rememberUpdatedState(activePageUrl)

    LaunchedEffect(Unit) {
        delay(80L)
        mountWebView = true
    }

    BackHandler(enabled = activeTab != BrowserTab.BROWSER || canGoBack) {
        if (activeTab != BrowserTab.BROWSER) {
            activeTab = BrowserTab.BROWSER
        } else {
            webViewRef?.goBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (CookieExportManager.getSavedCookieCount(context) == 0) {
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies(null)
                    cm.flush()
                    WebStorage.getInstance().deleteAllData()
                    webViewRef?.clearCache(true)
                }
            }
        }
    }

    val filteredItems = sniffedItems.filter {
        selectedCategory == "ALL" || it.category == selectedCategory
    }

    val allLabel = stringResource(R.string.sniffer_filter_all)
    val streamsLabel = stringResource(R.string.sniffer_filter_streams)
    val videosLabel = stringResource(R.string.sniffer_filter_videos)
    val audioLabel = stringResource(R.string.sniffer_filter_audio)
    val filesLabel = stringResource(R.string.sniffer_filter_files)

    val categoryChips = remember(sniffedItems, allLabel, streamsLabel, videosLabel, audioLabel, filesLabel) {
        listOf(
            FilterChipItem("ALL", allLabel, sniffedItems.size),
            FilterChipItem("HLS/M3U8", streamsLabel, sniffedItems.count { it.category == "HLS/M3U8" }),
            FilterChipItem("RAW MP4", videosLabel, sniffedItems.count { it.category == "RAW MP4" }),
            FilterChipItem("AUDIO/VTT", audioLabel, sniffedItems.count { it.category == "AUDIO/VTT" }),
            FilterChipItem("ARCHIVE", filesLabel, sniffedItems.count { it.category == "ARCHIVE" })
        )
    }

    val isHttps = addressUrl.startsWith("https://", ignoreCase = true)

    fun navigateToInputUrl() {
        val trimmed = addressUrl.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        addressUrl = normalized
        activePageUrl = normalized
        activeTab = BrowserTab.BROWSER
        keyboard?.hide()
        webViewRef?.loadUrl(normalized)
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FetchbirdTokens.Surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .heightIn(min = 58.dp)
                        .padding(horizontal = FetchBirdSpacing.Sm, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back),
                            tint = FetchbirdTokens.OnSurface
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(FetchBirdShapes.Input)
                            .background(FetchbirdTokens.SurfaceContainer)
                            .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f), FetchBirdShapes.Input)
                            .padding(start = FetchBirdSpacing.Md, end = FetchBirdSpacing.Xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isHttps) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                            contentDescription = null,
                            tint = if (isHttps) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        BasicTextField(
                            value = addressUrl,
                            onValueChange = { addressUrl = it },
                            singleLine = true,
                            textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { navigateToInputUrl() }),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (activeTab != BrowserTab.BROWSER) activeTab = BrowserTab.BROWSER
                                webViewRef?.reload()
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.sniffer_reload_page),
                                tint = FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Mode Switcher Bar: Browser | Media | Cookies
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FetchBirdSpacing.Md, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                ) {
                    val tabs = listOf(
                        BrowserTab.BROWSER to stringResource(R.string.sniffer_tab_browser),
                        BrowserTab.MEDIA to stringResource(R.string.sniffer_tab_media, sniffedItems.size),
                        BrowserTab.COOKIES to stringResource(R.string.sniffer_tab_cookies)
                    )
                    tabs.forEach { (tab, label) ->
                        val selected = activeTab == tab
                        Surface(
                            color = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                            shape = FetchBirdShapes.Chip,
                            border = BorderStroke(
                                1.dp,
                                if (selected) FetchbirdTokens.Primary.copy(alpha = 0.6f) else FetchbirdTokens.OutlineVariant.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp)
                                .clip(FetchBirdShapes.Chip)
                                .clickable(role = Role.Tab) { activeTab = tab }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                Text(
                                    text = label,
                                    style = FetchbirdType.Supporting,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (pageProgress < 100) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = FetchbirdTokens.Primary,
                        trackColor = FetchbirdTokens.SurfaceContainer,
                        drawStopIndicator = {}
                    )
                }
                HorizontalDivider(color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.6f))
            }
        },
        bottomBar = {
            Surface(
                color = FetchbirdTokens.Surface,
                border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = FetchBirdSpacing.Md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row {
                        IconButton(
                            onClick = { webViewRef?.goBack() },
                            enabled = canGoBack && activeTab == BrowserTab.BROWSER,
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.sniffer_browser_back),
                                tint = if (canGoBack && activeTab == BrowserTab.BROWSER) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                            )
                        }
                        IconButton(
                            onClick = { webViewRef?.goForward() },
                            enabled = canGoForward && activeTab == BrowserTab.BROWSER,
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = stringResource(R.string.sniffer_browser_forward),
                                tint = if (canGoForward && activeTab == BrowserTab.BROWSER) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                            )
                        }
                    }
                    Surface(
                        color = if (sniffedItems.isNotEmpty()) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                        shape = FetchBirdShapes.Badge,
                        modifier = Modifier
                            .clip(FetchBirdShapes.Badge)
                            .clickable(role = Role.Button) {
                                activeTab = if (activeTab == BrowserTab.MEDIA) BrowserTab.BROWSER else BrowserTab.MEDIA
                            }
                    ) {
                        Text(
                            text = stringResource(R.string.sniffer_media_found_count, sniffedItems.size),
                            style = FetchbirdType.Supporting,
                            fontWeight = FontWeight.Medium,
                            color = if (sniffedItems.isNotEmpty()) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.padding(horizontal = FetchBirdSpacing.Md, vertical = 6.dp)
                        )
                    }
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            Icons.Outlined.Home,
                            contentDescription = stringResource(R.string.sniffer_close_browser),
                            tint = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(FetchbirdTokens.Background)
        ) {
            // Keep WebView mounted across sub-tab switches so scrolling, playback, and logins stay alive.
            if (mountWebView) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isVerticalScrollBarEnabled = true
                            isHorizontalScrollBarEnabled = true
                            overScrollMode = View.OVER_SCROLL_ALWAYS
                            isNestedScrollingEnabled = true
                            setOnTouchListener { view, event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                        view.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                }
                                false
                            }
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    pageProgress = newProgress.coerceIn(0, 100)
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    if (url != null) {
                                        addressUrl = url
                                        activePageUrl = url
                                    }
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (url != null) {
                                        addressUrl = url
                                        activePageUrl = url
                                    }
                                    pageProgress = 100
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    super.doUpdateVisitedHistory(view, url, isReload)
                                    if (url != null) {
                                        addressUrl = url
                                        activePageUrl = url
                                    }
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val targetUrl = request?.url?.toString() ?: return false
                                    val scheme = request.url?.scheme?.lowercase(Locale.US) ?: ""
                                    if (scheme !in setOf("http", "https")) {
                                        return true
                                    }
                                    val stripRef = latestSettings.value.snifferStripCrossOriginReferer
                                    if (stripRef &&
                                        request.isForMainFrame &&
                                        request.method.equals("GET", ignoreCase = true) &&
                                        BrowserSnifferUrlClassifier.isCrossOrigin(latestActivePageUrl.value, targetUrl) &&
                                        request.requestHeaders?.containsKey("Referer") == true
                                    ) {
                                        view?.loadUrl(targetUrl, mapOf("Referer" to ""))
                                        return true
                                    }
                                    return false
                                }

                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString()
                                    if (reqUrl != null) {
                                        val s = latestSettings.value
                                        BrowserSnifferUrlClassifier.classify(
                                            url = reqUrl,
                                            mime = null,
                                            detectPlaylists = s.snifferAutoDetectPlaylists,
                                            interceptDirectFiles = s.snifferInterceptDirectFiles
                                        )?.let { item ->
                                            latestOnRecordMedia.value(item)
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }
                            }
                            setDownloadListener(DownloadListener { dlUrl, _, _, mimetype, contentLength ->
                                val detected = SniffedMediaItem(
                                    id = UUID.randomUUID().toString(),
                                    url = dlUrl,
                                    filename = FormatUtils.extractFilenameFromUrl(dlUrl),
                                    mimeType = mimetype ?: "application/octet-stream",
                                    category = if (mimetype?.startsWith("video/") == true) "RAW MP4" else "ARCHIVE",
                                    sizeBytes = contentLength.takeIf { it > 0L },
                                    qualityLabel = "Direct download"
                                )
                                latestOnRecordMedia.value(detected)
                            })
                            loadUrl(activePageUrl)
                            webViewRef = this
                        }
                    },
                    onRelease = { wv ->
                        runCatching {
                            wv.stopLoading()
                            wv.onPause()
                            wv.destroy()
                        }
                        webViewRef = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FetchbirdTokens.SurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = FetchbirdTokens.OnSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            if (activeTab == BrowserTab.MEDIA) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FetchbirdTokens.Background),
                    contentPadding = PaddingValues(
                        horizontal = FetchBirdSpacing.ScreenHorizontal,
                        vertical = FetchBirdSpacing.Md
                    ),
                    verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
                ) {
                    item(key = "sniffer_banner", contentType = "banner") {
                        FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                ) {
                                    Icon(Icons.Outlined.Radar, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                    Column {
                                        Text(stringResource(R.string.sniffer_detector_title), style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                        Text(stringResource(R.string.sniffer_detector_subtitle), style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                    }
                                }

                                FilterChipGroup(
                                    items = categoryChips,
                                    selected = selectedCategory,
                                    onSelect = { selectedCategory = it }
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                ) {
                                    PrimaryButton(
                                        text = stringResource(R.string.sniffer_download_all_count, filteredItems.size),
                                        enabled = filteredItems.isNotEmpty(),
                                        icon = Icons.Outlined.DownloadDone,
                                        onClick = { onSniffAll(filteredItems) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (sniffedItems.isNotEmpty()) {
                                        TextButton(
                                            onClick = onClearMedia,
                                            modifier = Modifier.heightIn(min = FetchBirdDimensions.ButtonHeight)
                                        ) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = FetchbirdTokens.Error, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.sniffer_clear_detected), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "sniffer_list_hdr", contentType = "header") {
                        SectionHeader(title = stringResource(R.string.sniffer_detected_header, filteredItems.size))
                    }

                    if (filteredItems.isEmpty()) {
                        item(key = "sniffer_empty", contentType = "empty") {
                            EmptyState(
                                title = stringResource(R.string.sniffer_empty_title),
                                description = stringResource(R.string.sniffer_empty_desc),
                                icon = Icons.Outlined.Radar
                            )
                        }
                    } else {
                        items(filteredItems, key = { it.id }) { media ->
                            val icon = when (media.category) {
                                "HLS/M3U8" -> Icons.AutoMirrored.Outlined.PlaylistPlay
                                "RAW MP4" -> Icons.Outlined.Movie
                                "AUDIO/VTT" -> Icons.Outlined.GraphicEq
                                else -> Icons.Outlined.Subtitles
                            }
                            FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(FetchBirdShapes.Chip)
                                                    .background(FetchbirdTokens.SurfaceContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(icon, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                            }
                                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(media.filename, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${media.mimeType} · ${media.qualityLabel}", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        StatusIndicator(
                                            text = media.sizeBytes?.let { FormatUtils.formatBytes(it) } ?: media.qualityLabel,
                                            textColor = FetchbirdTokens.Primary,
                                            containerColor = FetchbirdTokens.PrimaryContainer
                                        )
                                    }
                                    PrimaryButton(
                                        text = stringResource(R.string.action_download),
                                        icon = Icons.Outlined.Download,
                                        onClick = { onSendToEngine(media) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (activeTab == BrowserTab.COOKIES) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FetchbirdTokens.Background),
                    contentPadding = PaddingValues(
                        horizontal = FetchBirdSpacing.ScreenHorizontal,
                        vertical = FetchBirdSpacing.Md
                    ),
                    verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
                ) {
                    item(key = "sniffer_cookies", contentType = "cookies") {
                        FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Key, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                        Column {
                                            Text(stringResource(R.string.sniffer_cookies_title), style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                            Text(stringResource(R.string.sniffer_cookies_subtitle), style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                        }
                                    }
                                    StatusIndicator(
                                        text = if (savedCookieCount > 0) stringResource(R.string.settings_cookies_saved, savedCookieCount) else stringResource(R.string.sniffer_cookies_none),
                                        textColor = if (savedCookieCount > 0) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                        containerColor = if (savedCookieCount > 0) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.SurfaceContainer
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                                ) {
                                    CookieExportManager.quickPlatformUrls.forEach { (label, url) ->
                                        Row(
                                            modifier = Modifier
                                                .clip(FetchBirdShapes.Chip)
                                                .background(FetchbirdTokens.SurfaceContainer)
                                                .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                                                .clickable {
                                                    addressUrl = url
                                                    activePageUrl = url
                                                    activeTab = BrowserTab.BROWSER
                                                    webViewRef?.loadUrl(url)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(label, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurface)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                ) {
                                    PrimaryButton(
                                        text = stringResource(R.string.sniffer_save_cookies),
                                        icon = Icons.Outlined.Key,
                                        onClick = {
                                            val count = CookieExportManager.exportWebViewCookies(context, listOf(activePageUrl))
                                            savedCookieCount = count
                                            val msg = if (count > 0) {
                                                context.getString(R.string.sniffer_cookies_saved_toast, count)
                                            } else {
                                                context.getString(R.string.sniffer_cookies_empty_toast)
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (savedCookieCount > 0) {
                                        TextButton(
                                            onClick = {
                                                CookieExportManager.clearCookies(context)
                                                savedCookieCount = 0
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.sniffer_cookies_cleared_toast),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        ) {
                                            Text(stringResource(R.string.sniffer_clear_detected), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "sniffer_policies", contentType = "settings") {
                        SettingsGroup(title = stringResource(R.string.sniffer_settings_title)) {
                            SettingsToggleRow(
                                title = stringResource(R.string.sniffer_policy_playlists_title),
                                subtitle = stringResource(R.string.sniffer_policy_playlists_subtitle),
                                checked = settingsState.snifferAutoDetectPlaylists,
                                onCheckedChange = { onUpdateSnifferPolicy(it, settingsState.snifferInterceptDirectFiles, settingsState.snifferStripCrossOriginReferer) }
                            )
                            SettingsDivider()
                            SettingsToggleRow(
                                title = stringResource(R.string.sniffer_policy_direct_title),
                                subtitle = stringResource(R.string.sniffer_policy_direct_subtitle),
                                checked = settingsState.snifferInterceptDirectFiles,
                                onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, it, settingsState.snifferStripCrossOriginReferer) }
                            )
                            SettingsDivider()
                            SettingsToggleRow(
                                title = stringResource(R.string.sniffer_policy_referer_title),
                                subtitle = stringResource(R.string.sniffer_policy_referer_subtitle),
                                checked = settingsState.snifferStripCrossOriginReferer,
                                onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, settingsState.snifferInterceptDirectFiles, it) }
                            )
                        }
                    }
                }
            }
        }
    }
}
