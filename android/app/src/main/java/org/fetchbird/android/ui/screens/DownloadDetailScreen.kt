package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dataset
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.model.SegmentState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.LiveTaskTelemetry
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.SpeedSparklineCanvas
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun DownloadDetailScreen(
    item: DownloadItem?,
    segments: List<SegmentState>,
    telemetry: LiveTaskTelemetry,
    onBack: () -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String, Boolean) -> Unit,
    onOpenIntegrity: (String) -> Unit,
    onOpenAuthVault: (String, String) -> Unit,
    onOpenBearerHeaders: (String, String) -> Unit,
    onOpenConflict: (String) -> Unit
) {
    val context = LocalContext.current
    var showAbortDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(title = "Task Details", onBack = onBack)
        }
    ) { innerPadding ->
        if (item == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Transfer not found", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurfaceVariant)
            }
            return@Scaffold
        }

        val isRunning = item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.PROBING
        val host = FormatUtils.extractHost(item.sourceUrl)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Context Breadcrumb & Status Pill
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Outlined.Sensors, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(15.dp))
                        Text(
                            text = "TASK #${item.id.take(6).uppercase()} // ${if (isRunning) "PIPELINE ACTIVE" else item.status.name}",
                            style = FetchbirdType.LabelMd,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusBadge(
                        text = item.status.name,
                        textColor = if (isRunning) FetchbirdTokens.Primary else FetchbirdTokens.Secondary,
                        containerColor = FetchbirdTokens.Primary.copy(alpha = 0.14f)
                    )
                }
            }

            // Hero Telemetry & Speed Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = item.displayName,
                                    style = FetchbirdType.HeadlineSm,
                                    color = FetchbirdTokens.OnSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${FormatUtils.formatBytes(item.downloadedBytes)} of ${FormatUtils.formatBytes(item.totalBytes)}",
                                    style = FetchbirdType.BodySm,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${item.progressPercent}%", style = FetchbirdType.HeadlineLgMobile, color = FetchbirdTokens.Primary)
                                Text("${FormatUtils.formatEta(item.etaSeconds)} ETA", style = FetchbirdType.LabelSm, color = FetchbirdTokens.SkyAccent)
                            }
                        }

                        LinearProgressIndicator(
                            progress = { item.progressFraction },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            color = FetchbirdTokens.Primary,
                            trackColor = FetchbirdTokens.SurfaceContainerHighest
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailMetricTile("THROUGHPUT", FormatUtils.formatSpeed(item.speedBytesPerSec), FetchbirdTokens.Primary, Modifier.weight(1f))
                            DetailMetricTile("PEAK WINDOW", FormatUtils.formatSpeed(telemetry.peakSpeedBytesPerSec), FetchbirdTokens.OnSurface, Modifier.weight(1f))
                            DetailMetricTile("CONCURRENCY", "${item.workerCount} Workers", FetchbirdTokens.Secondary, Modifier.weight(1f))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(Icons.Outlined.ShowChart, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                Text("60-SECOND ROLLING TELEMETRY", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${FormatUtils.formatSpeed(telemetry.peakSpeedBytesPerSec)} PEAK", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(8.dp)
                        ) {
                            SpeedSparklineCanvas(
                                samples = telemetry.speedHistory,
                                lineColor = FetchbirdTokens.Primary,
                                fillTopColor = FetchbirdTokens.Primary.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            // Primary Tactile Transfer Controls
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { if (isRunning) onPause(item.id) else onResume(item.id) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRunning) FetchbirdTokens.SurfaceContainerHigh else FetchbirdTokens.PrimaryContainer,
                            contentColor = if (isRunning) FetchbirdTokens.OnSurface else FetchbirdTokens.OnPrimaryContainer
                        ),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = FetchbirdTokens.Primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRunning) "PAUSE STREAM" else "RESUME STREAM", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = { showAbortDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FetchbirdTokens.ErrorContainer.copy(alpha = 0.35f),
                            contentColor = FetchbirdTokens.Error
                        ),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ABORT TRANSFER", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Quick Actions for Conflict / Integrity / Auth / Headers
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.status == DownloadStatus.CONFLICT) {
                        Button(
                            onClick = { onOpenConflict(item.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.StatusWarning, contentColor = FetchbirdTokens.OnPrimary),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Icon(Icons.Outlined.FolderSpecial, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("RESOLVE SAF", style = FetchbirdType.LabelMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Button(
                            onClick = { onOpenIntegrity(item.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Primary),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Icon(Icons.Outlined.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("INTEGRITY", style = FetchbirdType.LabelMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Button(
                        onClick = { onOpenAuthVault(host, item.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurface),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AUTH", style = FetchbirdType.LabelMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { onOpenBearerHeaders(host, item.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Secondary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text("HEADERS", style = FetchbirdType.LabelMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Worker Range Allocation Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(Icons.Outlined.Dataset, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                                Text("Worker Range Allocation", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusBadge("PARALLEL MPMC", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHighest)
                        }

                        if (segments.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(4.dp)),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                segments.forEach { seg ->
                                    val c = when (seg.status) {
                                        "VERIFIED" -> FetchbirdTokens.StatusSuccess
                                        "DOWNLOADING" -> FetchbirdTokens.SkyAccent
                                        "CORRUPTED" -> FetchbirdTokens.StatusError
                                        else -> FetchbirdTokens.SurfaceContainerHighest
                                    }
                                    Box(modifier = Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(2.dp)).background(c))
                                }
                            }

                            segments.forEach { seg ->
                                val pct = (seg.progressFraction * 100).toInt()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.SurfaceContainerLow)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "#${(seg.index + 1).toString().padStart(2, '0')} [${FormatUtils.formatBytes(seg.startByte)}–${FormatUtils.formatBytes(seg.endByte)}]",
                                            style = FetchbirdType.BodySm,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Text(
                                            text = if (seg.status == "VERIFIED") "100% JOURNALED" else "$pct% • ${FormatUtils.formatSpeed(seg.speedBytesPerSec)}",
                                            style = FetchbirdType.LabelSm,
                                            color = if (seg.status == "VERIFIED") FetchbirdTokens.StatusSuccess else FetchbirdTokens.Primary,
                                            maxLines = 1
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { seg.progressFraction },
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                        color = if (seg.status == "VERIFIED") FetchbirdTokens.StatusSuccess else FetchbirdTokens.SkyAccent,
                                        trackColor = FetchbirdTokens.SurfaceContainerHighest
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Segment map will populate once remote probe completes.",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Transport Manifest Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(20.dp))
                                Text("Transport Manifest", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FetchbirdTokens.SurfaceContainerHighest)
                                    .clickable {
                                        val report = "Fetchbird Manifest\nFile: ${item.displayName}\nURL: ${item.sourceUrl}\nState: ${item.status}\nETag: ${item.etag ?: "none"}"
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Manifest", report))
                                        Toast.makeText(context, "Diagnostic metrics copied", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = FetchbirdTokens.OnSurface, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("LOGS", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurface)
                            }
                        }

                        ManifestRow("REMOTE ORIGIN", item.sourceUrl)
                        ManifestRow("STAGING AUTHORITY", "Rust journal v1 + fsync (${item.stagingKey})")
                        ManifestRow("STORAGE DESTINATION", item.finalFileUri ?: item.destinationUri ?: "App-Private Downloads (SAF ready)")

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailMetricTile("MIME REPRESENTATION", item.contentType ?: "application/octet-stream", FetchbirdTokens.OnSurface, Modifier.weight(1f))
                            DetailMetricTile("ETAG CONDITION", item.etag ?: "None", FetchbirdTokens.SkyAccent, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showAbortDialog && item != null) {
        AlertDialog(
            onDismissRequest = { showAbortDialog = false },
            containerColor = FetchbirdTokens.SurfaceContainer,
            title = { Text("Abort Transfer?", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface) },
            text = {
                Text(
                    "Choose whether to keep staged partial bytes for later resumption or discard them permanently.",
                    style = FetchbirdType.BodySm,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAbortDialog = false
                    onCancel(item.id, true)
                    onBack()
                }) {
                    Text("ABORT & DELETE", color = FetchbirdTokens.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAbortDialog = false
                    onCancel(item.id, false)
                    onBack()
                }) {
                    Text("KEEP PARTIAL", color = FetchbirdTokens.Primary)
                }
            }
        )
    }
}

@Composable
private fun DetailMetricTile(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(FetchbirdTokens.SurfaceContainerLow)
            .padding(10.dp)
    ) {
        Text(label, style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, style = FetchbirdType.BodyMd, color = valueColor, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ManifestRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FetchbirdTokens.SurfaceContainerLowest)
                .padding(10.dp)
        ) {
            Text(value, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
