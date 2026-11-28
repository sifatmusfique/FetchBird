package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Warning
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.TransferEventItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

private enum class ActivityFilter(val label: String) {
    ALL("ALL"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    EVENTS("EVENT BUS")
}

@Composable
fun ActivityHistoryScreen(
    downloads: List<DownloadItem>,
    events: List<TransferEventItem>,
    onOpenDetail: (String) -> Unit,
    onRetryItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onPurgeEvents: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ActivityFilter.ALL) }
    var expandLogs by remember { mutableStateOf(false) }

    val completedItems = remember(downloads, searchQuery) {
        downloads.filter {
            it.status == DownloadStatus.COMPLETED &&
                (searchQuery.isBlank() || it.displayName.contains(searchQuery, true) || (it.checksumComputed?.contains(searchQuery, true) == true))
        }
    }
    val failedItems = remember(downloads, searchQuery) {
        downloads.filter {
            (it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED) &&
                (searchQuery.isBlank() || it.displayName.contains(searchQuery, true))
        }
    }

    val totalCommittedBytes = remember(completedItems) { completedItems.sumOf { it.totalBytes ?: it.downloadedBytes } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Surface),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Search Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FetchbirdTokens.SurfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text("Search history, logs, or SHA-256...", style = FetchbirdType.BodyMd, color = FetchbirdTokens.Outline)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Filter Chips + Maintenance Row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActivityFilter.entries.forEach { f ->
                        val selected = filter == f
                        val count = when (f) {
                            ActivityFilter.ALL -> completedItems.size + failedItems.size
                            ActivityFilter.COMPLETED -> completedItems.size
                            ActivityFilter.FAILED -> failedItems.size
                            ActivityFilter.EVENTS -> events.size
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainer)
                                .clickable { filter = f }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = f.label,
                                style = FetchbirdType.LabelMd,
                                color = if (selected) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$count",
                                style = FetchbirdType.LabelSm,
                                color = if (selected) FetchbirdTokens.OnPrimary else FetchbirdTokens.Primary
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RETENTION: LOCAL SQLITE WAL",
                        style = FetchbirdType.LabelSm,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(FetchbirdTokens.SurfaceContainerHigh)
                                .clickable { onOpenDiagnostics() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Icon(Icons.Outlined.IosShare, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("EXPORT AUDIT", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurface)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onPurgeEvents() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = FetchbirdTokens.Error, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PURGE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Storage & Completion Bento
        item(key = "storage_bento", contentType = "banner") {
            Surface(
                color = FetchbirdTokens.SurfaceContainer,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("STORAGE THROUGHPUT (VERIFIED)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(FormatUtils.formatBytes(totalCommittedBytes), style = FetchbirdType.HeadlineLgMobile, color = FetchbirdTokens.OnSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = null, tint = FetchbirdTokens.StatusSuccess, modifier = Modifier.size(14.dp))
                                    Text("100% Integrity", style = FetchbirdType.LabelSm, color = FetchbirdTokens.StatusSuccess)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.DonutLarge, contentDescription = null, tint = FetchbirdTokens.Primary)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(8.dp)
                        ) {
                            Text("COMMITTED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${completedItems.size} SAF Files", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(8.dp)
                        ) {
                            Text("FAILED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${failedItems.size} Tasks", style = FetchbirdType.LabelMd, color = if (failedItems.isEmpty()) FetchbirdTokens.StatusSuccess else FetchbirdTokens.Error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(8.dp)
                        ) {
                            Text("EVENTS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${events.size} Logged", style = FetchbirdType.LabelMd, color = FetchbirdTokens.SkyAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Completed Transfers
        if (filter == ActivityFilter.ALL || filter == ActivityFilter.COMPLETED) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(FetchbirdTokens.StatusSuccess))
                        Text("Completed & Verified", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${completedItems.size} FILES", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                }
            }

            if (completedItems.isEmpty()) {
                item {
                    Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = "No completed transfers yet.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(14.dp)
                        )
                    }
                }
            } else {
                items(completedItems, key = { "c_${it.id}" }, contentType = { "completed_card" }) { item ->
                    Surface(
                        color = FetchbirdTokens.SurfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenDetail(item.id) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.Album, contentDescription = null, tint = FetchbirdTokens.Primary)
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.displayName,
                                            style = FetchbirdType.LabelLg,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        StatusBadge("VERIFIED", FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.15f))
                                    }
                                    Text(
                                        text = "${FormatUtils.formatBytes(item.totalBytes)} • ${item.workerCount} Chunks • ${FormatUtils.formatShortTime(item.completedAt ?: item.updatedAt)}",
                                        style = FetchbirdType.BodySm,
                                        color = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }

                            if (!item.checksumComputed.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(FetchbirdTokens.SurfaceContainerLow)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = FetchbirdTokens.StatusSuccess, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "SHA-256: ${item.checksumComputed}",
                                            style = FetchbirdType.LabelSm,
                                            color = FetchbirdTokens.OnSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    CompactIconAction(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("SHA-256", item.checksumComputed))
                                            Toast.makeText(context, "SHA-256 copied", Toast.LENGTH_SHORT).show()
                                        },
                                        contentDescription = "Copy Hash",
                                        icon = Icons.Outlined.ContentCopy,
                                        tint = FetchbirdTokens.Primary,
                                        size = 28.dp,
                                        iconSize = 14.dp,
                                        containerColor = Color.Transparent
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = {
                                        item.finalFileUri?.let { uriStr ->
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(Uri.parse(uriStr), item.contentType ?: "*/*")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(intent)
                                            }.onFailure {
                                                Toast.makeText(context, "No viewer app for this file type", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Primary),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("OPEN", style = FetchbirdType.LabelSm)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        item.finalFileUri?.let { uriStr ->
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = item.contentType ?: "*/*"
                                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Share ${item.displayName}"))
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.SkyAccent),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("SHARE", style = FetchbirdType.LabelSm)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Failed & Interrupted
        if ((filter == ActivityFilter.ALL || filter == ActivityFilter.FAILED) && failedItems.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Failed & Interrupted", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    StatusBadge("${failedItems.size} REQUIRES ACTION", FetchbirdTokens.Error, FetchbirdTokens.ErrorContainer.copy(alpha = 0.4f))
                }
            }
            items(failedItems, key = { "f_${it.id}" }, contentType = { "failed_card" }) { item ->
                Surface(
                    color = FetchbirdTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Warning, contentDescription = null, tint = FetchbirdTokens.Error)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(item.displayName, style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            StatusBadge(item.errorCode ?: item.status.name, FetchbirdTokens.Error, FetchbirdTokens.ErrorContainer.copy(alpha = 0.4f))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = item.errorMessage ?: "Transfer interrupted; partial chunks preserved in staging.",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onRetryItem(item.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.Primary, contentColor = FetchbirdTokens.OnPrimary),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("RETRY", style = FetchbirdType.LabelSm)
                            }
                            Button(
                                onClick = { onDeleteItem(item.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Error),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("DISCARD", style = FetchbirdType.LabelSm)
                            }
                        }
                    }
                }
            }
        }

        // Engine Event Log Bus Accordion
        if (filter == ActivityFilter.ALL || filter == ActivityFilter.EVENTS) {
            item {
                Surface(
                    color = FetchbirdTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { expandLogs = !expandLogs },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Engine Diagnostic & Protocol Events", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("Rust Core Event Bus (${events.size} entries)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.TealBase, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = if (expandLogs) "Collapse logs" else "Expand logs",
                                tint = FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.rotate(if (expandLogs) 180f else 0f)
                            )
                        }

                        if (expandLogs) {
                            val recentEvents = remember(events) { events.take(8) }
                            recentEvents.forEach { ev ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.SurfaceContainerLowest)
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text("[${FormatUtils.formatTimeOfDay(ev.occurredAt)}]", style = FetchbirdType.LabelSm, color = FetchbirdTokens.SkyAccent, maxLines = 1)
                                            StatusBadge(ev.eventType, FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.14f))
                                        }
                                        Text(ev.domain, style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                                    }
                                    Text(ev.messageRedacted, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
