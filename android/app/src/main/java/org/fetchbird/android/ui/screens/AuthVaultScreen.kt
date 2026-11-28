package org.fetchbird.android.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.EnhancedEncryption
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.core.security.ScopedCookie
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun AuthVaultScreen(
    initialHost: String,
    downloadId: String,
    cookies: List<ScopedCookie>,
    onSaveCredential: (host: String, realm: String, scheme: String, secret: String) -> Unit,
    onAddCookie: (ScopedCookie) -> Unit,
    onPurgeDomain: (String) -> Unit,
    onResumeTransfer: (String) -> Unit,
    onBack: () -> Unit
) {
    var host by remember { mutableStateOf(if (initialHost == "default" || initialHost.isBlank()) "cdn-media.example.org" else initialHost) }
    var isTls by remember { mutableStateOf(true) }
    var activeTab by remember { mutableIntStateOf(0) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var bearerToken by remember { mutableStateOf("") }
    var cookieName by remember { mutableStateOf("") }
    var cookieValue by remember { mutableStateOf("") }
    var rememberInKeystore by remember { mutableStateOf(false) }
    var shareSnifferCookies by remember { mutableStateOf(false) }

    val domainCookies = cookies.filter { it.domain.contains(host, ignoreCase = true) || cookies.isEmpty() }

    Scaffold(
        containerColor = FetchbirdTokens.Surface,
        topBar = {
            FetchbirdStackTopBar(title = "Auth & Cookie Vault", onBack = onBack)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Context Banner
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                StatusBadge("HTTP 401 UNAUTHORIZED", FetchbirdTokens.StatusWarning, FetchbirdTokens.StatusWarning.copy(alpha = 0.15f))
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (isTls) FetchbirdTokens.StatusSuccess.copy(alpha = 0.15f)
                                        else FetchbirdTokens.StatusError.copy(alpha = 0.15f)
                                    )
                                    .clickable { isTls = !isTls }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = if (isTls) FetchbirdTokens.StatusSuccess else FetchbirdTokens.StatusError, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isTls) "HTTPS • TLS 1.3" else "HTTP • PLAINTEXT",
                                    style = FetchbirdType.LabelMd,
                                    color = if (isTls) FetchbirdTokens.StatusSuccess else FetchbirdTokens.StatusError,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("TARGET HOST", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            Text(
                                text = host,
                                style = FetchbirdType.BodyMd,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f).padding(start = 12.dp)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("SCHEME", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            Text(
                                text = "Bearer / Basic Auth",
                                style = FetchbirdType.BodySm,
                                color = FetchbirdTokens.SkyAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f).padding(start = 12.dp)
                            )
                        }

                        if (!isTls) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FetchbirdTokens.ErrorContainer.copy(alpha = 0.75f))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(Icons.Outlined.GppMaybe, contentDescription = null, tint = FetchbirdTokens.Error, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text("Plaintext HTTP Detected", style = FetchbirdType.LabelLg, color = FetchbirdTokens.Error)
                                    Text(
                                        "Credentials will not be transmitted over unencrypted connections without explicit override.",
                                        style = FetchbirdType.BodySm,
                                        color = FetchbirdTokens.OnErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Credentials Section
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Credentials", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            Text("EPHEMERAL SESSION", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Basic", "Bearer", "Cookie").forEachIndexed { idx, label ->
                                val selected = activeTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) FetchbirdTokens.TealBase else FetchbirdTokens.SurfaceContainerHigh)
                                        .clickable { activeTab = idx }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = FetchbirdType.LabelMd,
                                        color = if (selected) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }

                        when (activeTab) {
                            0 -> {
                                VaultInputField("TARGET HOST", host, { host = it }, Icons.Outlined.Shield)
                                VaultInputField("USERNAME", username, { username = it }, Icons.Outlined.Person)
                                VaultSecretField("PASSWORD / SECRET", password, { password = it }, passwordVisible, { passwordVisible = !passwordVisible })
                            }
                            1 -> {
                                VaultInputField("TARGET HOST", host, { host = it }, Icons.Outlined.Shield)
                                VaultSecretField("BEARER TOKEN", bearerToken, { bearerToken = it }, passwordVisible, { passwordVisible = !passwordVisible })
                            }
                            else -> {
                                VaultInputField("COOKIE NAME", cookieName, { cookieName = it }, Icons.Outlined.Cookie)
                                VaultInputField("COOKIE VALUE", cookieValue, { cookieValue = it }, Icons.Outlined.Lock)
                                Button(
                                    enabled = cookieName.isNotBlank(),
                                    onClick = {
                                        onAddCookie(ScopedCookie(cookieName.trim(), cookieValue.trim(), host, "/", isSecure = isTls, isHttpOnly = true))
                                        cookieName = ""
                                        cookieValue = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.PrimaryContainer, contentColor = FetchbirdTokens.OnPrimaryContainer),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Add Scoped Cookie", style = FetchbirdType.LabelMd)
                                }
                            }
                        }

                        // Keystore Toggle (OFF by default)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Remember in Android Keystore", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Encrypted at rest via AES-256-GCM. Ephemeral by default.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            Switch(
                                checked = rememberInKeystore,
                                onCheckedChange = { rememberInKeystore = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = FetchbirdTokens.OnPrimary, checkedTrackColor = FetchbirdTokens.TealBase)
                            )
                        }

                        // Strip Cross-Origin Locked Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(FetchbirdTokens.SurfaceContainerLow)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("Strip on cross-origin redirect", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Active • Prevents credential leakage", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            StatusBadge("LOCKED ON", FetchbirdTokens.OnPrimaryContainer, FetchbirdTokens.PrimaryContainer.copy(alpha = 0.4f))
                        }
                    }
                }
            }

            // Scoped Cookie Vault
            item {
                Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Icon(Icons.Outlined.EnhancedEncryption, contentDescription = null, tint = FetchbirdTokens.SkyAccent)
                                Text("Scoped Cookie Vault", style = FetchbirdType.HeadlineSm, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${cookies.size} ISOLATED", style = FetchbirdType.LabelSm, color = FetchbirdTokens.SkyAccent, maxLines = 1)
                        }

                        if (domainCookies.isEmpty()) {
                            Text("No scoped cookies stored for $host.", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                        } else {
                            domainCookies.forEach { cookie ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(cookie.name, style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        StatusBadge("Isolated: ${cookie.domain}", FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer.copy(alpha = 0.3f))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (cookie.isHttpOnly) StatusBadge("HttpOnly", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
                                        if (cookie.isSecure) StatusBadge("Secure", FetchbirdTokens.OnSurfaceVariant, FetchbirdTokens.SurfaceContainerHigh)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FetchbirdTokens.SurfaceContainerLow).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text("Share session cookies from Browser Sniffer", style = FetchbirdType.BodyMd, color = FetchbirdTokens.OnSurface)
                                Text("Requires explicit consent per domain", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                            }
                            Switch(checked = shareSnifferCookies, onCheckedChange = { shareSnifferCookies = it })
                        }

                        Button(
                            onClick = { onPurgeDomain(host) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.ErrorContainer.copy(alpha = 0.45f), contentColor = FetchbirdTokens.Error),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Revoke & Purge Domain Secrets", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Footer Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = isTls,
                        onClick = {
                            if (rememberInKeystore) {
                                val secret = if (activeTab == 1) bearerToken else "$username:$password"
                                onSaveCredential(host, "default", if (activeTab == 1) "Bearer" else "Basic", secret)
                            }
                            if (downloadId != "none") onResumeTransfer(downloadId)
                            onBack()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.TealBase, contentColor = FetchbirdTokens.OnPrimary),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Authenticate & Resume Stream", style = FetchbirdType.LabelLg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onBack,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FetchbirdTokens.SurfaceContainerHigh, contentColor = FetchbirdTokens.OnSurfaceVariant),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text("Cancel", style = FetchbirdType.LabelLg)
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FetchbirdTokens.SurfaceContainerLowest)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun VaultSecretField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FetchbirdTokens.SurfaceContainerLowest)
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = FetchbirdType.BodyMd.copy(color = FetchbirdTokens.OnSurface),
                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onToggleVisible) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Toggle visibility",
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
