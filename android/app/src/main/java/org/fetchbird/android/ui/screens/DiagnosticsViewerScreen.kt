package org.fetchbird.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.R
import org.fetchbird.android.core.security.DiagnosticsRedactor
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.EventLevel
import org.fetchbird.android.domain.model.TransferEventItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.FilterChipGroup
import org.fetchbird.android.ui.components.FilterChipItem
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SearchField
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType
import org.fetchbird.android.ui.util.DiagnosticEventFormatter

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
    var showPurgeConfirm by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    val filtered = remember(events, selectedLevel, selectedDomain, searchQuery) {
        events.filter { ev ->
            val domainMatch = when (selectedDomain) {
                "All Domains" -> true
                "Rust Engine" -> ev.domain == "Rust Engine" || ev.domain == "Download engine"
                else -> ev.domain == selectedDomain
            }
            (selectedLevel == null || ev.level == selectedLevel) &&
                domainMatch &&
                (searchQuery.isBlank() ||
                    ev.eventType.contains(searchQuery, true) ||
                    ev.messageRedacted.contains(searchQuery, true) ||
                    ev.taskLabel.contains(searchQuery, true) ||
                    (ev.errorCode?.contains(searchQuery, true) == true))
        }
    }

    val chipAllLabel = stringResource(R.string.sniffer_filter_all)
    val levelChips = remember(events, chipAllLabel) {
        listOf(FilterChipItem<EventLevel?>(null, chipAllLabel, events.size)) +
            EventLevel.entries.map { lvl ->
                FilterChipItem<EventLevel?>(
                    value = lvl,
                    label = lvl.name.lowercase().replaceFirstChar { it.uppercase() },
                    count = events.count { it.level == lvl },
                    isAlert = lvl == EventLevel.ERROR
                )
            }
    }

    if (showPurgeConfirm) {
        ConfirmationDialog(
            title = stringResource(R.string.diag_confirm_purge_title),
            message = stringResource(R.string.diag_confirm_purge_msg, totalCount),
            confirmLabel = stringResource(R.string.action_clear_logs),
            isDestructive = true,
            onConfirm = {
                onPurgeEvents()
                showPurgeConfirm = false
            },
            onDismiss = { showPurgeConfirm = false }
        )
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(
                title = stringResource(R.string.diag_header_title),
                onBack = onBack
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                horizontal = FetchBirdSpacing.ScreenHorizontal,
                vertical = FetchBirdSpacing.Md
            ),
            verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
        ) {
            // Summary & Search
            item(key = "diag_overview", contentType = "overview") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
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
                                    text = stringResource(R.string.diag_local_store_title),
                                    style = FetchbirdType.ItemTitle,
                                    color = FetchbirdTokens.OnSurface
                                )
                                Text(
                                    text = stringResource(R.string.diag_local_store_subtitle),
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                            Text(
                                text = "$totalCount / 10,000",
                                style = FetchbirdType.MonoMetricSm,
                                color = FetchbirdTokens.Primary
                            )
                        }

                        SearchField(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = stringResource(R.string.diag_search_hint)
                        )
                    }
                }
            }

            // Export & Maintenance Actions
            item(key = "diag_actions", contentType = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    PrimaryButton(
                        text = stringResource(R.string.diag_export_zip),
                        onClick = {
                            if (isExporting) return@PrimaryButton
                            isExporting = true
                            scope.launch {
                                runCatching {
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
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, context.getString(R.string.diag_export_chooser))
                                    )
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        err.message ?: context.getString(R.string.diag_export_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                isExporting = false
                            }
                        },
                        enabled = events.isNotEmpty() && !isExporting,
                        icon = Icons.Outlined.Archive,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        SecondaryButton(
                            text = stringResource(R.string.diag_copy_json),
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        val json = onBuildRedactedJson(
                                            settingsState.redactBearerTokens,
                                            settingsState.maskHostIpAndSignatures,
                                            settingsState.anonymizeFilePaths
                                        )
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Diagnostics JSON", json))
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.diag_copied_json_toast),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }.onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            err.message ?: context.getString(R.string.diag_copy_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            enabled = events.isNotEmpty(),
                            icon = Icons.Outlined.ContentCopy,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { showPurgeConfirm = true },
                            enabled = events.isNotEmpty(),
                            shape = FetchBirdShapes.Button,
                            border = BorderStroke(
                                1.dp,
                                if (events.isNotEmpty()) FetchbirdTokens.OutlineVariant
                                else FetchbirdTokens.OutlineVariant.copy(alpha = 0.4f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = FetchbirdTokens.Error,
                                disabledContentColor = FetchbirdTokens.Outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = FetchBirdDimensions.ButtonHeight)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteForever,
                                contentDescription = null,
                                modifier = Modifier.size(FetchBirdIconSizes.Sm)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_clear_logs), style = FetchbirdType.ButtonLabel)
                        }
                    }
                }
            }

            // Redaction Policy Group
            item(key = "redaction_group", contentType = "settings") {
                SettingsGroup(title = stringResource(R.string.diag_privacy_group_title)) {
                    SettingsToggleRow(
                        title = stringResource(R.string.diag_redact_tokens_title),
                        subtitle = stringResource(R.string.diag_redact_tokens_subtitle),
                        checked = settingsState.redactBearerTokens,
                        onCheckedChange = {
                            onUpdateRedaction(it, settingsState.maskHostIpAndSignatures, settingsState.anonymizeFilePaths)
                        }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = stringResource(R.string.diag_mask_ips_title),
                        subtitle = stringResource(R.string.diag_mask_ips_subtitle),
                        checked = settingsState.maskHostIpAndSignatures,
                        onCheckedChange = {
                            onUpdateRedaction(settingsState.redactBearerTokens, it, settingsState.anonymizeFilePaths)
                        }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = stringResource(R.string.diag_anonymize_paths_title),
                        subtitle = stringResource(R.string.diag_anonymize_paths_subtitle),
                        checked = settingsState.anonymizeFilePaths,
                        onCheckedChange = {
                            onUpdateRedaction(settingsState.redactBearerTokens, settingsState.maskHostIpAndSignatures, it)
                        }
                    )
                }
            }

            // Filters
            item(key = "diag_filters", contentType = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    FilterChipGroup(
                        items = levelChips,
                        selected = selectedLevel,
                        onSelect = { selectedLevel = it }
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        val domainChips = remember(events) {
                            val coreDomains = listOf(
                                "Rust Engine",
                                "HTTP/TLS",
                                "SAF/Storage",
                                "JobScheduler UIDT",
                                "Social Extractor",
                                "Torrent Engine",
                                "Archive Inspector"
                            )
                            val dynamicDomains = events
                                .map { it.domain }
                                .filter { it.isNotBlank() && it !in coreDomains && it != "Download engine" }
                                .distinct()
                            listOf("All Domains") + coreDomains + dynamicDomains
                        }
                        domainChips.forEach { dom ->
                            val selected = selectedDomain == dom
                            val chipLabel = if (dom == "All Domains") stringResource(R.string.diag_domain_all) else DiagnosticEventFormatter.formatDomain(dom)
                            Surface(
                                color = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.Surface,
                                shape = FetchBirdShapes.Chip,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) FetchbirdTokens.Primary.copy(alpha = 0.45f) else FetchbirdTokens.OutlineVariant
                                ),
                                onClick = { selectedDomain = dom }
                            ) {
                                Text(
                                    text = chipLabel,
                                    style = FetchbirdType.Supporting,
                                    color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = FetchBirdSpacing.Md, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "diag_stream_hdr", contentType = "header") {
                SectionHeader(
                    title = stringResource(R.string.diag_event_stream_title, filtered.size),
                    supportingText = if (filtered.size > 40) stringResource(R.string.diag_showing_latest_40) else null
                )
            }

            if (filtered.isEmpty()) {
                item(key = "diag_empty_list", contentType = "empty") {
                    if (events.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.diag_no_logs_title),
                            description = stringResource(R.string.diag_no_logs_desc),
                            icon = Icons.Outlined.Terminal
                        )
                    } else {
                        EmptyState(
                            title = stringResource(R.string.diag_no_match_title),
                            description = stringResource(R.string.diag_no_match_desc),
                            icon = Icons.Outlined.Search,
                            primaryActionLabel = stringResource(R.string.diag_reset_filters),
                            onPrimaryAction = {
                                searchQuery = ""
                                selectedLevel = null
                                selectedDomain = "All Domains"
                            }
                        )
                    }
                }
            } else {
                items(filtered.take(40), key = { it.id }, contentType = { "event_card" }) { ev ->
                    val (lvlLabel, lvlFg, lvlBg) = when (ev.level) {
                        EventLevel.ERROR -> Triple("Error", FetchbirdTokens.OnErrorContainer, FetchbirdTokens.ErrorContainer)
                        EventLevel.WARN -> Triple("Warning", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.14f))
                        EventLevel.INFO -> Triple("Info", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
                        EventLevel.DEBUG -> Triple("Debug", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainer)
                    }
                    val displayMsg = DiagnosticsRedactor.redact(
                        ev.messageRedacted,
                        settingsState.redactBearerTokens,
                        settingsState.maskHostIpAndSignatures,
                        settingsState.anonymizeFilePaths
                    )
                    FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                        Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = FetchBirdSpacing.Sm)
                                ) {
                                    StatusIndicator(lvlLabel, lvlFg, lvlBg)
                                    Text(
                                        text = DiagnosticEventFormatter.formatDomain(ev.domain),
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = FormatUtils.formatTimeOfDay(ev.occurredAt),
                                    style = FetchbirdType.MonoMetricSm,
                                    color = FetchbirdTokens.OnSurfaceVariant,
                                    maxLines = 1
                                )
                            }

                            Text(
                                text = DiagnosticEventFormatter.formatEventTitle(ev.eventType),
                                style = FetchbirdType.ItemTitle,
                                color = FetchbirdTokens.OnSurface
                            )

                            if (ev.taskLabel.isNotBlank()) {
                                Text(
                                    text = ev.taskLabel,
                                    style = FetchbirdType.Supporting,
                                    color = FetchbirdTokens.Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(FetchBirdShapes.Chip)
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .padding(FetchBirdSpacing.Md)
                            ) {
                                Text(
                                    text = "${ev.eventType}: $displayMsg",
                                    style = FetchbirdType.MonoLog,
                                    color = FetchbirdTokens.OnSurface
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                SecondaryButton(
                                    text = stringResource(R.string.diag_copy_json),
                                    icon = Icons.Outlined.ContentCopy,
                                    onClick = {
                                        runCatching {
                                            val json = DiagnosticsRedactor.formatEventJson(
                                                id = ev.id,
                                                ts = ev.occurredAt,
                                                level = ev.level.name,
                                                domain = ev.domain,
                                                type = ev.eventType,
                                                code = ev.errorCode,
                                                msg = displayMsg,
                                                redactTokens = false,
                                                maskHostIpAndSignatures = false,
                                                anonymizePaths = false
                                            )
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Event JSON", json))
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.diag_copied_event_toast),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
