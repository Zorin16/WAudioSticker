package com.stiksound.studio

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.ComponentActivity
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.stiksound.studio.data.StickerFolder
import com.stiksound.studio.data.StickerItem
import com.stiksound.studio.data.StickerRepository
import com.stiksound.studio.data.StickerType
import com.stiksound.studio.engine.*
import com.stiksound.studio.service.WhatsAppEngineService
import com.stiksound.studio.ui.screens.*
import com.stiksound.studio.ui.theme.StikSoundTheme
import com.stiksound.studio.ui.theme.ThemePreferencesRepository
import com.stiksound.studio.ui.theme.ThemeSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.stiksound.studio.ui.theme.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import java.io.File
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener { splashViewProvider ->
            val rootView = splashViewProvider.view
            val iconView = runCatching { splashViewProvider.iconView }.getOrNull()
            val anims = mutableListOf<android.animation.Animator>(
                ObjectAnimator.ofFloat(rootView, View.ALPHA, 1f, 0f).apply {
                    duration = 320L
                    interpolator = DecelerateInterpolator()
                }
            )
            if (iconView != null) {
                anims.add(
                    ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.24f).apply {
                        duration = 320L
                        interpolator = OvershootInterpolator(1.1f)
                    }
                )
                anims.add(
                    ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.24f).apply {
                        duration = 320L
                        interpolator = OvershootInterpolator(1.1f)
                    }
                )
                anims.add(
                    ObjectAnimator.ofFloat(iconView, View.ALPHA, 1f, 0f).apply {
                        duration = 260L
                        interpolator = DecelerateInterpolator()
                    }
                )
            }
            AnimatorSet().apply {
                playTogether(anims)
                doOnEnd { splashViewProvider.remove() }
                start()
            }
        }
        enableEdgeToEdge()
        // v15.0.0: LocalBotMediaServer vive EXCLUSIVAMENTE en WhatsAppEngineService (:node_engine)
        // para que nunca quede congelado ni muerto al cerrar la app.
        setContent { StikSoundApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StikSoundApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeRepo = remember { ThemePreferencesRepository(context) }
    val stickerRepo = remember { StickerRepository(context) }
    val waClient = remember { LocalWhatsAppClient() }

    val themeSettings by themeRepo.settingsFlow.collectAsState(initial = ThemeSettings())

    var selectedTab by remember { mutableIntStateOf(0) }
    var showOnboarding by remember { mutableStateOf(OnboardingPrefs.shouldShow(context)) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFloatIndex by remember { mutableFloatStateOf(0f) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    var loadedMedia by remember { mutableStateOf<LoadedMedia?>(null) }
    var editConfig by remember { mutableStateOf(StickerEditConfig()) }
    var videoAudioMode by remember { mutableStateOf(VideoAudioMode.ORIGINAL) }
    var videoStartSec by remember { mutableFloatStateOf(0f) }
    var videoClipDurationSec by remember { mutableFloatStateOf(10f) }
    var splitVideoSeries by remember { mutableStateOf(false) }
    var audioStartSec by remember { mutableFloatStateOf(0f) }
    var audioClipDurationSec by remember { mutableFloatStateOf(5f) }
    val editorHistory = remember { EditorHistoryStack() }
    var historyVersion by remember { mutableIntStateOf(0) }
    fun currentSnapshot() = EditorSnapshot(
        config = editConfig,
        videoStartSec = videoStartSec,
        videoClipDurationSec = videoClipDurationSec,
        videoAudioMode = videoAudioMode,
        audioStartSec = audioStartSec,
        audioClipDurationSec = audioClipDurationSec,
        splitVideoSeries = splitVideoSeries
    )
    fun recordEdit(coalesceKey: String? = null) {
        editorHistory.record(currentSnapshot(), coalesceKey)
        historyVersion += 1
    }
    fun applySnapshot(snap: EditorSnapshot) {
        editConfig = snap.config
        videoStartSec = snap.videoStartSec
        videoClipDurationSec = snap.videoClipDurationSec
        videoAudioMode = snap.videoAudioMode
        audioStartSec = snap.audioStartSec
        audioClipDurationSec = snap.audioClipDurationSec
        splitVideoSeries = snap.splitVideoSeries
        historyVersion += 1
    }
    LaunchedEffect(loadedMedia?.uri) {
        editorHistory.reset(currentSnapshot())
        historyVersion += 1
    }

    var selectedAudio by remember { mutableStateOf<File?>(null) }
    var savedAudios by remember { mutableStateOf(LosslessAudioExtractor.listSavedAudios(context)) }
    var lastExtracted by remember { mutableStateOf<ExtractedAudioItem?>(null) }
    var isVideoMode by remember { mutableStateOf(false) }

    var libraryItems by remember { mutableStateOf(stickerRepo.loadAll()) }
    var folders by remember { mutableStateOf(stickerRepo.loadFolders()) }
    var sendingPackProgress by remember { mutableStateOf<String?>(null) }
    var packSendJob by remember { mutableStateOf<Job?>(null) }
    var pendingExportFolder by remember { mutableStateOf<StickerFolder?>(null) }

    var engineStatus by remember { mutableStateOf(EngineStatus()) }
    val stickerProcessState by StickerProcessTracker.state.collectAsState()
    val botProcessState by StickerProcessTracker.botState.collectAsState()
    var targetJid by remember { mutableStateOf("") }
    var logsText by remember { mutableStateOf("") }

    val snackbar = remember { SnackbarHostState() }
    fun toast(msg: String) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(themeSettings.language, engineStatus.running) {
        if (engineStatus.running) {
            runCatching { waClient.setBotLanguage(themeSettings.language.code) }
        }
    }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(perms.toTypedArray())
        // Limpieza automática de caché temporal antigua (>6h) en segundo plano para mantener la app liviana
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val cutoff = System.currentTimeMillis() - 6L * 3600L * 1000L
                context.cacheDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("fast_frames_") || f.name.startsWith("grid_frames_") ||
                        f.name == "tenor_gifs" || f.name == "tenor_mp4" || f.name == "opus_out"
                    ) {
                        if (f.isDirectory) {
                            f.listFiles()?.forEach { child -> if (child.lastModified() < cutoff) child.deleteRecursively() }
                            if (f.listFiles().isNullOrEmpty() && f.lastModified() < cutoff) f.delete()
                        } else if (f.lastModified() < cutoff) {
                            f.delete()
                        }
                    }
                }
            }
        }
        val botStateFile = File(context.filesDir, "bot_process_state.json")
        while (true) {
            engineStatus = waClient.getStatus()
            StickerProcessTracker.syncBotStateFromFile(botStateFile)
            delay(2500)
        }
    }

    // Al elegir imagen/video/GIF nuevo: NO arrastra audio previo ni guarda audio del video automáticamente
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val loaded = StickerImageProcessor.loadMediaFromUri(context, uri)
                if (loaded != null) {
                    loadedMedia = loaded
                    editConfig = StickerEditConfig()
                    selectedAudio = null // Limpia cualquier audio anterior!
                    if (loaded.kind == MediaKind.VIDEO) {
                        isVideoMode = true
                        videoAudioMode = VideoAudioMode.ORIGINAL
                        val total = (loaded.durationMs / 1000f).coerceAtLeast(0.5f)
                        videoStartSec = 0f
                        videoClipDurationSec = total.coerceAtMost(10f)
                    } else if (loaded.kind == MediaKind.GIF) {
                        isVideoMode = true
                    } else {
                        isVideoMode = false
                    }
                } else {
                    toast("Error al abrir archivo")
                }
            }
        }
    }

    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                var count = 0
                uris.forEachIndexed { idx, uri ->
                    val media = StickerImageProcessor.loadMediaFromUri(context, uri) ?: return@forEachIndexed
                    val rendered = StickerImageProcessor.renderFinalSticker(media.previewBitmap, editConfig)
                    val file = StickerImageProcessor.saveAsWebP(context, rendered, "lote_${System.currentTimeMillis()}_$idx.webp", themeSettings.metadata.packName, themeSettings.metadata.author, themeSettings.metadata.emojis)
                    libraryItems = stickerRepo.add(
                        StickerItem(
                            id = "st_${System.currentTimeMillis()}_$idx",
                            title = "Lote #${idx + 1}",
                            imagePath = file.absolutePath,
                            type = StickerType.STATIC
                        )
                    )
                    count++
                }
                toast("$count stickers OK")
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val out = File(LosslessAudioExtractor.getExtractedDir(context), "import_${System.currentTimeMillis() % 100000}.audio")
                context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                selectedAudio = out
                savedAudios = LosslessAudioExtractor.listSavedAudios(context)
                toast("Audio OK")
            }
        }
    }

    val videoToAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val res = LosslessAudioExtractor.extractOriginalAudio(context, uri)
                    lastExtracted = res
                    selectedAudio = res.file
                    savedAudios = LosslessAudioExtractor.listSavedAudios(context)
                    toast("Audio: ${res.title}")
                }.onFailure { toast("Error: ${it.message}") }
            }
        }
    }

    val exportStksLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val fld = pendingExportFolder
        if (uri != null && fld != null) {
            scope.launch {
                runCatching {
                    val count = stickerRepo.exportPackStks(fld, uri)
                    toast("Pack .stks exportado ($count stickers)")
                }.onFailure { toast("Error exportando .stks: ${it.message}") }
            }
        }
        pendingExportFolder = null
    }

    val importStksLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val (fld, count) = stickerRepo.importPackStks(uri)
                    folders = stickerRepo.loadFolders()
                    libraryItems = stickerRepo.loadAll()
                    toast("Pack '${fld.name}' importado ($count)")
                }.onFailure { toast("Error .stks: ${it.message}") }
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val dir = File(context.filesDir, "custom_fonts").apply { mkdirs() }
                    val out = File(dir, "font_${System.currentTimeMillis()}.ttf")
                    context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                    // Validar que sea una fuente válida antes de aplicarla
                    android.graphics.Typeface.createFromFile(out)
                    editConfig = editConfig.copy(customFontPath = out.absolutePath)
                    toast("Fuente cargada OK")
                }.onFailure { toast("Archivo no es una fuente .ttf/.otf válida") }
            }
        }
    }

    suspend fun prepareAudioForCurrentSticker(media: LoadedMedia): File? {
        val useV2 = themeSettings.useMotorV2App && SimpleStickerNativeEncoder.isAvailable()
        return when {
            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.MUTE -> null
            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.ORIGINAL -> {
                if (useV2) {
                    SimpleStickerNativeEncoder.extractAudioWithMotorV2(context, media.uri, videoStartSec, videoClipDurationSec)
                } else {
                    FFmpegMediaConverter.extractSyncedOpusFromVideo(context, media.uri, videoStartSec, videoClipDurationSec)
                }
            }
            else -> selectedAudio?.let {
                val maxDur = audioClipDurationSec.coerceIn(0.5f, 10f)
                if (useV2) {
                    SimpleStickerNativeEncoder.extractAudioWithMotorV2(context, Uri.fromFile(it), audioStartSec, maxDur)
                } else {
                    FFmpegMediaConverter.convertAudioToWhatsAppOpus(context, it, maxDur, audioStartSec)
                }
            }
        }
    }

    // Botón Atrás inteligente: vuelve al Editor desde otras pestañas, y pide pulsar 2 veces para salir
    BackHandler {
        if (selectedTab != 0) {
            selectedTab = 0
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressMs < 2000L) {
                (context as? ComponentActivity)?.finish()
            } else {
                lastBackPressMs = now
                toast(if (themeSettings.language == com.stiksound.studio.ui.theme.AppLanguage.EN) "Press back again to exit" else "Pulsá atrás de nuevo para salir")
            }
        }
    }

    StikSoundTheme(settings = themeSettings) {
        val navItems = listOf(
            Triple(tr("Editor", "Editor"), Icons.Rounded.Brush, 0),
            Triple(tr("Audio", "Audio"), Icons.Rounded.GraphicEq, 1),
            Triple(tr("Biblioteca", "Library"), Icons.Rounded.GridView, 2),
            Triple("WhatsApp", Icons.Rounded.Chat, 3),
            Triple(tr("Ajustes", "Settings"), Icons.Rounded.Tune, 4)
        )

        var entered by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { entered = true }
        val appAlpha by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = androidx.compose.animation.core.tween(260),
            label = "app_enter_alpha"
        )
        val appScale by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (entered) 1f else 0.968f,
            animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 420f),
            label = "app_enter_scale"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .graphicsLayer {
                    alpha = appAlpha
                    scaleX = appScale
                    scaleY = appScale
                }
                .windowInsetsPadding(WindowInsets.statusBars)
                .pointerInput(selectedTab, navItems.size) {
                    val swipeThreshold = 72.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var previous = down.position
                        var totalX = 0f
                        var totalY = 0f
                        var childConsumed = false
                        var completed = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val delta = change.position - previous
                            // Un tap consume el down/up de clickable; no debe bloquear el swipe.
                            // Solo respetamos el consumo de desplazamientos reales (slider/scroll/pan).
                            if (change.isConsumed && change.pressed && kotlin.math.hypot(delta.x, delta.y) > 1f) {
                                childConsumed = true
                            }
                            totalX += delta.x
                            totalY += delta.y
                            previous = change.position
                            if (!change.pressed) {
                                completed = true
                                break
                            }
                        }
                        if (completed && !childConsumed &&
                            kotlin.math.abs(totalX) >= swipeThreshold &&
                            kotlin.math.abs(totalX) > kotlin.math.abs(totalY) * 1.25f
                        ) {
                            val step = if (totalX < 0f) 1 else -1
                            selectedTab = (selectedTab + step).coerceIn(0, navItems.lastIndex)
                        }
                    }
                }
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier.navigationBarsPadding().padding(bottom = if (themeSettings.floatingNavBar) (themeSettings.navBarHeightDp + 24f).dp else 12.dp)
                    ) { data ->
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value != SwipeToDismissBoxValue.Settled) { data.dismiss(); true } else false
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {},
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            val isError = data.visuals.message.contains("Error", ignoreCase = true) ||
                                data.visuals.message.contains("falló", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                                tonalElevation = 6.dp,
                                shadowElevation = 6.dp,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline,
                                        contentDescription = null,
                                        tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                    Text(text = data.visuals.message, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                },
                topBar = {
                    val pulseTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "wa_pulse")
                    val pulseAlpha by pulseTransition.animateFloat(
                        initialValue = 0.45f,
                        targetValue = 1f,
                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                            animation = androidx.compose.animation.core.tween(950),
                            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                        ),
                        label = "pulse_alpha"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = navItems.getOrNull(selectedTab)?.first ?: "WAudioSticker",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.clip(CircleShape).clickable { selectedTab = 3 }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val dotColor = when {
                                    engineStatus.connected -> Color(0xFF30D158)
                                    engineStatus.running -> Color(0xFFFF9F0A)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .graphicsLayer { alpha = if (engineStatus.running) pulseAlpha else 1f }
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = when {
                                        engineStatus.connected -> "Online"
                                        engineStatus.running -> tr("Conectando", "Connecting")
                                        else -> "Offline"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!themeSettings.floatingNavBar) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                            navItems.forEach { (label, icon, idx) ->
                                NavigationBarItem(
                                    selected = selectedTab == idx,
                                    onClick = { selectedTab = idx },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                val scrubDelta = if (isScrubbing && themeSettings.tabTransition != com.stiksound.studio.ui.theme.TabTransitionStyle.NONE) {
                    (scrubFloatIndex - selectedTab.toFloat()).coerceIn(-1f, 1f)
                } else 0f
                val smoothScrub by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = scrubDelta,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 640f),
                    label = "tab_scrub_link"
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .graphicsLayer {
                            val absS = kotlin.math.abs(smoothScrub)
                            when (themeSettings.tabTransition) {
                                com.stiksound.studio.ui.theme.TabTransitionStyle.PARALLAX_DEPTH -> {
                                    translationX = -smoothScrub * 38f
                                    scaleX = 1f - absS * 0.024f
                                    scaleY = 1f - absS * 0.024f
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.LIQUID_ZOOM -> {
                                    translationX = -smoothScrub * 24f
                                    scaleX = 1f - absS * 0.042f
                                    scaleY = 1f - absS * 0.042f
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.PERSPECTIVE_3D -> {
                                    cameraDistance = 14f * density
                                    rotationY = -smoothScrub * 7.5f
                                    translationX = -smoothScrub * 28f
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.ELEVATION_LIFT -> {
                                    translationY = absS * 16f
                                    scaleX = 1f - absS * 0.018f
                                    scaleY = 1f - absS * 0.018f
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.NONE -> {}
                            }
                        }
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            when (themeSettings.tabTransition) {
                                com.stiksound.studio.ui.theme.TabTransitionStyle.PARALLAX_DEPTH -> {
                                    (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { w -> dir * (w / 4) } +
                                        scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.96f) +
                                        fadeIn(tween(190))) togetherWith
                                        (slideOutHorizontally(tween(170, easing = FastOutSlowInEasing)) { w -> -dir * (w / 5) } +
                                            scaleOut(tween(170), targetScale = 0.97f) +
                                            fadeOut(tween(130)))
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.LIQUID_ZOOM -> {
                                    (scaleIn(tween(230, easing = FastOutSlowInEasing), initialScale = 0.91f) +
                                        slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { w -> dir * (w / 8) } +
                                        fadeIn(tween(180))) togetherWith
                                        (scaleOut(tween(160), targetScale = 1.04f) + fadeOut(tween(130)))
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.PERSPECTIVE_3D -> {
                                    (slideInHorizontally(tween(230, easing = FastOutSlowInEasing)) { w -> dir * (w / 3) } +
                                        scaleIn(tween(230, easing = FastOutSlowInEasing), initialScale = 0.93f) +
                                        fadeIn(tween(190))) togetherWith
                                        (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { w -> -dir * (w / 3) } +
                                            scaleOut(tween(180), targetScale = 0.93f) +
                                            fadeOut(tween(130)))
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.ELEVATION_LIFT -> {
                                    (slideInVertically(tween(210, easing = FastOutSlowInEasing)) { 38 } +
                                        scaleIn(tween(210, easing = FastOutSlowInEasing), initialScale = 0.97f) +
                                        fadeIn(tween(180))) togetherWith
                                        (slideOutVertically(tween(150)) { -22 } + fadeOut(tween(120)))
                                }
                                com.stiksound.studio.ui.theme.TabTransitionStyle.NONE -> {
                                    EnterTransition.None togetherWith ExitTransition.None
                                }
                            }
                        },
                        label = "main_tab_transition"
                    ) { tab ->
                    when (tab) {
                        0 -> EditorScreen(
                            loadedMedia = loadedMedia,
                            config = editConfig,
                            attachedAudio = if (loadedMedia?.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.MUTE) null else selectedAudio,
                            videoAudioMode = videoAudioMode,
                            videoStartSec = videoStartSec,
                            videoClipDurationSec = videoClipDurationSec,
                            splitVideoSeries = splitVideoSeries,
                            onSplitVideoSeriesChange = { splitVideoSeries = it; recordEdit("series") },
                            onVideoStartChange = { videoStartSec = it; recordEdit("vtrim") },
                            onVideoDurationChange = { videoClipDurationSec = it; recordEdit("vtrim") },
                            onVideoAudioModeChange = { videoAudioMode = it; recordEdit("vaudio") },
                            audioStartSec = audioStartSec,
                            audioClipDurationSec = audioClipDurationSec,
                            onAudioStartChange = { audioStartSec = it; recordEdit("atrim") },
                            onAudioDurationChange = { audioClipDurationSec = it; recordEdit("atrim") },
                            onConfigChange = { editConfig = it; recordEdit("cfg") },
                            onClearEditor = {
                                loadedMedia = null
                                editConfig = StickerEditConfig()
                                selectedAudio = null
                                videoStartSec = 0f
                                videoClipDurationSec = 10f
                                splitVideoSeries = false
                            },
                            onPickMedia = { mediaPicker.launch(arrayOf("image/*", "video/*")) },
                            onLoadGifFile = { gifFile ->
                                scope.launch {
                                    runCatching {
                                        val videoFile = FFmpegMediaConverter.convertGifToSmoothMp4(context, gifFile)
                                        val uri = Uri.fromFile(videoFile)
                                        val loaded = StickerImageProcessor.loadMediaFromUri(context, uri)
                                        loadedMedia = loaded
                                        selectedAudio = null
                                        videoAudioMode = VideoAudioMode.MUTE
                                        editConfig = StickerEditConfig(grid2x2 = editConfig.grid2x2)
                                        videoStartSec = 0f
                                        val durSec = ((loaded?.durationMs ?: 3000L) / 1000f).coerceIn(0.5f, 10f)
                                        videoClipDurationSec = durSec
                                        toast("GIF cargado como video fluido")
                                    }.onFailure { toast("Error GIF: ${it.message}") }
                                }
                            },
                            onPickCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                            navBottomPaddingDp = if (themeSettings.floatingNavBar) (themeSettings.navBarHeightDp + 28f) else 10f,
                            processState = stickerProcessState,
                            onDismissProcess = { StickerProcessTracker.dismiss() },
                            onCancelProcess = {
                                StickerCancelController.cancelCurrent()
                                toast("Procesamiento cancelado")
                            },
                            canUndo = historyVersion >= 0 && editorHistory.canUndo,
                            canRedo = historyVersion >= 0 && editorHistory.canRedo,
                            onUndo = { editorHistory.undo()?.let { applySnapshot(it) } },
                            onRedo = { editorHistory.redo()?.let { applySnapshot(it) } },
                            onOpenAudioTab = { selectedTab = 1 },
                            onSaveSticker = {
                                val media = loadedMedia ?: return@EditorScreen
                                val job = scope.launch {
                                    try {
                                    runCatching {
                                        val isAnim = media.kind == MediaKind.VIDEO || media.kind == MediaKind.GIF
                                        val soundDurationSec = when {
                                            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.ORIGINAL -> videoClipDurationSec
                                            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.REPLACE -> minOf(videoClipDurationSec, audioClipDurationSec)
                                            else -> audioClipDurationSec
                                        }.coerceIn(0.5f, 10f)
                                        val totalVidSec = (media.durationMs / 1000f).coerceAtMost(120f)
                                        if (splitVideoSeries && media.kind == MediaKind.VIDEO && totalVidSec > 10.5f && !editConfig.grid2x2) {
                                            val totalParts = kotlin.math.ceil(((totalVidSec - 0.35f).coerceAtLeast(1f)) / 10f).toInt().coerceAtLeast(2)
                                            val audioDir = File(context.filesDir, "pack_audios").apply { mkdirs() }
                                            for (p in 0 until totalParts) {
                                                val s0 = p * 10f
                                                val s1 = (s0 + 10f).coerceAtMost(totalVidSec)
                                                val segDur = (s1 - s0).coerceIn(0.5f, 10f)
                                                if (s1 - s0 < 0.5f) break
                                                toast("Guardando parte ${p + 1}/$totalParts...")
                                                val (webp, partOpus) = coroutineScope {
                                                    val wDef = async {
                                                        FFmpegMediaConverter.convertVideoOrGifToAnimatedWebP(
                                                            context, media.uri, false, s0, s1,
                                                            editConfig, themeSettings.metadata.packName,
                                                            themeSettings.metadata.author, themeSettings.metadata.emojis,
                                                            useMotorV2 = themeSettings.useMotorV2App,
                                                            withAudioPreset = (videoAudioMode != VideoAudioMode.MUTE)
                                                        )
                                                    }
                                                    val aDef = async {
                                                        when (videoAudioMode) {
                                                            VideoAudioMode.MUTE -> null
                                                            VideoAudioMode.ORIGINAL -> runCatching {
                                                                FFmpegMediaConverter.extractSyncedOpusFromVideo(context, media.uri, s0, segDur)
                                                            }.getOrNull()
                                                            VideoAudioMode.REPLACE -> selectedAudio?.let { audFile ->
                                                                runCatching {
                                                                    FFmpegMediaConverter.extractSyncedOpusFromVideo(context, Uri.fromFile(audFile), audioStartSec + s0, segDur)
                                                                }.getOrNull()
                                                            }
                                                        }
                                                    }
                                                    wDef.await() to aDef.await()
                                                }
                                                val savedAud = partOpus?.let { srcFile ->
                                                    val dst = File(audioDir, "st_sp_${System.currentTimeMillis()}_${p + 1}.ogg")
                                                    srcFile.copyTo(dst, overwrite = true)
                                                    dst
                                                }
                                                libraryItems = stickerRepo.add(
                                                    StickerItem(
                                                        id = "st_${System.currentTimeMillis()}_${p + 1}",
                                                        title = "Video (${p + 1}/$totalParts)",
                                                        imagePath = webp.absolutePath,
                                                        audioPath = savedAud?.absolutePath,
                                                        type = if (savedAud != null) StickerType.SOUND_VIDEO else StickerType.STATIC,
                                                        durationSec = segDur
                                                    )
                                                )
                                            }
                                            toast("Serie guardada ($totalParts stickers)")
                                            return@runCatching
                                        }
                                        val opusAudio = prepareAudioForCurrentSticker(media)
                                        val persistedAudio = opusAudio?.let { srcFile ->
                                            val dir = File(context.filesDir, "pack_audios").apply { mkdirs() }
                                            val dst = File(dir, "st_a_${System.currentTimeMillis()}.ogg")
                                            srcFile.copyTo(dst, overwrite = true)
                                            dst
                                        }
                                        if (editConfig.grid2x2) {
                                            toast("Generando Grid (${editConfig.gridLayout.cols * editConfig.gridLayout.rows} stickers)...")
                                            val files = if (isAnim) {
                                                FFmpegMediaConverter.convertVideoOrGifToGrid2x2WebP(
                                                    context, media.uri, media.kind == MediaKind.GIF,
                                                    videoStartSec, videoStartSec + videoClipDurationSec,
                                                    editConfig, themeSettings.metadata.packName,
                                                    themeSettings.metadata.author, themeSettings.metadata.emojis
                                                )
                                            } else {
                                                val tiles = StickerImageProcessor.renderGrid2x2Tiles(media.previewBitmap, editConfig)
                                                val ts = System.currentTimeMillis()
                                                tiles.mapIndexed { idx, bmp ->
                                                    val f = StickerImageProcessor.saveAsWebP(context, bmp, "grid_${ts}_${idx + 1}.webp", themeSettings.metadata.packName, themeSettings.metadata.author, themeSettings.metadata.emojis)
                                                    bmp.recycle()
                                                    f
                                                }
                                            }
                                            files.forEachIndexed { idx, f ->
                                                val useAud = when (editConfig.gridAudioMode) { GridAudioMode.FIRST_ONLY -> idx == 0; GridAudioMode.ALL_TILES -> true; GridAudioMode.MUTE -> false }
                                                val audPath = if (useAud) persistedAudio?.absolutePath else null
                                                libraryItems = stickerRepo.add(
                                                    StickerItem(
                                                        id = "grid_${System.currentTimeMillis()}_${idx + 1}",
                                                        title = "Grid ${idx + 1}/${files.size}",
                                                        imagePath = f.absolutePath,
                                                        audioPath = audPath,
                                                        type = when {
                                                            audPath == null -> StickerType.STATIC
                                                            isAnim -> StickerType.SOUND_VIDEO
                                                            else -> StickerType.SOUND_STATIC
                                                        },
                                                        durationSec = soundDurationSec
                                                    )
                                                )
                                            }
                                            toast("Grid guardado (${files.size} stickers)")
                                        } else {
                                            toast("Procesando...")
                                            val webp = if (isAnim) {
                                                FFmpegMediaConverter.convertVideoOrGifToAnimatedWebP(
                                                    context, media.uri, media.kind == MediaKind.GIF,
                                                    videoStartSec, videoStartSec + videoClipDurationSec,
                                                    editConfig, themeSettings.metadata.packName,
                                                    themeSettings.metadata.author, themeSettings.metadata.emojis,
                                                    useMotorV2 = themeSettings.useMotorV2App,
                                                    withAudioPreset = (persistedAudio != null),
                                                    audioOggForSha256 = persistedAudio
                                                )
                                            } else {
                                                val finalBmp = StickerImageProcessor.renderFinalSticker(media.previewBitmap, editConfig)
                                                StickerImageProcessor.saveAsWebP(context, finalBmp, "st_${System.currentTimeMillis()}.webp", themeSettings.metadata.packName, themeSettings.metadata.author, themeSettings.metadata.emojis)
                                            }
                                            libraryItems = stickerRepo.add(
                                                StickerItem(
                                                    id = "st_${System.currentTimeMillis()}",
                                                    title = media.kind.labelEs,
                                                    imagePath = webp.absolutePath,
                                                    audioPath = persistedAudio?.absolutePath,
                                                    type = when {
                                                        persistedAudio == null -> StickerType.STATIC
                                                        isAnim -> StickerType.SOUND_VIDEO
                                                        else -> StickerType.SOUND_STATIC
                                                    },
                                                    durationSec = soundDurationSec
                                                )
                                            )
                                            toast("Guardado en Biblioteca")
                                        }
                                    }.onFailure {
                                        if (it is kotlinx.coroutines.CancellationException) throw it
                                        toast("Error: ${it.message}")
                                    }
                                    } catch (_: kotlinx.coroutines.CancellationException) {
                                        StickerProcessTracker.dismiss()
                                    }
                                }
                                StickerCancelController.begin(job)
                                job.invokeOnCompletion { StickerCancelController.finish(job) }
                            },
                            onSendDirect = {
                                val media = loadedMedia ?: return@EditorScreen
                                if (!engineStatus.running) {
                                    toast("Iniciá el servidor en WhatsApp")
                                    selectedTab = 3
                                    return@EditorScreen
                                }
                                val destination = if (themeSettings.sendToSelfChat) "SELF" else targetJid
                                if (destination.isBlank()) {
                                    toast("Configurá un destino en WhatsApp")
                                    selectedTab = 3
                                    return@EditorScreen
                                }
                                val sendJob = scope.launch {
                                    try {
                                    runCatching {
                                        val isAnim = media.kind == MediaKind.VIDEO || media.kind == MediaKind.GIF
                                        val soundDurationSec = when {
                                            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.ORIGINAL -> videoClipDurationSec
                                            media.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.REPLACE -> minOf(videoClipDurationSec, audioClipDurationSec)
                                            else -> audioClipDurationSec
                                        }.coerceIn(0.5f, 10f)
                                        val totalVidSec = (media.durationMs / 1000f).coerceAtMost(120f)
                                        if (splitVideoSeries && media.kind == MediaKind.VIDEO && totalVidSec > 10.5f && !editConfig.grid2x2) {
                                            val totalParts = kotlin.math.ceil(((totalVidSec - 0.35f).coerceAtLeast(1f)) / 10f).toInt().coerceAtLeast(2)
                                            for (p in 0 until totalParts) {
                                                val s0 = p * 10f
                                                val s1 = (s0 + 10f).coerceAtMost(totalVidSec)
                                                val segDur = (s1 - s0).coerceIn(0.5f, 10f)
                                                if (s1 - s0 < 0.5f) break
                                                toast("Enviando parte ${p + 1}/$totalParts...")
                                                val (webp, partOpus) = coroutineScope {
                                                    val wDef = async {
                                                        FFmpegMediaConverter.convertVideoOrGifToAnimatedWebP(
                                                            context, media.uri, false, s0, s1,
                                                            editConfig, themeSettings.metadata.packName,
                                                            themeSettings.metadata.author, themeSettings.metadata.emojis,
                                                            useMotorV2 = themeSettings.useMotorV2App,
                                                            withAudioPreset = (videoAudioMode != VideoAudioMode.MUTE)
                                                        )
                                                    }
                                                    val aDef = async {
                                                        when (videoAudioMode) {
                                                            VideoAudioMode.MUTE -> null
                                                            VideoAudioMode.ORIGINAL -> runCatching {
                                                                FFmpegMediaConverter.extractSyncedOpusFromVideo(context, media.uri, s0, segDur)
                                                            }.getOrNull()
                                                            VideoAudioMode.REPLACE -> selectedAudio?.let { audFile ->
                                                                runCatching {
                                                                    FFmpegMediaConverter.extractSyncedOpusFromVideo(context, Uri.fromFile(audFile), audioStartSec + s0, segDur)
                                                                }.getOrNull()
                                                            }
                                                        }
                                                    }
                                                    wDef.await() to aDef.await()
                                                }
                                                waClient.sendSoundSticker(destination, webp, partOpus, true, segDur)
                                                runCatching { webp.delete() }
                                                runCatching { partOpus?.delete() }
                                                if (p < totalParts - 1) delay(550)
                                            }
                                            toast("Serie enviada ($totalParts/$totalParts)")
                                            return@runCatching
                                        }
                                        if (editConfig.grid2x2) {
                                            val opusAudio = prepareAudioForCurrentSticker(media)
                                            toast("Dividiendo Grid (${editConfig.gridLayout.cols * editConfig.gridLayout.rows} stickers)...")
                                            val files = if (isAnim) {
                                                FFmpegMediaConverter.convertVideoOrGifToGrid2x2WebP(
                                                    context, media.uri, media.kind == MediaKind.GIF,
                                                    videoStartSec, videoStartSec + videoClipDurationSec,
                                                    editConfig, themeSettings.metadata.packName,
                                                    themeSettings.metadata.author, themeSettings.metadata.emojis
                                                )
                                            } else {
                                                val tiles = StickerImageProcessor.renderGrid2x2Tiles(media.previewBitmap, editConfig)
                                                val ts = System.currentTimeMillis()
                                                tiles.mapIndexed { idx, bmp ->
                                                    val f = StickerImageProcessor.saveAsWebP(context, bmp, "gdir_${ts}_${idx + 1}.webp", themeSettings.metadata.packName, themeSettings.metadata.author, themeSettings.metadata.emojis)
                                                    bmp.recycle()
                                                    f
                                                }
                                            }
                                            files.forEachIndexed { idx, f ->
                                                toast("Enviando Grid ${idx + 1}/${files.size}...")
                                                val aud = when (editConfig.gridAudioMode) { GridAudioMode.FIRST_ONLY -> if (idx == 0) opusAudio else null; GridAudioMode.ALL_TILES -> opusAudio; GridAudioMode.MUTE -> null }
                                                waClient.sendSoundSticker(destination, f, aud, isAnim, soundDurationSec)
                                                if (idx < files.lastIndex) delay(450)
                                            }
                                            toast("Grid enviado (${files.size}/${files.size})")
                                        } else {
                                            toast("Preparando y enviando...")
                                            val (webp, readyAudio) = coroutineScope {
                                                val webpDef = async {
                                                    if (isAnim) {
                                                        FFmpegMediaConverter.convertVideoOrGifToAnimatedWebP(
                                                            context, media.uri, media.kind == MediaKind.GIF,
                                                            videoStartSec, videoStartSec + videoClipDurationSec,
                                                            editConfig, themeSettings.metadata.packName,
                                                            themeSettings.metadata.author, themeSettings.metadata.emojis,
                                                            useMotorV2 = themeSettings.useMotorV2App,
                                                            withAudioPreset = (media.kind == MediaKind.VIDEO && videoAudioMode != VideoAudioMode.MUTE) || selectedAudio != null
                                                        )
                                                    } else {
                                                        val finalBmp = StickerImageProcessor.renderFinalSticker(media.previewBitmap, editConfig)
                                                        StickerImageProcessor.saveAsWebP(context, finalBmp, "direct_${System.currentTimeMillis()}.webp", themeSettings.metadata.packName, themeSettings.metadata.author, themeSettings.metadata.emojis)
                                                    }
                                                }
                                                val audDef = async { prepareAudioForCurrentSticker(media) }
                                                webpDef.await() to audDef.await()
                                            }
                                            val res = waClient.sendSoundSticker(destination, webp, readyAudio, isAnim, soundDurationSec)
                                            toast(res)
                                        }
                                    }.onFailure {
                                        if (it is kotlinx.coroutines.CancellationException) throw it
                                        toast("Error: ${it.message}")
                                    }
                                    } catch (_: kotlinx.coroutines.CancellationException) {
                                        StickerProcessTracker.dismiss()
                                    }
                                }
                                StickerCancelController.begin(sendJob)
                                sendJob.invokeOnCompletion { StickerCancelController.finish(sendJob) }
                            }
                        )
                        1 -> AudioScreen(
                            selectedAudio = selectedAudio,
                            savedAudios = savedAudios,
                            lastExtracted = lastExtracted,
                            isVideoMode = isVideoMode,
                            onToggleVideoMode = { isVideoMode = it },
                            onExtractFromVideo = { videoToAudioPicker.launch("video/*") },
                            onImportAudio = { audioPicker.launch("audio/*") },
                            onSelectSavedAudio = {
                                selectedAudio = it
                                if (loadedMedia?.kind == MediaKind.VIDEO) videoAudioMode = VideoAudioMode.REPLACE
                                toast("Audio: ${it.name}")
                            },
                            onDeleteSavedAudio = { file ->
                                file.delete()
                                if (selectedAudio?.absolutePath == file.absolutePath) selectedAudio = null
                                savedAudios = LosslessAudioExtractor.listSavedAudios(context)
                            },
                            onRecordedAudio = { file ->
                                selectedAudio = file
                                savedAudios = LosslessAudioExtractor.listSavedAudios(context)
                                toast("Voz grabada OK")
                            },
                            onUseInEditor = { selectedTab = 0 }
                        )
                        2 -> LibraryScreen(
                            items = libraryItems,
                            folders = folders,
                            sendingPackProgress = sendingPackProgress,
                            onCancelPackSend = {
                                packSendJob?.cancel()
                                sendingPackProgress = null
                                toast("Cancelado")
                            },
                            onCreateFolder = { name -> folders = stickerRepo.createFolder(name) },
                            onDeleteFolder = { id ->
                                val (f, it) = stickerRepo.deleteFolder(id)
                                folders = f; libraryItems = it
                            },
                            onMoveToFolder = { stId, fldId ->
                                libraryItems = stickerRepo.moveStickerToFolder(stId, fldId)
                                toast("Movido OK")
                            },
                            onMoveMultipleToFolder = { ids, fldId ->
                                libraryItems = stickerRepo.moveMultipleToFolder(ids, fldId)
                                toast("${ids.size} stickers movidos")
                            },
                            onSendFolder = { fld ->
                                if (!engineStatus.running) {
                                    toast("Iniciá el servidor en WhatsApp")
                                    selectedTab = 3
                                    return@LibraryScreen
                                }
                                val destination = if (themeSettings.sendToSelfChat) "SELF" else targetJid
                                val packStickers = libraryItems.filter { it.folderId == fld.id }
                                if (packStickers.isEmpty()) return@LibraryScreen
                                packSendJob?.cancel()
                                packSendJob = scope.launch {
                                    try {
                                        packStickers.forEachIndexed { idx, item ->
                                            sendingPackProgress = "${fld.name}: ${idx + 1}/${packStickers.size}"
                                            runCatching {
                                                waClient.sendSoundSticker(
                                                    destination,
                                                    File(item.imagePath),
                                                    item.audioPath?.let { File(it) },
                                                    item.type == StickerType.SOUND_VIDEO,
                                                    item.durationSec
                                                )
                                            }
                                            if (idx < packStickers.lastIndex) delay(Random.nextLong(2500L, 4200L))
                                        }
                                        toast("Carpeta enviada OK")
                                    } finally {
                                        sendingPackProgress = null
                                    }
                                }
                            },
                            onExportFolderStks = { fld ->
                                pendingExportFolder = fld
                                exportStksLauncher.launch("${fld.name.replace(" ", "_")}.stks")
                            },
                            onImportStks = { importStksLauncher.launch(arrayOf("*/*")) },
                            onBatchImport = { batchPicker.launch("image/*") },
                            onSendItem = { item ->
                                if (!engineStatus.running) {
                                    toast("Iniciá el servidor en WhatsApp")
                                    selectedTab = 3
                                    return@LibraryScreen
                                }
                                val destination = if (themeSettings.sendToSelfChat) "SELF" else targetJid
                                scope.launch {
                                    runCatching {
                                        val res = waClient.sendSoundSticker(
                                            destination,
                                            File(item.imagePath),
                                            item.audioPath?.let { File(it) },
                                            item.type == StickerType.SOUND_VIDEO,
                                            item.durationSec
                                        )
                                        toast(res)
                                    }.onFailure { toast("Error: ${it.message}") }
                                }
                            },
                            onDeleteItem = { item ->
                                libraryItems = stickerRepo.delete(item.id)
                                toast("Eliminado")
                            },
                            onDeleteMultiple = { ids ->
                                var latest = libraryItems
                                ids.forEach { latest = stickerRepo.delete(it) }
                                libraryItems = latest
                                toast("${ids.size} eliminados")
                            },
                            onUpdateItemMetadata = { item, pack, author, emojis ->
                                scope.launch {
                                    runCatching {
                                        StickerImageProcessor.attachWhatsAppExif(File(item.imagePath), pack, author, emojis)
                                        toast("EXIF actualizado OK")
                                    }.onFailure { toast("Error EXIF: ${it.message}") }
                                }
                            }
                        )
                        3 -> WhatsAppScreen(
                            engineStatus = engineStatus,
                            botProcessState = botProcessState,
                            onDismissBotProcess = { StickerProcessTracker.dismiss(isBot = true) },
                            targetJid = targetJid,
                            sendToSelfChat = themeSettings.sendToSelfChat,
                            onTargetJidChange = { targetJid = it },
                            onToggleSelfChat = { scope.launch { themeRepo.setSendToSelfChat(it) } },
                            onStartServer = {
                                WhatsAppEngineService.startEngine(context)
                                toast("Iniciando servidor...")
                                scope.launch {
                                    repeat(8) {
                                        delay(1200)
                                        val st = waClient.getStatus()
                                        engineStatus = st
                                        if (st.running) { toast("Online OK"); return@launch }
                                    }
                                }
                            },
                            onStopServer = {
                                scope.launch {
                                    waClient.requestShutdown()
                                    delay(500)
                                    WhatsAppEngineService.stopEngine(context)
                                    delay(400)
                                    engineStatus = EngineStatus(running = false, connected = false, pairingCode = null, label = "Offline")
                                    toast("Servidor detenido")
                                }
                            },
                            onResetSignal = {
                                scope.launch {
                                    runCatching { toast(waClient.resetSignalSessions()) }
                                        .onFailure { toast("Error: ${it.message}") }
                                }
                            },
                            onToggleBotMode = { enabled ->
                                engineStatus = engineStatus.copy(botModeEnabled = enabled)
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    runCatching {
                                        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                                        if (pm != null && !pm.isIgnoringBatteryOptimizations(context.packageName)) {
                                            val intent = android.content.Intent(
                                                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:${context.packageName}")
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            context.startActivity(intent)
                                        }
                                    }
                                }
                                scope.launch {
                                    runCatching {
                                        val on = waClient.setBotMode(enabled)
                                        engineStatus = engineStatus.copy(botModeEnabled = on)
                                        toast(if (on) "Bot público activado (2do plano listo)" else "Bot público desactivado")
                                    }.onFailure {
                                        engineStatus = engineStatus.copy(botModeEnabled = !enabled)
                                        toast("Error Bot: ${it.message}")
                                    }
                                }
                            },
                            onRefreshStatus = { scope.launch { engineStatus = waClient.getStatus() } },
                            onRequestPairing = { phone ->
                                scope.launch {
                                    runCatching {
                                        val code = waClient.requestPairingCode(phone)
                                        engineStatus = engineStatus.copy(pairingCode = code, label = "Online · Código listo")
                                        toast("Código: $code")
                                    }.onFailure { toast("Error: ${it.message}") }
                                }
                            },
                            onUnlinkNumber = {
                                scope.launch {
                                    runCatching {
                                        val remoteLogoutConfirmed = waClient.unlinkNumber()
                                        engineStatus = waClient.getStatus()
                                        toast(if (themeSettings.language == com.stiksound.studio.ui.theme.AppLanguage.EN) {
                                            if (remoteLogoutConfirmed) "Number unlinked" else "Local link cleared. Check WhatsApp > Linked devices if it still appears."
                                        } else {
                                            if (remoteLogoutConfirmed) "Número desvinculado" else "Se borró la vinculación local. Revisá Dispositivos vinculados en WhatsApp si todavía aparece."
                                        })
                                    }.onFailure { toast("Error: ${it.message}") }
                                }
                            }
                        )
                        4 -> SettingsScreen(
                            themeSettings = themeSettings,
                            onSelectTheme = { scope.launch { themeRepo.setThemeMode(it) } },
                            onSelectAccent = {
                                scope.launch {
                                    themeRepo.setDynamicColor(false)
                                    themeRepo.setAccent(it)
                                }
                            },
                            onSelectLanguage = { scope.launch { themeRepo.setLanguage(it) } },
                            onToggleFloatingNav = { scope.launch { themeRepo.setFloatingNavBar(it) } },
                            onSelectNavLabelMode = { scope.launch { themeRepo.setNavLabelMode(it) } },
                            onSelectTabTransition = { scope.launch { themeRepo.setTabTransition(it) } },
                            onChangeNavAlpha = { scope.launch { themeRepo.setNavBarAlpha(it) } },
                            onChangeNavWidth = { scope.launch { themeRepo.setNavBarWidth(it) } },
                            onChangeNavHeight = { scope.launch { themeRepo.setNavBarHeight(it) } },
                            onUpdateMetadata = {
                                scope.launch {
                                    themeRepo.setStickerMetadata(it)
                                    toast("Metadatos OK")
                                }
                            },
                            onToggleExpressive = { scope.launch { themeRepo.setExpressiveEnabled(it) } },
                            onToggleDynamicColor = { scope.launch { themeRepo.setDynamicColor(it) } },
                            onToggleMotorV2App = { enabled ->
                                scope.launch {
                                    themeRepo.setUseMotorV2App(enabled)
                                    SimpleStickerNativeEncoder.purgeInactiveCache(context, enabled)
                                    toast(if (enabled) "Mi Chat: Motor v2 (Simple-Sticker) activo" else "Mi Chat: Motor v1 activo")
                                }
                            },
                            onToggleMotorV2Bot = { enabled ->
                                scope.launch {
                                    themeRepo.setUseMotorV2Bot(enabled)
                                    SimpleStickerNativeEncoder.purgeInactiveCache(context, enabled)
                                    if (engineStatus.running) {
                                        val wasBotOn = engineStatus.botModeEnabled
                                        toast(if (enabled) "Reiniciando Bot con Motor v2..." else "Reiniciando Bot con Motor v1...")
                                        waClient.requestShutdown()
                                        delay(500)
                                        WhatsAppEngineService.stopEngine(context)
                                        delay(500)
                                        WhatsAppEngineService.startEngine(context)
                                        repeat(8) {
                                            delay(1000)
                                            val st = waClient.getStatus()
                                            engineStatus = st
                                            if (st.running) {
                                                if (wasBotOn) runCatching { waClient.setBotMode(true) }
                                                toast(if (enabled) "Bot listo con Motor v2 (Simple-Sticker)" else "Bot listo con Motor v1")
                                                return@launch
                                            }
                                        }
                                    } else {
                                        toast(if (enabled) "Bot configurado en Motor v2 (Simple-Sticker)" else "Bot configurado en Motor v1")
                                    }
                                }
                            },
                            logsText = logsText,
                            onRefreshLogs = { scope.launch { logsText = waClient.fetchEngineLogs(context) } },
                            onClearLogs = {
                                AppLogger.clear()
                                runCatching { File(context.filesDir, "stiksound_engine.log").writeText("") }
                                logsText = ""
                            }
                        )
                    }
                    }
                }
            }

            // BARRA FLOTANTE LIQUID GLASS (inspirada en raghav-verma/cupertino_bottom_nav_bar)
            // Cápsula deslizante por hardware (graphicsLayer) + Drag-to-Scrub fluido 60/120fps sin lag de recomposición
            if (themeSettings.floatingNavBar) {
                val targetIndex = if (isScrubbing) scrubFloatIndex else selectedTab.toFloat()
                val animatedIndex by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetIndex,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = 0.82f,
                        stiffness = 480f
                    ),
                    label = "cupertino_lens_idx"
                )
                val lensScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (isScrubbing) 1.06f else 1f,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = 520f),
                    label = "cupertino_lens_scale"
                )
                val barScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (isScrubbing) 1.015f else 1f,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f),
                    label = "cupertino_bar_scale"
                )

                val glassTint = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = themeSettings.navBarAlpha)
                val rimBrush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.24f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                )

                Surface(
                    shape = CircleShape,
                    color = glassTint,
                    shadowElevation = 18.dp,
                    border = BorderStroke(1.dp, rimBrush),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 12.dp)
                        .fillMaxWidth(themeSettings.navBarWidthFraction)
                        .height(themeSettings.navBarHeightDp.dp)
                        .graphicsLayer {
                            scaleX = barScale
                            scaleY = barScale
                        }
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 5.dp, vertical = 4.dp)
                            .pointerInput(navItems.size) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        isScrubbing = true
                                        val slotW = size.width.toFloat() / navItems.size
                                        scrubFloatIndex = (offset.x / slotW - 0.5f).coerceIn(0f, (navItems.size - 1).toFloat())
                                    },
                                    onDragEnd = {
                                        val snapped = kotlin.math.round(scrubFloatIndex).toInt().coerceIn(0, navItems.lastIndex)
                                        selectedTab = snapped
                                        isScrubbing = false
                                    },
                                    onDragCancel = {
                                        isScrubbing = false
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        val slotW = size.width.toFloat() / navItems.size
                                        val idxF = (change.position.x / slotW - 0.5f).coerceIn(0f, (navItems.size - 1).toFloat())
                                        scrubFloatIndex = idxF
                                        val nearest = kotlin.math.round(idxF).toInt().coerceIn(0, navItems.lastIndex)
                                        if (nearest != selectedTab) selectedTab = nearest
                                    }
                                )
                            }
                    ) {
                        val slotCount = navItems.size
                        val slotWidthDp = maxWidth / slotCount
                        val slotWidthPx = constraints.maxWidth.toFloat() / slotCount

                        // Cápsula Liquid Glass deslizante (GPU translationX, cero relayout!)
                        Box(
                            modifier = Modifier
                                .width(slotWidthDp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = animatedIndex * slotWidthPx
                                    scaleX = lensScale
                                    scaleY = lensScale
                                }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), CircleShape)
                        )

                        // Ítems fijos con targets táctiles simétricos
                        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            navItems.forEach { (label, icon, idx) ->
                                val active = selectedTab == idx
                                val showText = themeSettings.navLabelMode == com.stiksound.studio.ui.theme.FloatingBarLabelMode.ICONS_AND_TEXT
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            indication = null
                                        ) { selectedTab = idx },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Box {
                                        Icon(
                                            icon,
                                            contentDescription = label,
                                            modifier = Modifier.size(if (showText) 18.dp else 22.dp),
                                            tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (idx == 3 && engineStatus.running) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .align(Alignment.TopEnd)
                                                    .clip(CircleShape)
                                                    .background(if (engineStatus.connected) Color(0xFF30D158) else Color(0xFFFF9F0A))
                                            )
                                        }
                                    }
                                    if (showText) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            OnboardingTutorialOverlay(
                visible = showOnboarding,
                onFinish = {
                    OnboardingPrefs.markSeen(context)
                    showOnboarding = false
                }
            )
        }
    }
}
