package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun AddDownloadScreen(
    initialUrl: String?,
    settingsState: AppSettingsState,
    onProbeUrl: suspend (String) -> Result<ProbeMetadata>,
    onPickSafDirectory: () -> Unit,
    onOpenBatchImport: () -> Unit,
    onOpenBrowserSniffer: () -> Unit,
    onOpenBearerHeaders: (String) -> Unit,
    onSubmit: (
        url: String,
        filename: String,
        workerCount: Int,
        checksum: String?,
        wifiOnly: Boolean,
        startImmediately: Boolean,
        probed: ProbeMetadata?
    ) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var urlText by remember { mutableStateOf(initialUrl ?: "") }
    var filename by remember { mutableStateOf(initialUrl?.let { FormatUtils.extractFilenameFromUrl(it) } ?: "") }
    var workerSlider by remember { mutableFloatStateOf(settingsState.defaultThreadsPerTask.toFloat()) }
    var verifyChecksum by remember { mutableStateOf(false) }
    var checksumInput by remember { mutableStateOf("") }
    var wifiOnly by remember { mutableStateOf(settingsState.wifiOnlyLargeFiles) }

    var isProbing by remember { mutableStateOf(false) }
    var probed by remember { mutableStateOf<ProbeMetadata?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }

    val storageStats = remember { SafManager.getStorageStats(context) }
    val freeBytes = storageStats.first
    val totalBytes = storageStats.second.coerceAtLeast(1L)
    val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)

    fun runProbe(target: String) {
        val cleanUrl = FormatUtils.extractFirstHttpUrl(target) ?: target.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) return
        if (cleanUrl != urlText) urlText = cleanUrl
        scope.launch {
            isProbing = true
            probeError = null
            onProbeUrl(cleanUrl).onSuccess { meta ->
                probed = meta
                if (meta.isSocialMedia || filename.isBlank() || filename.endsWith(".bin") || filename == "watch") {
                    filename = meta.suggestedFilename
                }
            }.onFailure { err ->
                probeError = err.message ?: "Probe failed"
            }
            isProbing = false
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            runProbe(initialUrl)
        }
    }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(
                title = "Add Download Sheet",
                onBack = onBack,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerHigh)
                                .clickable {
                                    urlText = ""
                                    filename = ""
                                    probed = null
                                    probeError = null
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Backspace, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Card + Quick Switch (Batch / Sniffer)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(FetchbirdTokens.PrimaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = FetchbirdTokens.OnPrimaryContainer)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("New Download", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (urlText.startsWith("https://", true)) "PROTOCOL • HTTPS" else "PROTOCOL • HTTP(S)",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.Primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHigh).clickable { onOpenBatchImport() }.padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text("Batch", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerHigh).clickable { onOpenBrowserSniffer() }.padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Language, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Sniff", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Secondary)
                        }
                    }
                }
            }

            // Target Payload URL Field
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Target Payload URL", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(FetchbirdTokens.PrimaryContainer.copy(alpha = 0.25f))
                                .clickable {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val rawClip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                    val clip = FormatUtils.extractFirstHttpUrl(rawClip)
                                    if (!clip.isNullOrBlank()) {
                                        urlText = clip
                                        filename = FormatUtils.extractFilenameFromUrl(clip)
                                        runProbe(clip)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Paste Clipboard", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FetchbirdTokens.SurfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (urlText.startsWith("https://", true)) FetchbirdTokens.StatusSuccess else FetchbirdTokens.StatusWarning,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (urlText.isEmpty()) {
                                Text("YouTube, IG, TikTok, FB, or file URL", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            BasicTextField(
                                value = urlText,
                                onValueChange = { raw ->
                                    val cleaned = if (raw.contains("http", ignoreCase = true) && raw.contains('\n')) {
                                        FormatUtils.extractFirstHttpUrl(raw) ?: raw
                                    } else raw
                                    urlText = cleaned
                                    if (filename.isBlank() || probed == null) {
                                        filename = FormatUtils.extractFilenameFromUrl(cleaned)
                                    }
                                },
                                singleLine = true,
                                textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainer)
                                .clickable { runProbe(urlText) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PROBE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                        }
                    }

                    // Quick Test URL Presets
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val presets = listOf(
                            "OVH 10MB" to "https://proof.ovh.net/files/10Mb.dat",
                            "Hetzner 100MB" to "https://ash-speed.hetzner.com/100MB.bin"
                        )
                        presets.forEach { (label, presetUrl) ->
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(FetchbirdTokens.SurfaceContainerLow)
                                    .clickable {
                                        urlText = presetUrl
                                        filename = FormatUtils.extractFilenameFromUrl(presetUrl)
                                        runProbe(presetUrl)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text("Test: $label", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Secondary)
                            }
                        }
                    }
                }
            }

            // Live Auto-Probe Metadata Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                if (isProbing) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = FetchbirdTokens.Primary)
                                } else {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(if (probed != null) FetchbirdTokens.Primary else FetchbirdTokens.Outline))
                                }
                                Text(
                                    text = when {
                                        isProbing -> "PROBING / EXTRACTING..."
                                        probed?.isSocialMedia == true -> "${probed!!.socialPlatform?.uppercase() ?: "MEDIA"} EXTRACTED"
                                        probed != null -> "REMOTE PROBED • HTTP ${probed!!.statusCode}"
                                        probeError != null -> "PROBE FAILED"
                                        else -> "METADATA PREVIEW"
                                    },
                                    style = FetchbirdType.LabelMd,
                                    color = if (probeError != null) FetchbirdTokens.Error else FetchbirdTokens.Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (probed != null) {
                                StatusBadge("RTT ${probed!!.rttMs}ms", FetchbirdTokens.Secondary, FetchbirdTokens.SurfaceContainerHighest)
                            }
                        }

                        if (probeError != null) {
                            Text(probeError!!, style = FetchbirdType.BodySm, color = FetchbirdTokens.Error)
                        }

                        // Editable filename row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (filename.isEmpty()) {
                                    Text("Editable target filename...", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline)
                                }
                                BasicTextField(
                                    value = filename,
                                    onValueChange = { filename = it },
                                    singleLine = true,
                                    textStyle = FetchbirdType.LabelLg.copy(color = FetchbirdTokens.OnSurface),
                                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp)
                            ) {
                                Text("PAYLOAD SIZE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                Text(
                                    text = FormatUtils.formatBytes(probed?.contentLength),
                                    style = FetchbirdType.HeadlineSm,
                                    color = FetchbirdTokens.OnSurface
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp)
                            ) {
                                Text(if (probed?.isSocialMedia == true) "PLATFORM / DURATION" else "RANGE MODE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = if (probed?.isSocialMedia == true) {
                                        val dur = probed?.durationSeconds?.let { FormatUtils.formatEta(it) } ?: "Video"
                                        "${probed?.socialPlatform ?: "Social"} • $dur"
                                    } else {
                                        if (probed?.supportsRange == true) "206 Parallel" else "Sequential"
                                    },
                                    style = FetchbirdType.HeadlineSm,
                                    color = FetchbirdTokens.Secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (probed?.isSocialMedia == true && probed!!.formatOptions.isNotEmpty()) {
                            val currentSelected = probed!!.formatOptions.firstOrNull { it.id == probed!!.selectedFormatId }
                                ?: probed!!.formatOptions.first()
                            val showAudioOnly = currentSelected.isAudioOnly
                            val videoOptions = probed!!.formatOptions.filter { !it.isAudioOnly }
                            val audioOptions = probed!!.formatOptions.filter { it.isAudioOnly }
                            val displayedOptions = if (showAudioOnly) audioOptions else videoOptions

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val uploaderText = probed!!.uploader?.takeIf { it.isNotBlank() }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (uploaderText != null) "FORMAT • @$uploaderText" else "MEDIA FORMAT",
                                        style = FetchbirdType.LabelSm,
                                        color = FetchbirdTokens.OnSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(FetchbirdTokens.SurfaceContainerLow)
                                            .padding(3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        listOf(false to "Video", true to "Audio").forEach { (isAudioTab, tabLabel) ->
                                            val active = showAudioOnly == isAudioTab
                                            Text(
                                                text = tabLabel,
                                                style = FetchbirdType.LabelSm,
                                                color = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (active) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainerLow)
                                                    .clickable {
                                                        val targetList = if (isAudioTab) audioOptions else videoOptions
                                                        val nextOpt = targetList.firstOrNull() ?: return@clickable
                                                        val baseName = filename.substringBeforeLast('.').ifBlank { "media" }
                                                        filename = "$baseName.${nextOpt.ext}"
                                                        probed = probed?.copy(
                                                            selectedFormatId = nextOpt.id,
                                                            contentLength = nextOpt.approxSizeBytes ?: probed?.contentLength
                                                        )
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    displayedOptions.forEach { opt ->
                                        val selected = probed!!.selectedFormatId == opt.id
                                        val sizeHint = opt.approxSizeBytes?.let { " • ${FormatUtils.formatBytes(it)}" } ?: ""
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainerHigh)
                                                .clickable {
                                                    val baseName = filename.substringBeforeLast('.').ifBlank { "media" }
                                                    filename = "$baseName.${opt.ext}"
                                                    probed = probed?.copy(
                                                        selectedFormatId = opt.id,
                                                        contentLength = opt.approxSizeBytes ?: probed?.contentLength
                                                    )
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = "${opt.label}$sizeHint",
                                                style = FetchbirdType.LabelSm,
                                                color = if (selected) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurface,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (probed != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StatusBadge(
                                    if (probed!!.supportsRange) "Byte Ranges (206)" else "Single Stream",
                                    if (probed!!.supportsRange) FetchbirdTokens.Primary else FetchbirdTokens.StatusWarning,
                                    FetchbirdTokens.SurfaceContainerHighest
                                )
                                probed!!.etag?.let { etag ->
                                    StatusBadge("ETag: ${etag.take(14)}", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHighest)
                                }
                                if (urlText.isNotBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(FetchbirdTokens.SurfaceContainerHighest)
                                            .clickable { onOpenBearerHeaders(FormatUtils.extractHost(urlText)) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("+ Custom Headers", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Storage Destination (SAF)
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                Icon(Icons.Outlined.FolderSpecial, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                                Text("Storage Destination", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FetchbirdTokens.SurfaceContainerHigh)
                                    .clickable { onPickSafDirectory() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Outlined.DriveFileMove, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Browse SAF", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = settingsState.defaultSafDisplayPath,
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Storage Allocation", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                Text("${FormatUtils.formatBytes(freeBytes)} free", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                            }
                            LinearProgressIndicator(
                                progress = { (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = FetchbirdTokens.Primary,
                                trackColor = FetchbirdTokens.SurfaceContainerHighest
                            )
                        }
                    }
                }
            }

            // Transfer Strategy & Concurrency
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(20.dp))
                                Text("Transfer Strategy", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusBadge(
                                if (workerSlider.toInt() > 1) "SEGMENTED PARALLEL" else "SINGLE STREAM",
                                FetchbirdTokens.OnPrimaryContainer,
                                FetchbirdTokens.PrimaryContainer
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Parallel Connections", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                Text("${workerSlider.toInt()} chunks", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.Primary, maxLines = 1)
                            }
                            Slider(
                                value = workerSlider,
                                onValueChange = { workerSlider = it },
                                valueRange = 1f..32f,
                                colors = SliderDefaults.colors(
                                    thumbColor = FetchbirdTokens.Primary,
                                    activeTrackColor = FetchbirdTokens.Primary,
                                    inactiveTrackColor = FetchbirdTokens.SurfaceContainerHighest
                                )
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("1 (Single)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                                Text("8 (Opt)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                                Text("16", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                                Text("32 (Max)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                            }
                        }

                        // Optional SHA-256 Checksum
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = verifyChecksum,
                                    onCheckedChange = { verifyChecksum = it },
                                    colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                                )
                                Text("Verify SHA-256 digest on completion", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface)
                            }
                            if (verifyChecksum) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.SurfaceContainer)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (checksumInput.isEmpty()) {
                                            Text("Paste 64-char SHA-256 hash (optional)", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline)
                                        }
                                        BasicTextField(
                                            value = checksumInput,
                                            onValueChange = { checksumInput = it },
                                            singleLine = true,
                                            textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Icon(Icons.Outlined.Tag, contentDescription = null, tint = FetchbirdTokens.Outline, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Wi-Fi Only Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text("Download only on unmetered Wi-Fi", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface)
                                    Text("Prevent accidental metered cell usage", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = wifiOnly,
                                onCheckedChange = { wifiOnly = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = FetchbirdTokens.OnPrimary, checkedTrackColor = FetchbirdTokens.TealBase)
                            )
                        }
                    }
                }
            }

            // Action CTAs
            item {
                val resolvedUrl = FormatUtils.extractFirstHttpUrl(urlText) ?: urlText.trim()
                val validUrl = resolvedUrl.startsWith("http://", true) || resolvedUrl.startsWith("https://", true)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = validUrl,
                        onClick = {
                            onSubmit(
                                resolvedUrl,
                                filename.ifBlank { FormatUtils.extractFilenameFromUrl(resolvedUrl) },
                                workerSlider.toInt(),
                                checksumInput.takeIf { verifyChecksum && it.isNotBlank() },
                                wifiOnly,
                                true,
                                probed
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Download Now", style = FetchbirdType.HeadlineSm)
                    }

                    Button(
                        enabled = validUrl,
                        onClick = {
                            onSubmit(
                                resolvedUrl,
                                filename.ifBlank { FormatUtils.extractFilenameFromUrl(resolvedUrl) },
                                workerSlider.toInt(),
                                checksumInput.takeIf { verifyChecksum && it.isNotBlank() },
                                wifiOnly,
                                false,
                                probed
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurface),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add to Queue", style = FetchbirdType.LabelLg)
                    }
                }
            }
        }
    }
}
