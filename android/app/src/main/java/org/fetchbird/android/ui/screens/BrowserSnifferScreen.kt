package org.fetchbird.android.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.SniffedMediaItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.FetchbirdToggleRow
import org.fetchbird.android.ui.components.StatusBadge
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
    var addressUrl by remember { mutableStateOf("https://archive.org/") }
    var activePageUrl by remember { mutableStateOf("https://archive.org/") }
    var pageProgress by remember { mutableIntStateOf(100) }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().removeSessionCookies(null) }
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
            qualityLabel = if (isPlaylist) "Adaptive Manifest" else "Direct HTTP"
        )
    }

    val filteredItems = sniffedItems.filter {
        selectedCategory == "ALL" || it.category == selectedCategory
    }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(FetchbirdTokens.Surface)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(60.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = FetchbirdTokens.OnSurfaceVariant)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(FetchbirdTokens.SurfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("SNIFFER", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary, maxLines = 1)
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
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
                        CompactIconAction(
                            onClick = { webViewRef?.reload() },
                            contentDescription = "Reload",
                            icon = Icons.Outlined.Refresh,
                            tint = FetchbirdTokens.OnSurfaceVariant,
                            size = 28.dp,
                            iconSize = 16.dp,
                            containerColor = Color.Transparent
                        )
                    }
                }
                if (pageProgress < 100) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = FetchbirdTokens.Primary,
                        trackColor = FetchbirdTokens.SurfaceContainerLowest
                    )
                }
            }
        },
        bottomBar = {
            Surface(color = FetchbirdTokens.Surface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row {
                        IconButton(onClick = { webViewRef?.goBack() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Browser Back", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                        IconButton(onClick = { webViewRef?.goForward() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Browser Forward", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }
                    StatusBadge("${sniffedItems.size} STREAMS CACHED", FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.12f))
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.Home, contentDescription = "Return Home", tint = FetchbirdTokens.OnSurfaceVariant)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Isolation Bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FetchbirdTokens.SurfaceContainerLowest)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "SANDBOX ISOLATED // EPHEMERAL COOKIES",
                        style = FetchbirdType.LabelSm,
                        color = FetchbirdTokens.Primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    StatusBadge("TLS 1.3", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
                }
            }

            // Sniffer Live Detection Banner
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerHigh, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.PrimaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.Radar, contentDescription = null, tint = FetchbirdTokens.OnPrimaryContainer, modifier = Modifier.size(18.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "SNIFFER",
                                            style = FetchbirdType.LabelLg,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        StatusBadge("${sniffedItems.size} DETECTED", FetchbirdTokens.Primary, FetchbirdTokens.TealBase.copy(alpha = 0.2f))
                                    }
                                    Text("Deep stream interceptor", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Button(
                                enabled = filteredItems.isNotEmpty(),
                                onClick = { onSniffAll(filteredItems) },
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.Primary, contentColor = FetchbirdTokens.OnPrimary),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Outlined.DownloadDone, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sniff All", style = FetchbirdType.LabelMd, maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("ALL", "HLS/M3U8", "RAW MP4", "AUDIO/VTT", "ARCHIVE").forEach { cat ->
                                val selected = selectedCategory == cat
                                val count = if (cat == "ALL") sniffedItems.size else sniffedItems.count { it.category == cat }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) FetchbirdTokens.Primary.copy(alpha = 0.2f) else FetchbirdTokens.SurfaceContainer)
                                        .clickable { selectedCategory = cat }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "$cat ($count)",
                                        style = FetchbirdType.LabelSm,
                                        color = if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Embedded Isolated Android WebView
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(14.dp))
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = false
                                    settings.allowFileAccess = false
                                    CookieManager.getInstance().setAcceptCookie(true)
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
                                            qualityLabel = "Direct Download Intercept"
                                        )
                                        onRecordMedia(detected)
                                    })
                                    loadUrl(activePageUrl)
                                    webViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Captured Payloads Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Captured Payloads", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    Text("PARSED VIA ENGINE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                }
            }

            if (filteredItems.isEmpty()) {
                item {
                    Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = "Browse to a page with downloadable archives, MP4 videos, or HLS/DASH manifests. Intercepted URLs appear here.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(14.dp)
                        )
                    }
                }
            } else {
                items(filteredItems, key = { it.id }) { media ->
                    val icon = when (media.category) {
                        "HLS/M3U8" -> Icons.Outlined.PlaylistPlay
                        "RAW MP4" -> Icons.Outlined.Movie
                        "AUDIO/VTT" -> Icons.Outlined.GraphicEq
                        else -> Icons.Outlined.Subtitles
                    }
                    Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Box(
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHighest),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(icon, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(media.filename, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${media.mimeType} • ${media.qualityLabel}", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                                    }
                                }
                                StatusBadge(
                                    media.sizeBytes?.let { FormatUtils.formatBytes(it) } ?: media.category,
                                    FetchbirdTokens.SkyAccent,
                                    FetchbirdTokens.SkyAccent.copy(alpha = 0.16f)
                                )
                            }
                            Button(
                                onClick = { onSendToEngine(media) },
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.Primary, contentColor = FetchbirdTokens.OnPrimary),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().height(38.dp)
                            ) {
                                Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Send to Fetchbird Engine", style = FetchbirdType.LabelMd)
                            }
                        }
                    }
                }
            }

            // Interception Policy Toggles
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sniffer Interception Policy", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                        FetchbirdToggleRow(
                            title = "Auto-detect Playlists",
                            subtitle = "Deep inspect .m3u8, .mpd and raw HLS chunks",
                            checked = settingsState.snifferAutoDetectPlaylists,
                            onCheckedChange = { onUpdateSnifferPolicy(it, settingsState.snifferInterceptDirectFiles, settingsState.snifferStripCrossOriginReferer) }
                        )
                        FetchbirdToggleRow(
                            title = "Intercept Direct Files",
                            subtitle = "Catch .iso, .zip, .tar, .mp4 on content-disposition",
                            checked = settingsState.snifferInterceptDirectFiles,
                            onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, it, settingsState.snifferStripCrossOriginReferer) }
                        )
                        FetchbirdToggleRow(
                            title = "Strip Cross-Origin Referrer",
                            subtitle = "Prevent upstream site from tracking byte retrieval",
                            checked = settingsState.snifferStripCrossOriginReferer,
                            onCheckedChange = { onUpdateSnifferPolicy(settingsState.snifferAutoDetectPlaylists, settingsState.snifferInterceptDirectFiles, it) }
                        )
                    }
                }
            }
        }
    }
}
