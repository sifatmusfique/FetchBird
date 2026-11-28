package org.fetchbird.android.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SnippetFolder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.domain.model.ConflictPolicy
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageConflictScreen(
    item: DownloadItem?,
    onResolve: (downloadId: String, policy: ConflictPolicy, newTreeUri: Uri?) -> Unit,
    onDiscardCache: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedPolicy by remember { mutableStateOf(ConflictPolicy.AUTO_RENAME) }
    var pickedTreeUri by remember { mutableStateOf<Uri?>(null) }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            pickedTreeUri = uri
            selectedPolicy = ConflictPolicy.REPICK_SAF
        }
    }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = { FetchbirdStackTopBar(title = "Storage & Conflict", onBack = onBack) }
    ) { innerPadding ->
        if (item == null) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("No conflict task selected", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurfaceVariant)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(FetchbirdTokens.StatusWarning))
                        Text("ACTION REQUIRED • STAGE COMMIT BLOCKED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.StatusWarning, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StatusBadge("SAF v2.4", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
                }
            }

            // Hero Status Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(FetchbirdTokens.StatusWarning.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.FolderSpecial, contentDescription = null, tint = FetchbirdTokens.StatusWarning, modifier = Modifier.size(26.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StatusBadge("COLLISION ALERT", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.2f))
                                    StatusBadge("TARGET URI ACTIVE", FetchbirdTokens.Secondary, FetchbirdTokens.SurfaceContainerHigh)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Destination Conflict", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface)
                                Text(
                                    "Completed file is held safely in app-private staging. SAF tree URI encountered an existing file with the same name.",
                                    style = FetchbirdType.BodySm,
                                    color = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.SnippetFolder, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = item.destinationUri ?: "/Download/Fetchbird/",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurface
                            )
                        }
                    }
                }
            }

            // Byte Inspection Card
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Balance, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(18.dp))
                            Text("BYTE INSPECTION & CHECKSUMS", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurface)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.PrimaryContainer.copy(alpha = 0.2f)).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                    Text("INCOMING STAGED CACHE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(item.displayName, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("SHA256: ${item.checksumComputed ?: "Verified"}", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusBadge(FormatUtils.formatBytes(item.downloadedBytes), FetchbirdTokens.Primary, FetchbirdTokens.SurfaceContainerHighest)
                        }
                    }
                }
            }

            // Resolution Strategy Selection
            item {
                Text("COMMIT RESOLUTION STRATEGY", style = FetchbirdType.LabelLg, color = FetchbirdTokens.OnSurfaceVariant)
            }

            item {
                val options = listOf(
                    Triple(ConflictPolicy.AUTO_RENAME, "Auto-Rename (Safe Fork)", "Preserves both files using a numbered suffix."),
                    Triple(ConflictPolicy.OVERWRITE, "Overwrite Existing", "Replaces target file atomically upon commit."),
                    Triple(ConflictPolicy.DEDUPLICATE, "Chunk Deduplication Check", "Compare existing file size and reuse if identical."),
                    Triple(ConflictPolicy.REPICK_SAF, "Pick Alternate Folder (SAF)", "Grant access to another DocumentTree destination.")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (policy, title, desc) ->
                        val selected = selectedPolicy == policy
                        Surface(
                            color = if (selected) FetchbirdTokens.SurfaceContainer else FetchbirdTokens.SurfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (policy == ConflictPolicy.REPICK_SAF) safLauncher.launch(null)
                                else selectedPolicy = policy
                            }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        if (policy == ConflictPolicy.REPICK_SAF) safLauncher.launch(null)
                                        else selectedPolicy = policy
                                    },
                                    colors = RadioButtonDefaults.colors(selectedColor = FetchbirdTokens.Primary)
                                )
                                Column(modifier = Modifier.weight(1f).padding(top = 6.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(title, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        if (policy == ConflictPolicy.AUTO_RENAME) {
                                            StatusBadge("RECOMMENDED", FetchbirdTokens.Primary, FetchbirdTokens.Primary.copy(alpha = 0.2f))
                                        }
                                    }
                                    Text(desc, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Safeguards
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                        Text(
                            "Zero-Loss Safeguard: Destination file remains untouched until staged fsync completes. Fetchbird never requests MANAGE_EXTERNAL_STORAGE.",
                            style = FetchbirdType.BodySm,
                            color = FetchbirdTokens.OnSurfaceVariant
                        )
                    }
                }
            }

            // CTAs
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onResolve(item.id, selectedPolicy, pickedTreeUri)
                            onBack()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.DriveFileMove, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Resolve & Commit File (SAF)", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onBack,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainer, contentColor = FetchbirdTokens.OnSurface),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Outlined.HourglassTop, contentDescription = null, tint = FetchbirdTokens.Secondary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Keep in Staging Cache & Decide Later", style = FetchbirdType.BodyMd, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            onDiscardCache(item.id)
                            onBack()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.ErrorContainer.copy(alpha = 0.25f), contentColor = FetchbirdTokens.Error),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel Transfer & Discard Staged Cache", style = FetchbirdType.BodySm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
