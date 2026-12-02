package org.fetchbird.android.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.ArchiveEntryInfo
import org.fetchbird.android.storage.ArchiveInspector
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun ArchiveInspectorDialog(
    item: DownloadItem,
    safTreeUri: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(item.id) { mutableStateOf(true) }
    var entries by remember(item.id) { mutableStateOf<List<ArchiveEntryInfo>>(emptyList()) }
    var loadError by remember(item.id) { mutableStateOf<String?>(null) }
    var extracting by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.id, item.finalFileUri) {
        loading = true
        loadError = null
        ArchiveInspector.inspectZip(context, item.finalFileUri)
            .onSuccess { entries = it }
            .onFailure { loadError = it.message ?: "Unable to read archive contents" }
        loading = false
    }

    val fileCount = remember(entries) { entries.count { !it.isDirectory } }
    val totalUncompressed = remember(entries) { entries.filter { !it.isDirectory }.sumOf { it.sizeBytes } }
    val canExtractZip = item.displayName.endsWith(".zip", ignoreCase = true)

    AlertDialog(
        onDismissRequest = { if (!extracting) onDismiss() },
        containerColor = FetchbirdTokens.Surface,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Archive,
                contentDescription = null,
                tint = FetchbirdTokens.Primary
            )
        },
        title = {
            Text(
                text = item.displayName,
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
            ) {
                when {
                    loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = FetchbirdTokens.Primary
                            )
                            Text("Reading archive index...", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        }
                    }
                    loadError != null -> {
                        Text(
                            text = loadError!!,
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.Error
                        )
                    }
                    else -> {
                        Text(
                            text = "$fileCount files · ${FormatUtils.formatBytes(totalUncompressed)} extracted",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(entries) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(FetchBirdShapes.Chip)
                                        .background(FetchbirdTokens.SurfaceContainer)
                                        .padding(horizontal = FetchBirdSpacing.Sm, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = entry.name,
                                        style = FetchbirdType.MonoLog,
                                        color = FetchbirdTokens.OnSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!entry.isDirectory && entry.sizeBytes > 0L) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = FormatUtils.formatBytes(entry.sizeBytes),
                                            style = FetchbirdType.Supporting,
                                            color = FetchbirdTokens.OnSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (canExtractZip && loadError == null && fileCount > 0) {
                TextButton(
                    enabled = !extracting,
                    onClick = {
                        scope.launch {
                            extracting = true
                            ArchiveInspector.extractZipToDownloads(
                                context = context,
                                uriString = item.finalFileUri,
                                archiveDisplayName = item.displayName,
                                safTreeUri = safTreeUri
                            ).onSuccess { res ->
                                Toast.makeText(
                                    context,
                                    "Extracted ${res.extractedCount} files to ${res.targetFolderLabel}",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Extraction failed",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            extracting = false
                        }
                    }
                ) {
                    Text(
                        text = if (extracting) "Extracting..." else "Extract all",
                        style = FetchbirdType.ButtonLabel,
                        color = FetchbirdTokens.Primary
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !extracting,
                onClick = onDismiss
            ) {
                Text("Close", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
            }
        }
    )
}
