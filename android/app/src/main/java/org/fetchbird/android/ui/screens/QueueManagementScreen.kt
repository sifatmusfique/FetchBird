package org.fetchbird.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.R
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.MetricCard
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsRow
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdMotion
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun QueueManagementScreen(
    downloads: List<DownloadItem>,
    settingsState: AppSettingsState,
    onToggleAutoSchedule: (Boolean) -> Unit,
    onChangeMaxConcurrent: (Int) -> Unit,
    onTogglePauseCellular: (Boolean) -> Unit,
    onTogglePauseBatteryLow: (Boolean) -> Unit,
    onPromotePriority: (String, Int) -> Unit,
    onPauseItem: (String) -> Unit,
    onResumeItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onStartQueue: () -> Unit,
    onPauseAll: () -> Unit,
    onClearCompleted: () -> Unit,
    onOpenScheduleRules: () -> Unit,
    onOpenDetail: (String) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    var settingsExpanded by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val queueItems = remember(downloads) {
        downloads.filter {
            it.status == DownloadStatus.RUNNING ||
                it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.PAUSED ||
                it.status == DownloadStatus.RETRY_WAIT
        }.sortedWith(compareBy({ it.priority }, { it.createdAt }))
    }

    val activeCount = remember(queueItems) {
        queueItems.count { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.PROBING }
    }
    val waitingOrPausedCount = remember(queueItems, activeCount) {
        queueItems.size - activeCount
    }
    val clearableCount = remember(downloads) {
        downloads.count { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELED }
    }
    val speedLimitLabel = if (settingsState.speedLimitBytesPerSec <= 0L) {
        stringResource(R.string.settings_speed_unlimited)
    } else {
        FormatUtils.formatSpeed(settingsState.speedLimitBytesPerSec)
    }

    if (showClearDialog) {
        ConfirmationDialog(
            title = stringResource(R.string.dialog_clear_completed_title),
            message = stringResource(R.string.dialog_clear_completed_msg, clearableCount),
            confirmLabel = stringResource(R.string.action_clear_completed),
            isDestructive = true,
            onConfirm = {
                onClearCompleted()
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false }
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
        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
    ) {
        // Queue Summary Header Card
        item(key = "queue_summary", contentType = "summary") {
            FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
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
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (activeCount > 0) FetchbirdTokens.StatusSuccess
                                        else if (queueItems.isNotEmpty()) FetchbirdTokens.Primary
                                        else FetchbirdTokens.Outline
                                    )
                            )
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                            Text(
                                text = when {
                                    activeCount > 0 -> stringResource(R.string.queue_status_downloading, activeCount, settingsState.maxConcurrentTasks)
                                    queueItems.isNotEmpty() -> stringResource(R.string.queue_status_ready, queueItems.size)
                                    else -> stringResource(R.string.queue_status_idle)
                                },
                                style = FetchbirdType.ItemTitle,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = speedLimitLabel,
                            style = FetchbirdType.MonoMetricSm,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        MetricCard(
                            label = stringResource(R.string.queue_metric_active),
                            value = "$activeCount",
                            valueColor = if (activeCount > 0) FetchbirdTokens.Primary else FetchbirdTokens.OnSurface,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            label = stringResource(R.string.queue_metric_waiting),
                            value = "$waitingOrPausedCount",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            label = stringResource(R.string.queue_metric_limit),
                            value = stringResource(R.string.queue_metric_limit_value, settingsState.maxConcurrentTasks),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Queue Controls Row (disabled-aware)
        item(key = "queue_controls", contentType = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                ) {
                    PrimaryButton(
                        text = stringResource(R.string.queue_action_start),
                        onClick = onStartQueue,
                        enabled = waitingOrPausedCount > 0,
                        icon = Icons.Outlined.PlayArrow,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryButton(
                        text = stringResource(R.string.queue_action_pause_all),
                        onClick = onPauseAll,
                        enabled = activeCount > 0,
                        icon = Icons.Outlined.Pause,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedButton(
                    onClick = { showClearDialog = true },
                    enabled = clearableCount > 0,
                    shape = FetchBirdShapes.Button,
                    border = BorderStroke(
                        1.dp,
                        if (clearableCount > 0) FetchbirdTokens.OutlineVariant else FetchbirdTokens.OutlineVariant.copy(alpha = 0.45f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = FetchbirdTokens.OnSurfaceVariant,
                        disabledContentColor = FetchbirdTokens.Outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = FetchBirdDimensions.ButtonHeight)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(FetchBirdIconSizes.Sm)
                    )
                    Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                    Text(
                        text = if (clearableCount > 0) {
                            stringResource(R.string.queue_action_clear_completed_count, clearableCount)
                        } else {
                            stringResource(R.string.queue_action_clear_completed)
                        },
                        style = FetchbirdType.ButtonLabel
                    )
                }
            }
        }

        // Prioritized Queue Section
        item(key = "queue_order_header", contentType = "header") {
            SectionHeader(
                title = stringResource(R.string.queue_order_title, queueItems.size),
                supportingText = if (queueItems.size > 1) stringResource(R.string.queue_order_supporting) else null
            )
        }

        if (queueItems.isEmpty()) {
            item(key = "queue_empty", contentType = "empty") {
                EmptyState(
                    title = stringResource(R.string.queue_empty_title),
                    description = stringResource(R.string.queue_empty_desc),
                    icon = Icons.AutoMirrored.Outlined.PlaylistPlay
                )
            }
        } else {
            itemsIndexed(queueItems, key = { _, it -> it.id }, contentType = { _, _ -> "queue_card" }) { idx, item ->
                QueueTransferCard(
                    index = idx,
                    item = item,
                    onClick = { onOpenDetail(item.id) },
                    onPromote = { onPromotePriority(item.id, item.priority - 1) },
                    onDemote = { onPromotePriority(item.id, item.priority + 1) },
                    onPause = { onPauseItem(item.id) },
                    onResume = { onResumeItem(item.id) },
                    onRemove = { onRemoveItem(item.id) }
                )
            }
        }

        // Collapsible Queue Settings Section
        item(key = "queue_settings", contentType = "settings") {
            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                FetchBirdCard(
                    contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                    modifier = Modifier.clickable(role = Role.Button) { settingsExpanded = !settingsExpanded }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = FetchBirdSpacing.Sm)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = FetchbirdTokens.Primary,
                                modifier = Modifier.size(FetchBirdIconSizes.Md)
                            )
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
                            Column {
                                Text(
                                    text = stringResource(R.string.queue_settings_title),
                                    style = FetchbirdType.ItemTitle,
                                    color = FetchbirdTokens.OnSurface
                                )
                                Text(
                                    text = if (settingsState.autoScheduleEnabled) {
                                        stringResource(R.string.queue_settings_auto_summary, settingsState.maxConcurrentTasks)
                                    } else {
                                        stringResource(R.string.queue_settings_manual_summary, settingsState.maxConcurrentTasks)
                                    },
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = if (settingsExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = stringResource(
                                if (settingsExpanded) R.string.cd_collapse_queue_settings else R.string.cd_expand_queue_settings
                            ),
                            tint = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(
                    visible = settingsExpanded,
                    enter = expandVertically(tween(220, easing = FetchBirdMotion.EmphasizedDecelerate)) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(180, easing = FetchBirdMotion.EmphasizedAccelerate)) + fadeOut(tween(120))
                ) {
                    SettingsGroup {
                        // Accessible Max Simultaneous Stepper (48dp touch targets)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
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
                                        text = stringResource(R.string.queue_max_simultaneous_title),
                                        style = FetchbirdType.ItemTitle,
                                        color = FetchbirdTokens.OnSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.queue_max_simultaneous_subtitle),
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${settingsState.maxConcurrentTasks}",
                                    style = FetchbirdType.MonoMetricMd,
                                    color = FetchbirdTokens.Primary
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                            ) {
                                Surface(
                                    color = FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant)
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (settingsState.maxConcurrentTasks > 1) {
                                                onChangeMaxConcurrent(settingsState.maxConcurrentTasks - 1)
                                            }
                                        },
                                        enabled = settingsState.maxConcurrentTasks > 1,
                                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Remove,
                                            contentDescription = stringResource(R.string.cd_decrease_simultaneous),
                                            tint = if (settingsState.maxConcurrentTasks > 1) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .background(FetchbirdTokens.SurfaceContainer)
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    for (slot in 1..4) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(6.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (slot <= settingsState.maxConcurrentTasks) FetchbirdTokens.Primary
                                                    else FetchbirdTokens.SurfaceContainerHigh
                                                )
                                        )
                                    }
                                }

                                Surface(
                                    color = FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant)
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (settingsState.maxConcurrentTasks < 4) {
                                                onChangeMaxConcurrent(settingsState.maxConcurrentTasks + 1)
                                            }
                                        },
                                        enabled = settingsState.maxConcurrentTasks < 4,
                                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = stringResource(R.string.cd_increase_simultaneous),
                                            tint = if (settingsState.maxConcurrentTasks < 4) FetchbirdTokens.OnSurface else FetchbirdTokens.Outline
                                        )
                                    }
                                }
                            }
                        }

                        SettingsDivider()

                        SettingsToggleRow(
                            title = stringResource(R.string.queue_auto_start_title),
                            subtitle = stringResource(R.string.queue_auto_start_subtitle),
                            icon = Icons.Outlined.Schedule,
                            checked = settingsState.autoScheduleEnabled,
                            onCheckedChange = onToggleAutoSchedule
                        )

                        SettingsDivider()

                        SettingsToggleRow(
                            title = stringResource(R.string.queue_pause_mobile_title),
                            subtitle = stringResource(R.string.queue_pause_mobile_subtitle),
                            icon = Icons.Outlined.Wifi,
                            checked = settingsState.pauseQueueOnCellular,
                            onCheckedChange = onTogglePauseCellular
                        )

                        SettingsDivider()

                        SettingsToggleRow(
                            title = stringResource(R.string.queue_pause_battery_title),
                            subtitle = stringResource(R.string.queue_pause_battery_subtitle),
                            icon = Icons.Outlined.BatteryChargingFull,
                            checked = settingsState.pauseIfBatteryLow,
                            onCheckedChange = onTogglePauseBatteryLow
                        )

                        SettingsDivider()

                        SettingsRow(
                            title = stringResource(R.string.queue_scheduled_title),
                            subtitle = stringResource(R.string.queue_scheduled_subtitle),
                            icon = Icons.Outlined.NightsStay,
                            onClick = onOpenScheduleRules
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueTransferCard(
    index: Int,
    item: DownloadItem,
    onClick: () -> Unit,
    onPromote: () -> Unit,
    onDemote: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit
) {
    val isRunning = item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.PROBING
    val (prioLabel, prioFg, prioBg) = when (item.priority) {
        0 -> Triple(stringResource(R.string.priority_high), FetchbirdTokens.OnErrorContainer, FetchbirdTokens.ErrorContainer)
        1 -> Triple(stringResource(R.string.priority_normal), FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
        else -> Triple(stringResource(R.string.priority_low), FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
    }
    val statusLabel = when (item.status) {
        DownloadStatus.RUNNING -> stringResource(R.string.status_downloading)
        DownloadStatus.PROBING -> stringResource(R.string.status_preparing)
        DownloadStatus.QUEUED -> stringResource(R.string.status_queued)
        DownloadStatus.PAUSED -> stringResource(R.string.status_paused)
        DownloadStatus.RETRY_WAIT -> stringResource(R.string.status_waiting_retry)
        else -> item.status.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    FetchBirdCard(
        contentPadding = PaddingValues(FetchBirdSpacing.Lg),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                ) {
                    Text(
                        text = item.displayName,
                        style = FetchbirdType.ItemTitle,
                        color = FetchbirdTokens.OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        StatusIndicator(text = prioLabel, textColor = prioFg, containerColor = prioBg)
                        StatusIndicator(
                            text = statusLabel,
                            textColor = if (isRunning) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                            containerColor = if (isRunning) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer
                        )
                    }
                }

                Text(
                    text = "${item.progressPercent}%",
                    style = FetchbirdType.MonoMetricMd,
                    color = if (isRunning) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant
                )
            }

            LinearProgressIndicator(
                progress = { item.progressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (isRunning) FetchbirdTokens.Primary else FetchbirdTokens.Outline,
                trackColor = FetchbirdTokens.SurfaceContainer,
                drawStopIndicator = {}
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isRunning) {
                        "${FormatUtils.formatSpeed(item.speedBytesPerSec)} · " +
                            stringResource(R.string.meta_eta_left, FormatUtils.formatEta(item.etaSeconds))
                    } else {
                        stringResource(
                            R.string.queue_position_label,
                            index + 1,
                            FormatUtils.formatBytes(item.downloadedBytes),
                            FormatUtils.formatBytes(item.totalBytes)
                        )
                    },
                    style = FetchbirdType.Supporting,
                    color = if (isRunning) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = FetchBirdSpacing.Sm)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.priority > 0) {
                        IconButton(
                            onClick = onPromote,
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ArrowUpward,
                                contentDescription = stringResource(R.string.cd_move_up_priority),
                                tint = FetchbirdTokens.Primary
                            )
                        }
                    }
                    if (item.priority < 2) {
                        IconButton(
                            onClick = onDemote,
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ArrowDownward,
                                contentDescription = stringResource(R.string.cd_move_down_priority),
                                tint = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (isRunning) onPause() else onResume() },
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(if (isRunning) R.string.cd_pause_download else R.string.cd_start_download),
                            tint = FetchbirdTokens.OnSurface
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_cancel_queued_download),
                            tint = FetchbirdTokens.Error
                        )
                    }
                }
            }
        }
    }
}
