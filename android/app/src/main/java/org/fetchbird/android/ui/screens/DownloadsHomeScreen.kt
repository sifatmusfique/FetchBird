package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.R
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.TransferResumePlanner
import org.fetchbird.android.network.NetworkStatus
import org.fetchbird.android.storage.ArchiveInspector
import org.fetchbird.android.ui.components.ArchiveInspectorDialog
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FilterChipGroup
import org.fetchbird.android.ui.components.FilterChipItem
import org.fetchbird.android.ui.components.RefreshLinkDialog
import org.fetchbird.android.ui.components.SearchField
import org.fetchbird.android.ui.components.SelectionActionBar
import org.fetchbird.android.ui.components.SelectionCheckBadge
import org.fetchbird.android.ui.components.SpeedSparklineCanvas
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType
import org.fetchbird.android.ui.util.FileIntentHelper
import java.util.Locale

enum class HomeFilter(@StringRes val labelRes: Int) {
    ALL(R.string.filter_all),
    ACTIVE(R.string.filter_active),
    QUEUED(R.string.filter_queued),
    COMPLETED(R.string.filter_completed),
    FAILED(R.string.filter_failed)
}

private enum class HomeSortOrder(@StringRes val labelRes: Int) {
    NEWEST(R.string.sort_newest),
    NAME(R.string.sort_name),
    SIZE(R.string.sort_size),
    SPEED(R.string.sort_speed)
}

private data class HomeOverviewStats(
    val aggregateSpeed: Long,
    val activeConnections: Int,
    val counts: Map<HomeFilter, Int>
)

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
    onRedownload: (String) -> Unit = {},
    onRefreshLink: (String, String) -> Unit = { _, _ -> },
    safTreeUri: String? = null,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAddClick: () -> Unit,
    onBatchImportClick: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    onBatchDelete: (List<String>) -> Unit = { ids -> ids.forEach(onDelete) },
    onCancelAll: () -> Unit = {},
    onClearHistory: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var sortOrder by remember { mutableStateOf(HomeSortOrder.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var pendingDeleteItem by remember { mutableStateOf<DownloadItem?>(null) }
    var pendingRefreshItem by remember { mutableStateOf<DownloadItem?>(null) }
    var pendingInspectItem by remember { mutableStateOf<DownloadItem?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showCancelAllConfirm by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    val overviewStats = remember(downloads) {
        var activeCount = 0
        var queuedCount = 0
        var completedCount = 0
        var failedCount = 0
        var speedSum = 0L
        var connSum = 0
        for (item in downloads) {
            when (item.status) {
                DownloadStatus.RUNNING,
                DownloadStatus.PROBING,
                DownloadStatus.VERIFYING,
                DownloadStatus.COMMITTING -> {
                    activeCount++
                    speedSum += item.speedBytesPerSec
                    if (item.status == DownloadStatus.RUNNING) {
                        connSum += item.workerCount
                    }
                }
                DownloadStatus.QUEUED,
                DownloadStatus.PAUSED -> queuedCount++
                DownloadStatus.COMPLETED -> completedCount++
                DownloadStatus.FAILED,
                DownloadStatus.CANCELED,
                DownloadStatus.CONFLICT,
                DownloadStatus.RETRY_WAIT -> failedCount++
                else -> Unit
            }
        }
        HomeOverviewStats(
            aggregateSpeed = speedSum,
            activeConnections = connSum,
            counts = mapOf(
                HomeFilter.ALL to downloads.size,
                HomeFilter.ACTIVE to activeCount,
                HomeFilter.QUEUED to queuedCount,
                HomeFilter.COMPLETED to completedCount,
                HomeFilter.FAILED to failedCount
            )
        )
    }
    val counts = overviewStats.counts

    val filtered = remember(downloads, selectedFilter, searchQuery, sortOrder) {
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
            .let { list ->
                when (sortOrder) {
                    HomeSortOrder.NEWEST -> list.sortedByDescending { it.createdAt }
                    HomeSortOrder.NAME -> list.sortedBy { it.displayName.lowercase(Locale.ROOT) }
                    HomeSortOrder.SIZE -> list.sortedByDescending { it.totalBytes ?: it.downloadedBytes }
                    HomeSortOrder.SPEED -> list.sortedByDescending { it.speedBytesPerSec }
                }
            }
    }

    val filterLabels = HomeFilter.entries.associateWith { stringResource(it.labelRes) }
    val filterChips = remember(counts, filterLabels) {
        HomeFilter.entries.map { filter ->
            FilterChipItem(
                value = filter,
                label = filterLabels[filter] ?: filter.name,
                count = counts[filter] ?: 0,
                isAlert = filter == HomeFilter.FAILED
            )
        }
    }

    val isSelectionMode = selectedIds.isNotEmpty()
    val visibleIds = remember(filtered) { filtered.map { it.id }.toSet() }
    val allVisibleSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedIds }
    val cancelableCount = remember(downloads) {
        downloads.count { TransferResumePlanner.isCancelableStatus(it.status) }
    }
    val historyCount = remember(downloads) {
        downloads.count { TransferResumePlanner.isClearableHistoryStatus(it.status) }
    }

    LaunchedEffect(downloads) {
        if (selectedIds.isNotEmpty()) {
            val activeSet = downloads.mapTo(mutableSetOf()) { it.id }
            val pruned = selectedIds.intersect(activeSet)
            if (pruned != selectedIds) selectedIds = pruned
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedIds = emptySet()
    }

    if (showBatchDeleteConfirm && selectedIds.isNotEmpty()) {
        val count = selectedIds.size
        ConfirmationDialog(
            title = if (count == 1) {
                stringResource(R.string.dialog_delete_many_title, count)
            } else {
                stringResource(R.string.dialog_delete_many_title_plural, count)
            },
            message = if (count == 1) {
                stringResource(R.string.dialog_delete_many_msg_single, count)
            } else {
                stringResource(R.string.dialog_delete_many_msg_plural, count)
            },
            confirmLabel = stringResource(R.string.action_delete_all),
            isDestructive = true,
            onConfirm = {
                onBatchDelete(selectedIds.toList())
                selectedIds = emptySet()
                showBatchDeleteConfirm = false
            },
            onDismiss = { showBatchDeleteConfirm = false }
        )
    }

    if (showCancelAllConfirm && cancelableCount > 0) {
        ConfirmationDialog(
            title = stringResource(R.string.dialog_cancel_all_title),
            message = stringResource(R.string.dialog_cancel_all_msg, cancelableCount),
            confirmLabel = stringResource(R.string.action_cancel_all),
            isDestructive = true,
            onConfirm = {
                onCancelAll()
                showCancelAllConfirm = false
            },
            onDismiss = { showCancelAllConfirm = false }
        )
    }

    if (showClearHistoryConfirm && historyCount > 0) {
        ConfirmationDialog(
            title = stringResource(R.string.dialog_clear_history_title),
            message = stringResource(R.string.dialog_clear_history_msg, historyCount),
            confirmLabel = stringResource(R.string.action_clear_history),
            isDestructive = true,
            onConfirm = {
                onClearHistory()
                showClearHistoryConfirm = false
            },
            onDismiss = { showClearHistoryConfirm = false }
        )
    }

    pendingDeleteItem?.let { item ->
        ConfirmationDialog(
            title = stringResource(R.string.dialog_delete_one_title),
            message = stringResource(R.string.dialog_delete_one_msg, item.displayName),
            confirmLabel = stringResource(R.string.action_delete),
            isDestructive = true,
            onConfirm = {
                onDelete(item.id)
                pendingDeleteItem = null
            },
            onDismiss = { pendingDeleteItem = null }
        )
    }

    pendingRefreshItem?.let { item ->
        RefreshLinkDialog(
            item = item,
            onDismiss = { pendingRefreshItem = null },
            onSubmitNewUrl = { freshUrl -> onRefreshLink(item.id, freshUrl) }
        )
    }

    pendingInspectItem?.let { item ->
        ArchiveInspectorDialog(
            item = item,
            safTreeUri = safTreeUri,
            onDismiss = { pendingInspectItem = null }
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
                selectedIds = if (allVisibleSelected) selectedIds - visibleIds else selectedIds + visibleIds
            },
            onDeleteSelected = { showBatchDeleteConfirm = true }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = FetchBirdSpacing.ScreenHorizontal,
                    end = FetchBirdSpacing.ScreenHorizontal,
                    top = FetchBirdSpacing.Sm,
                    bottom = FetchBirdSpacing.Md
                ),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {
            // Real Transfer Overview Card (isolated so speed ticks don't recompose filters or list)
            TransferOverviewCard(
                networkStatus = networkStatus,
                activeConnections = overviewStats.activeConnections,
                aggregateSpeed = overviewStats.aggregateSpeed,
                speedHistory = speedHistory,
                peakSpeedBps = peakSpeedBps,
                hasDownloads = downloads.isNotEmpty()
            )

            // Search and Sort Bar
            val sortLabel = stringResource(sortOrder.labelRes)
            SearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = stringResource(R.string.search_downloads_hint),
                trailingAction = {
                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapVert,
                                contentDescription = stringResource(R.string.cd_sort_downloads, sortLabel),
                                tint = if (sortOrder != HomeSortOrder.NEWEST) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.size(FetchBirdIconSizes.Md)
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            containerColor = FetchbirdTokens.Surface
                        ) {
                            HomeSortOrder.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(option.labelRes),
                                            style = FetchbirdType.Body,
                                            color = if (option == sortOrder) FetchbirdTokens.Primary else FetchbirdTokens.OnSurface
                                        )
                                    },
                                    trailingIcon = if (option == sortOrder) {
                                        {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = FetchbirdTokens.Primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        sortOrder = option
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            )

            // Filter Chips
            FilterChipGroup(
                items = filterChips,
                selected = selectedFilter,
                onSelect = { selectedFilter = it }
            )

            // Bulk Actions Row
            if (downloads.isNotEmpty() && !isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                ) {
                    OutlinedButton(
                        onClick = { showCancelAllConfirm = true },
                        enabled = cancelableCount > 0,
                        shape = FetchBirdShapes.Button,
                        border = BorderStroke(
                            1.dp,
                            if (cancelableCount > 0) {
                                FetchbirdTokens.StatusError.copy(alpha = 0.55f)
                            } else {
                                FetchbirdTokens.OutlineVariant.copy(alpha = 0.45f)
                            }
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = FetchbirdTokens.StatusError,
                            disabledContentColor = FetchbirdTokens.Outline
                        ),
                        contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Md, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (cancelableCount > 0) {
                                stringResource(R.string.action_cancel_all_count, cancelableCount)
                            } else {
                                stringResource(R.string.action_cancel_all)
                            },
                            style = FetchbirdType.Supporting,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = { showClearHistoryConfirm = true },
                        enabled = historyCount > 0,
                        shape = FetchBirdShapes.Button,
                        border = BorderStroke(
                            1.dp,
                            if (historyCount > 0) {
                                FetchbirdTokens.OutlineVariant
                            } else {
                                FetchbirdTokens.OutlineVariant.copy(alpha = 0.45f)
                            }
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = FetchbirdTokens.OnSurfaceVariant,
                            disabledContentColor = FetchbirdTokens.Outline
                        ),
                        contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Md, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (historyCount > 0) {
                                stringResource(R.string.action_clear_history_count, historyCount)
                            } else {
                                stringResource(R.string.action_clear_history)
                            },
                            style = FetchbirdType.Supporting,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(FetchbirdTokens.Background),
            contentPadding = PaddingValues(
                start = FetchBirdSpacing.ScreenHorizontal,
                end = FetchBirdSpacing.ScreenHorizontal,
                top = 0.dp,
                bottom = if (filtered.isNotEmpty()) 96.dp else FetchBirdSpacing.Md
            ),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {

        // Clipboard Link Banner
        if (!clipboardUrl.isNullOrBlank()) {
            item(key = "clipboard_banner", contentType = "clipboard") {
                FetchBirdCard(
                    containerColor = FetchbirdTokens.Surface,
                    contentPadding = PaddingValues(FetchBirdSpacing.Md)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(FetchBirdShapes.Chip)
                                    .background(FetchbirdTokens.PrimaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = null,
                                    tint = FetchbirdTokens.OnPrimaryContainer,
                                    modifier = Modifier.size(FetchBirdIconSizes.Sm)
                                )
                            }
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.clipboard_link_detected),
                                    style = FetchbirdType.Supporting,
                                    fontWeight = FontWeight.Medium,
                                    color = FetchbirdTokens.Primary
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
                            shape = FetchBirdShapes.Button,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FetchbirdTokens.Primary,
                                contentColor = FetchbirdTokens.OnPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Md, vertical = 8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Text(stringResource(R.string.action_download), style = FetchbirdType.ButtonLabel)
                        }
                    }
                }
            }
        }

        // Empty States or Transfer Cards
        if (filtered.isEmpty()) {
            item(key = "empty_state", contentType = "empty") {
                if (downloads.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.empty_downloads_title),
                        description = stringResource(R.string.empty_downloads_desc),
                        icon = Icons.Outlined.FolderOpen,
                        primaryActionLabel = stringResource(R.string.action_add_download),
                        onPrimaryAction = onAddClick,
                        secondaryActionLabel = stringResource(R.string.action_batch_import),
                        onSecondaryAction = onBatchImportClick
                    )
                } else {
                    EmptyState(
                        title = stringResource(R.string.empty_downloads_match_title),
                        description = stringResource(R.string.empty_downloads_match_desc),
                        icon = Icons.Outlined.Search,
                        primaryActionLabel = stringResource(R.string.action_clear_filters),
                        onPrimaryAction = {
                            searchQuery = ""
                            selectedFilter = HomeFilter.ALL
                        }
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "download_card" }) { item ->
                val isSelected = item.id in selectedIds
                val itemModifier = Modifier.animateItem(
                    fadeInSpec = tween(durationMillis = 160),
                    fadeOutSpec = tween(durationMillis = 140),
                    placementSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                DownloadTransferCard(
                    modifier = itemModifier,
                    item = item,
                    isSelectionMode = isSelectionMode,
                    isSelected = isSelected,
                    onClick = remember(item.id, item.status, isSelectionMode, isSelected) {
                        {
                            if (isSelectionMode) {
                                selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                            } else if (item.status == DownloadStatus.CONFLICT) {
                                onOpenConflict(item.id)
                            } else {
                                onOpenDetail(item.id)
                            }
                        }
                    },
                    onLongClick = remember(item.id, isSelected) {
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                        }
                    },
                    onPause = remember(item.id) { { onPause(item.id) } },
                    onResume = remember(item.id) { { onResume(item.id) } },
                    onRedownload = remember(item.id) { { onRedownload(item.id) } },
                    onOpenFile = remember(item.id, item.finalFileUri, item.displayName, item.contentType) {
                        {
                            FileIntentHelper.openDownloadedFile(context, item.finalFileUri, item.displayName, item.contentType)
                        }
                    },
                    onShareFile = remember(item.id, item.finalFileUri, item.displayName, item.contentType) {
                        {
                            FileIntentHelper.shareDownloadedFile(context, item.finalFileUri, item.displayName, item.contentType)
                        }
                    },
                    onRequestInspectArchive = remember(item) { { pendingInspectItem = item } },
                    onRequestRefreshLink = remember(item) { { pendingRefreshItem = item } },
                    onCancel = remember(item.id) { { onCancel(item.id) } },
                    onCopyLink = remember(item.id, item.sourceUrl, context) {
                        {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Download URL", item.sourceUrl))
                            Toast.makeText(context, context.getString(R.string.toast_link_copied), Toast.LENGTH_SHORT).show()
                        }
                    },
                    onRequestDelete = remember(item) { { pendingDeleteItem = item } }
                )
            }
        }
    }
    }
}

@Composable
private fun TransferOverviewCard(
    networkStatus: NetworkStatus,
    activeConnections: Int,
    aggregateSpeed: Long,
    speedHistory: List<Long>,
    peakSpeedBps: Long,
    hasDownloads: Boolean
) {
    FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    val netIcon = when {
                        !networkStatus.isConnected -> Icons.Outlined.WifiOff
                        networkStatus.isWifi -> Icons.Outlined.Wifi
                        else -> Icons.Outlined.SignalCellularAlt
                    }
                    Icon(
                        imageVector = netIcon,
                        contentDescription = null,
                        tint = if (networkStatus.isConnected) FetchbirdTokens.Primary else FetchbirdTokens.StatusWarning,
                        modifier = Modifier.size(FetchBirdIconSizes.Sm)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = networkStatus.displayLabel,
                        style = FetchbirdType.Supporting,
                        fontWeight = FontWeight.Medium,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(FetchBirdShapes.Badge)
                        .background(
                            if (activeConnections > 0) FetchbirdTokens.PrimaryContainer
                            else FetchbirdTokens.SurfaceContainer
                        )
                        .padding(horizontal = FetchBirdSpacing.Sm, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (activeConnections > 0) FetchbirdTokens.Primary
                                else FetchbirdTokens.Outline
                            )
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (activeConnections == 1) {
                            stringResource(R.string.overview_active_conn_single)
                        } else {
                            stringResource(R.string.overview_active_conn_plural, activeConnections)
                        },
                        style = FetchbirdType.Supporting,
                        fontWeight = FontWeight.Medium,
                        color = if (activeConnections > 0) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(FetchBirdSpacing.Md))

            val (speedNum, speedUnit) = FormatUtils.formatSpeedNumber(aggregateSpeed)
            val hasRealSpeedSamples = remember(speedHistory) { speedHistory.any { it > 0L } }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Md)
                ) {
                    Text(
                        text = stringResource(R.string.overview_download_speed),
                        style = FetchbirdType.Supporting,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = speedNum,
                            style = FetchbirdType.MonoMetricLg,
                            color = if (aggregateSpeed > 0L) FetchbirdTokens.Primary else FetchbirdTokens.OnSurface
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = speedUnit,
                            style = FetchbirdType.MonoMetricSm,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    if (hasRealSpeedSamples) {
                        SpeedSparklineCanvas(
                            samples = speedHistory,
                            modifier = Modifier
                                .width(104.dp)
                                .height(32.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    if (peakSpeedBps > 0L) {
                        Text(
                            text = stringResource(R.string.overview_peak_speed, FormatUtils.formatSpeed(peakSpeedBps)),
                            style = FetchbirdType.MonoMetricSm,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1
                        )
                    } else {
                        Text(
                            text = stringResource(if (hasDownloads) R.string.overview_idle else R.string.overview_ready),
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTransferCard(
    item: DownloadItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRedownload: () -> Unit,
    onOpenFile: () -> Unit,
    onShareFile: () -> Unit,
    onRequestInspectArchive: () -> Unit,
    onRequestRefreshLink: () -> Unit,
    onCancel: () -> Unit,
    onCopyLink: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showOverflow by remember(item.id) { mutableStateOf(false) }

    val fileIcon = remember(item.displayName, item.contentType) { resolveFileIcon(item) }
    val statusSpec = resolveStatusSpec(item.status)
    val isActive = item.status == DownloadStatus.RUNNING ||
        item.status == DownloadStatus.PROBING ||
        item.status == DownloadStatus.VERIFYING ||
        item.status == DownloadStatus.COMMITTING
    val hostLabel = remember(item.sourceUrl) { FormatUtils.extractHost(item.sourceUrl) }
    val sizeLabel = remember(item.status, item.downloadedBytes, item.totalBytes) {
        if (item.status == DownloadStatus.COMPLETED) {
            FormatUtils.formatBytes(item.totalBytes ?: item.downloadedBytes)
        } else if (item.totalBytes != null && item.totalBytes > 0L) {
            "${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)}"
        } else {
            FormatUtils.formatBytes(item.downloadedBytes)
        }
    }

    FetchBirdCard(
        modifier = modifier,
        containerColor = if (isSelected) FetchbirdTokens.PrimaryContainer.copy(alpha = 0.28f) else FetchbirdTokens.Surface,
        borderColor = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f),
        contentPadding = PaddingValues(FetchBirdSpacing.Lg),
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(FetchBirdShapes.Chip)
                            .background(FetchbirdTokens.SurfaceContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelectionMode) {
                            SelectionCheckBadge(selected = isSelected)
                        } else {
                            Icon(
                                imageVector = fileIcon,
                                contentDescription = null,
                                tint = if (isActive) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.size(FetchBirdIconSizes.Md)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
                    Text(
                        text = item.displayName,
                        style = FetchbirdType.ItemTitle,
                        color = FetchbirdTokens.OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Trailing contextual primary action + overflow
                if (!isSelectionMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                    when (item.status) {
                        DownloadStatus.RUNNING, DownloadStatus.PROBING -> {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Pause,
                                    contentDescription = stringResource(R.string.cd_pause_download),
                                    tint = FetchbirdTokens.Primary
                                )
                            }
                        }
                        DownloadStatus.PAUSED, DownloadStatus.QUEUED -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = stringResource(R.string.cd_resume_download),
                                    tint = FetchbirdTokens.Primary
                                )
                            }
                        }
                        DownloadStatus.FAILED, DownloadStatus.RETRY_WAIT -> {
                            IconButton(
                                onClick = onResume,
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(R.string.cd_retry_download),
                                    tint = FetchbirdTokens.Primary
                                )
                            }
                        }
                        DownloadStatus.COMPLETED -> {
                            if (!item.finalFileUri.isNullOrBlank()) {
                                IconButton(
                                    onClick = onOpenFile,
                                    modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = stringResource(R.string.cd_open_file),
                                        tint = FetchbirdTokens.Primary
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflow = true },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_actions_for, item.displayName),
                                tint = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflow,
                            onDismissRequest = { showOverflow = false },
                            containerColor = FetchbirdTokens.Surface
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_details), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Info, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant)
                                },
                                onClick = {
                                    showOverflow = false
                                    onClick()
                                }
                            )
                            if (item.status == DownloadStatus.COMPLETED && !item.finalFileUri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_open), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = FetchbirdTokens.Primary)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        onOpenFile()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_share), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Share, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        onShareFile()
                                    }
                                )
                                if (ArchiveInspector.isInspectableArchive(item.displayName)) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_inspect_archive), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.FolderZip, contentDescription = null, tint = FetchbirdTokens.Primary)
                                        },
                                        onClick = {
                                            showOverflow = false
                                            onRequestInspectArchive()
                                        }
                                    )
                                }
                            }
                            if (item.status == DownloadStatus.PAUSED ||
                                item.status == DownloadStatus.FAILED ||
                                item.status == DownloadStatus.RETRY_WAIT ||
                                item.status == DownloadStatus.CANCELED
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_refresh_link), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Link, contentDescription = null, tint = FetchbirdTokens.Primary)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        onRequestRefreshLink()
                                    }
                                )
                            }
                            if (item.status == DownloadStatus.COMPLETED || item.status == DownloadStatus.CANCELED) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_redownload), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = FetchbirdTokens.Primary)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        onRedownload()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_copy_link), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant)
                                },
                                onClick = {
                                    showOverflow = false
                                    onCopyLink()
                                }
                            )
                            if (isActive || item.status == DownloadStatus.QUEUED || item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.RETRY_WAIT) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_cancel), style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Close, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        onCancel()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_delete), style = FetchbirdType.Body, color = FetchbirdTokens.Error) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = FetchbirdTokens.Error)
                                },
                                onClick = {
                                    showOverflow = false
                                    onRequestDelete()
                                }
                            )
                        }
                    }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatusIndicator(
                    text = statusSpec.label,
                    textColor = statusSpec.fg,
                    containerColor = statusSpec.bg
                )
                Text(
                    text = sizeLabel,
                    style = FetchbirdType.MonoMetricSm,
                    color = FetchbirdTokens.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Progress bar & live metrics for non-completed or in-progress transfers
            val hasKnownTotal = item.totalBytes != null && item.totalBytes > 0L
            if (item.status != DownloadStatus.COMPLETED && item.status != DownloadStatus.CANCELED) {
                if (item.status == DownloadStatus.RUNNING && !hasKnownTotal) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = FetchbirdTokens.Primary,
                        trackColor = FetchbirdTokens.SurfaceContainer
                    )
                } else {
                    val animatedProgress by animateFloatAsState(
                        targetValue = item.progressFraction.coerceIn(0f, 1f),
                        animationSpec = tween(durationMillis = 360, easing = LinearOutSlowInEasing),
                        label = "dl_progress_${item.id}"
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = when (item.status) {
                            DownloadStatus.FAILED, DownloadStatus.CONFLICT, DownloadStatus.RETRY_WAIT -> FetchbirdTokens.StatusWarning
                            DownloadStatus.PAUSED, DownloadStatus.QUEUED -> FetchbirdTokens.Outline
                            else -> FetchbirdTokens.Primary
                        },
                        trackColor = FetchbirdTokens.SurfaceContainer,
                        drawStopIndicator = {}
                    )
                }
            }

            // Bottom metadata / error / action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    DownloadStatus.RUNNING -> {
                        Text(
                            text = if (hasKnownTotal) {
                                "${FormatUtils.formatSpeed(item.speedBytesPerSec)} · ${item.progressPercent}%"
                            } else {
                                FormatUtils.formatSpeed(item.speedBytesPerSec)
                            },
                            style = FetchbirdType.MonoMetricSm,
                            color = FetchbirdTokens.Primary,
                            maxLines = 1
                        )
                        Text(
                            text = if (item.etaSeconds != null) {
                                stringResource(R.string.meta_eta_left, FormatUtils.formatEta(item.etaSeconds))
                            } else {
                                stringResource(R.string.meta_connections, item.workerCount)
                            },
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    DownloadStatus.FAILED, DownloadStatus.RETRY_WAIT -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = FetchbirdTokens.Error,
                                modifier = Modifier.size(FetchBirdIconSizes.Xs)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = friendlyFailureMessage(item.errorMessage),
                                style = FetchbirdType.Supporting,
                                color = FetchbirdTokens.Error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onResume,
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.action_retry), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                        }
                    }
                    DownloadStatus.CONFLICT -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = FetchbirdTokens.StatusWarning,
                                modifier = Modifier.size(FetchBirdIconSizes.Xs)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.msg_file_exists_conflict),
                                style = FetchbirdType.Supporting,
                                color = FetchbirdTokens.StatusWarning,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onClick,
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.action_resolve), style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        val leftLabel = if (!item.checksumComputed.isNullOrBlank()) {
                            stringResource(R.string.meta_verified_suffix, hostLabel)
                        } else hostLabel
                        Text(
                            text = leftLabel,
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        )
                        val completedRightLabel = item.completedDurationMs?.let {
                            stringResource(R.string.meta_took_duration, FormatUtils.formatDuration(it))
                        } ?: stringResource(if (!item.checksumComputed.isNullOrBlank()) R.string.meta_verified else R.string.meta_saved)
                        Text(
                            text = completedRightLabel,
                            style = FetchbirdType.Supporting,
                            fontWeight = FontWeight.Medium,
                            color = FetchbirdTokens.StatusSuccess,
                            maxLines = 1
                        )
                    }
                    else -> {
                        Text(
                            text = hostLabel,
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        )
                        Text(
                            text = "${item.progressPercent}%",
                            style = FetchbirdType.MonoMetricSm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private data class StatusSpec(
    val label: String,
    val fg: Color,
    val bg: Color
)

@Composable
private fun resolveStatusSpec(status: DownloadStatus): StatusSpec = when (status) {
    DownloadStatus.RUNNING -> StatusSpec(stringResource(R.string.status_downloading), FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
    DownloadStatus.PROBING -> StatusSpec(stringResource(R.string.status_preparing), FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
    DownloadStatus.VERIFYING -> StatusSpec(stringResource(R.string.status_verifying), FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
    DownloadStatus.COMMITTING -> StatusSpec(stringResource(R.string.status_saving_file), FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
    DownloadStatus.PAUSED -> StatusSpec(stringResource(R.string.status_paused), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    DownloadStatus.QUEUED -> StatusSpec(stringResource(R.string.status_queued), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    DownloadStatus.RETRY_WAIT -> StatusSpec(stringResource(R.string.status_waiting_retry), FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.14f))
    DownloadStatus.CONFLICT -> StatusSpec(stringResource(R.string.status_file_conflict), FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.14f))
    DownloadStatus.COMPLETED -> StatusSpec(stringResource(R.string.status_completed), FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f))
    DownloadStatus.FAILED -> StatusSpec(stringResource(R.string.status_failed), FetchbirdTokens.OnErrorContainer, FetchbirdTokens.ErrorContainer)
    DownloadStatus.CANCELED -> StatusSpec(stringResource(R.string.status_canceled), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    DownloadStatus.DRAFT -> StatusSpec(stringResource(R.string.status_draft), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    DownloadStatus.PAUSING -> StatusSpec(stringResource(R.string.status_pausing), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
}

private fun resolveFileIcon(item: DownloadItem): ImageVector {
    val name = item.displayName.lowercase(Locale.ROOT)
    val mime = item.contentType?.lowercase(Locale.ROOT).orEmpty()
    return when {
        mime.startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".webm") || name.endsWith(".mov") ->
            Icons.Outlined.VideoFile
        mime.startsWith("audio/") || name.endsWith(".mp3") || name.endsWith(".m4a") || name.endsWith(".flac") || name.endsWith(".wav") || name.endsWith(".opus") ->
            Icons.Outlined.AudioFile
        mime.startsWith("image/") || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp") ->
            Icons.Outlined.Image
        name.endsWith(".zip") || name.endsWith(".tar") || name.endsWith(".gz") || name.endsWith(".7z") || name.endsWith(".rar") ->
            Icons.Outlined.Archive
        name.endsWith(".pdf") || name.endsWith(".txt") || name.endsWith(".md") ->
            Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}

@Composable
private fun friendlyFailureMessage(raw: String?): String {
    if (raw.isNullOrBlank()) return stringResource(R.string.msg_download_interrupted)
    return raw.trim()
}
