package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SettingsDivider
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
    var optionsExpanded by remember { mutableStateOf(false) }

    var isProbing by remember { mutableStateOf(false) }
    var probed by remember { mutableStateOf<ProbeMetadata?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }

    var storageStats by remember { mutableStateOf(0L to 1L) }
    LaunchedEffect(Unit) {
        storageStats = withContext(Dispatchers.IO) { SafManager.getStorageStats(context) }
    }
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
                probeError = err.message ?: "Could not check link"
            }
            isProbing = false
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            runProbe(initialUrl)
        }
    }

    val resolvedUrl = FormatUtils.extractFirstHttpUrl(urlText) ?: urlText.trim()
    val validUrl = resolvedUrl.startsWith("http://", true) || resolvedUrl.startsWith("https://", true)

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(
                title = "New download",
                onBack = onBack,
                trailing = {
                    if (urlText.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                urlText = ""
                                filename = ""
                                probed = null
                                probeError = null
                            },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                contentDescription = "Clear link",
                                tint = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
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
            // Link Input Card
            item(key = "url_card", contentType = "url") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Download link",
                                style = FetchbirdType.SectionHeading,
                                color = FetchbirdTokens.OnSurface
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val rawClip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                    val clip = FormatUtils.extractFirstHttpUrl(rawClip)
                                    if (!clip.isNullOrBlank()) {
                                        urlText = clip
                                        filename = FormatUtils.extractFilenameFromUrl(clip)
                                        runProbe(clip)
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Paste", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                                .clip(FetchBirdShapes.Input)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                                .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = if (urlText.startsWith("https://", true)) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                            Box(modifier = Modifier.weight(1f)) {
                                if (urlText.isEmpty()) {
                                    Text(
                                        text = "Paste HTTP(S) or video link",
                                        style = FetchbirdType.Body,
                                        color = FetchbirdTokens.OnSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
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
                                    textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
                                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SecondaryButton(
                                text = if (isProbing) "Checking..." else "Check link",
                                onClick = { runProbe(urlText) },
                                enabled = validUrl && !isProbing,
                                icon = Icons.Outlined.VerifiedUser,
                                modifier = Modifier.weight(1f)
                            )
                            SecondaryButton(
                                text = "Web media",
                                onClick = onOpenBrowserSniffer,
                                icon = Icons.Outlined.Language,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Quick tools & sample links
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
                            Surface(
                                color = FetchbirdTokens.SurfaceContainer,
                                shape = FetchBirdShapes.Chip,
                                border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                                modifier = Modifier
                                    .clip(FetchBirdShapes.Chip)
                                    .clickable { onOpenBatchImport() }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Batch import", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurface)
                                }
                            }
                            listOf(
                                "Sample 10 MB" to "https://proof.ovh.net/files/10Mb.dat",
                                "Sample 100 MB" to "https://ash-speed.hetzner.com/100MB.bin"
                            ).forEach { (label, presetUrl) ->
                                Surface(
                                    color = FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                                    modifier = Modifier
                                        .clip(FetchBirdShapes.Chip)
                                        .clickable {
                                            urlText = presetUrl
                                            filename = FormatUtils.extractFilenameFromUrl(presetUrl)
                                            runProbe(presetUrl)
                                        }
                                ) {
                                    Text(
                                        text = label,
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Link Inspection, File Name & Media Format Selector
            item(key = "file_meta_card", contentType = "metadata") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (isProbing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = FetchbirdTokens.Primary)
                                }
                                Text(
                                    text = when {
                                        isProbing -> "Checking link details..."
                                        probed?.isSocialMedia == true -> "${probed!!.socialPlatform ?: "Media"} ready"
                                        probed != null -> "Link ready · ${FormatUtils.formatBytes(probed!!.contentLength)}"
                                        probeError != null -> "Check failed"
                                        else -> "File details"
                                    },
                                    style = FetchbirdType.SectionHeading,
                                    color = if (probeError != null) FetchbirdTokens.Error else FetchbirdTokens.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (probed != null) {
                                StatusIndicator(
                                    text = if (probed!!.supportsRange) "Resumable" else "Single stream",
                                    textColor = FetchbirdTokens.Primary,
                                    containerColor = FetchbirdTokens.PrimaryContainer
                                )
                            }
                        }

                        if (probeError != null) {
                            Text(probeError!!, style = FetchbirdType.Supporting, color = FetchbirdTokens.Error)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("File name", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                                    .clip(FetchBirdShapes.Input)
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                                    .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (filename.isEmpty()) {
                                        Text("Enter file name", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurfaceVariant)
                                    }
                                    BasicTextField(
                                        value = filename,
                                        onValueChange = { filename = it },
                                        singleLine = true,
                                        textStyle = FetchbirdType.ItemTitle.copy(color = FetchbirdTokens.OnSurface),
                                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        if (probed?.isSocialMedia == true && probed!!.formatOptions.isNotEmpty()) {
                            val currentSelected = probed!!.formatOptions.firstOrNull { it.id == probed!!.selectedFormatId }
                                ?: probed!!.formatOptions.first()
                            val showAudioOnly = currentSelected.isAudioOnly
                            val videoOptions = probed!!.formatOptions.filter { !it.isAudioOnly }
                            val audioOptions = probed!!.formatOptions.filter { it.isAudioOnly }
                            val displayedOptions = if (showAudioOnly) audioOptions else videoOptions

                            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Format & quality",
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(FetchBirdShapes.Chip)
                                            .background(FetchbirdTokens.SurfaceContainer)
                                            .padding(3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        listOf(false to "Video", true to "Audio").forEach { (isAudioTab, tabLabel) ->
                                            val active = showAudioOnly == isAudioTab
                                            Text(
                                                text = tabLabel,
                                                style = FetchbirdType.Supporting,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(if (active) FetchbirdTokens.Primary else FetchbirdTokens.SurfaceContainer)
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
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                ) {
                                    displayedOptions.forEach { opt ->
                                        val selected = probed!!.selectedFormatId == opt.id
                                        val sizeHint = opt.approxSizeBytes?.let { " · ${FormatUtils.formatBytes(it)}" } ?: ""
                                        Surface(
                                            color = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                                            shape = FetchBirdShapes.Chip,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 40.dp)
                                                .clip(FetchBirdShapes.Chip)
                                                .clickable {
                                                    val baseName = filename.substringBeforeLast('.').ifBlank { "media" }
                                                    filename = "$baseName.${opt.ext}"
                                                    probed = probed?.copy(
                                                        selectedFormatId = opt.id,
                                                        contentLength = opt.approxSizeBytes ?: probed?.contentLength
                                                    )
                                                }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                if (selected) {
                                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                }
                                                Text(
                                                    text = "${opt.label}$sizeHint",
                                                    style = FetchbirdType.Supporting,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurface,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Storage Folder Card
            item(key = "storage_card", contentType = "storage") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.FolderSpecial, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Column {
                                    Text("Save folder", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                    Text(
                                        text = settingsState.defaultSafDisplayPath,
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            TextButton(
                                onClick = onPickSafDirectory,
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Change", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = FetchbirdTokens.Primary,
                            trackColor = FetchbirdTokens.SurfaceContainer
                        )
                        Text(
                            text = "${FormatUtils.formatBytes(freeBytes)} available",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            // Collapsible Download Options
            item(key = "advanced_options", contentType = "options") {
                FetchBirdCard(contentPadding = PaddingValues(0.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Button) { optionsExpanded = !optionsExpanded }
                            .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                            Spacer(modifier = Modifier.width(FetchBirdSpacing.Md))
                            Column {
                                Text("Download options", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                Text(
                                    text = "${workerSlider.toInt()} connections · " + if (wifiOnly) "Wi-Fi only" else "Any network",
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (optionsExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = if (optionsExpanded) "Hide options" else "Show options",
                            tint = FetchbirdTokens.OnSurfaceVariant
                        )
                    }

                    AnimatedVisibility(
                        visible = optionsExpanded,
                        enter = expandVertically(tween(220, easing = FetchBirdMotion.EmphasizedDecelerate)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(180, easing = FetchBirdMotion.EmphasizedAccelerate)) + fadeOut(tween(120))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SettingsDivider()
                            Column(
                                modifier = Modifier.padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                                verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Parallel connections", style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface)
                                    Text("${workerSlider.toInt()}", style = FetchbirdType.MonoMetricMd, color = FetchbirdTokens.Primary)
                                }
                                Slider(
                                    value = workerSlider,
                                    onValueChange = { workerSlider = it },
                                    valueRange = 1f..32f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = FetchbirdTokens.Primary,
                                        activeTrackColor = FetchbirdTokens.Primary,
                                        inactiveTrackColor = FetchbirdTokens.SurfaceContainerHigh
                                    )
                                )
                            }

                            SettingsDivider()

                            SettingsToggleRow(
                                title = "Require Wi-Fi only",
                                subtitle = "Wait until connected to Wi-Fi before downloading",
                                icon = Icons.Outlined.Wifi,
                                checked = wifiOnly,
                                onCheckedChange = { wifiOnly = it }
                            )

                            SettingsDivider()

                            SettingsToggleRow(
                                title = "Verify SHA-256 checksum",
                                subtitle = "Check file integrity when download finishes",
                                icon = Icons.Outlined.VerifiedUser,
                                checked = verifyChecksum,
                                onCheckedChange = { verifyChecksum = it }
                            )

                            if (verifyChecksum) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = FetchBirdSpacing.Lg, end = FetchBirdSpacing.Lg, bottom = FetchBirdSpacing.Md)
                                        .heightIn(min = 44.dp)
                                        .clip(FetchBirdShapes.Chip)
                                        .background(FetchbirdTokens.SurfaceContainer)
                                        .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                                        .padding(horizontal = FetchBirdSpacing.Md, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (checksumInput.isEmpty()) {
                                            Text("Paste expected 64-character SHA-256 hash", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                                        }
                                        BasicTextField(
                                            value = checksumInput,
                                            onValueChange = { checksumInput = it },
                                            singleLine = true,
                                            textStyle = FetchbirdType.MonoLog.copy(color = FetchbirdTokens.OnSurface),
                                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Icon(Icons.Outlined.Tag, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }

                            SettingsDivider()

                            SettingsRow(
                                title = "Custom HTTP headers",
                                subtitle = if (urlText.isNotBlank()) "Configure headers for ${FormatUtils.extractHost(urlText)}" else "Add bearer tokens or custom request headers",
                                icon = Icons.Outlined.Http,
                                enabled = urlText.isNotBlank(),
                                onClick = { onOpenBearerHeaders(FormatUtils.extractHost(urlText)) }
                            )
                        }
                    }
                }
            }

            // Primary / Secondary Submit Buttons
            item(key = "submit_ctas", contentType = "cta") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    PrimaryButton(
                        text = "Download now",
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
                        enabled = validUrl,
                        icon = Icons.Outlined.Download,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecondaryButton(
                        text = "Add to queue",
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
                        enabled = validUrl,
                        icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
