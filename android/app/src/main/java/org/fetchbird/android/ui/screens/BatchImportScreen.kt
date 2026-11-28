package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun BatchImportScreen(
    settingsState: AppSettingsState,
    onPickSafDirectory: () -> Unit,
    onImportUrls: (urls: List<String>, wifiOnly: Boolean, startImmediately: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var wifiOnly by remember { mutableStateOf(true) }
    var dispatchMode by remember { mutableIntStateOf(2) } // 0=Paused, 1=Sequential, 2=Concurrent
    var selectedIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

    val parsedLines = remember(rawText) {
        rawText.lines()
            .map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }
    val uniqueUrls = remember(parsedLines) { parsedLines.distinct() }
    val dupeCount = parsedLines.size - uniqueUrls.size

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                rawText = if (rawText.isBlank()) content else "$rawText\n$content"
                selectedIndices = emptySet()
            }
        }
    }

    fun isUrlSelected(index: Int): Boolean =
        selectedIndices.isEmpty() || selectedIndices.contains(index)

    val activeSelection = uniqueUrls.filterIndexed { index, _ -> isUrlSelected(index) }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(
                title = "Batch URL Import",
                onBack = onBack,
                trailing = {
                    Row {
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
                            if (!text.isNullOrBlank()) {
                                rawText = if (rawText.isBlank()) text else "$rawText\n$text"
                            }
                        }) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste", tint = FetchbirdTokens.OnSurfaceVariant)
                        }
                        IconButton(onClick = { rawText = "" }) {
                            Icon(Icons.Outlined.Backspace, contentDescription = "Clear", tint = FetchbirdTokens.Error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Source Pill Tabs
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(FetchbirdTokens.PrimaryContainer)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                if (!text.isNullOrBlank()) rawText = text
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.OnPrimaryContainer, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Paste Clipboard", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnPrimaryContainer)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(FetchbirdTokens.SurfaceContainerHigh)
                            .clickable { filePicker.launch(arrayOf("text/plain", "*/*")) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.FileOpen, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Import .TXT/.M3U", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurfaceVariant)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(FetchbirdTokens.SurfaceContainerHigh)
                            .clickable {
                                rawText = "https://proof.ovh.net/files/1Mb.dat\nhttps://proof.ovh.net/files/10Mb.dat"
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sample", style = FetchbirdType.LabelMd, color = FetchbirdTokens.Secondary)
                    }
                }
            }

            // Terminal RAW STREAM BUFFER
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FetchbirdTokens.SurfaceContainerHigh)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.SkyAccent, modifier = Modifier.size(16.dp))
                                Text("RAW STREAM BUFFER (RFC-3986)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${uniqueUrls.size} VALID", style = FetchbirdType.LabelSm, color = FetchbirdTokens.StatusSuccess, maxLines = 1)
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(12.dp)
                        ) {
                            if (rawText.isEmpty()) {
                                Text(
                                    "Paste one HTTP/HTTPS URL per line...",
                                    style = FetchbirdType.BodySm,
                                    color = FetchbirdTokens.Outline
                                )
                            }
                            BasicTextField(
                                value = rawText,
                                onValueChange = { rawText = it },
                                textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FetchbirdTokens.SurfaceContainer)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(FetchbirdTokens.SurfaceContainerHigh)
                                    .clickable { rawText = uniqueUrls.joinToString("\n") }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Outlined.CleaningServices, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("De-duplicate ($dupeCount dupes)", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${uniqueUrls.size} valid links", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Secondary, maxLines = 1)
                        }
                    }
                }
            }

            // Pre-flight Validation + SAF Picker
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                Icon(Icons.Outlined.Verified, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(18.dp))
                                Text("Pre-flight Validation Pass", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusBadge("Verified ${uniqueUrls.size}", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer.copy(alpha = 0.4f))
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = FetchbirdTokens.Tertiary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text("SAF DESTINATION", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline)
                                    Text(settingsState.defaultSafDisplayPath, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Text(
                                text = "CHANGE",
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.Primary,
                                modifier = Modifier.clickable { onPickSafDirectory() }.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Parsed Items List
            itemsIndexed(uniqueUrls) { index, url ->
                val checked = isUrlSelected(index)
                Surface(
                    color = FetchbirdTokens.SurfaceContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = if (selectedIndices.isEmpty()) uniqueUrls.indices.toMutableSet() else selectedIndices.toMutableSet()
                                if (checked) next.remove(index) else next.add(index)
                                selectedIndices = next
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.TealBase)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(FormatUtils.extractFilenameFromUrl(url), style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(FormatUtils.extractHost(url), style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline, maxLines = 1)
                        }
                        StatusBadge(
                            if (url.startsWith("https://", true)) "TLS" else "HTTP",
                            FetchbirdTokens.Primary,
                            FetchbirdTokens.SurfaceContainerLow
                        )
                    }
                }
            }

            // Queue Dispatch Policy + Submit
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Queue Dispatch Policy", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLowest)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Add Paused", "Sequential", "Concurrent").forEachIndexed { idx, label ->
                                val active = dispatchMode == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) FetchbirdTokens.TealBase else FetchbirdTokens.SurfaceContainerLowest)
                                        .clickable { dispatchMode = idx }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = FetchbirdType.LabelSm,
                                        color = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { wifiOnly = !wifiOnly },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
                                Text("Wi-Fi Only Dispatch", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Checkbox(checked = wifiOnly, onCheckedChange = { wifiOnly = it }, colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.TealBase))
                        }

                        Button(
                            enabled = activeSelection.isNotEmpty(),
                            onClick = { onImportUrls(activeSelection, wifiOnly, dispatchMode != 0) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Queue ${activeSelection.size} Downloads", style = FetchbirdType.HeadlineSm)
                        }
                        Button(
                            enabled = activeSelection.isNotEmpty(),
                            onClick = { onImportUrls(activeSelection, wifiOnly, true) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.Secondary),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("START ALL IMMEDIATELY", style = FetchbirdType.LabelMd)
                        }
                    }
                }
            }
        }
    }
}
