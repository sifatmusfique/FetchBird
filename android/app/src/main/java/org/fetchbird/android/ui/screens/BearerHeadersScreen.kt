package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.domain.model.CustomHeaderEntry
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SectionHeader
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType
import java.util.UUID

@Composable
fun BearerHeadersScreen(
    initialHost: String,
    downloadId: String,
    customHeaders: List<CustomHeaderEntry>,
    decodeJwt: (String) -> Triple<String, String, List<String>>?,
    onAddHeader: (CustomHeaderEntry) -> Unit,
    onRemoveHeader: (String) -> Unit,
    onTestProbe: suspend (String, Map<String, String>) -> Result<ProbeMetadata>,
    onApplyAndResume: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val targetHost = if (initialHost == "default" || initialHost.isBlank()) "api-stream.archive.org" else initialHost
    var prefix by remember { mutableStateOf("Bearer") }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var probeFeedback by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newHeaderName by remember { mutableStateOf("") }
    var newHeaderValue by remember { mutableStateOf("") }

    val jwtSummary = remember(tokenInput) { decodeJwt(tokenInput) }
    val hostHeaders = customHeaders.filter { it.host.equals(targetHost, ignoreCase = true) || it.host == "*" }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(title = "Custom headers & tokens", onBack = onBack)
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
            item(key = "hdr_host", contentType = "host") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                            Text("Target domain", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                            Text(targetHost, style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StatusIndicator("Domain-scoped", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
                    }
                }
            }

            // Bearer Token Input
            item(key = "hdr_token", contentType = "token") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Authorization token", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.primaryClip?.getItemAt(0)?.text?.toString()?.let { tokenInput = it.trim() }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Paste", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                            listOf("Bearer", "Token", "Custom").forEach { p ->
                                val active = prefix == p
                                Surface(
                                    color = if (active) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer,
                                    shape = FetchBirdShapes.Chip,
                                    border = BorderStroke(1.dp, if (active) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant),
                                    modifier = Modifier
                                        .clip(FetchBirdShapes.Chip)
                                        .clickable { prefix = p }
                                ) {
                                    Text(
                                        text = p,
                                        style = FetchbirdType.Supporting,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                                .clip(FetchBirdShapes.Input)
                                .background(FetchbirdTokens.SurfaceContainer)
                                .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                                .padding(start = FetchBirdSpacing.Md, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (tokenInput.isEmpty()) {
                                    Text("Enter token or secret value", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurfaceVariant)
                                }
                                BasicTextField(
                                    value = tokenInput,
                                    onValueChange = { tokenInput = it },
                                    singleLine = true,
                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                    textStyle = FetchbirdType.MonoLog.copy(color = FetchbirdTokens.OnSurface),
                                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            IconButton(
                                onClick = { showToken = !showToken },
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showToken) "Hide token" else "Show token",
                                    tint = FetchbirdTokens.OnSurfaceVariant
                                )
                            }
                        }

                        if (jwtSummary != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(FetchBirdShapes.Chip)
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .padding(FetchBirdSpacing.Md),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${jwtSummary.first} · ${jwtSummary.second}", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                    StatusIndicator("JWT decoded", FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f))
                                }
                                if (jwtSummary.third.isNotEmpty()) {
                                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        jwtSummary.third.forEach { sc ->
                                            StatusIndicator(sc, FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.Surface)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "hdr_list_header", contentType = "header") {
                SectionHeader(title = "Custom headers (${hostHeaders.size})")
            }

            items(hostHeaders, key = { it.id }) { header ->
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm),
                                modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Text(header.name, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (header.originLocked) {
                                    StatusIndicator("Origin-locked", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
                                }
                            }
                            IconButton(
                                onClick = { onRemoveHeader(header.id) },
                                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove header ${header.name}", tint = FetchbirdTokens.Error)
                            }
                        }
                        val maskedValue = if (header.isSecret) {
                            if (header.value.length <= 8) "••••••••"
                            else "${header.value.take(3)}••••••••${header.value.takeLast(2)}"
                        } else header.value
                        Text(
                            text = maskedValue,
                            style = FetchbirdType.MonoLog,
                            color = FetchbirdTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item(key = "hdr_add_btn", contentType = "action") {
                SecondaryButton(
                    text = "Add custom header",
                    icon = Icons.Outlined.AddCircle,
                    onClick = { showAddDialog = true },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "hdr_rules", contentType = "settings") {
                SettingsGroup(title = "Security policy") {
                    SettingsRow(
                        title = "Strip on cross-origin redirect",
                        subtitle = "Headers are withheld if redirected to another host",
                        valueText = "Always on",
                        showChevron = false
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = "Encrypted in Android Keystore",
                        subtitle = "Tokens and headers are protected at rest with AES-256-GCM",
                        valueText = "AES-256-GCM",
                        showChevron = false
                    )
                }
            }

            item(key = "hdr_actions", contentType = "cta") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    probeFeedback?.let { msg ->
                        StatusIndicator(
                            text = msg,
                            textColor = FetchbirdTokens.Primary,
                            containerColor = FetchbirdTokens.PrimaryContainer,
                            icon = Icons.Outlined.Verified
                        )
                    }

                    PrimaryButton(
                        text = if (downloadId != "none") "Apply & resume download" else "Save headers",
                        icon = Icons.Outlined.PlayArrow,
                        onClick = {
                            if (tokenInput.isNotBlank()) {
                                onAddHeader(
                                    CustomHeaderEntry(
                                        id = UUID.randomUUID().toString(),
                                        host = targetHost,
                                        name = "Authorization",
                                        value = if (prefix == "Custom") tokenInput.trim() else "$prefix ${tokenInput.trim()}",
                                        isSecret = true,
                                        originLocked = true
                                    )
                                )
                            }
                            if (downloadId != "none") onApplyAndResume(downloadId)
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    SecondaryButton(
                        text = "Test connection (HEAD)",
                        icon = Icons.Outlined.NetworkPing,
                        onClick = {
                            scope.launch {
                                val overrides = mutableMapOf<String, String>()
                                if (tokenInput.isNotBlank()) {
                                    overrides["Authorization"] = if (prefix == "Custom") tokenInput.trim() else "$prefix ${tokenInput.trim()}"
                                }
                                hostHeaders.forEach { overrides[it.name] = it.value }
                                val res = onTestProbe("https://$targetHost/", overrides)
                                probeFeedback = res.fold(
                                    onSuccess = { "Server responded HTTP ${it.statusCode} (${it.rttMs} ms)" },
                                    onFailure = { "Connection test failed: ${it.message}" }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = FetchbirdTokens.Surface,
            title = { Text("Add custom header", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    Text("Header name", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                    BasicTextField(
                        value = newHeaderName,
                        onValueChange = { newHeaderName = it },
                        singleLine = true,
                        textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(FetchBirdShapes.Input)
                            .background(FetchbirdTokens.SurfaceContainer)
                            .padding(FetchBirdSpacing.Md)
                    )
                    Text("Header value", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                    BasicTextField(
                        value = newHeaderValue,
                        onValueChange = { newHeaderValue = it },
                        singleLine = true,
                        textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(FetchBirdShapes.Input)
                            .background(FetchbirdTokens.SurfaceContainer)
                            .padding(FetchBirdSpacing.Md)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newHeaderName.isNotBlank()) {
                        onAddHeader(
                            CustomHeaderEntry(
                                id = UUID.randomUUID().toString(),
                                host = targetHost,
                                name = newHeaderName.trim(),
                                value = newHeaderValue.trim(),
                                isSecret = newHeaderName.contains("key", true) || newHeaderName.contains("auth", true),
                                originLocked = true
                            )
                        )
                    }
                    newHeaderName = ""
                    newHeaderValue = ""
                    showAddDialog = false
                }) { Text("Add", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnSurfaceVariant) }
            }
        )
    }
}
