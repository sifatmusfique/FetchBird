package org.fetchbird.android.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.network.NetworkStatus
import org.fetchbird.android.ui.components.ChunkMonitorStrip
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.SpeedSparklineCanvas
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

enum class HomeFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    QUEUED("Queued"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

@Composable
fun DownloadsHomeScreen(
    downloads: List<DownloadItem>,
    networkStatus: NetworkStatus,
    speedHistory: List<Long>,
    peakSpeedBps: Long,
    clipboardUrl: String?,
    onCaptureClipboard: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenConflict: (String) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAddClick: () -> Unit,
    onBatchImportClick: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var sortNewestFirst by remember { mutableStateOf(true) }

    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.VERIFYING || it.status == DownloadStatus.COMMITTING
        }
    }
    val aggregateSpeed = remember(activeDownloads) { activeDownloads.sumOf { it.speedBytesPerSec } }
    val activeThreads = remember(activeDownloads) { activeDownloads.sumOf { it.workerCount }.coerceAtMost(24) }

    val counts = remember(downloads, activeDownloads) {
        mapOf(
            HomeFilter.ALL to downloads.size,
            HomeFilter.ACTIVE to activeDownloads.size,
            HomeFilter.QUEUED to downloads.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.PAUSED },
            HomeFilter.COMPLETED to downloads.count { it.status == DownloadStatus.COMPLETED },
            HomeFilter.FAILED to downloads.count { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED || it.status == DownloadStatus.CONFLICT || it.status == DownloadStatus.RETRY_WAIT }
        )
    }

    val filtered = remember(downloads, selectedFilter, searchQuery, sortNewestFirst) {
        downloads
            .filter { item ->
                when (selectedFilter) {
                    HomeFilter.ALL -> true
                    HomeFilter.ACTIVE -> item.status == DownloadStatus.RUNNING ||
                        item.status == DownloadStatus.PROBING ||
                        item.status == DownloadStatus.VERIFYING ||
                        item.status == DownloadStatus.COMMITTING
                    HomeFilter.QUEUED -> item.status == DownloadStatus.QUEUED || item.status == DownloadStatus.PAUSED
                    HomeFilter.COMPLETED -> item.status == DownloadStatus.COMPLETED
                    HomeFilter.FAILED -> item.status == DownloadStatus.FAILED ||
                        item.status == DownloadStatus.CANCELED ||
                        item.status == DownloadStatus.CONFLICT ||
                        item.status == DownloadStatus.RETRY_WAIT
                }
            }
            .filter { item ->
                if (searchQuery.isBlank()) true
                else item.displayName.contains(searchQuery, ignoreCase = true) ||
                    item.sourceUrl.contains(searchQuery, ignoreCase = true) ||
                    (item.checksumComputed?.contains(searchQuery, ignoreCase = true) == true)
            }
            .let { list -> if (sortNewestFirst) list.sortedByDescending { it.createdAt } else list.sortedBy { it.displayName } }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Surface),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Telemetry Overview Banner
        item(key = "telemetry_banner", contentType = "banner") {
            Surface(
                color = FetchbirdTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Wifi,
                                contentDescription = null,
                                tint = FetchbirdTokens.Secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = networkStatus.transportLabel,
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.Secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(FetchbirdTokens.SurfaceContainerHigh)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(FetchbirdTokens.TealBase)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "$activeThreads/24 THREADS",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.Primary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        val (speedNum, speedUnit) = FormatUtils.formatSpeedNumber(aggregateSpeed)
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "AGGREGATE DOWNSTREAM",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = speedNum,
                                    style = FetchbirdType.DisplayLg,
                                    color = FetchbirdTokens.Primary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = speedUnit,
                                    style = FetchbirdType.LabelLg,
                                    color = FetchbirdTokens.Secondary,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            SpeedSparklineCanvas(
                                samples = speedHistory,
                                modifier = Modifier.width(112.dp).height(36.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "PEAK ${FormatUtils.formatSpeed(peakSpeedBps)}",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Search and Sort Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FetchbirdTokens.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = FetchbirdTokens.Outline,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search hash, task, or URL...",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.Outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                CompactIconAction(
                    onClick = { sortNewestFirst = !sortNewestFirst },
                    contentDescription = "Toggle sort order",
                    icon = Icons.Outlined.Tune,
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    size = 34.dp,
                    iconSize = 18.dp,
                    shape = RoundedCornerShape(8.dp),
                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                )
            }
        }

        // Filter Chips Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HomeFilter.entries.forEach { filter ->
                    val selected = filter == selectedFilter
                    val count = counts[filter] ?: 0
                    val bg = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer
                    val fg = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant
                    val pillBg = when {
                        selected -> FetchbirdTokens.SurfaceContainerLowest.copy(alpha = 0.6f)
                        filter == HomeFilter.FAILED && count > 0 -> FetchbirdTokens.ErrorContainer
                        else -> FetchbirdTokens.SurfaceContainerHigh
                    }
                    val pillFg = when {
                        selected -> FetchbirdTokens.PrimaryFixed
                        filter == HomeFilter.ACTIVE -> FetchbirdTokens.Secondary
                        filter == HomeFilter.FAILED && count > 0 -> FetchbirdTokens.OnErrorContainer
                        else -> FetchbirdTokens.OnSurfaceVariant
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(bg)
                            .clickable { selectedFilter = filter }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(text = filter.label, style = FetchbirdType.LabelMd, color = fg)
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(pillBg)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(text = "$count", style = FetchbirdType.LabelSm, color = pillFg)
                        }
                    }
                }
            }
        }

        // Clipboard Auto-Detect Banner
        if (!clipboardUrl.isNullOrBlank()) {
            item(key = "clipboard_banner", contentType = "clipboard") {
                Surface(
                    color = FetchbirdTokens.SurfaceContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FetchbirdTokens.PrimaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = null,
                                    tint = FetchbirdTokens.OnPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "CLIPBOARD LINK DETECTED",
                                    style = FetchbirdType.LabelSm,
                                    color = FetchbirdTokens.Secondary
                                )
                                Text(
                                    text = clipboardUrl,
                                    style = FetchbirdType.BodySm,
                                    color = FetchbirdTokens.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Button(
                            onClick = { onCaptureClipboard(clipboardUrl) },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FetchbirdTokens.Primary,
                                contentColor = FetchbirdTokens.OnPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("CAPTURE", style = FetchbirdType.LabelSm, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Empty State or Cards
        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = FetchbirdTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = FetchbirdTokens.Primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (downloads.isEmpty()) "No active transfers" else "No matching transfers",
                            style = FetchbirdType.HeadlineSm,
                            color = FetchbirdTokens.OnSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Paste an HTTP(S) URL, share from another app, or import a batch manifest.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onAddClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FetchbirdTokens.Primary,
                                    contentColor = FetchbirdTokens.OnPrimary
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Add URL", style = FetchbirdType.LabelLg)
                            }
                            Button(
                                onClick = onBatchImportClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FetchbirdTokens.SurfaceContainerHigh,
                                    contentColor = FetchbirdTokens.OnSurface
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Batch Import", style = FetchbirdType.LabelLg)
                            }
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "download_card" }) { item ->
                DownloadTransferCard(
                    item = item,
                    onClick = {
                        if (item.status == DownloadStatus.CONFLICT) onOpenConflict(item.id)
                        else onOpenDetail(item.id)
                    },
                    onPause = { onPause(item.id) },
                    onResume = { onResume(item.id) },
                    onCancel = { onCancel(item.id) },
                    onDelete = { onDelete(item.id) }
                )
            }
        }
    }
}

@Composable
private fun DownloadTransferCard(
    item: DownloadItem,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val icon = when (item.status) {
        DownloadStatus.VERIFYING, DownloadStatus.COMMITTING -> Icons.Outlined.Archive
        DownloadStatus.PAUSED, DownloadStatus.QUEUED -> Icons.Outlined.PauseCircle
        DownloadStatus.RETRY_WAIT -> Icons.Outlined.HourglassTop
        DownloadStatus.FAILED, DownloadStatus.CONFLICT -> Icons.Outlined.WarningAmber
        else -> Icons.Outlined.Album
    }
    val (badgeText, badgeFg, badgeBg) = when (item.status) {
        DownloadStatus.RUNNING -> Triple("RUNNING", FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.12f))
        DownloadStatus.PROBING -> Triple("PROBING", FetchbirdTokens.Secondary, FetchbirdTokens.Secondary.copy(alpha = 0.12f))
        DownloadStatus.VERIFYING -> Triple("VERIFYING SHA-256", FetchbirdTokens.Secondary, FetchbirdTokens.Secondary.copy(alpha = 0.12f))
        DownloadStatus.COMMITTING -> Triple("COMMITTING SAF", FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.14f))
        DownloadStatus.PAUSED -> Triple("PAUSED", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
        DownloadStatus.QUEUED -> Triple("QUEUED", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
        DownloadStatus.RETRY_WAIT -> Triple("RETRY_WAIT", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.15f))
        DownloadStatus.CONFLICT -> Triple("CONFLICT", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.18f))
        DownloadStatus.COMPLETED -> Triple("COMPLETED", FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.15f))
        DownloadStatus.FAILED -> Triple("FAILED", FetchbirdTokens.Error, FetchbirdTokens.ErrorContainer.copy(alpha = 0.5f))
        DownloadStatus.CANCELED -> Triple("CANCELED", FetchbirdTokens.Outline, FetchbirdTokens.SurfaceContainerHigh)
        DownloadStatus.DRAFT -> Triple("DRAFT", FetchbirdTokens.Outline, FetchbirdTokens.SurfaceContainerHigh)
        DownloadStatus.PAUSING -> Triple("PAUSING", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
    }

    Surface(
        color = FetchbirdTokens.SurfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.displayName,
                            style = FetchbirdType.HeadlineSm,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(text = badgeText, textColor = badgeFg, containerColor = badgeBg)
                            val sizeLabel = if (item.totalBytes != null) {
                                "${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)}"
                            } else {
                                FormatUtils.formatBytes(item.downloadedBytes)
                            }
                            Text(
                                text = sizeLabel,
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                    when (item.status) {
                        DownloadStatus.RUNNING -> {
                            Text(
                                text = FormatUtils.formatSpeed(item.speedBytesPerSec),
                                style = FetchbirdType.LabelLg,
                                color = FetchbirdTokens.Secondary
                            )
                            Text(
                                text = "ETA ${FormatUtils.formatEta(item.etaSeconds)}",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                        DownloadStatus.COMPLETED -> {
                            Text("100%", style = FetchbirdType.LabelLg, color = FetchbirdTokens.StatusSuccess)
                            Text("VERIFIED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.TealBase)
                        }
                        else -> {
                            Text("${item.progressPercent}%", style = FetchbirdType.LabelLg, color = badgeFg)
                            Text(
                                text = when {
                                    item.credentialRef?.startsWith("social_fmt:") == true ||
                                        item.contentType?.startsWith("social/") == true -> "MEDIA"
                                    item.supportsRange -> "HTTP 206"
                                    else -> "SEQ"
                                },
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.Outline
                            )
                        }
                    }
                }
            }

            if (item.status == DownloadStatus.RUNNING) {
                val isSocialItem = item.credentialRef?.startsWith("social_fmt:") == true ||
                    item.contentType?.startsWith("social/") == true
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isSocialItem) "MEDIA EXTRACTOR (FFMPEG)" else "PARALLEL CHUNKS (${item.workerCount} CONCURRENT)",
                        style = FetchbirdType.LabelSm,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = "${item.progressPercent}%",
                        style = FetchbirdType.LabelSm,
                        color = FetchbirdTokens.Primary,
                        maxLines = 1
                    )
                }
                ChunkMonitorStrip(progressFraction = item.progressFraction, isActive = true)
            } else {
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when (item.status) {
                        DownloadStatus.COMPLETED -> FetchbirdTokens.StatusSuccess
                        DownloadStatus.FAILED, DownloadStatus.CONFLICT -> FetchbirdTokens.StatusWarning
                        else -> FetchbirdTokens.Primary
                    },
                    trackColor = FetchbirdTokens.SurfaceContainerLowest
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val footerText = when {
                    !item.errorMessage.isNullOrBlank() -> item.errorMessage
                    item.status == DownloadStatus.CONFLICT -> "Tap to resolve SAF destination conflict"
                    item.supportsRange -> "Byte-range resuming verified"
                    else -> FormatUtils.extractHost(item.sourceUrl)
                }
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.status == DownloadStatus.FAILED || item.status == DownloadStatus.RETRY_WAIT) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = FetchbirdTokens.StatusWarning,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = footerText,
                        style = FetchbirdType.LabelSm,
                        color = if (item.status == DownloadStatus.FAILED) FetchbirdTokens.Error else FetchbirdTokens.Outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (item.status) {
                        DownloadStatus.RUNNING, DownloadStatus.PROBING -> {
                            IconButton(onClick = onPause, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.Pause, contentDescription = "Pause", tint = FetchbirdTokens.OnSurfaceVariant)
                            }
                            IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = FetchbirdTokens.Outline)
                            }
                        }
                        DownloadStatus.PAUSED, DownloadStatus.QUEUED, DownloadStatus.FAILED, DownloadStatus.RETRY_WAIT -> {
                            IconButton(onClick = onResume, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    imageVector = if (item.status == DownloadStatus.FAILED) Icons.Outlined.Bolt else Icons.Outlined.PlayArrow,
                                    contentDescription = "Resume",
                                    tint = FetchbirdTokens.Primary
                                )
                            }
                            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = FetchbirdTokens.Outline)
                            }
                        }
                        else -> {
                            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = FetchbirdTokens.Outline)
                            }
                        }
                    }
                }
            }
        }
    }
}
