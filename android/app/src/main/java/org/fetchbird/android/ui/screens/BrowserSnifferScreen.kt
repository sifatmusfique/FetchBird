package org.fetchbird.android.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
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
import java.util.UUID

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserSnifferScreen(
    sniffedItems: List<SniffedMediaItem>,
    settingsState: AppSettingsState,
    onRecordMedia: (SniffedMediaItem) -> Unit,
    onSendToEngine: (SniffedMediaItem) -> Unit,
    onSniffAll: (List<SniffedMediaItem>) -> Unit,
    onUpdateSnifferPolicy: (playlists: Boolean, direct: Boolean, stripRef: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var addressUrl by remember { mutableStateOf("https://archive.org/") }
    var activePageUrl by remember { mutableStateOf("https://archive.org/") }
    var pageProgress by remember { mutableIntStateOf(100) }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var mountWebView by remember { mutableStateOf(false) }
    var savedCookieCount by remember { mutableIntStateOf(CookieExportManager.getSavedCookieCount(context)) }

    LaunchedEffect(Unit) {
        delay(120L)
        mountWebView = true
    }

    BackHandler(enabled = webViewRef?.canGoBack() == true) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            if (CookieExportManager.getSavedCookieCount(context) == 0) {
                runCatching { CookieManager.getInstance().removeSessionCookies(null) }
            }
        }
    }

    fun classifySniffedUrl(url: String, mime: String?): SniffedMediaItem? {
        val lower = url.lowercase()
        val m = mime?.lowercase() ?: ""
        val isPlaylist = lower.contains(".m3u8") || lower.contains(".mpd") || m.contains("mpegurl") || m.contains("dash+xml")
        val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || m.startsWith("video/")
        val isAudioOrSub = lower.endsWith(".wav") || lower.endsWith(".mp3") || lower.endsWith(".flac") || lower.endsWith(".vtt") || m.startsWith("audio/")
        val isArchive = lower.endsWith(".iso") || lower.endsWith(".zip") || lower.endsWith(".tar.gz") || lower.endsWith(".tar.xz") || lower.endsWith(".apk") || lower.endsWith(".bin")

        if (isPlaylist && !settingsState.snifferAutoDetectPlaylists) return null
        if ((isVideo || isArchive) && !settingsState.snifferInterceptDirectFiles && mime == null) return null
        if (!isPlaylist && !isVideo && !isAudioOrSub && !isArchive && mime == null) return null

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

    val filteredItems = sniffedItems.filter {
        selectedCategory == "ALL" || it.category == selectedCategory
    }

    val categoryChips = remember(sniffedItems) {
        listOf(
            FilterChipItem("ALL", "All", sniffedItems.size),
            FilterChipItem("HLS/M3U8", "Streams", sniffedItems.count { it.category == "HLS/M3U8" }),
            FilterChipItem("RAW MP4", "Videos", sniffedItems.count { it.category == "RAW MP4" }),
            FilterChipItem("AUDIO/VTT", "Audio", sniffedItems.count { it.category == "AUDIO/VTT" }),
            FilterChipItem("ARCHIVE", "Files", sniffedItems.count { it.category == "ARCHIVE" })
        )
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
                        .heightIn(min = 60.dp)
                        .padding(horizontal = FetchBirdSpacing.Sm, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = FetchbirdTokens.OnSurface)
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
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        BasicTextField(
                            value = addressUrl,
                            onValueChange = { addressUrl = it },
                            singleLine = true,
                            textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = {
                                val normalized = if (addressUrl.startsWith("http://", true) || addressUrl.startsWith("https://", true)) {
                                    addressUrl
                                } else {
                                    "https://$addressUrl"
                                }
                                activePageUrl = normalized
                                webViewRef?.loadUrl(normalized)
                            }),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Reload page", tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (pageProgress < 100) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = FetchbirdTokens.Primary,
                        trackColor = FetchbirdTokens.SurfaceContainer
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
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Browser back", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                        IconButton(
                            onClick = { webViewRef?.goForward() },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Browser forward", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }
                    StatusIndicator(
                        text = "${sniffedItems.size} media found",
                        textColor = if (sniffedItems.isNotEmpty()) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                        containerColor = if (sniffedItems.isNotEmpty()) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer
                    )
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(Icons.Outlined.Home, contentDescription = "Close browser", tint = FetchbirdTokens.OnSurfaceVariant)
                    }
                }
            }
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
            // Media Detector Card
            item(key = "sniffer_banner", contentType = "banner") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                                modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)
                            ) {
                                Icon(Icons.Outlined.Radar, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Column {
                                    Text("Web media detector", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                    Text("Isolated session · Clears cookies on exit", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                        }

                        FilterChipGroup(
                            items = categoryChips,
                            selected = selectedCategory,
                            onSelect = { selectedCategory = it }
                        )

                        PrimaryButton(
                            text = "Download all (${filteredItems.size})",
                            enabled = filteredItems.isNotEmpty(),
                            icon = Icons.Outlined.DownloadDone,
                            onClick = { onSniffAll(filteredItems) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Cookie Sign-in Bar for Private Social Downloads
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
                                    Text("Social sign-in cookies", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                    Text("Sign in below, then save cookies for private media", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                            StatusIndicator(
                                text = if (savedCookieCount > 0) "$savedCookieCount saved" else "None",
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
                                text = "Save cookies",
                                icon = Icons.Outlined.Key,
                                onClick = {
                                    val count = CookieExportManager.exportWebViewCookies(context, listOf(activePageUrl))
                                    savedCookieCount = count
                                    val msg = if (count > 0) "Saved $count session cookies privately" else "No cookies captured yet — sign in first"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            if (savedCookieCount > 0) {
                                TextButton(
                                    onClick = {
                                        CookieExportManager.clearCookies(context)
                                        savedCookieCount = 0
                                        Toast.makeText(context, "Cleared saved cookies", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Text("Clear", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Error)
                                }
                            }
                        }
                    }
                }
            }

            // Embedded Isolated Android WebView
            item(key = "sniffer_webview", contentType = "webview") {
                FetchBirdCard(contentPadding = PaddingValues(0.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(FetchBirdShapes.Card)
                    ) {
                        if (mountWebView) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.allowFileAccess = false
                                        CookieManager.getInstance().setAcceptCookie(true)
                                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                        webViewClient = object : WebViewClient() {
                                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                                if (url != null) addressUrl = url
                                                pageProgress = 35
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                if (url != null) addressUrl = url
                                                pageProgress = 100
                                            }

                                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                                val reqUrl = request?.url?.toString()
                                                if (reqUrl != null) {
                                                    classifySniffedUrl(reqUrl, null)?.let { onRecordMedia(it) }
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
                                            onRecordMedia(detected)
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
                                    .background(FetchbirdTokens.SurfaceContainer)
                            )
                        }
                    }
                }
            }

            item(key = "sniffer_list_hdr", contentType = "header") {
                SectionHeader(title = "Detected media (${filteredItems.size})")
            }

            if (filteredItems.isEmpty()) {
                item(key = "sniffer_empty", contentType = "empty") {
                    EmptyState(
                        title = "No media detected yet",
                        description = "Browse to a page containing downloadable videos, streams, or files to capture links here.",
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
                                text = "Download",
                                icon = Icons.Outlined.Download,
                                onClick = { onSendToEngine(media) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            item(key = "sniffer_policies", contentType = "settings") {
                SettingsGroup(title = "Detection settings") {
                    SettingsToggleRow(
                        title = "Detect streaming playlists",
                        subtitle = "Capture HLS (.m3u8) and DASH (.mpd) manifests",
                        checked = settingsState.snifferAutoDetectPlaylists,
                        onCheckedChange = { onUpdateSnifferPolicy(it, settingsState.snifferInterceptDirectFiles, settingsState.snifferStripCrossOriginReferer) }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Detect direct media & archives",
                        subtitle = "Capture .mp4, .mkv, .zip, .iso, and direct files",
                        checked = settingsState.snifferInterceptDirectFiles,
                        onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, it, settingsState.snifferStripCrossOriginReferer) }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Strip cross-origin referrers",
                        subtitle = "Avoid sending referring page headers across domains",
                        checked = settingsState.snifferStripCrossOriginReferer,
                        onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, settingsState.snifferInterceptDirectFiles, it) }
                    )
                }
            }
        }
    }
}
