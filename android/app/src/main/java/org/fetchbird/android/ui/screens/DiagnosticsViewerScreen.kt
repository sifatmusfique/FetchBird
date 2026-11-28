package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.outlined.DataArray
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.core.security.DiagnosticsRedactor
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.EventLevel
import org.fetchbird.android.domain.model.TransferEventItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.CompactIconAction
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.FetchbirdToggleRow
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun DiagnosticsViewerScreen(
    events: List<TransferEventItem>,
    totalCount: Int,
    settingsState: AppSettingsState,
    onUpdateRedaction: (tokens: Boolean, ipsAndSigs: Boolean, paths: Boolean) -> Unit,
    onExportZip: suspend (Boolean, Boolean, Boolean) -> Uri,
    onBuildRedactedJson: suspend (Boolean, Boolean, Boolean) -> String,
    onPurgeEvents: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedLevel by remember { mutableStateOf<EventLevel?>(null) }
    var selectedDomain by remember { mutableStateOf("All Domains") }

    val filtered = remember(events, selectedLevel, selectedDomain, searchQuery) {
        events.filter { ev ->
            (selectedLevel == null || ev.level == selectedLevel) &&
                (selectedDomain == "All Domains" || ev.domain == selectedDomain) &&
                (searchQuery.isBlank() ||
                    ev.eventType.contains(searchQuery, true) ||
                    ev.messageRedacted.contains(searchQuery, true) ||
                    (ev.errorCode?.contains(searchQuery, true) == true))
        }
    }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = { FetchbirdStackTopBar(title = "Diagnostic Event Viewer", onBack = onBack) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header & Ring Buffer
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Icon(Icons.Outlined.Terminal, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(20.dp))
                            Text("Diagnostic Logs & Events", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StatusBadge("OFFLINE AUDIT", FetchbirdTokens.Primary, FetchbirdTokens.SurfaceContainerHigh)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Icon(Icons.Outlined.DataArray, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(15.dp))
                            Text("SQLite transfer_events • Ring Buffer", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("$totalCount / 10,000", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurface, maxLines = 1)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = FetchbirdTokens.Outline, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text("Filter by error code, task ID, or keyword...", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            CompactIconAction(
                                onClick = { searchQuery = "" },
                                contentDescription = "Clear",
                                icon = Icons.Outlined.Backspace,
                                tint = FetchbirdTokens.Outline,
                                size = 26.dp,
                                iconSize = 16.dp,
                                containerColor = Color.Transparent
                            )
                        }
                    }
                }
            }

            // Level & Domain Filter Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val levels = listOf(null to "ALL (${events.size})") + EventLevel.entries.map { lvl ->
                            lvl to "${lvl.name} (${events.count { it.level == lvl }})"
                        }
                        levels.forEach { (lvl, label) ->
                            val selected = selectedLevel == lvl
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer)
                                    .clickable { selectedLevel = lvl }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(label, style = FetchbirdType.LabelSm, color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All Domains", "Rust Engine", "HTTP/TLS", "SAF/Storage", "JobScheduler UIDT").forEach { dom ->
                            val selected = selectedDomain == dom
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) FetchbirdTokens.SurfaceContainerHigh else FetchbirdTokens.SurfaceContainerLow)
                                    .clickable { selectedDomain = dom }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(dom, style = FetchbirdType.LabelSm, color = if (selected) FetchbirdTokens.OnSurface else FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Sanitization & Redaction Policy
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.PrimaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.OnPrimaryContainer, modifier = Modifier.size(18.dp))
                            }
                            Column {
                                Text("Sanitization & Redaction Policy", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                                Text("Enforces zero-leak guarantees before exporting.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                        FetchbirdToggleRow(
                            title = "Redact Bearer Tokens & Passwords",
                            subtitle = "Replaces auth headers with [REDACTED_SECRET]",
                            checked = settingsState.redactBearerTokens,
                            onCheckedChange = { onUpdateRedaction(it, settingsState.maskHostIpAndSignatures, settingsState.anonymizeFilePaths) }
                        )
                        FetchbirdToggleRow(
                            title = "Mask Host IP & Query Signatures",
                            subtitle = "Redacts signed URL tokens & IPv4 addresses",
                            checked = settingsState.maskHostIpAndSignatures,
                            onCheckedChange = { onUpdateRedaction(settingsState.redactBearerTokens, it, settingsState.anonymizeFilePaths) }
                        )
                        FetchbirdToggleRow(
                            title = "Anonymize File Paths & Filenames",
                            subtitle = "Hashes local storage paths to UUID representations",
                            checked = settingsState.anonymizeFilePaths,
                            onCheckedChange = { onUpdateRedaction(settingsState.redactBearerTokens, settingsState.maskHostIpAndSignatures, it) }
                        )
                    }
                }
            }

            // Event Stream Header
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Icon(Icons.Outlined.ViewTimeline, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(15.dp))
                        Text("LOCAL STREAM (${filtered.size} SHOWN)", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("SQLite WAL", style = FetchbirdType.LabelSm, color = FetchbirdTokens.TealBase, maxLines = 1)
                }
            }

            items(filtered.take(40), key = { it.id }, contentType = { "event_card" }) { ev ->
                val (lvlFg, lvlBg) = when (ev.level) {
                    EventLevel.ERROR -> FetchbirdTokens.Error to FetchbirdTokens.ErrorContainer
                    EventLevel.WARN -> FetchbirdTokens.StatusWarning to FetchbirdTokens.TertiaryContainer.copy(alpha = 0.4f)
                    EventLevel.INFO -> FetchbirdTokens.Primary to FetchbirdTokens.PrimaryContainer.copy(alpha = 0.4f)
                    EventLevel.DEBUG -> FetchbirdTokens.Outline to FetchbirdTokens.SurfaceContainerHighest
                }
                val displayMsg = DiagnosticsRedactor.redact(
                    ev.messageRedacted,
                    settingsState.redactBearerTokens,
                    settingsState.maskHostIpAndSignatures,
                    settingsState.anonymizeFilePaths
                )
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                StatusBadge(ev.level.name, lvlFg, lvlBg)
                                Text(ev.eventType, style = FetchbirdType.LabelSm, color = lvlFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(FormatUtils.formatTimeOfDay(ev.occurredAt), style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1)
                        }
                        Text("${ev.domain} • ${ev.taskLabel}", style = FetchbirdType.LabelSm, color = FetchbirdTokens.SkyAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(displayMsg, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    val json = """{"id":${ev.id},"ts":${ev.occurredAt},"level":"${ev.level}","type":"${ev.eventType}","msg":"$displayMsg"}"""
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Event JSON", json))
                                    Toast.makeText(context, "Event JSON copied", Toast.LENGTH_SHORT).show()
                                }.padding(4.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy Raw JSON", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // SQLite Telemetry & Export Actions
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.Storage, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(18.dp))
                                Text("SQLite Telemetry Engine", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("HEALTHY", style = FetchbirdType.LabelSm, color = FetchbirdTokens.StatusSuccess, maxLines = 1)
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    val uri = onExportZip(
                                        settingsState.redactBearerTokens,
                                        settingsState.maskHostIpAndSignatures,
                                        settingsState.anonymizeFilePaths
                                    )
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/zip"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Export Sanitized Diagnostics"))
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.PrimaryContainer, contentColor = FetchbirdTokens.OnPrimary),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Outlined.Archive, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export Sanitized Bundle (.zip)", style = FetchbirdType.LabelLg)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val json = onBuildRedactedJson(
                                            settingsState.redactBearerTokens,
                                            settingsState.maskHostIpAndSignatures,
                                            settingsState.anonymizeFilePaths
                                        )
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Diagnostics JSON", json))
                                        Toast.makeText(context, "Redacted JSON copied", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainer, contentColor = FetchbirdTokens.OnSurface),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(Icons.Outlined.CopyAll, contentDescription = null, tint = FetchbirdTokens.SecondaryFixed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy JSON", style = FetchbirdType.LabelSm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = onPurgeEvents,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.ErrorContainer.copy(alpha = 0.25f), contentColor = FetchbirdTokens.Error),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = FetchbirdTokens.StatusError, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Purge History", style = FetchbirdType.LabelSm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
