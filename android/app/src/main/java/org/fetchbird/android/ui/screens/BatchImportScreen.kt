package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.TorrentUrlClassifier
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsRow
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun BatchImportScreen(
    settingsState: AppSettingsState,
    onPickSafDirectory: () -> Unit,
    onImportUrls: (urls: List<String>, wifiOnly: Boolean, dispatchMode: Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var wifiOnly by remember { mutableStateOf(settingsState.wifiOnlyLargeFiles) }
    var dispatchMode by remember { mutableIntStateOf(2) } // 0=Paused, 1=Sequential, 2=Concurrent
    var deselectedUrls by remember { mutableStateOf<Set<String>>(emptySet()) }

    val parsedLines = remember(rawText) {
        rawText.lines()
            .mapNotNull { FormatUtils.extractFirstDownloadableUrl(it) ?: it.trim().takeIf { line ->
                line.startsWith("http://", true) ||
                    line.startsWith("https://", true) ||
                    TorrentUrlClassifier.isMagnetUri(line)
            } }
    }
    val uniqueUrls = remember(parsedLines) { parsedLines.distinct() }
    val dupeCount = parsedLines.size - uniqueUrls.size

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                rawText = if (rawText.isBlank()) content else "$rawText\n$content"
                deselectedUrls = emptySet()
            }
        }
    }

    fun isUrlSelected(url: String): Boolean = url !in deselectedUrls

    val activeSelection = remember(uniqueUrls, deselectedUrls) {
        uniqueUrls.filter { isUrlSelected(it) }
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(
                title = "Batch import",
                onBack = onBack,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                if (!text.isNullOrBlank()) {
                                    rawText = if (rawText.isBlank()) text else "$rawText\n$text"
                                }
                            },
                            modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                        ) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste links", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                        if (rawText.isNotEmpty()) {
                            IconButton(
                                onClick = { rawText = "" },
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Clear links", tint = FetchbirdTokens.Error)
                            }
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
            // Quick Source Actions
            item(key = "batch_sources", contentType = "chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                ) {
                    Surface(
                        color = FetchbirdTokens.PrimaryContainer,
                        shape = FetchBirdShapes.Chip,
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(FetchBirdShapes.Chip)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                if (!text.isNullOrBlank()) rawText = text
                            }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.OnPrimaryContainer, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Paste from clipboard", style = FetchbirdType.NavLabel, color = FetchbirdTokens.OnPrimaryContainer)
                        }
                    }
                    Surface(
                        color = FetchbirdTokens.Surface,
                        shape = FetchBirdShapes.Chip,
                        border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(FetchBirdShapes.Chip)
                            .clickable { filePicker.launch(arrayOf("text/plain", "*/*")) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.FileOpen, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import file (.txt / .m3u)", style = FetchbirdType.NavLabel, color = FetchbirdTokens.OnSurface)
                        }
                    }
                    Surface(
                        color = FetchbirdTokens.Surface,
                        shape = FetchBirdShapes.Chip,
                        border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(FetchBirdShapes.Chip)
                            .clickable {
                                rawText = "https://proof.ovh.net/files/1Mb.dat\nhttps://proof.ovh.net/files/10Mb.dat"
                            }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sample", style = FetchbirdType.NavLabel, color = FetchbirdTokens.OnSurface)
                        }
                    }
                }
            }

            // Link List Text Input
            item(key = "batch_editor", contentType = "editor") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Links", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
                            StatusIndicator(
                                text = "${uniqueUrls.size} valid",
                                textColor = if (uniqueUrls.isNotEmpty()) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnSurfaceVariant,
                                containerColor = if (uniqueUrls.isNotEmpty()) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.SurfaceContainer
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(FetchBirdShapes.Input)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                                .padding(FetchBirdSpacing.Md)
                        ) {
                            if (rawText.isEmpty()) {
                                Text(
                                    "Paste one HTTP or HTTPS link per line",
                                    style = FetchbirdType.Body,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                            BasicTextField(
                                value = rawText,
                                onValueChange = { rawText = it },
                                textStyle = FetchbirdType.MonoLog.copy(color = FetchbirdTokens.OnSurface),
                                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (dupeCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("$dupeCount duplicate link(s) hidden", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                TextButton(onClick = { rawText = uniqueUrls.joinToString("\n") }) {
                                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp), tint = FetchbirdTokens.Primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Clean text", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                                }
                            }
                        }
                    }
                }
            }

            // Save Location Row
            item(key = "batch_saf", contentType = "saf") {
                SettingsGroup {
                    SettingsRow(
                        title = "Save folder",
                        subtitle = settingsState.defaultSafDisplayPath,
                        valueText = "Change",
                        icon = Icons.Outlined.FolderOpen,
                        onClick = onPickSafDirectory
                    )
                }
            }

            if (uniqueUrls.isNotEmpty()) {
                item(key = "batch_items_hdr", contentType = "header") {
                    SectionHeader(title = "Selected links (${activeSelection.size} of ${uniqueUrls.size})")
                }
            }

            itemsIndexed(uniqueUrls, key = { _, url -> url }) { _, url ->
                val checked = isUrlSelected(url)
                val isMagnet = TorrentUrlClassifier.isMagnetUri(url)
                val title = if (isMagnet) TorrentUrlClassifier.extractDisplayNameFromMagnet(url) else FormatUtils.extractFilenameFromUrl(url)
                val subtitle = if (isMagnet) "BitTorrent Magnet URI" else FormatUtils.extractHost(url)
                val schemeLabel = when {
                    isMagnet -> "MAGNET"
                    url.startsWith("https://", true) -> "HTTPS"
                    else -> "HTTP"
                }
                FetchBirdCard(
                    contentPadding = PaddingValues(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Sm),
                    modifier = Modifier.clickable {
                        deselectedUrls = if (checked) deselectedUrls + url else deselectedUrls - url
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                        )
                        Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                        Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                            Text(title, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(subtitle, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StatusIndicator(
                            text = schemeLabel,
                            textColor = FetchbirdTokens.Primary,
                            containerColor = FetchbirdTokens.PrimaryContainer
                        )
                    }
                }
            }

            // Queue Options & Actions
            item(key = "batch_options", contentType = "options") {
                SettingsGroup(title = "Queue behavior") {
                    Column(
                        modifier = Modifier.padding(FetchBirdSpacing.Lg),
                        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        Surface(
                            color = FetchbirdTokens.SurfaceContainer,
                            shape = FetchBirdShapes.Input,
                            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(FetchBirdSpacing.Xs),
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                            ) {
                                listOf("Paused", "One by one", "Parallel").forEachIndexed { idx, label ->
                                    val active = dispatchMode == idx
                                    Surface(
                                        color = if (active) FetchbirdTokens.Surface else FetchbirdTokens.SurfaceContainer,
                                        shape = FetchBirdShapes.Chip,
                                        border = if (active) BorderStroke(1.dp, FetchbirdTokens.OutlineVariant) else null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(FetchBirdShapes.Chip)
                                            .clickable(role = Role.Tab) { dispatchMode = idx }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = label,
                                                style = FetchbirdType.Supporting,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (active) FetchbirdTokens.OnSurface else FetchbirdTokens.OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Require Wi-Fi only",
                        subtitle = "Hold batch downloads when on mobile data",
                        icon = Icons.Outlined.Wifi,
                        checked = wifiOnly,
                        onCheckedChange = { wifiOnly = it }
                    )
                }
            }

            item(key = "batch_ctas", contentType = "cta") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    PrimaryButton(
                        text = if (dispatchMode == 0) "Add ${activeSelection.size} to queue (paused)" else "Start ${activeSelection.size} downloads",
                        enabled = activeSelection.isNotEmpty(),
                        icon = Icons.Outlined.CloudDownload,
                        onClick = { onImportUrls(activeSelection, wifiOnly, dispatchMode) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dispatchMode == 0) {
                        SecondaryButton(
                            text = "Start all immediately",
                            enabled = activeSelection.isNotEmpty(),
                            onClick = { onImportUrls(activeSelection, wifiOnly, 2) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
