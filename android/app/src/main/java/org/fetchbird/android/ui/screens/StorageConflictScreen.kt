package org.fetchbird.android.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.ConflictPolicy
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.EmptyState
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun StorageConflictScreen(
    item: DownloadItem?,
    onResolve: (downloadId: String, policy: ConflictPolicy, newTreeUri: Uri?) -> Unit,
    onDiscardCache: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedPolicy by remember { mutableStateOf(ConflictPolicy.AUTO_RENAME) }
    var pickedTreeUri by remember { mutableStateOf<Uri?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            pickedTreeUri = uri
            selectedPolicy = ConflictPolicy.REPICK_SAF
        }
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = { FetchbirdStackTopBar(title = "File conflict", onBack = onBack) }
    ) { innerPadding ->
        if (item == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(FetchBirdSpacing.ScreenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(title = "No conflict selected", description = "Return to Downloads to inspect active transfers.")
            }
            return@Scaffold
        }

        if (showDiscardDialog) {
            ConfirmationDialog(
                title = "Discard downloaded file?",
                message = "Cancel \"${item.displayName}\" and delete the staged download data permanently?",
                confirmLabel = "Discard file",
                isDestructive = true,
                onConfirm = {
                    showDiscardDialog = false
                    onDiscardCache(item.id)
                    onBack()
                },
                onDismiss = { showDiscardDialog = false }
            )
        }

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
            item(key = "conflict_hero", contentType = "hero") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        StatusIndicator(
                            text = "File already exists",
                            textColor = FetchbirdTokens.StatusWarning,
                            containerColor = FetchbirdTokens.StatusWarning.copy(alpha = 0.14f),
                            icon = Icons.Outlined.FolderSpecial
                        )
                        Text(item.displayName, style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
                        Text(
                            text = "Your download finished (${FormatUtils.formatBytes(item.downloadedBytes)}) and is safely held in temporary staging. Choose how to save it.",
                            style = FetchbirdType.Body,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                        Text(
                            text = item.destinationUri ?: "Default downloads folder",
                            style = FetchbirdType.MonoLog,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item(key = "conflict_options_hdr", contentType = "header") {
                SectionHeader(title = "Resolution options")
            }

            item(key = "conflict_options", contentType = "options") {
                val options = listOf(
                    Triple(ConflictPolicy.AUTO_RENAME, "Keep both files (recommended)", "Saves with a numbered suffix such as (1)."),
                    Triple(ConflictPolicy.OVERWRITE, "Replace existing file", "Overwrites the existing file in your folder."),
                    Triple(ConflictPolicy.DEDUPLICATE, "Check matching file", "Compare file size and reuse if identical."),
                    Triple(ConflictPolicy.REPICK_SAF, "Save to another folder", "Pick a different destination folder.")
                )
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    options.forEach { (policy, title, desc) ->
                        val selected = selectedPolicy == policy
                        Surface(
                            color = if (selected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.Surface,
                            shape = FetchBirdShapes.Card,
                            border = BorderStroke(
                                1.dp,
                                if (selected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.RadioButton) {
                                    if (policy == ConflictPolicy.REPICK_SAF) safLauncher.launch(null)
                                    else selectedPolicy = policy
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(FetchBirdSpacing.Lg),
                                verticalAlignment = Alignment.Top
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = FetchbirdTokens.Primary,
                                        unselectedColor = FetchbirdTokens.OnSurfaceVariant
                                    )
                                )
                                Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = FetchbirdType.ItemTitle,
                                        color = if (selected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (policy == ConflictPolicy.REPICK_SAF && pickedTreeUri != null) {
                                            "Selected: ${SafManager.describeTreeUri(pickedTreeUri)}"
                                        } else desc,
                                        style = FetchbirdType.Supporting,
                                        color = if (selected) FetchbirdTokens.OnPrimaryContainer.copy(alpha = 0.85f) else FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "conflict_safeguard", contentType = "info") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Existing files on your device stay untouched until you confirm.",
                            style = FetchbirdType.Supporting,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            item(key = "conflict_ctas", contentType = "cta") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    val needsFolderPick = selectedPolicy == ConflictPolicy.REPICK_SAF && pickedTreeUri == null
                    PrimaryButton(
                        text = if (needsFolderPick) "Choose destination folder" else "Resolve & save file",
                        onClick = {
                            if (needsFolderPick) {
                                safLauncher.launch(null)
                            } else {
                                onResolve(item.id, selectedPolicy, pickedTreeUri)
                                onBack()
                            }
                        },
                        icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecondaryButton(
                        text = "Decide later",
                        onClick = onBack,
                        icon = Icons.Outlined.HourglassTop,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { showDiscardDialog = true },
                        shape = FetchBirdShapes.Button,
                        border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = FetchbirdTokens.Error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(FetchBirdDimensions.ButtonHeight)
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(FetchBirdIconSizes.Sm))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Discard staged download", style = FetchbirdType.ButtonLabel)
                    }
                }
            }
        }
    }
}
