package org.fetchbird.android.ui.screens

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.fetchbird.android.domain.model.CustomHeaderEntry
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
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
    var keystoreEncryption by remember { mutableStateOf(true) }
    var probeFeedback by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newHeaderName by remember { mutableStateOf("") }
    var newHeaderValue by remember { mutableStateOf("") }

    val jwtSummary = remember(tokenInput) { decodeJwt(tokenInput) }
    val hostHeaders = customHeaders.filter { it.host.equals(targetHost, ignoreCase = true) || it.host == "*" }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(title = "Bearer & Custom Headers", onBack = onBack)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Security Banner
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.ErrorContainer.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.LockReset, contentDescription = null, tint = FetchbirdTokens.Error, modifier = Modifier.size(18.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    StatusBadge("HTTP 403 / AUTH SCOPE", FetchbirdTokens.Error, FetchbirdTokens.ErrorContainer.copy(alpha = 0.3f))
                                    Text(targetHost, style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            StatusBadge("PINNED", FetchbirdTokens.Primary, FetchbirdTokens.SurfaceContainerHigh)
                        }
                    }
                }
            }

            // Bearer Token Configuration
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            Icon(Icons.Outlined.Key, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                            Text("Bearer Token", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(FetchbirdTokens.PrimaryContainer.copy(alpha = 0.25f))
                                .clickable {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.primaryClip?.getItemAt(0)?.text?.toString()?.let { tokenInput = it.trim() }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PASTE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                        }
                    }

                    Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf("Bearer", "Token", "Custom").forEach { p ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (prefix == p) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer)
                                            .clickable { prefix = p }
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        Text(p, style = FetchbirdType.LabelMd, color = if (prefix == p) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurfaceVariant)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = tokenInput,
                                    onValueChange = { tokenInput = it },
                                    singleLine = true,
                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                    textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                    cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Toggle token",
                                        tint = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }

                            if (jwtSummary != null) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainer).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("${jwtSummary.first} • ${jwtSummary.second}", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        StatusBadge("DECODED", FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f))
                                    }
                                    if (jwtSummary.third.isNotEmpty()) {
                                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            jwtSummary.third.forEach { sc ->
                                                StatusBadge(sc, FetchbirdTokens.OnSurface, FetchbirdTokens.SurfaceContainerHighest)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Custom Headers Matrix
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Icon(Icons.Outlined.AltRoute, contentDescription = null, tint = FetchbirdTokens.SkyAccent, modifier = Modifier.size(18.dp))
                        Text("Custom Headers", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${hostHeaders.size} INJECTED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                }
            }

            items(hostHeaders, key = { it.id }) { header ->
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Text(header.name, style = FetchbirdType.BodyMd, color = FetchbirdTokens.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (header.originLocked) {
                                    StatusBadge("ORIGIN LOCKED", FetchbirdTokens.SkyAccent, FetchbirdTokens.SurfaceContainerHighest)
                                }
                            }
                            Row {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = FetchbirdTokens.TealBase, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Remove header",
                                    tint = FetchbirdTokens.Error,
                                    modifier = Modifier.size(16.dp).clickable { onRemoveHeader(header.id) }
                                )
                            }
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainer).padding(8.dp)
                        ) {
                            Text(
                                text = if (header.isSecret) "${header.value.take(4)}••••••••${header.value.takeLast(2)}" else header.value,
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainer, contentColor = FetchbirdTokens.Primary),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Outlined.AddCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ADD CUSTOM HEADER", style = FetchbirdType.LabelMd)
                }
            }

            // Sanitization Rules
            item {
                Surface(color = FetchbirdTokens.SurfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                            Text("Sanitization Rules", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("Strip on Cross-Origin", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Prevents leakage to secondary CDNs on 302/307 redirects.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            StatusBadge("ENFORCED", FetchbirdTokens.StatusSuccess, FetchbirdTokens.StatusSuccess.copy(alpha = 0.15f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("Android Keystore Encryption", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Store secrets in hardware-backed Keystore.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            Switch(checked = keystoreEncryption, onCheckedChange = { keystoreEncryption = it })
                        }
                    }
                }
            }

            // Probe Result & CTAs
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (probeFeedback != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FetchbirdTokens.SurfaceContainerHigh).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Verified, contentDescription = null, tint = FetchbirdTokens.StatusSuccess)
                            Text(probeFeedback!!, style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurface)
                        }
                    }

                    Button(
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
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.PrimaryContainer, contentColor = FetchbirdTokens.OnPrimaryContainer),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply Headers & Resume Transfer", style = FetchbirdType.LabelLg)
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                val overrides = mutableMapOf<String, String>()
                                if (tokenInput.isNotBlank()) {
                                    overrides["Authorization"] = if (prefix == "Custom") tokenInput.trim() else "$prefix ${tokenInput.trim()}"
                                }
                                hostHeaders.forEach { overrides[it.name] = it.value }
                                val res = onTestProbe("https://$targetHost/", overrides)
                                probeFeedback = res.fold(
                                    onSuccess = { "HEAD Probe: HTTP ${it.statusCode} (${it.rttMs}ms)" },
                                    onFailure = { "Probe failed: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainer, contentColor = FetchbirdTokens.OnSurface),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Outlined.NetworkPing, contentDescription = null, tint = FetchbirdTokens.SkyAccent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Probe Request (HEAD)", style = FetchbirdType.LabelLg)
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = FetchbirdTokens.SurfaceContainer,
            title = { Text("Add Custom Header", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HEADER NAME", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                    BasicTextField(
                        value = newHeaderName,
                        onValueChange = { newHeaderName = it },
                        singleLine = true,
                        textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp)
                    )
                    Text("HEADER VALUE", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                    BasicTextField(
                        value = newHeaderValue,
                        onValueChange = { newHeaderValue = it },
                        singleLine = true,
                        textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLowest).padding(10.dp)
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
                }) {
                    Text("ADD", color = FetchbirdTokens.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("CANCEL", color = FetchbirdTokens.OnSurfaceVariant) }
            }
        )
    }
}
