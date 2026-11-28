package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.SegmentState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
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
        containerColor = FetchbirdTokens.Background,
        topBar = { FetchbirdStackTopBar(title = "Integrity verification", onBack = onBack) }
    ) { innerPadding ->
        if (item == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(FetchBirdSpacing.ScreenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(title = "Download not found", description = "Return to Downloads to select a file.")
            }
            return@Scaffold
        }

        val failedSegments = segments.filter { it.status == "CORRUPTED" }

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
            item(key = "int_summary", contentType = "summary") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                Text(item.displayName, style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Size ${FormatUtils.formatBytes(item.totalBytes ?: item.downloadedBytes)}", style = FetchbirdType.MonoMetricSm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            StatusIndicator(
                                text = item.status.name.lowercase().replaceFirstChar { it.uppercase() },
                                textColor = FetchbirdTokens.Primary,
                                containerColor = FetchbirdTokens.PrimaryContainer,
                                icon = Icons.Outlined.Verified
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(FetchBirdShapes.Chip)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .padding(FetchBirdSpacing.Sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = item.finalFileUri ?: item.destinationUri ?: "App-private storage",
                                style = FetchbirdType.MonoLog,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Digest Computation Card
            item(key = "int_digest", contentType = "digest") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Text("Checksum verification", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
                            listOf("SHA-256", "SHA-512", "SHA-1", "MD5").forEach { algo ->
                                val selected = algorithm == algo
                                Surface(
                                    color = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant),
                                    modifier = Modifier
                                        .clip(FetchBirdShapes.Chip)
                                        .clickable { algorithm = algo }
                                ) {
                                    Text(
                                        text = algo,
                                        style = FetchbirdType.NavLabel,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Expected hash (optional)", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                            Row {
                                TextButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.primaryClip?.getItemAt(0)?.text?.toString()?.let { expectedHash = it.trim() }
                                }) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp), tint = FetchbirdTokens.Primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Paste", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                                }
                                if (expectedHash.isNotEmpty()) {
                                    TextButton(onClick = { expectedHash = ""; matchResult = null }) {
                                        Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = null, modifier = Modifier.size(16.dp), tint = FetchbirdTokens.OnSurfaceVariant)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Clear", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
                                    }
                                }
                            }
                        }

                        BasicTextField(
                            value = expectedHash,
                            onValueChange = { expectedHash = it },
                            textStyle = FetchbirdType.MonoLog.copy(color = FetchbirdTokens.OnSurface),
                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clip(FetchBirdShapes.Input)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                                .padding(FetchBirdSpacing.Md)
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Computed checksum", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(FetchBirdShapes.Chip)
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .padding(FetchBirdSpacing.Md)
                            ) {
                                Text(
                                    text = computedHash.ifBlank { "Tap below to compute the file digest." },
                                    style = FetchbirdType.MonoLog,
                                    color = if (computedHash.isBlank()) FetchbirdTokens.OnSurfaceVariant else FetchbirdTokens.Primary
                                )
                            }
                        }

                        if (matchResult != null) {
                            StatusIndicator(
                                text = if (matchResult == true) "Checksum matches" else "Checksum mismatch",
                                textColor = if (matchResult == true) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnErrorContainer,
                                containerColor = if (matchResult == true) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.ErrorContainer,
                                icon = Icons.Outlined.CheckCircle
                            )
                        }

                        PrimaryButton(
                            text = if (isComputing) "Computing $algorithm..." else "Compute & verify $algorithm",
                            enabled = !isComputing,
                            icon = Icons.Outlined.Sync,
                            onClick = {
                                scope.launch {
                                    isComputing = true
                                    val (digest, matches) = onVerifyDigest(item.id, algorithm, expectedHash.ifBlank { null })
                                    computedHash = digest
                                    matchResult = matches
                                    isComputing = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Segment Verification Grid
            item(key = "int_segments", contentType = "segments") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Segment journal", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
                            Text("${segments.size} parts", style = FetchbirdType.MonoMetricSm, color = FetchbirdTokens.Primary)
                        }

                        if (segments.isEmpty()) {
                            Text("No segment records for this transfer.", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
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
                                            .clip(FetchBirdShapes.Badge)
                                            .background(if (corrupt) FetchbirdTokens.ErrorContainer else FetchbirdTokens.PrimaryContainer)
                                            .clickable { if (corrupt) onRefetchSegment(item.id, seg.index) }
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Text("${(seg.index + 1).toString().padStart(2, '0')}", style = FetchbirdType.MonoMetricSm, color = if (corrupt) FetchbirdTokens.OnErrorContainer else FetchbirdTokens.OnPrimaryContainer)
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.7f)
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(if (corrupt) FetchbirdTokens.Error else FetchbirdTokens.Primary)
                                        )
                                    }
                                }
                            }
                            if (failedSegments.isNotEmpty()) {
                                PrimaryButton(
                                    text = "Repair part #${failedSegments.first().index + 1}",
                                    icon = Icons.Outlined.Healing,
                                    onClick = { onRefetchSegment(item.id, failedSegments.first().index) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // Verification Policies
            item(key = "int_policies", contentType = "settings") {
                SettingsGroup(title = "Save verification") {
                    SettingsToggleRow(
                        title = "Require valid segments before saving",
                        subtitle = "Verify all parts before moving completed files to your folder",
                        checked = settingsState.strictSafCommitGate,
                        onCheckedChange = { onUpdateCommitPolicies(it, settingsState.autoGenerateSha256Manifest) }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Create .sha256 sidecar file",
                        subtitle = "Save a checksum file alongside verified downloads",
                        checked = settingsState.autoGenerateSha256Manifest,
                        onCheckedChange = { onUpdateCommitPolicies(settingsState.strictSafCommitGate, it) }
                    )
                }
            }
        }
    }
}
