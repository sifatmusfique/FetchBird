package org.fetchbird.android.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun RefreshLinkDialog(
    item: DownloadItem,
    onDismiss: () -> Unit,
    onSubmitNewUrl: (String) -> Unit
) {
    val context = LocalContext.current
    var newUrl by remember(item.id) { mutableStateOf("") }
    val clean = FormatUtils.extractFirstDownloadableUrl(newUrl) ?: newUrl.trim()
    val valid = clean.startsWith("http://", true) || clean.startsWith("https://", true) || clean.startsWith("magnet:?", true)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FetchbirdTokens.Surface,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = FetchbirdTokens.Primary
            )
        },
        title = {
            Text(
                text = "Refresh download link",
                style = FetchbirdType.SectionHeading,
                color = FetchbirdTokens.OnSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                Text(
                    text = "Paste a fresh URL for \"${item.displayName}\". FetchBird will keep ${FormatUtils.formatBytes(item.downloadedBytes)} already staged and resume.",
                    style = FetchbirdType.BodySm,
                    color = FetchbirdTokens.OnSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = FormatUtils.extractFirstDownloadableUrl(
                                cm?.primaryClip?.getItemAt(0)?.text?.toString()
                            )
                            if (!clip.isNullOrBlank()) {
                                newUrl = clip
                            }
                        }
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
                        .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Input)
                        .padding(horizontal = FetchBirdSpacing.Md, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (newUrl.isEmpty()) {
                            Text(
                                text = "Paste fresh HTTP(S) URL",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = newUrl,
                            onValueChange = { newUrl = it },
                            singleLine = true,
                            textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmitNewUrl(clean)
                    onDismiss()
                }
            ) {
                Text(
                    text = "Update & resume",
                    style = FetchbirdType.ButtonLabel,
                    color = if (valid) FetchbirdTokens.Primary else FetchbirdTokens.Outline
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant)
            }
        }
    )
}
