package org.fetchbird.android.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.model.SocialMediaFormatOption
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.SocialUrlClassifier
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.StatusBadge
import org.fetchbird.android.ui.theme.FetchbirdTheme
import org.fetchbird.android.ui.theme.FetchbirdTokens
import org.fetchbird.android.ui.theme.FetchbirdType

class ShareOverlayActivity : ComponentActivity() {

    private var targetUrlState = mutableStateOf("")
    private var titleHintState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        consumeShareIntent(intent)

        val app = application as FetchBirdApp
        setContent {
            val settingsState by app.settings.state.collectAsState()
            val useDarkTheme = settingsState.resolveDarkTheme(isSystemInDarkTheme())
            LaunchedEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            FetchbirdTheme(darkTheme = useDarkTheme) {
                ShareOverlaySheetHost(
                    app = app,
                    settingsState = settingsState,
                    sharedUrl = targetUrlState.value,
                    titleHint = titleHintState.value,
                    onOpenInMainApp = { currentUrl ->
                        val openIntent = Intent(this@ShareOverlayActivity, MainActivity::class.java).apply {
                            putExtra(MainActivity.EXTRA_TARGET_URL, currentUrl)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivity(openIntent)
                        finish()
                    },
                    onDismiss = { finish() },
                    onEnqueued = { message ->
                        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShareIntent(intent)
    }

    private fun consumeShareIntent(intent: Intent?) {
        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val extracted = FormatUtils.extractFirstHttpUrl(sharedText)
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        if (!extracted.isNullOrBlank()) {
            targetUrlState.value = extracted
            titleHintState.value = subject
        } else {
            Toast.makeText(applicationContext, "No downloadable HTTP/HTTPS link found in shared text.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }
}

@Composable
private fun ShareOverlaySheetHost(
    app: FetchBirdApp,
    settingsState: AppSettingsState,
    sharedUrl: String,
    titleHint: String?,
    onOpenInMainApp: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnqueued: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var visible by remember { mutableStateOf(false) }
    var isAudioMode by remember { mutableStateOf(false) }
    var isProbing by remember { mutableStateOf(false) }
    var probeError by remember { mutableStateOf<String?>(null) }
    var probed by remember { mutableStateOf<ProbeMetadata?>(null) }

    val initialIsSocial = remember(sharedUrl) { SocialUrlClassifier.isSocialMediaUrl(sharedUrl) }
    val defaultSocialOptions = remember {
        SocialUrlClassifier.defaultFormats.filter { it.maxHeight == null || it.maxHeight <= 1080 }
    }
    var selectedFormatId by remember(sharedUrl) { mutableStateOf("best_hd") }

    val initialName = remember(sharedUrl, titleHint) {
        val cleanHint = titleHint?.let { FormatUtils.sanitizeFilename(it) }?.takeIf { it.isNotBlank() }
        when {
            cleanHint != null && initialIsSocial -> if (cleanHint.endsWith(".mp4", true)) cleanHint else "$cleanHint.mp4"
            cleanHint != null -> cleanHint
            else -> FormatUtils.extractFilenameFromUrl(sharedUrl)
        }
    }
    var filename by remember(sharedUrl) { mutableStateOf(initialName) }
    var customNameEdited by remember(sharedUrl) { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(settingsState.wifiOnlyLargeFiles) }
    var verifyChecksum by remember { mutableStateOf(false) }
    var checksumInput by remember { mutableStateOf("") }
    var workerSlider by remember { mutableFloatStateOf(settingsState.defaultThreadsPerTask.toFloat()) }
    var showAdvanced by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            SafManager.persistUriPermission(context, uri)
            val display = SafManager.describeTreeUri(uri)
            app.settings.update {
                it.copy(defaultSafTreeUri = uri.toString(), defaultSafDisplayPath = display)
            }
        }
    }

    fun triggerProbe(url: String) {
        if (url.isBlank()) return
        scope.launch {
            isProbing = true
            probeError = null
            app.transferEngine.probeUrl(url).onSuccess { meta ->
                probed = meta
                if (!customNameEdited && (meta.isSocialMedia || filename.isBlank() || filename.endsWith(".bin") || filename == "watch")) {
                    val activeExt = meta.formatOptions.firstOrNull { it.id == selectedFormatId }?.ext
                    val base = meta.suggestedFilename.substringBeforeLast('.').ifBlank { "media" }
                    filename = if (activeExt != null) "$base.$activeExt" else meta.suggestedFilename
                }
            }.onFailure { err ->
                probeError = err.message ?: "Failed to extract metadata"
            }
            isProbing = false
        }
    }

    LaunchedEffect(sharedUrl) {
        visible = true
        triggerProbe(sharedUrl)
    }

    fun animateAndDismiss() {
        scope.launch {
            visible = false
            delay(130)
            onDismiss()
        }
    }

    BackHandler { animateAndDismiss() }

    val isMediaSheet = probed?.isSocialMedia ?: initialIsSocial
    val availableOptions: List<SocialMediaFormatOption> = remember(probed, initialIsSocial) {
        probed?.formatOptions?.takeIf { it.isNotEmpty() }
            ?: if (initialIsSocial) defaultSocialOptions else emptyList()
    }
    val videoOptions = remember(availableOptions) { availableOptions.filter { !it.isAudioOnly } }
    val audioOptions = remember(availableOptions) { availableOptions.filter { it.isAudioOnly } }
    val filteredOptions = if (isAudioMode) audioOptions else videoOptions
    val activeFormat = availableOptions.firstOrNull { it.id == selectedFormatId } ?: filteredOptions.firstOrNull()

    fun selectFormat(opt: SocialMediaFormatOption) {
        selectedFormatId = opt.id
        isAudioMode = opt.isAudioOnly
        val base = filename.substringBeforeLast('.').ifBlank { "media" }
        filename = "$base.${opt.ext}"
        probed = probed?.copy(
            selectedFormatId = opt.id,
            contentLength = opt.approxSizeBytes ?: probed?.contentLength
        )
    }

    fun submitTask(startImmediately: Boolean) {
        if (isSubmitting || sharedUrl.isBlank()) return
        isSubmitting = true
        scope.launch {
            val resolvedProbe = (probed ?: if (isMediaSheet) {
                ProbeMetadata(
                    url = sharedUrl,
                    finalUrl = sharedUrl,
                    statusCode = 200,
                    rttMs = 0L,
                    contentLength = activeFormat?.approxSizeBytes,
                    supportsRange = false,
                    etag = null,
                    lastModified = null,
                    contentType = "social/${SocialUrlClassifier.detectPlatformLabel(sharedUrl).lowercase()}",
                    suggestedFilename = filename.ifBlank { "media.mp4" },
                    isTls = sharedUrl.startsWith("https://", true),
                    isSocialMedia = true,
                    socialPlatform = SocialUrlClassifier.detectPlatformLabel(sharedUrl),
                    selectedFormatId = activeFormat?.id ?: selectedFormatId,
                    formatOptions = availableOptions
                )
            } else null)?.copy(
                selectedFormatId = activeFormat?.id ?: selectedFormatId,
                contentLength = activeFormat?.approxSizeBytes ?: probed?.contentLength
            )

            val finalName = filename.trim().ifBlank {
                FormatUtils.extractFilenameFromUrl(sharedUrl)
            }

            app.transferEngine.enqueueDownload(
                url = sharedUrl,
                customName = finalName,
                workerCount = if (isMediaSheet) 1 else workerSlider.toInt(),
                checksumExpected = checksumInput.takeIf { verifyChecksum && it.isNotBlank() },
                wifiOnly = wifiOnly,
                startImmediately = startImmediately,
                probed = resolvedProbe
            )
            onEnqueued(
                if (startImmediately) "Downloading '$finalName' in background"
                else "Added '$finalName' to queue"
            )
        }
    }

    val freeBytes = remember { SafManager.getStorageStats(context).first }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { animateAndDismiss() }
    ) {
        val sheetMaxHeight = maxHeight * 0.88f

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(130)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(180)) { it } + fadeIn(tween(140)),
            exit = slideOutVertically(tween(130)) { it } + fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = FetchbirdTokens.Surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .imePadding()
                    .navigationBarsPadding()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* Absorb clicks inside the sheet */ }
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Drag handle & compact header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .width(40.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(FetchbirdTokens.Outline.copy(alpha = 0.5f))
                        )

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
                                val platformLabel = probed?.socialPlatform
                                    ?: if (initialIsSocial) SocialUrlClassifier.detectPlatformLabel(sharedUrl) else "Direct HTTP"
                                StatusBadge(
                                    text = platformLabel.uppercase(),
                                    textColor = FetchbirdTokens.OnPrimaryContainer,
                                    containerColor = FetchbirdTokens.PrimaryContainer
                                )
                                probed?.durationSeconds?.let { dur ->
                                    StatusBadge(
                                        text = FormatUtils.formatEta(dur),
                                        textColor = FetchbirdTokens.Secondary,
                                        containerColor = FetchbirdTokens.SurfaceContainerHighest
                                    )
                                }
                                if (isProbing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = FetchbirdTokens.Primary
                                    )
                                    Text(
                                        text = "Extracting...",
                                        style = FetchbirdType.LabelSm,
                                        color = FetchbirdTokens.Primary
                                    )
                                } else {
                                    val estSize = activeFormat?.approxSizeBytes ?: probed?.contentLength
                                    if (estSize != null && estSize > 0L) {
                                        StatusBadge(
                                            text = FormatUtils.formatBytes(estSize),
                                            textColor = FetchbirdTokens.OnSurface,
                                            containerColor = FetchbirdTokens.SurfaceContainerHigh
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.SurfaceContainerHigh)
                                        .clickable { onOpenInMainApp(sharedUrl) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = "Open Full Screen",
                                        tint = FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FetchbirdTokens.SurfaceContainerHigh)
                                        .clickable { animateAndDismiss() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Close",
                                        tint = FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val headerTitle = probed?.suggestedFilename
                                ?.substringBeforeLast('.')
                                ?.takeIf { it.isNotBlank() && it != "watch" && it != "video" }
                                ?: titleHint
                                ?: "Fetchbird Quick Download"
                            Text(
                                text = headerTitle,
                                style = FetchbirdType.HeadlineSm,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitleText = buildString {
                                probed?.uploader?.takeIf { it.isNotBlank() }?.let {
                                    append("@$it • ")
                                }
                                append(sharedUrl)
                            }
                            Text(
                                text = subtitleText,
                                style = FetchbirdType.LabelSm,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Scrollable options body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (probeError != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(FetchbirdTokens.Error.copy(alpha = 0.14f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = probeError!!,
                                    style = FetchbirdType.BodySm,
                                    color = FetchbirdTokens.Error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(FetchbirdTokens.SurfaceContainerHigh)
                                        .clickable { triggerProbe(sharedUrl) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Retry", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                                }
                            }
                        }

                        // Format Type Switch + Quality Grid
                        if (isMediaSheet && availableOptions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Video vs Audio Segmented Selector
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(FetchbirdTokens.SurfaceContainerLow)
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        Triple(false, "Video Quality", Icons.Outlined.Videocam),
                                        Triple(true, "Audio Only", Icons.Outlined.Audiotrack)
                                    ).forEach { (audioTab, label, icon) ->
                                        val active = isAudioMode == audioTab
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (active) FetchbirdTokens.Primary else Color.Transparent)
                                                .clickable {
                                                    if (isAudioMode != audioTab) {
                                                        val targetList = if (audioTab) audioOptions else videoOptions
                                                        targetList.firstOrNull()?.let { selectFormat(it) }
                                                            ?: run { isAudioMode = audioTab }
                                                    }
                                                }
                                                .padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = label,
                                                style = FetchbirdType.LabelMd,
                                                color = if (active) FetchbirdTokens.OnPrimary else FetchbirdTokens.OnSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                // Quality Options 2-Column Grid
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    filteredOptions.chunked(2).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowItems.forEach { opt ->
                                                val isSelected = selectedFormatId == opt.id
                                                val borderColor = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.Outline.copy(alpha = 0.25f)
                                                val cardBg = if (isSelected) FetchbirdTokens.PrimaryContainer.copy(alpha = 0.45f) else FetchbirdTokens.SurfaceContainer
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(cardBg)
                                                        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                                                        .clickable { selectFormat(opt) }
                                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                                        Text(
                                                            text = opt.label,
                                                            style = FetchbirdType.LabelMd,
                                                            color = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.OnSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = opt.approxSizeBytes?.let { FormatUtils.formatBytes(it) } ?: opt.ext.uppercase(),
                                                            style = FetchbirdType.LabelSm,
                                                            color = FetchbirdTokens.OnSurfaceVariant,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.CheckCircle,
                                                            contentDescription = "Selected",
                                                            tint = FetchbirdTokens.Primary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (rowItems.size == 1) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Editable File Name
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("FILE NAME", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(FetchbirdTokens.SurfaceContainer)
                                    .border(1.dp, FetchbirdTokens.Outline.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (filename.isEmpty()) {
                                        Text("Target filename...", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline)
                                    }
                                    BasicTextField(
                                        value = filename,
                                        onValueChange = {
                                            filename = it
                                            customNameEdited = true
                                        },
                                        singleLine = true,
                                        textStyle = FetchbirdType.LabelLg.copy(color = FetchbirdTokens.OnSurface),
                                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        // Download Options: Folder + Wi-Fi + SHA-256 + Threads
                        Surface(color = FetchbirdTokens.SurfaceContainer, shape = RoundedCornerShape(12.dp)) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("SAVE TO FOLDER", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                        Text(
                                            text = "${settingsState.defaultSafDisplayPath} (${FormatUtils.formatBytes(freeBytes)} free)",
                                            style = FetchbirdType.BodySm,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(FetchbirdTokens.SurfaceContainerHigh)
                                            .clickable { safTreeLauncher.launch(null) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Change", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Wi-Fi only (skip metered)", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface)
                                    }
                                    Switch(
                                        checked = wifiOnly,
                                        onCheckedChange = { wifiOnly = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = FetchbirdTokens.OnPrimary,
                                            checkedTrackColor = FetchbirdTokens.TealBase
                                        )
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.Secondary, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Verify SHA-256 checksum", style = FetchbirdType.LabelMd, color = FetchbirdTokens.OnSurface)
                                    }
                                    Switch(
                                        checked = verifyChecksum,
                                        onCheckedChange = { verifyChecksum = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = FetchbirdTokens.OnPrimary,
                                            checkedTrackColor = FetchbirdTokens.Primary
                                        )
                                    )
                                }

                                if (verifyChecksum) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(FetchbirdTokens.SurfaceContainerLow)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (checksumInput.isEmpty()) {
                                                Text("Optional 64-char SHA-256 hash", style = FetchbirdType.BodySm, color = FetchbirdTokens.Outline)
                                            }
                                            BasicTextField(
                                                value = checksumInput,
                                                onValueChange = { checksumInput = it },
                                                singleLine = true,
                                                textStyle = FetchbirdType.BodySm.copy(color = FetchbirdTokens.OnSurface),
                                                cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        Icon(Icons.Outlined.Tag, contentDescription = null, tint = FetchbirdTokens.Outline, modifier = Modifier.size(14.dp))
                                    }
                                }

                                if (!isMediaSheet || showAdvanced) {
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Parallel Connections", style = FetchbirdType.LabelSm, color = FetchbirdTokens.OnSurfaceVariant)
                                            Text("${workerSlider.toInt()} threads", style = FetchbirdType.LabelSm, color = FetchbirdTokens.Primary)
                                        }
                                        Slider(
                                            value = workerSlider,
                                            onValueChange = { workerSlider = it },
                                            valueRange = 1f..32f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = FetchbirdTokens.Primary,
                                                activeTrackColor = FetchbirdTokens.Primary
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Action Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FetchbirdTokens.SurfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isSubmitting,
                            onClick = { submitTask(startImmediately = false) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Queue", style = FetchbirdType.LabelLg)
                        }

                        Button(
                            enabled = !isSubmitting,
                            onClick = { submitTask(startImmediately = true) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FetchbirdTokens.TealBase,
                                contentColor = FetchbirdTokens.OnPrimary
                            ),
                            modifier = Modifier.weight(1.5f).height(46.dp)
                        ) {
                            Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Download", style = FetchbirdType.LabelLg)
                        }
                    }
                }
            }
        }
    }
}
