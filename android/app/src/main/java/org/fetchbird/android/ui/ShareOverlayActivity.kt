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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.data.preferences.AppSettingsState
import org.fetchbird.android.domain.model.PlaylistProbeResult
import org.fetchbird.android.domain.model.ProbeMetadata
import org.fetchbird.android.domain.model.SocialMediaFormatOption
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.engine.SocialUrlClassifier
import org.fetchbird.android.storage.saf.SafManager
import org.fetchbird.android.ui.components.PrimaryButton
import org.fetchbird.android.ui.components.SecondaryButton
import org.fetchbird.android.ui.components.StatusIndicator
import org.fetchbird.android.ui.theme.FetchBirdDimensions
import org.fetchbird.android.ui.theme.FetchBirdIconSizes
import org.fetchbird.android.ui.theme.FetchBirdShapes
import org.fetchbird.android.ui.theme.FetchBirdSpacing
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
        val extracted = FormatUtils.extractFirstDownloadableUrl(sharedText)
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        if (!extracted.isNullOrBlank()) {
            targetUrlState.value = extracted
            titleHintState.value = subject
        } else {
            Toast.makeText(applicationContext, "No downloadable HTTP/HTTPS or magnet link found in shared text.", Toast.LENGTH_SHORT).show()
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
    var isProbing by remember(sharedUrl) { mutableStateOf(false) }
    var probeError by remember(sharedUrl) { mutableStateOf<String?>(null) }
    var probed by remember(sharedUrl) { mutableStateOf<ProbeMetadata?>(null) }
    var playlistResult by remember(sharedUrl) { mutableStateOf<PlaylistProbeResult?>(null) }
    var selectedPlaylistIds by remember(sharedUrl) { mutableStateOf<Set<String>>(emptySet()) }
    var playlistSubfolder by remember(sharedUrl) { mutableStateOf(true) }
    var probeJob by remember { mutableStateOf<Job?>(null) }

    val initialIsSocial = remember(sharedUrl) { SocialUrlClassifier.isSocialMediaUrl(sharedUrl) }
    val isExplicitPlaylist = remember(sharedUrl) { SocialUrlClassifier.hasExplicitPlaylistPath(sharedUrl) }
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
    var clipStart by remember { mutableStateOf("") }
    var clipEnd by remember { mutableStateOf("") }
    var workerSlider by remember { mutableFloatStateOf(settingsState.defaultThreadsPerTask.coerceIn(1, 16).toFloat()) }
    var workerSliderEdited by remember(sharedUrl) { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    LaunchedEffect(settingsState.defaultThreadsPerTask) {
        if (!workerSliderEdited) {
            workerSlider = settingsState.defaultThreadsPerTask.coerceIn(1, 16).toFloat()
        }
    }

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
        probeJob?.cancel()
        lateinit var launched: Job
        launched = scope.launch {
            isProbing = true
            probeError = null
            try {
                if (SocialUrlClassifier.hasExplicitPlaylistPath(url)) {
                    app.transferEngine.probePlaylist(url).onSuccess { pl ->
                        playlistResult = pl
                        selectedPlaylistIds = pl.entries.mapTo(LinkedHashSet()) { it.id }
                    }.onFailure { err ->
                        if (err !is CancellationException) {
                            probeError = err.message ?: "Could not load playlist"
                        }
                    }
                } else {
                    app.transferEngine.probeUrl(url).onSuccess { meta ->
                        probed = meta
                        if (!customNameEdited && (meta.isSocialMedia || filename.isBlank() || filename.endsWith(".bin") || filename == "watch")) {
                            val activeExt = meta.formatOptions.firstOrNull { it.id == selectedFormatId }?.ext
                            val base = meta.suggestedFilename.substringBeforeLast('.').ifBlank { "media" }
                            filename = if (activeExt != null) "$base.$activeExt" else meta.suggestedFilename
                        }
                    }.onFailure { err ->
                        if (err !is CancellationException) {
                            probeError = err.message ?: "Could not inspect link"
                        }
                    }
                }
            } finally {
                if (probeJob === launched) {
                    isProbing = false
                }
            }
        }
        probeJob = launched
    }

    LaunchedEffect(sharedUrl) {
        visible = true
        triggerProbe(sharedUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            probeJob?.cancel()
        }
    }

    fun animateAndDismiss() {
        probeJob?.cancel()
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
        if (isExplicitPlaylist) {
            val pl = playlistResult ?: return
            val picked = pl.entries.filter { it.id in selectedPlaylistIds }
            if (picked.isEmpty()) return
            isSubmitting = true
            scope.launch {
                app.transferEngine.enqueuePlaylistEntries(
                    playlistTitle = pl.title,
                    entries = picked,
                    formatId = selectedFormatId,
                    saveInSubfolder = playlistSubfolder,
                    workerCount = workerSlider.toInt().coerceIn(1, 16),
                    wifiOnly = wifiOnly,
                    startImmediately = startImmediately
                )
                onEnqueued(
                    if (startImmediately) "Downloading ${picked.size} playlist items"
                    else "Added ${picked.size} playlist items to queue"
                )
            }
            return
        }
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
                workerCount = workerSlider.toInt().coerceIn(1, 16),
                checksumExpected = checksumInput.takeIf { verifyChecksum && it.isNotBlank() },
                wifiOnly = wifiOnly,
                startImmediately = startImmediately,
                probed = resolvedProbe,
                clipStart = clipStart.takeIf { isMediaSheet && it.isNotBlank() },
                clipEnd = clipEnd.takeIf { isMediaSheet && it.isNotBlank() }
            )
            onEnqueued(
                if (startImmediately) "Downloading '$finalName'"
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
                shape = FetchBirdShapes.SheetTop,
                border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .imePadding()
                    .navigationBarsPadding()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Drag handle & compact header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FetchbirdTokens.SurfaceContainer)
                            .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(FetchbirdTokens.OutlineVariant)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = FetchBirdSpacing.Sm)
                            ) {
                                val platformLabel = probed?.socialPlatform
                                    ?: if (initialIsSocial) SocialUrlClassifier.detectPlatformLabel(sharedUrl) else "Direct link"
                                StatusIndicator(
                                    text = platformLabel,
                                    textColor = FetchbirdTokens.OnPrimaryContainer,
                                    containerColor = FetchbirdTokens.PrimaryContainer
                                )
                                playlistResult?.let { pl ->
                                    StatusIndicator(
                                        text = "${pl.entries.size} videos",
                                        textColor = FetchbirdTokens.OnSurfaceVariant,
                                        containerColor = FetchbirdTokens.Surface
                                    )
                                } ?: probed?.durationSeconds?.let { dur ->
                                    StatusIndicator(
                                        text = FormatUtils.formatEta(dur),
                                        textColor = FetchbirdTokens.OnSurfaceVariant,
                                        containerColor = FetchbirdTokens.Surface
                                    )
                                }
                                if (isProbing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = FetchbirdTokens.Primary
                                    )
                                    Text(
                                        text = if (isExplicitPlaylist) "Loading playlist..." else "Checking formats...",
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.Primary
                                    )
                                } else {
                                    val estSize = activeFormat?.approxSizeBytes ?: probed?.contentLength
                                    if (estSize != null && estSize > 0L) {
                                        Text(
                                            text = FormatUtils.formatBytes(estSize),
                                            style = FetchbirdType.MonoMetricSm,
                                            color = FetchbirdTokens.OnSurfaceVariant
                                        )
                                    }
                                    if (probeError != null) {
                                        Text(
                                            text = "Retry",
                                            style = FetchbirdType.Supporting.copy(fontWeight = FontWeight.SemiBold),
                                            color = FetchbirdTokens.Primary,
                                            modifier = Modifier.clickable { triggerProbe(sharedUrl) }
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onOpenInMainApp(sharedUrl) },
                                    modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = "Open full screen",
                                        tint = FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.size(FetchBirdIconSizes.Md)
                                    )
                                }
                                IconButton(
                                    onClick = { animateAndDismiss() },
                                    modifier = Modifier.size(FetchBirdDimensions.MinTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Close",
                                        tint = FetchbirdTokens.OnSurfaceVariant,
                                        modifier = Modifier.size(FetchBirdIconSizes.Md)
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val headerTitle = playlistResult?.title?.takeIf { it.isNotBlank() }
                                ?: probed?.suggestedFilename
                                    ?.substringBeforeLast('.')
                                    ?.takeIf { it.isNotBlank() && it != "watch" && it != "video" && it != "playlist" }
                                ?: titleHint
                                ?: if (isExplicitPlaylist) "Playlist" else "Download link"
                            Text(
                                text = headerTitle,
                                style = FetchbirdType.SectionHeading,
                                color = FetchbirdTokens.OnSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitleText = buildString {
                                val uploaderName = playlistResult?.uploader?.takeIf { it.isNotBlank() }
                                    ?: probed?.uploader?.takeIf { it.isNotBlank() }
                                uploaderName?.let {
                                    append("@$it · ")
                                }
                                append(sharedUrl)
                            }
                            Text(
                                text = subtitleText,
                                style = FetchbirdType.Supporting,
                                color = FetchbirdTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.6f))

                    // Scrollable options body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Md)
                    ) {
                        if (probeError != null) {
                            Surface(
                                color = FetchbirdTokens.ErrorContainer,
                                shape = FetchBirdShapes.Chip
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = FetchBirdSpacing.Md, vertical = FetchBirdSpacing.Sm),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = probeError!!,
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnErrorContainer,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = FetchBirdSpacing.Sm)
                                    )
                                    TextButton(
                                        onClick = { triggerProbe(sharedUrl) },
                                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = FetchbirdTokens.OnErrorContainer, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.OnErrorContainer)
                                    }
                                }
                            }
                        }

                        // Format Type Switch + Quality Grid
                        if (isMediaSheet && availableOptions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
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
                                        listOf(
                                            Triple(false, "Video", Icons.Outlined.Videocam),
                                            Triple(true, "Audio only", Icons.Outlined.Audiotrack)
                                        ).forEach { (audioTab, label, icon) ->
                                            val active = isAudioMode == audioTab
                                            Surface(
                                                color = if (active) FetchbirdTokens.Surface else FetchbirdTokens.SurfaceContainer,
                                                shape = FetchBirdShapes.Chip,
                                                border = if (active) BorderStroke(1.dp, FetchbirdTokens.OutlineVariant) else null,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 42.dp)
                                                    .clip(FetchBirdShapes.Chip)
                                                    .clickable(role = Role.Tab) {
                                                        if (isAudioMode != audioTab) {
                                                            val targetList = if (audioTab) audioOptions else videoOptions
                                                            targetList.firstOrNull()?.let { selectFormat(it) }
                                                                ?: run { isAudioMode = audioTab }
                                                        }
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 8.dp),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = icon,
                                                        contentDescription = null,
                                                        tint = if (active) FetchbirdTokens.Primary else FetchbirdTokens.OnSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = label,
                                                        style = FetchbirdType.NavLabel,
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (active) FetchbirdTokens.OnSurface else FetchbirdTokens.OnSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Quality Options 2-Column Grid
                                Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                                    filteredOptions.chunked(2).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                        ) {
                                            rowItems.forEach { opt ->
                                                val isSelected = selectedFormatId == opt.id
                                                val borderColor = if (isSelected) FetchbirdTokens.Primary else FetchbirdTokens.OutlineVariant
                                                val cardBg = if (isSelected) FetchbirdTokens.PrimaryContainer else FetchbirdTokens.SurfaceContainer
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 52.dp)
                                                        .clip(FetchBirdShapes.Chip)
                                                        .background(cardBg)
                                                        .border(1.dp, borderColor, FetchBirdShapes.Chip)
                                                        .clickable(role = Role.RadioButton) { selectFormat(opt) }
                                                        .padding(horizontal = FetchBirdSpacing.Md, vertical = 8.dp)
                                                ) {
                                                    val highFps = opt.maxFps?.takeIf { !opt.isAudioOnly && it >= 60 }
                                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Text(
                                                                text = opt.label,
                                                                style = FetchbirdType.ItemTitle,
                                                                color = if (isSelected) FetchbirdTokens.OnPrimaryContainer else FetchbirdTokens.OnSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f, fill = false)
                                                            )
                                                            if (highFps != null) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(
                                                                            if (isSelected) {
                                                                                FetchbirdTokens.Primary.copy(alpha = 0.22f)
                                                                            } else {
                                                                                FetchbirdTokens.Primary.copy(alpha = 0.14f)
                                                                            }
                                                                        )
                                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                                ) {
                                                                    Text(
                                                                        text = "${highFps}fps",
                                                                        style = FetchbirdType.Supporting.copy(
                                                                            fontWeight = FontWeight.Bold
                                                                        ),
                                                                        color = FetchbirdTokens.Primary,
                                                                        maxLines = 1
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Text(
                                                            text = opt.approxSizeBytes?.let { FormatUtils.formatBytes(it) } ?: opt.ext.uppercase(),
                                                            style = FetchbirdType.Supporting,
                                                            color = if (isSelected) FetchbirdTokens.OnPrimaryContainer.copy(alpha = 0.85f) else FetchbirdTokens.OnSurfaceVariant,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.CheckCircle,
                                                            contentDescription = "Selected",
                                                            tint = FetchbirdTokens.Primary,
                                                            modifier = Modifier.size(18.dp)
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

                        playlistResult?.let { pl ->
                            val allSelected = selectedPlaylistIds.size == pl.entries.size
                            Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Xs)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = FetchBirdSpacing.Sm)) {
                                        Text(
                                            text = "Playlist videos",
                                            style = FetchbirdType.Supporting,
                                            color = FetchbirdTokens.OnSurfaceVariant
                                        )
                                        Text(
                                            text = "${selectedPlaylistIds.size} of ${pl.entries.size} selected",
                                            style = FetchbirdType.ItemTitle,
                                            color = FetchbirdTokens.OnSurface
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            selectedPlaylistIds = if (allSelected) emptySet()
                                            else pl.entries.mapTo(LinkedHashSet()) { it.id }
                                        }
                                    ) {
                                        Text(
                                            text = if (allSelected) "Clear" else "Select all",
                                            style = FetchbirdType.ButtonLabel,
                                            color = FetchbirdTokens.Primary
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(FetchBirdShapes.Chip)
                                        .background(FetchbirdTokens.SurfaceContainer)
                                        .border(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f), FetchBirdShapes.Chip)
                                        .clickable { playlistSubfolder = !playlistSubfolder }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = playlistSubfolder,
                                        onCheckedChange = { playlistSubfolder = it },
                                        colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                                    )
                                    Text(
                                        text = "Save into playlist subfolder",
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurface
                                    )
                                }

                                pl.entries.take(40).forEach { entry ->
                                    val checked = entry.id in selectedPlaylistIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(FetchBirdShapes.Chip)
                                            .background(FetchbirdTokens.SurfaceContainer)
                                            .clickable {
                                                selectedPlaylistIds = if (checked) selectedPlaylistIds - entry.id else selectedPlaylistIds + entry.id
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selectedPlaylistIds = if (isChecked) selectedPlaylistIds + entry.id else selectedPlaylistIds - entry.id
                                            },
                                            colors = CheckboxDefaults.colors(checkedColor = FetchbirdTokens.Primary)
                                        )
                                        Text(
                                            text = entry.title,
                                            style = FetchbirdType.Supporting,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        entry.durationSeconds?.let { dur ->
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = FormatUtils.formatEta(dur),
                                                style = FetchbirdType.MonoMetricSm,
                                                color = FetchbirdTokens.OnSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                if (pl.entries.size > 40) {
                                    Text(
                                        text = "+ ${pl.entries.size - 40} more videos included",
                                        style = FetchbirdType.Supporting,
                                        color = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (!isExplicitPlaylist) {
                            // Editable File Name
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("File name", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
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
                                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (filename.isEmpty()) {
                                            Text("Enter file name", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurfaceVariant)
                                        }
                                        BasicTextField(
                                            value = filename,
                                            onValueChange = {
                                                filename = it
                                                customNameEdited = true
                                            },
                                            singleLine = true,
                                            textStyle = FetchbirdType.ItemTitle.copy(color = FetchbirdTokens.OnSurface),
                                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        // Save Folder & Collapsible Advanced Options
                        Surface(
                            color = FetchbirdTokens.SurfaceContainer,
                            shape = FetchBirdShapes.Input,
                            border = BorderStroke(1.dp, FetchbirdTokens.OutlineVariant.copy(alpha = 0.7f))
                        ) {
                            Column(
                                modifier = Modifier.padding(FetchBirdSpacing.Md),
                                verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("Save to", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                        Text(
                                            text = "${settingsState.defaultSafDisplayPath} (${FormatUtils.formatBytes(freeBytes)} free)",
                                            style = FetchbirdType.BodySm,
                                            color = FetchbirdTokens.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = { safTreeLauncher.launch(null) },
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Change", style = FetchbirdType.ButtonLabel, color = FetchbirdTokens.Primary)
                                    }
                                }

                                HorizontalDivider(color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.5f))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 44.dp)
                                        .clickable(role = Role.Button) { showAdvanced = !showAdvanced },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Tune, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(FetchBirdSpacing.Sm))
                                        Text("Download options", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface)
                                    }
                                    Icon(
                                        imageVector = if (showAdvanced) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = if (showAdvanced) "Hide download options" else "Show download options",
                                        tint = FetchbirdTokens.OnSurfaceVariant
                                    )
                                }

                                AnimatedVisibility(visible = showAdvanced) {
                                    Column(verticalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = FetchbirdTokens.Primary, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("Wi-Fi only", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface)
                                            }
                                            Switch(
                                                checked = wifiOnly,
                                                onCheckedChange = { wifiOnly = it },
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = FetchbirdTokens.OnPrimary,
                                                    checkedTrackColor = FetchbirdTokens.Primary
                                                )
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("Verify SHA-256 checksum", style = FetchbirdType.Body, color = FetchbirdTokens.OnSurface)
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
                                                    .heightIn(min = 44.dp)
                                                    .clip(FetchBirdShapes.Chip)
                                                    .background(FetchbirdTokens.Surface)
                                                    .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(modifier = Modifier.weight(1f)) {
                                                    if (checksumInput.isEmpty()) {
                                                        Text("Optional 64-character SHA-256 hash", style = FetchbirdType.BodySm, color = FetchbirdTokens.OnSurfaceVariant)
                                                    }
                                                    BasicTextField(
                                                        value = checksumInput,
                                                        onValueChange = { checksumInput = it },
                                                        singleLine = true,
                                                        textStyle = FetchbirdType.MonoLog.copy(color = FetchbirdTokens.OnSurface),
                                                        cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                                Icon(Icons.Outlined.Tag, contentDescription = null, tint = FetchbirdTokens.OnSurfaceVariant, modifier = Modifier.size(16.dp))
                                            }
                                        }

                                        if (isMediaSheet && !isExplicitPlaylist) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                                            ) {
                                                listOf(
                                                    Triple(clipStart, "Trim start (00:30)", { v: String -> clipStart = v }),
                                                    Triple(clipEnd, "Trim end (02:00)", { v: String -> clipEnd = v })
                                                ).forEach { (value, hint, onChange) ->
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 40.dp)
                                                            .clip(FetchBirdShapes.Chip)
                                                            .background(FetchbirdTokens.Surface)
                                                            .border(1.dp, FetchbirdTokens.OutlineVariant, FetchBirdShapes.Chip)
                                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                                        contentAlignment = Alignment.CenterStart
                                                    ) {
                                                        if (value.isEmpty()) {
                                                            Text(hint, style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant, maxLines = 1)
                                                        }
                                                        BasicTextField(
                                                            value = value,
                                                            onValueChange = onChange,
                                                            singleLine = true,
                                                            textStyle = FetchbirdType.MonoMetricSm.copy(color = FetchbirdTokens.OnSurface),
                                                            cursorBrush = SolidColor(FetchbirdTokens.Primary),
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Column {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("Parallel connections", style = FetchbirdType.Supporting, color = FetchbirdTokens.OnSurfaceVariant)
                                                Text("${workerSlider.toInt()}", style = FetchbirdType.MonoMetricSm, color = FetchbirdTokens.Primary)
                                            }
                                            Slider(
                                                value = workerSlider,
                                                onValueChange = {
                                                    workerSliderEdited = true
                                                    workerSlider = it
                                                },
                                                valueRange = 1f..16f,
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
                    }

                    HorizontalDivider(color = FetchbirdTokens.OutlineVariant.copy(alpha = 0.6f))

                    // Bottom Action Bar
                    val canSubmit = !isSubmitting && (!isExplicitPlaylist || (playlistResult != null && selectedPlaylistIds.isNotEmpty()))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FetchbirdTokens.Surface)
                            .padding(horizontal = FetchBirdSpacing.Lg, vertical = FetchBirdSpacing.Md),
                        horizontalArrangement = Arrangement.spacedBy(FetchBirdSpacing.Sm)
                    ) {
                        SecondaryButton(
                            text = "Queue",
                            onClick = { submitTask(startImmediately = false) },
                            enabled = canSubmit,
                            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                            modifier = Modifier.weight(1f)
                        )
                        PrimaryButton(
                            text = if (isExplicitPlaylist && playlistResult != null) "Download (${selectedPlaylistIds.size})" else "Download",
                            onClick = { submitTask(startImmediately = true) },
                            enabled = canSubmit,
                            icon = Icons.Outlined.Download,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }
            }
        }
    }
}
