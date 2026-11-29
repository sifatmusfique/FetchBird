package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.EventLevel
import org.fetchbird.android.domain.model.TransferEventItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FilterChipGroup
import org.fetchbird.android.ui.components.FilterChipItem
import org.fetchbird.android.ui.components.MetricCard
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SearchField
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SelectionActionBar
import org.fetchbird.android.ui.components.SelectionCheckBadge
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType
import org.fetchbird.android.ui.util.DiagnosticEventFormatter

private enum class ActivitySegment(val label: String) {
    HISTORY("Download history"),
    DIAGNOSTICS("Diagnostics")
}

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

@Composable
fun ActivityHistoryScreen(
    downloads: List<DownloadItem>,
    events: List<TransferEventItem>,
    onOpenDetail: (String) -> Unit,
    onRetryItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onPurgeEvents: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    onBatchDelete: (List<String>) -> Unit = { ids -> ids.forEach(onDeleteItem) }
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var segment by remember { mutableStateOf(ActivitySegment.HISTORY) }
    var searchQuery by remember { mutableStateOf("") }
    var historyFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var pendingDeleteItem by remember { mutableStateOf<DownloadItem?>(null) }
    var showClearLogsConfirm by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    val allHistoryItems = remember(downloads) {
        downloads.filter {
            it.status == DownloadStatus.COMPLETED ||
                it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.CANCELED
        }.sortedByDescending { it.completedAt ?: it.updatedAt }
    }

    val completedAll = remember(allHistoryItems) {
        allHistoryItems.filter { it.status == DownloadStatus.COMPLETED }
    }
    val failedAll = remember(allHistoryItems) {
        allHistoryItems.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED }
    }
    val verifiedCount = remember(completedAll) {
        completedAll.count { !it.checksumComputed.isNullOrBlank() }
    }
    val totalSavedBytes = remember(completedAll) {
        completedAll.sumOf { it.totalBytes ?: it.downloadedBytes }
    }

    val filteredHistory = remember(allHistoryItems, historyFilter, searchQuery) {
        allHistoryItems
            .filter { item ->
                when (historyFilter) {
                    HistoryFilter.ALL -> true
                    HistoryFilter.COMPLETED -> item.status == DownloadStatus.COMPLETED
                    HistoryFilter.FAILED -> item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELED
                }
            }
            .filter { item ->
                if (searchQuery.isBlank()) true
                else item.displayName.contains(searchQuery, ignoreCase = true) ||
                    item.sourceUrl.contains(searchQuery, ignoreCase = true) ||
                    (item.checksumComputed?.contains(searchQuery, ignoreCase = true) == true)
            }
    }

    val groupedHistory = remember(filteredHistory) {
        val now = System.currentTimeMillis()
        val buckets = linkedMapOf<String, MutableList<DownloadItem>>()
        filteredHistory.forEach { item ->
            val ts = item.completedAt ?: item.updatedAt
            val label = DiagnosticEventFormatter.classifyDateGroup(ts, nowMs = now)
            buckets.getOrPut(label) { mutableListOf() }.add(item)
        }
        buckets.toList()
    }

    val filterChips = remember(allHistoryItems, completedAll, failedAll) {
        listOf(
            FilterChipItem(HistoryFilter.ALL, HistoryFilter.ALL.label, allHistoryItems.size),
            FilterChipItem(HistoryFilter.COMPLETED, HistoryFilter.COMPLETED.label, completedAll.size),
            FilterChipItem(HistoryFilter.FAILED, HistoryFilter.FAILED.label, failedAll.size, isAlert = true)
        )
    }

    val isSelectionMode = segment == ActivitySegment.HISTORY && selectedIds.isNotEmpty()
    val visibleHistoryIds = remember(filteredHistory) { filteredHistory.map { it.id }.toSet() }
    val allVisibleSelected = visibleHistoryIds.isNotEmpty() && visibleHistoryIds.all { it in selectedIds }

    LaunchedEffect(downloads) {
        if (selectedIds.isNotEmpty()) {
            val activeSet = downloads.mapTo(mutableSetOf()) { it.id }
            val pruned = selectedIds.intersect(activeSet)
            if (pruned != selectedIds) selectedIds = pruned
        }
    }

    LaunchedEffect(segment) {
        if (segment != ActivitySegment.HISTORY && selectedIds.isNotEmpty()) {
            selectedIds = emptySet()
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedIds = emptySet()
    }

    if (showBatchDeleteConfirm && selectedIds.isNotEmpty()) {
        val count = selectedIds.size
        ConfirmationDialog(
            title = "Delete $count item${if (count == 1) "" else "s"}?",
            message = "Remove $count selected history item${if (count == 1) "" else "s"} from FetchBird and delete any local file data?",
            confirmLabel = "Delete all",
            isDestructive = true,
            onConfirm = {
                onBatchDelete(selectedIds.toList())
                selectedIds = emptySet()
                showBatchDeleteConfirm = false
            },
            onDismiss = { showBatchDeleteConfirm = false }
        )
    }

    pendingDeleteItem?.let { item ->
        ConfirmationDialog(
            title = "Delete download?",
            message = "Remove \"${item.displayName}\" from FetchBird and delete any local file data?",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteItem(item.id)
                pendingDeleteItem = null
            },
            onDismiss = { pendingDeleteItem = null }
        )
    }

    if (showClearLogsConfirm) {
        ConfirmationDialog(
            title = "Clear diagnostic logs?",
            message = "Remove all ${events.size} locally recorded diagnostic events? This does not affect your downloaded files.",
            confirmLabel = "Clear logs",
            isDestructive = true,
            onConfirm = {
                onPurgeEvents()
                showClearLogsConfirm = false
            },
            onDismiss = { showClearLogsConfirm = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Background)
    ) {
        SelectionActionBar(
            visible = isSelectionMode,
            selectedCount = selectedIds.size,
            allSelected = allVisibleSelected,
            onClearSelection = { selectedIds = emptySet() },
            onToggleSelectAll = {
                selectedIds = if (allVisibleSelected) selectedIds - visibleHistoryIds else selectedIds + visibleHistoryIds
            },
            onDeleteSelected = { showBatchDeleteConfirm = true }
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(FetchbirdTokens.Background),
            contentPadding = PaddingValues(
                start = FetchBirdSpacing.ScreenHorizontal,
                end = FetchBirdSpacing.ScreenHorizontal,
                top = FetchBirdSpacing.Sm,
                bottom = 104.dp
            ),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {
        // Segmented Switcher: Download history | Diagnostics
        item(key = "activity_segment", contentType = "segment") {
            Surface(
                color = FetchbirdTokens.SurfaceContainer,
                shape = FetchBirdShapes.Input,
                border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(FetchBirdSpacing.Xs),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                ) {
                    ActivitySegment.entries.forEach { tab ->
                        val selected = tab == segment
                        Surface(
                            color = if (selected) FetchbirdTokens.Surface else FetchbirdTokens.SurfaceContainer,
                            shape = FetchBirdShapes.Chip,
                            border = if (selected) BorderStroke(1.dp, FetchbirdTokens.OutlineVariant) else null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(FetchBirdShapes.Chip)
                                .clickable(role = Role.Tab) { segment = tab }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Sm),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tab.label,
                                    style = FetchbirdType.NavLabel,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) FetchbirdTokens.OnSurface else FetchbirdTokens.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (segment == ActivitySegment.HISTORY) {
            // Honest Summary Card
            item(key = "history_summary", contentType = "summary") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = FetchBirdSpacing.Sm)
                            ) {
                                Text(
                                    text = "Total downloaded",
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                                Text(
                                    text = FormatUtils.formatBytes(totalSavedBytes),
                                    style = FetchbirdType.LargeTitle,
                                    color = FetchbirdTokens.OnSurface
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(FetchBirdShapes.Badge)
                                    .background(
                                        if (verifiedCount > 0) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f)
                                        else FetchbirdTokens.SurfaceContainer
                                    )
                                    .padding(horizontal = FetchBirdSpacing.Sm, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = if (verifiedCount > 0) Icons.Outlined.VerifiedUser else Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = if (verifiedCount > 0) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (verifiedCount == 0) "No files verified yet" else "$verifiedCount verified",
                                    style = FetchbirdType.Supporting,
                                    fontWeight = FontWeight.Medium,
                                    color = if (verifiedCount > 0) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
                            MetricCard(
                                label = "Completed",
                                value = "${completedAll.size}",
                                valueColor = FetchbirdTokens.OnSurface,
                                modifier = Modifier.weight(1f)
                            )
                            MetricCard(
                                label = "Failed",
                                value = "${failedAll.size}",
                                valueColor = if (failedAll.isNotEmpty()) FetchbirdTokens.Error else FetchbirdTokens.OnSurface,
                                modifier = Modifier.weight(1f)
                            )
                            MetricCard(
                                label = "Verified",
                                value = "$verifiedCount",
                                valueColor = if (verifiedCount > 0) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item(key = "history_search", contentType = "search") {
                SearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search download history"
                )
            }

            item(key = "history_filters", contentType = "chips") {
                FilterChipGroup(
                    items = filterChips,
                    selected = historyFilter,
                    onSelect = { historyFilter = it }
                )
            }

            if (groupedHistory.isEmpty()) {
                item(key = "history_empty", contentType = "empty") {
                    if (allHistoryItems.isEmpty()) {
                        EmptyState(
                            title = "No download history yet",
                            description = "Finished, failed, and canceled downloads will appear here once transfers run.",
                            icon = Icons.Outlined.FolderOpen
                        )
                    } else {
                        EmptyState(
                            title = "No matching history",
                            description = "No completed or failed downloads match your current search or filter.",
                            icon = Icons.Outlined.Search,
                            primaryActionLabel = "Clear filters",
                            onPrimaryAction = {
                                searchQuery = ""
                                historyFilter = HistoryFilter.ALL
                            }
                        )
                    }
                }
            } else {
                groupedHistory.forEach { (dateLabel, groupItems) ->
                    item(key = "hdr_$dateLabel", contentType = "section_header") {
                        SectionHeader(title = dateLabel)
                    }
                    items(groupItems, key = { "hist_${it.id}" }, contentType = { "history_item" }) { item ->
                        val isSelected = item.id in selectedIds
                        val toggleSelection = {
                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                        }
                        if (item.status == DownloadStatus.COMPLETED) {
                            CompletedHistoryCard(
                                item = item,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onOpenDetail = {
                                    if (isSelectionMode) toggleSelection() else onOpenDetail(item.id)
                                },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    toggleSelection()
                                },
                                onOpenFile = {
                                    item.finalFileUri?.let { uriStr ->
                                        runCatching {
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(Uri.parse(uriStr), item.contentType ?: "*/*")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(intent)
                                        }.onFailure {
                                            Toast.makeText(context, "No viewer app found for this file type", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onShareFile = {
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
                                onCopyChecksum = { hash ->
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", hash))
                                    Toast.makeText(context, "SHA-256 copied", Toast.LENGTH_SHORT).show()
                                },
                                onRequestDelete = { pendingDeleteItem = item }
                            )
                        } else {
                            FailedHistoryCard(
                                item = item,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onOpenDetail = {
                                    if (isSelectionMode) toggleSelection() else onOpenDetail(item.id)
                                },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    toggleSelection()
                                },
                                onRetry = { onRetryItem(item.id) },
                                onRequestDelete = { pendingDeleteItem = item }
                            )
                        }
                    }
                }
            }
        } else {
            // Diagnostics Segment
            item(key = "diag_header", contentType = "diag_header") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = FetchBirdSpacing.Sm)
                            ) {
                                Text(
                                    text = "Diagnostic logs",
                                    style = FetchbirdType.SectionHeading,
                                    color = FetchbirdTokens.OnSurface
                                )
                                Text(
                                    text = if (events.isEmpty()) "No local engine events recorded yet"
                                    else "${events.size} events stored locally on device",
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                            StatusIndicator(
                                text = "Local only",
                                textColor = FetchbirdTokens.Primary,
                                containerColor = FetchbirdTokens.PrimaryContainer
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
                            PrimaryButton(
                                text = "Full viewer & export",
                                onClick = onOpenDiagnostics,
                                icon = Icons.Outlined.Terminal,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { showClearLogsConfirm = true },
                                enabled = events.isNotEmpty(),
                                shape = FetchBirdShapes.Button,
                                border = BorderStroke(
                                    1.dp,
                                    if (events.isNotEmpty()) FetchbirdTokens.OutlineVariant
                                    else FetchbirdTokens.OutlineVariant.copy(alpha = 0.4f)
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = FetchbirdTokens.Error,
                                    disabledContentColor = FetchbirdTokens.Outline
                                ),
                                modifier = Modifier.heightIn(min = FetchBirdDimensions.ButtonHeight)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteSweep,
                                    contentDescription = "Clear diagnostic logs",
                                    modifier = Modifier.size(FetchBirdIconSizes.Sm)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear", style = FetchbirdType.ButtonLabel)
                            }
                        }
                    }
                }
            }

            if (events.isEmpty()) {
                item(key = "diag_empty", contentType = "empty") {
                    EmptyState(
                        title = "No diagnostic events",
                        description = "Download engine activity, connection checks, and transfer errors will be logged here for troubleshooting.",
                        icon = Icons.Outlined.Terminal
                    )
                }
            } else {
                item(key = "diag_recent_hdr", contentType = "header") {
                    SectionHeader(
                        title = "Recent events",
                        supportingText = "Tap an entry to inspect technical details"
                    )
                }
                items(events.take(25), key = { "ev_${it.id}" }, contentType = { "diag_event" }) { ev ->
                    DiagnosticEventRowCard(event = ev)
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedHistoryCard(
    item: DownloadItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onOpenDetail: () -> Unit,
    onLongClick: () -> Unit,
    onOpenFile: () -> Unit,
    onShareFile: () -> Unit,
    onCopyChecksum: (String) -> Unit,
    onRequestDelete: () -> Unit
) {
    FetchBirdCard(
        containerColor = if (isSelected) FetchbirdTokens.PrimaryContainer.copy(alpha = 0.28f) else FetchbirdTokens.Surface,
        borderColor = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f),
        contentPadding = PaddingValues(FetchBirdSpacing.Lg),
        modifier = Modifier
            .clip(FetchBirdShapes.Card)
            .combinedClickable(onClick = onOpenDetail, onLongClick = onLongClick)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelectionMode) {
                        SelectionCheckBadge(selected = isSelected)
                        Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.displayName,
                            style = FetchbirdType.ItemTitle,
                            color = FetchbirdTokens.OnSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${FormatUtils.formatBytes(item.totalBytes ?: item.downloadedBytes)} · ${FormatUtils.formatShortTime(item.completedAt ?: item.updatedAt)}",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }

                val hasChecksum = !item.checksumComputed.isNullOrBlank()
                StatusIndicator(
                    text = if (hasChecksum) "Verified" else "Completed",
                    textColor = FetchbirdTokens.StatusSuccess,
                    containerColor = FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f),
                    icon = Icons.Outlined.CheckCircle
                )
            }

            if (!item.checksumComputed.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(FetchBirdShapes.Chip)
                        .background(FetchbirdTokens.SurfaceContainer)
                        .padding(start = FetchBirdSpacing.Sm, end = FetchBirdSpacing.Xs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = FetchbirdTokens.StatusSuccess,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SHA-256 ${item.checksumComputed}",
                            style = FetchbirdType.MonoLog,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onCopyChecksum(item.checksumComputed) },
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy SHA-256 checksum",
                            tint = FetchbirdTokens.Primary,
                            modifier = Modifier.size(FetchBirdIconSizes.Sm)
                        )
                    }
                }
            }

            if (!isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onRequestDelete,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        SecondaryButton(
                            text = "Share",
                            onClick = onShareFile,
                            enabled = item.finalFileUri != null,
                            icon = Icons.Outlined.Share
                        )
                        PrimaryButton(
                            text = "Open",
                            onClick = onOpenFile,
                            enabled = item.finalFileUri != null,
                            icon = Icons.AutoMirrored.Outlined.Launch
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FailedHistoryCard(
    item: DownloadItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onOpenDetail: () -> Unit,
    onLongClick: () -> Unit,
    onRetry: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val isCanceled = item.status == DownloadStatus.CANCELED
    FetchBirdCard(
        containerColor = if (isSelected) FetchbirdTokens.PrimaryContainer.copy(alpha = 0.28f) else FetchbirdTokens.Surface,
        borderColor = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f),
        contentPadding = PaddingValues(FetchBirdSpacing.Lg),
        modifier = Modifier
            .clip(FetchBirdShapes.Card)
            .combinedClickable(onClick = onOpenDetail, onLongClick = onLongClick)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    if (isSelectionMode) {
                        SelectionCheckBadge(selected = isSelected)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = if (isCanceled) FetchbirdTokens.OnSurfaceVariant else FetchbirdTokens.Error,
                            modifier = Modifier.size(FetchBirdIconSizes.Md)
                        )
                    }
                    Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                    Text(
                        text = item.displayName,
                        style = FetchbirdType.ItemTitle,
                        color = FetchbirdTokens.OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusIndicator(
                    text = if (isCanceled) "Canceled" else "Failed",
                    textColor = if (isCanceled) FetchbirdTokens.OnSurfaceVariant else FetchbirdTokens.OnErrorContainer,
                    containerColor = if (isCanceled) FetchbirdTokens.SurfaceContainer else FetchbirdTokens.ErrorContainer
                )
            }

            Text(
                text = item.errorMessage?.takeIf { it.isNotBlank() }
                    ?: if (isCanceled) "Canceled before completion." else "Download was interrupted. You can retry from saved progress.",
                style = FetchbirdType.Supporting,
                color = FetchbirdTokens.OnSurfaceVariant
            )

            if (!isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                ) {
                    PrimaryButton(
                        text = "Retry",
                        onClick = onRetry,
                        icon = Icons.Outlined.Refresh,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryButton(
                        text = "Delete",
                        onClick = onRequestDelete,
                        icon = Icons.Outlined.DeleteOutline,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticEventRowCard(event: TransferEventItem) {
    var expanded by remember(event.id) { mutableStateOf(false) }
    val (lvlLabel, lvlFg, lvlBg) = when (event.level) {
        EventLevel.ERROR -> Triple("Error", FetchbirdTokens.OnErrorContainer, FetchbirdTokens.ErrorContainer)
        EventLevel.WARN -> Triple("Warning", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.14f))
        EventLevel.INFO -> Triple("Info", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
        EventLevel.DEBUG -> Triple("Debug", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    }

    FetchBirdCard(
        contentPadding = PaddingValues(FetchBirdSpacing.Lg),
        modifier = Modifier.clickable(role = Role.Button) { expanded = !expanded }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    StatusIndicator(text = lvlLabel, textColor = lvlFg, containerColor = lvlBg)
                    Text(
                        text = DiagnosticEventFormatter.formatDomain(event.domain),
                        style = FetchbirdType.Supporting,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = FormatUtils.formatShortTime(event.occurredAt),
                        style = FetchbirdType.MonoMetricSm,
                        color = FetchbirdTokens.OnSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details",
                        tint = FetchbirdTokens.OnSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = DiagnosticEventFormatter.formatEventTitle(event.eventType),
                style = FetchbirdType.ItemTitle,
                color = FetchbirdTokens.OnSurface
            )

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = FetchBirdSpacing.Xs)
                        .clip(FetchBirdShapes.Chip)
                        .background(FetchbirdTokens.SurfaceContainer)
                        .padding(FetchBirdSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${event.eventType} · ${FormatUtils.formatTimeOfDay(event.occurredAt)}",
                        style = FetchbirdType.MonoLog,
                        color = FetchbirdTokens.Primary
                    )
                    Text(
                        text = event.messageRedacted,
                        style = FetchbirdType.MonoLog,
                        color = FetchbirdTokens.OnSurface
                    )
                }
            }
        }
    }
}
