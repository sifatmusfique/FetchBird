package org.fetchbird.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.fetchbird.android.core.security.ScopedCookie
import org.fetchbird.android.ui.components.ConfirmationDialog
import org.fetchbird.android.ui.components.FetchBirdCard
import org.fetchbird.android.ui.components.FetchbirdStackTopBar
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.SettingsDivider
import org.fetchbird.android.ui.components.SettingsGroup
import org.fetchbird.android.ui.components.SettingsRow
import org.fetchbird.android.ui.components.SettingsToggleRow
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

@Composable
fun AuthVaultScreen(
    initialHost: String,
    downloadId: String,
    cookies: List<ScopedCookie>,
    shareBrowserCookies: Boolean = true,
    onToggleShareBrowserCookies: (Boolean) -> Unit = {},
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
    var rememberInKeystore by remember { mutableStateOf(true) }
    var showPurgeConfirm by remember { mutableStateOf(false) }

    val domainCookies = cookies.filter { it.domain.contains(host, ignoreCase = true) || cookies.isEmpty() }

    if (showPurgeConfirm) {
        ConfirmationDialog(
            title = "Clear saved site data?",
            message = "Remove saved credentials and cookies for $host?",
            confirmLabel = "Clear data",
            isDestructive = true,
            onConfirm = {
                onPurgeDomain(host)
                showPurgeConfirm = false
            },
            onDismiss = { showPurgeConfirm = false }
        )
    }

    Scaffold(
        containerColor = FetchbirdTokens.Background,
        topBar = {
            FetchbirdStackTopBar(title = "Saved logins & cookies", onBack = onBack)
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
            // Host & TLS Context
            item(key = "vault_ctx", contentType = "ctx") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                Text("Site host", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                Text(host, style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(
                                color = if (isTls) FetchbirdTokens.StatusSuccess.copy(alpha = 0.14f) else FetchbirdTokens.ErrorContainer,
                                shape = FetchBirdShapes.Badge,
                                modifier = Modifier
                                    .clip(FetchBirdShapes.Badge)
                                    .clickable { isTls = !isTls }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = FetchBirdSpacing.Sm, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        tint = if (isTls) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnErrorContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isTls) "HTTPS" else "HTTP",
                                        style = FetchbirdType.Supporting,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isTls) FetchbirdTokens.StatusSuccess else FetchbirdTokens.OnErrorContainer
                                    )
                                }
                            }
                        }

                        if (!isTls) {
                            Surface(color = FetchbirdTokens.ErrorContainer, shape = FetchBirdShapes.Chip) {
                                Row(
                                    modifier = Modifier.padding(FetchBirdSpacing.Md),
                                    horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                ) {
                                    Icon(Icons.Outlined.GppMaybe, contentDescription = null, tint = FetchbirdTokens.OnErrorContainer, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Unencrypted HTTP connection. Enable HTTPS to transmit credentials safely.",
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Credentials Card
            item(key = "vault_creds", contentType = "creds") {
                FetchBirdCard(contentPadding = PaddingValues(FetchBirdSpacing.Lg)) {
                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)) {
                        Text("Credentials", style = FetchbirdType.SectionHeading, color = FetchbirdTokens.OnSurface)

                        Surface(
                            color = FetchbirdTokens.SurfaceContainer,
                            shape = FetchBirdShapes.Input,
                            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(FetchBirdSpacing.Xs),
                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)
                            ) {
                                listOf("Basic", "Bearer", "Cookie").forEachIndexed { idx, label ->
                                    val selected = activeTab == idx
                                    Surface(
                                        color = if (selected) FetchbirdTokens.Surface else FetchbirdTokens.SurfaceContainer,
                                        shape = FetchBirdShapes.Chip,
                                        border = if (selected) BorderStroke(1.dp, FetchbirdTokens.OutlineVariant) else null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(FetchBirdShapes.Chip)
                                            .clickable(role = Role.Tab) { activeTab = idx }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = label,
                                                style = FetchbirdType.NavLabel,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) FetchbirdTokens.OnSurface else FetchbirdTokens.OnSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        when (activeTab) {
                            0 -> {
                                VaultInputField("Host", host, { host = it }, Icons.Outlined.Shield)
                                VaultInputField("Username", username, { username = it }, Icons.Outlined.Person)
                                VaultSecretField("Password", password, { password = it }, passwordVisible) { passwordVisible = !passwordVisible }
                            }
                            1 -> {
                                VaultInputField("Host", host, { host = it }, Icons.Outlined.Shield)
                                VaultSecretField("Bearer token", bearerToken, { bearerToken = it }, passwordVisible) { passwordVisible = !passwordVisible }
                            }
                            else -> {
                                VaultInputField("Cookie name", cookieName, { cookieName = it }, Icons.Outlined.Cookie)
                                VaultInputField("Cookie value", cookieValue, { cookieValue = it }, Icons.Outlined.Lock)
                                SecondaryButton(
                                    text = "Add scoped cookie",
                                    enabled = cookieName.isNotBlank(),
                                    onClick = {
                                        onAddCookie(ScopedCookie(cookieName.trim(), cookieValue.trim(), host, "/", isSecure = isTls, isHttpOnly = true))
                                        cookieName = ""
                                        cookieValue = ""
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // Storage & Security Settings
            item(key = "vault_security", contentType = "settings") {
                SettingsGroup(title = "Credential protection") {
                    SettingsToggleRow(
                        title = "Remember in Android Keystore",
                        subtitle = "Encrypt saved credentials on device using AES-256-GCM",
                        checked = rememberInKeystore,
                        onCheckedChange = { rememberInKeystore = it }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = "Strip on cross-origin redirect",
                        subtitle = "Automatically prevents leaking credentials to other domains",
                        valueText = "Always on",
                        showChevron = false
                    )
                }
            }

            // Scoped Cookie Vault
            item(key = "vault_cookies", contentType = "cookies") {
                SettingsGroup(title = "Scoped cookies (${cookies.size})") {
                    Column(
                        modifier = Modifier.padding(FetchBirdSpacing.Lg),
                        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                            Icon(Icons.Outlined.EnhancedEncryption, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(FetchBirdIconSizes.Md))
                            Text(
                                text = if (domainCookies.isEmpty()) "No scoped cookies saved for $host" else "${domainCookies.size} cookies scoped to $host",
                                style = FetchbirdType.Supporting,
                                color = FetchbirdTokens.OnSurfaceVariant
                            )
                        }
                        domainCookies.forEach { cookie ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(FetchBirdShapes.Chip)
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .padding(FetchBirdSpacing.Md),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(cookie.name, style = FetchbirdType.ItemTitle, color = FetchbirdTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                StatusIndicator(cookie.domain, FetchbirdTokens.Primary, FetchbirdTokens.PrimaryContainer)
                            }
                        }
                    }
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Use browser session cookies",
                        subtitle = "Share cookies captured by the built-in web browser",
                        checked = shareBrowserCookies,
                        onCheckedChange = onToggleShareBrowserCookies
                    )
                    SettingsDivider()
                    Box(modifier = Modifier.padding(FetchBirdSpacing.Lg)) {
                        OutlinedButton(
                            onClick = { showPurgeConfirm = true },
                            shape = FetchBirdShapes.Button,
                            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = FetchbirdTokens.Error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = FetchBirdDimensions.ButtonHeight)
                        ) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(FetchBirdIconSizes.Sm))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear site credentials", style = FetchbirdType.ButtonLabel)
                        }
                    }
                }
            }

            // Footer Actions
            item(key = "vault_ctas", contentType = "cta") {
                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                    PrimaryButton(
                        text = if (downloadId != "none") "Save & resume download" else "Save credentials",
                        enabled = isTls,
                        icon = Icons.Outlined.PlayArrow,
                        onClick = {
                            if (rememberInKeystore) {
                                when (activeTab) {
                                    0 -> if (username.isNotBlank() || password.isNotBlank()) {
                                        onSaveCredential(host, "default", "Basic", "${username.trim()}:$password")
                                    }
                                    1 -> if (bearerToken.isNotBlank()) {
                                        onSaveCredential(host, "default", "Bearer", bearerToken.trim())
                                    }
                                }
                            }
                            if (activeTab == 2 && cookieName.isNotBlank()) {
                                onAddCookie(ScopedCookie(cookieName.trim(), cookieValue.trim(), host, "/", isSecure = isTls, isHttpOnly = true))
                            }
                            if (downloadId != "none") onResumeTransfer(downloadId)
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecondaryButton(
                        text = "Cancel",
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth()
                    )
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
    icon: ImageVector
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FetchBirdDimensions.MinTouchTarget)
                .clip(FetchBirdShapes.Input)
                .background(FetchbirdTokens.SurfaceContainer)
                .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.8f), FetchBirdShapes.Input)
                .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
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
        Text(label, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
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
            Icon(Icons.Outlined.Key, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = FetchbirdType.Body.copy(color = FetchbirdTokens.OnSurface),
                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onToggleVisible,
                modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
            ) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Hide secret" else "Show secret",
                    tint = FetchbirdTokens.OnSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
