package org.fetchbird.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.StatusBadge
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
    onOpenDetail: (String) -> Unit
) {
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
    val limitLabel = if (settingsState.speedLimitBytesPerSec <= 0L) "Speed: Unlimited"
    else "Cap: ${FormatUtils.formatSpeed(settingsState.speedLimitBytesPerSec)}"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FetchbirdTokens.Surface),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Queue Active Banner
        item(key = "queue_banner", contentType = "banner") {
            Surface(
                color = FetchbirdTokens.SurfaceContainerLow,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (activeCount > 0) FetchbirdTokens.StatusSuccess else FetchbirdTokens.Outline)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (activeCount > 0) "Queue Active" else "Queue Ready",
                                style = FetchbirdType.HeadlineSm,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("AUTO-SCHEDULE", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = settingsState.autoScheduleEnabled,
                                onCheckedChange = onToggleAutoSchedule,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = FetchbirdTokens.OnPrimary,
                                    checkedTrackColor = FetchbirdTokens.Primary
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainer)
                                .padding(10.dp)
                        ) {
                            Text("PIPELINE SLOTS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            Text(
                                text = "Active: $activeCount/${settingsState.maxConcurrentTasks} tasks",
                                style = FetchbirdType.BodyMd,
                                color = FetchbirdTokens.Primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainer)
                                .padding(10.dp)
                        ) {
                            Text("BANDWIDTH LIMIT", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            Text(
                                text = limitLabel,
                                style = FetchbirdType.BodyMd,
                                color = FetchbirdTokens.Secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Rules & Constraints Card
        item {
            Surface(
                color = FetchbirdTokens.SurfaceContainer,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("RULES & CONSTRAINTS", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(FetchbirdTokens.Primary.copy(alpha = 0.14f))
                                .clickable { onOpenScheduleRules() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Outlined.NightsStay, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("OFF-PEAK RULES", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                        }
                    }

                    // Max Simultaneous Tasks Stepper
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Max Simultaneous Tasks", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            StatusBadge(
                                text = "${settingsState.maxConcurrentTasks} concurrent tasks",
                                textColor = FetchbirdTokens.Primary,
                                containerColor = FetchbirdTokens.Primary.copy(alpha = 0.15f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactIconAction(
                                onClick = { if (settingsState.maxConcurrentTasks > 1) onChangeMaxConcurrent(settingsState.maxConcurrentTasks - 1) },
                                contentDescription = "Decrease",
                                icon = Icons.Outlined.Remove,
                                tint = FetchbirdTokens.OnSurface,
                                size = 34.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(8.dp),
                                containerColor = FetchbirdTokens.SurfaceContainerHigh
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(FetchbirdTokens.SurfaceContainerHighest)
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
                            CompactIconAction(
                                onClick = { if (settingsState.maxConcurrentTasks < 4) onChangeMaxConcurrent(settingsState.maxConcurrentTasks + 1) },
                                contentDescription = "Increase",
                                icon = Icons.Outlined.Add,
                                tint = FetchbirdTokens.OnSurface,
                                size = 34.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(8.dp),
                                containerColor = FetchbirdTokens.SurfaceContainerHigh
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Pause queue on Cellular", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Wi-Fi only fallback active", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                        Checkbox(
                            checked = settingsState.pauseQueueOnCellular,
                            onCheckedChange = onTogglePauseCellular,
                            colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Icon(Icons.Outlined.BatteryChargingFull, contentDescription = null, tint = FetchbirdTokens.Tertiary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Pause if battery < 15%", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Preserves background power", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                        Checkbox(
                            checked = settingsState.pauseIfBatteryLow,
                            onCheckedChange = onTogglePauseBatteryLow,
                            colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                        )
                    }
                }
            }
        }

        // Dispatch List Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Text("ACTIVE DISPATCH LIST", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    StatusBadge(
                        text = "${queueItems.size}",
                        textColor = FetchbirdTokens.OnSurfaceVariant,
                        containerColor = FetchbirdTokens.SurfaceContainerHighest
                    )
                }
                Text("TAP ↑ TO PROMOTE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
            }
        }

        if (queueItems.isEmpty()) {
            item {
                Surface(
                    color = FetchbirdTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Dispatch queue is empty. Add or queue downloads to manage execution priority.",
                        style = FetchbirdType.BodySm,
                        color = FetchbirdTokens.OnSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                }
            }
        } else {
            itemsIndexed(queueItems, key = { _, it -> it.id }, contentType = { _, _ -> "queue_card" }) { idx, item ->
                val (prioText, prioColor, prioBg) = when (item.priority) {
                    0 -> Triple("P0 URGENT", FetchbirdTokens.StatusError, FetchbirdTokens.StatusError.copy(alpha = 0.15f))
                    1 -> Triple("P1 NORMAL", FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.15f))
                    else -> Triple("P2 LOW", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHighest)
                }
                val isRunning = item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.PROBING
                Surface(
                    color = if (isRunning) FetchbirdTokens.SurfaceContainer else FetchbirdTokens.SurfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenDetail(item.id) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.Primary.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.FolderZip, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.displayName,
                                        style = FetchbirdType.BodyMd,
                                        color = FetchbirdTokens.OnSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)} • ${item.progressPercent}%",
                                        style = FetchbirdType.BodySm,
                                        color = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                StatusBadge(prioText, prioColor, prioBg)
                                StatusBadge(
                                    item.status.name,
                                    if (isRunning) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                    if (isRunning) FetchbirdTokens.StatusSuccess.copy(alpha = 0.15f) else FetchbirdTokens.SurfaceContainerHighest
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { item.progressFraction },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = if (isRunning) FetchbirdTokens.SkyAccent else FetchbirdTokens.Outline,
                            trackColor = FetchbirdTokens.SurfaceContainerLowest
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isRunning) "${FormatUtils.formatSpeed(item.speedBytesPerSec)} • ETA ${FormatUtils.formatEta(item.etaSeconds)}"
                                else "Position #${idx + 1} in queue",
                                style = FetchbirdType.LabelSm,
                                color = if (isRunning) FetchbirdTokens.SkyAccent else FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (item.priority > 0) {
                                    CompactIconAction(
                                        onClick = { onPromotePriority(item.id, item.priority - 1) },
                                        contentDescription = "Promote",
                                        icon = Icons.Outlined.ArrowUpward,
                                        tint = FetchbirdTokens.Primary,
                                        size = 32.dp,
                                        iconSize = 16.dp,
                                        shape = RoundedCornerShape(6.dp),
                                        containerColor = FetchbirdTokens.SurfaceContainerHigh
                                    )
                                }
                                CompactIconAction(
                                    onClick = { if (isRunning) onPauseItem(item.id) else onResumeItem(item.id) },
                                    contentDescription = if (isRunning) "Pause" else "Start",
                                    icon = if (isRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    tint = FetchbirdTokens.OnSurface,
                                    size = 32.dp,
                                    iconSize = 16.dp,
                                    shape = RoundedCornerShape(6.dp),
                                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                                )
                                CompactIconAction(
                                    onClick = { onRemoveItem(item.id) },
                                    contentDescription = "Cancel",
                                    icon = Icons.Outlined.Close,
                                    tint = FetchbirdTokens.Error,
                                    size = 32.dp,
                                    iconSize = 16.dp,
                                    shape = RoundedCornerShape(6.dp),
                                    containerColor = FetchbirdTokens.SurfaceContainerHigh
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Queue Controls
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStartQueue,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.Primary, contentColor = FetchbirdTokens.OnPrimary),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("START", style = FetchbirdType.LabelMd, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onPauseAll,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurface),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("PAUSE ALL", style = FetchbirdType.LabelMd, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onClearCompleted,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurfaceVariant),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("CLEAR", style = FetchbirdType.LabelMd, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
