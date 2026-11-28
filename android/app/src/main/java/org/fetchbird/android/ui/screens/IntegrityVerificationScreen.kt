package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.SegmentState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.FetchbirdToggleRow
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntegrityVerificationScreen(
    item: DownloadItem?,
    segments: List<SegmentState>,
    settingsState: AppSettingsState,
    onVerifyDigest: suspend (downloadId: String, algo: String, expected: String?) -> Pair<String, Boolean?>,
    onRefetchSegment: (downloadId: String, segmentIndex: Int) -> Unit,
    onUpdateCommitPolicies: (strictGate: Boolean, autoSidecar: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var algorithm by remember(item?.checksumAlgorithm) { mutableStateOf(item?.checksumAlgorithm ?: "SHA-256") }
    var expectedHash by remember(item?.checksumExpected) { mutableStateOf(item?.checksumExpected ?: "") }
    var computedHash by remember(item?.checksumComputed) { mutableStateOf(item?.checksumComputed ?: "") }
    var matchResult by remember { mutableStateOf<Boolean?>(null) }
    var isComputing by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = { FetchbirdStackTopBar(title = "Integrity & Verification", onBack = onBack) }
    ) { innerPadding ->
        if (item == null) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("Transfer not found", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurfaceVariant)
            }
            return@Scaffold
        }

        val failedSegments = segments.filter { it.status == "CORRUPTED" }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Entity Summary
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Box(
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.Verified, contentDescription = null, tint = FetchbirdTokens.Primary)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.displayName, style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Payload Size: ${FormatUtils.formatBytes(item.totalBytes ?: item.downloadedBytes)}", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            StatusBadge(item.status.name, FetchbirdTokens.Tertiary, FetchbirdTokens.TertiaryContainer.copy(alpha = 0.3f))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = FetchbirdTokens.SkyAccent, modifier = Modifier.size(16.dp))
                            Text(item.finalFileUri ?: item.destinationUri ?: "App-Private Staging (${item.stagingKey})", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Cryptographic Engine Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("CRYPTOGRAPHIC ENGINE", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            Text("JCA / RUST STREAM", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary, maxLines = 1)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("SHA-256", "SHA-512", "SHA-1", "MD5").forEach { algo ->
                                val selected = algorithm == algo
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainerHighest)
                                        .clickable { algorithm = algo }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(algo, style = FetchbirdType.LabelMd, color = if (selected) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                        }

                        // Expected Hash Input
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "EXPECTED HASH (MANIFEST / USER)",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.primaryClip?.getItemAt(0)?.text?.toString()?.let { expectedHash = it.trim() }
                                    }
                                ) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("PASTE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Secondary)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { expectedHash = ""; matchResult = null }
                                ) {
                                    Icon(Icons.Outlined.Backspace, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("CLEAR", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                        }

                        BasicTextField(
                            value = expectedHash,
                            onValueChange = { expectedHash = it },
                            textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(10.dp)
                        )

                        Text("COMPUTED DIGEST", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = computedHash.ifBlank { "Tap 'Compute & Verify Digest' to hash staged/committed payload." },
                                style = FetchbirdType.BodySm,
                                color = if (computedHash.isBlank()) FetchbirdTokens.Outline else FetchbirdTokens.Primary
                            )
                        }

                        if (matchResult != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (matchResult == true) FetchbirdTokens.StatusSuccess.copy(alpha = 0.16f) else FetchbirdTokens.ErrorContainer.copy(alpha = 0.35f))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = if (matchResult == true) FetchbirdTokens.StatusSuccess else FetchbirdTokens.Error)
                                Text(
                                    text = if (matchResult == true) "DIGEST MATCH VERIFIED" else "CHECKSUM MISMATCH",
                                    style = FetchbirdType.LabelMd,
                                    color = if (matchResult == true) FetchbirdTokens.StatusSuccess else FetchbirdTokens.Error
                                )
                            }
                        }

                        Button(
                            enabled = !isComputing,
                            onClick = {
                                scope.launch {
                                    isComputing = true
                                    val (digest, matches) = onVerifyDigest(item.id, algorithm, expectedHash.ifBlank { null })
                                    computedHash = digest
                                    matchResult = matches
                                    isComputing = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            if (isComputing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = FetchbirdTokens.OnPrimary)
                            } else {
                                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Compute & Verify $algorithm", style = FetchbirdType.LabelLg)
                            }
                        }
                    }
                }
            }

            // Chunk Journal Inspection
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.ViewColumn, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                Text("CHUNK JOURNAL INSPECTION", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${segments.size} Chunks", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary, maxLines = 1)
                        }

                        if (segments.isEmpty()) {
                            Text("No segmented chunks recorded for this task.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                maxItemsInEachRow = 8
                            ) {
                                segments.forEach { seg ->
                                    val corrupt = seg.status == "CORRUPTED"
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (corrupt) FetchbirdTokens.ErrorContainer.copy(alpha = 0.4f) else FetchbirdTokens.PrimaryContainer.copy(alpha = 0.4f))
                                            .clickable { if (corrupt) onRefetchSegment(item.id, seg.index) }
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Text("${(seg.index + 1).toString().padStart(2, '0')}", style = FetchbirdType.LabelSm, color = if (corrupt) FetchbirdTokens.Error else FetchbirdTokens.OnPrimaryContainer, maxLines = 1)
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.7f)
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(if (corrupt) FetchbirdTokens.StatusError else FetchbirdTokens.Primary)
                                        )
                                    }
                                }
                            }
                            if (failedSegments.isNotEmpty()) {
                                Button(
                                    onClick = { onRefetchSegment(item.id, failedSegments.first().index) },
                                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().height(46.dp)
                                ) {
                                    Icon(Icons.Outlined.Healing, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Repair Corrupted Segment #${failedSegments.first().index + 1}", style = FetchbirdType.LabelLg)
                                }
                            }
                        }
                    }
                }
            }

            // Commit Safety Policies
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Rule, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                            Text("COMMIT SAFETY POLICIES", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                        }
                        FetchbirdToggleRow(
                            title = "Strict SAF Commit Gate",
                            subtitle = "Refuse final ContentResolver push until all segments pass validation",
                            checked = settingsState.strictSafCommitGate,
                            onCheckedChange = { onUpdateCommitPolicies(it, settingsState.autoGenerateSha256Manifest) }
                        )
                        FetchbirdToggleRow(
                            title = "Auto-Generate .sha256 Manifest",
                            subtitle = "Store detached cryptographic hash sidecar alongside file",
                            checked = settingsState.autoGenerateSha256Manifest,
                            onCheckedChange = { onUpdateCommitPolicies(settingsState.strictSafCommitGate, it) }
                        )
                    }
                }
            }
        }
    }
}
