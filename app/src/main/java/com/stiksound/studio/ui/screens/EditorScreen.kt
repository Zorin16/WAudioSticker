package com.stiksound.studio.ui.screens

import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.stiksound.studio.engine.*
import kotlinx.coroutines.launch
import com.stiksound.studio.ui.theme.tr
import kotlinx.coroutines.delay
import java.io.File

private enum class EditorTool(val labelEs: String, val labelEn: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    CROP("Recorte", "Crop", Icons.Rounded.Crop),
    ROTATE("Rotar", "Rotate", Icons.Rounded.RotateRight),
    BG("Fondo", "Bg", Icons.Rounded.AutoFixHigh),
    BORDER("Borde", "Border", Icons.Rounded.BorderOuter),
    TEXT("Texto", "Text", Icons.Rounded.Title),
    FILTERS("Filtros", "Filters", Icons.Rounded.Tune)
}

private val textSwatches = listOf(
    AndroidColor.WHITE,
    AndroidColor.BLACK,
    AndroidColor.parseColor("#FFEB3B"),
    AndroidColor.parseColor("#FF5252"),
    AndroidColor.parseColor("#00E5FF"),
    AndroidColor.parseColor("#69F0AE"),
    AndroidColor.parseColor("#FF4081")
)

@Composable
fun EditorScreen(
    loadedMedia: LoadedMedia?,
    config: StickerEditConfig,
    attachedAudio: File?,
    videoAudioMode: VideoAudioMode,
    videoStartSec: Float,
    videoClipDurationSec: Float,
    splitVideoSeries: Boolean,
    onSplitVideoSeriesChange: (Boolean) -> Unit,
    onVideoStartChange: (Float) -> Unit,
    onVideoDurationChange: (Float) -> Unit,
    onVideoAudioModeChange: (VideoAudioMode) -> Unit,
    audioStartSec: Float,
    audioClipDurationSec: Float,
    onAudioStartChange: (Float) -> Unit,
    onAudioDurationChange: (Float) -> Unit,
    onConfigChange: (StickerEditConfig) -> Unit,
    onClearEditor: () -> Unit,
    onPickMedia: () -> Unit,
    onLoadGifFile: (File) -> Unit,
    onPickCustomFont: () -> Unit,
    navBottomPaddingDp: Float,
    onOpenAudioTab: () -> Unit,
    onSaveSticker: () -> Unit,
    onSendDirect: () -> Unit,
    processState: com.stiksound.studio.engine.StickerProcessUiState = com.stiksound.studio.engine.StickerProcessUiState(),
    onDismissProcess: () -> Unit = {},
    onCancelProcess: () -> Unit = {},
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {}
) {
    val context = LocalContext.current
    var activeTool by remember { mutableStateOf(EditorTool.CROP) }
    var showToolsPanel by remember { mutableStateOf(false) }
    var colorDialogTarget by remember { mutableStateOf<String?>(null) } // "bg" | "border" | "text"
    var showGradientDialog by remember { mutableStateOf(false) }
    var videoPlaybackPosMs by remember(loadedMedia?.uri) { mutableLongStateOf(0L) }
    var videoIsPlayingMirror by remember(loadedMedia?.uri) { mutableStateOf(true) }
    var toggleVideoPlayAction by remember(loadedMedia?.uri) { mutableStateOf<(() -> Unit)?>(null) }
    var showGifDialog by remember { mutableStateOf(false) }
    var canvasPx by remember { mutableStateOf(IntSize(1, 1)) }
    val latestConfig by rememberUpdatedState(config)
    val latestOnChange by rememberUpdatedState(onConfigChange)

    // Reproductor rápido de audio adjunto desde el Editor (Play / Stop)
    var isAudioPlaying by remember { mutableStateOf(false) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(attachedAudio) {
        onDispose {
            runCatching { audioPlayer?.stop(); audioPlayer?.release() }
            audioPlayer = null
            isAudioPlaying = false
        }
    }

    val sourceBitmap = loadedMedia?.previewBitmap
    val processedBitmap = sourceBitmap

    // Duración total real del audio adjunto (para selector de tramo de audio)
    val attachedAudioTotalSec = remember(attachedAudio?.absolutePath) {
        if (attachedAudio == null || !attachedAudio.exists()) 0f
        else runCatching {
            val mmr = android.media.MediaMetadataRetriever()
            mmr.setDataSource(attachedAudio.absolutePath)
            val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            mmr.release()
            (ms / 1000f).coerceAtLeast(0.5f)
        }.getOrDefault(10f)
    }

    // Auto-detener reproducción de audio en imagen estática al completar el tramo seleccionado
    LaunchedEffect(isAudioPlaying, audioPlayer, audioStartSec, audioClipDurationSec) {
        if (isAudioPlaying && audioPlayer != null) {
            val endMs = ((audioStartSec + audioClipDurationSec) * 1000f).toInt()
            while (isAudioPlaying) {
                val mp = audioPlayer ?: break
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                if (!runCatching { mp.isPlaying }.getOrDefault(false) || pos >= endMs) {
                    runCatching { mp.stop(); mp.release() }
                    audioPlayer = null
                    isAudioPlaying = false
                    break
                }
                kotlinx.coroutines.delay(90)
            }
        }
    }

    val androidColorMatrix = remember(config.filter, config.brightness, config.contrast, config.saturation) {
        StickerImageProcessor.buildColorMatrix(config)
    }
    val composeColorFilter = remember(androidColorMatrix) {
        ColorFilter.colorMatrix(ComposeColorMatrix(androidColorMatrix.array))
    }

    val cornerPercent = (config.cornerRadiusFraction * 100f).toInt().coerceIn(0, 50)
    val clipShape = when (config.cropMode) {
        CropMode.CIRCLE -> CircleShape
        CropMode.SQUARE, CropMode.FREE -> RoundedCornerShape(percent = cornerPercent)
    }

    val borderColor = when (config.outlineStyle) {
        OutlineStyle.NONE -> Color.Transparent
        OutlineStyle.WHITE -> Color.White.copy(alpha = config.outlineAlpha)
        OutlineStyle.BLACK -> Color.Black.copy(alpha = config.outlineAlpha)
        OutlineStyle.COLOR -> Color(config.outlineColor).copy(alpha = config.outlineAlpha)
    }

    val textComposeFont = when (config.textFont) {
        StickerFont.SERIF -> FontFamily.Serif
        StickerFont.MONO -> FontFamily.Monospace
        StickerFont.CURSIVE -> FontFamily.Cursive
        else -> FontFamily.SansSerif
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Barra minimalista del editor (solo 1 menú Abrir + 3 botones circulares simétricos)
        var showSourceMenu by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.clip(CircleShape).clickable { showSourceMenu = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = when (loadedMedia?.kind) {
                                MediaKind.VIDEO -> "Video"
                                MediaKind.GIF -> "GIF"
                                MediaKind.IMAGE -> tr("Imagen", "Image")
                                null -> tr("Abrir", "Open")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded = showSourceMenu, onDismissRequest = { showSourceMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(tr("Galería (Foto / Video)", "Gallery (Photo / Video)")) },
                        leadingIcon = { Icon(Icons.Rounded.PermMedia, null) },
                        onClick = { showSourceMenu = false; onPickMedia() }
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Buscar GIF (Tenor)", "Search GIF (Tenor)")) },
                        leadingIcon = { Icon(Icons.Rounded.Gif, null) },
                        onClick = { showSourceMenu = false; showGifDialog = true }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Modo Grid (2×2 / 2×1 / 1×2)", "Grid Mode (2×2 / 2×1 / 1×2)")) {
                    Surface(
                        shape = CircleShape,
                        color = if (config.grid2x2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, if (config.grid2x2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier.size(38.dp).clip(CircleShape).clickable {
                            onConfigChange(config.copy(grid2x2 = !config.grid2x2, gridFitInside = false, offsetXFraction = 0f, offsetYFraction = 0f, zoom = 1f))
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.GridView,
                                contentDescription = "Grid",
                                modifier = Modifier.size(19.dp),
                                tint = if (config.grid2x2) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                if (loadedMedia != null) {
                    com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Borrar sticker", "Clear sticker")) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            modifier = Modifier.size(38.dp).clip(CircleShape).clickable { onClearEditor() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (loadedMedia != null) {
                    com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Deshacer", "Undo")) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (canUndo) 0.55f else 0.25f)),
                            modifier = Modifier.size(36.dp).clip(CircleShape).clickable(enabled = canUndo) { onUndo() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Undo,
                                    contentDescription = tr("Deshacer", "Undo"),
                                    modifier = Modifier.size(18.dp),
                                    tint = if (canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                    com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Rehacer", "Redo")) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (canRedo) 0.55f else 0.25f)),
                            modifier = Modifier.size(36.dp).clip(CircleShape).clickable(enabled = canRedo) { onRedo() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Redo,
                                    contentDescription = tr("Rehacer", "Redo"),
                                    modifier = Modifier.size(18.dp),
                                    tint = if (canRedo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                }
                com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Guardar en Biblioteca", "Save to Library")) {
                    Surface(
                        shape = CircleShape,
                        color = if (loadedMedia != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(38.dp).clip(CircleShape).clickable(enabled = loadedMedia != null) { onSaveSticker() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = tr("Guardar", "Save"),
                                modifier = Modifier.size(20.dp),
                                tint = if (loadedMedia != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        }

        // Barra compacta de audio + Play/Stop + Enviar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loadedMedia?.kind == MediaKind.VIDEO) {
                LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VideoAudioMode.entries) { m ->
                        FilterChip(
                            selected = videoAudioMode == m,
                            onClick = {
                                onVideoAudioModeChange(m)
                                if (m == VideoAudioMode.REPLACE) onOpenAudioTab()
                            },
                            label = { Text(tr(m.labelEs, m.labelEn), maxLines = 1) }
                        )
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = onOpenAudioTab,
                        leadingIcon = {
                            Icon(
                                if (attachedAudio != null) Icons.Rounded.GraphicEq else Icons.Rounded.Add,
                                null,
                                Modifier.size(16.dp)
                            )
                        },
                        label = { Text(attachedAudio?.name?.take(18) ?: tr("Agregar audio", "Add audio"), maxLines = 1) }
                    )
                    if (attachedAudio != null && attachedAudio.exists()) {
                        FilledTonalIconButton(
                            modifier = Modifier.size(34.dp),
                            onClick = {
                                if (isAudioPlaying) {
                                    runCatching { audioPlayer?.stop(); audioPlayer?.release() }
                                    audioPlayer = null
                                    isAudioPlaying = false
                                } else {
                                    runCatching {
                                        val startMs = (audioStartSec * 1000f).toInt().coerceAtLeast(0)
                                        val mp = MediaPlayer().apply {
                                            setAudioAttributes(
                                                android.media.AudioAttributes.Builder()
                                                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                                    .build()
                                            )
                                            setDataSource(attachedAudio.absolutePath)
                                            prepare()
                                            seekTo(startMs)
                                            setOnCompletionListener { isAudioPlaying = false }
                                            start()
                                        }
                                        audioPlayer = mp
                                        isAudioPlaying = true
                                    }
                                }
                            }
                        ) {
                            Icon(
                                if (isAudioPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = tr("Reproducir audio", "Play audio"),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            if (loadedMedia != null) {
                Button(
                    onClick = onSendDirect,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Rounded.Send, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("Enviar", "Send"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Tarjeta integrada de progreso (solo en el Editor, arriba de la imagen y debajo de los botones superiores)
        StickerProcessStatusCard(
            state = processState,
            onDismiss = onDismissProcess,
            onCancel = onCancelProcess,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)
        )

        // LIENZO TÁCTIL CON TEXTUREVIEW PARA VIDEOS (SOPORTA ROTACIÓN + FILTROS + TEXTO EN VIVO)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = if (config.grid2x2) 10.dp else 20.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val previewAspect = if (config.grid2x2) (config.gridLayout.cols.toFloat() / config.gridLayout.rows.toFloat()) else 1f
            val effectiveClip = if (config.grid2x2) RoundedCornerShape(16.dp) else clipShape
            Box(
                modifier = (if (config.grid2x2) Modifier.fillMaxSize() else Modifier.aspectRatio(1f).fillMaxSize())
                    .onSizeChanged { canvasPx = it }
                    .clip(effectiveClip)
                    .then(
                        if (config.outlineStyle == OutlineStyle.NONE) {
                            Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), effectiveClip)
                        } else {
                            Modifier.border((config.outlineWidthPx * 0.45f).dp, borderColor, effectiveClip)
                        }
                    )
                    .pointerInput(loadedMedia != null) {
                        if (loadedMedia == null) return@pointerInput
                        detectTransformGestures { _, pan, zoom, _ ->
                            val cur = latestConfig
                            val w = canvasPx.width.coerceAtLeast(1).toFloat()
                            val h = canvasPx.height.coerceAtLeast(1).toFloat()
                            val isFree = cur.cropMode == CropMode.FREE || (cur.grid2x2 && cur.gridFitInside)
                            val minZoom = if (isFree) 0.4f else 1.0f
                            val newZoom = (cur.zoom * zoom).coerceIn(minZoom, 4.5f)
                            val mediaBmp = loadedMedia.previewBitmap
                            val mediaRatio = mediaBmp.width.toFloat() / mediaBmp.height.coerceAtLeast(1).toFloat()
                            val stageRatio = w / h.coerceAtLeast(1f)
                            val targetAspect = if (cur.grid2x2) (cur.gridLayout.cols.toFloat() / cur.gridLayout.rows.toFloat()) else 1f
                            val cropW = if (stageRatio > targetAspect) h * targetAspect else w
                            val cropH = if (stageRatio > targetAspect) h else w / targetAspect
                            val maxOffsetX: Float
                            val maxOffsetY: Float
                            if (isFree) {
                                maxOffsetX = 0.90f
                                maxOffsetY = 0.90f
                            } else if (cur.grid2x2) {
                                // En Grid normal: cubre exactamente el cuadro de la grilla (sin poder desencuadrar nunca!)
                                val coverScale = kotlin.math.max(cropW / mediaRatio, cropH)
                                val renderedW = coverScale * mediaRatio * newZoom
                                val renderedH = coverScale * newZoom
                                maxOffsetX = ((renderedW - cropW) / (2f * w)).coerceAtLeast(0f)
                                maxOffsetY = ((renderedH - cropH) / (2f * h)).coerceAtLeast(0f)
                            } else {
                                val coverScale = kotlin.math.max(w / mediaRatio, h)
                                val renderedW = coverScale * mediaRatio * newZoom
                                val renderedH = coverScale * newZoom
                                maxOffsetX = ((renderedW - w) / (2f * w)).coerceAtLeast(0f)
                                maxOffsetY = ((renderedH - h) / (2f * h)).coerceAtLeast(0f)
                            }
                            latestOnChange(
                                cur.copy(
                                    zoom = newZoom,
                                    offsetXFraction = (cur.offsetXFraction + pan.x / w).coerceIn(-maxOffsetX, maxOffsetX),
                                    offsetYFraction = (cur.offsetYFraction + pan.y / h).coerceIn(-maxOffsetY, maxOffsetY)
                                )
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when (config.backgroundFill) {
                    BackgroundFill.TRANSPARENT -> CheckerboardBackground(Modifier.fillMaxSize())
                    BackgroundFill.SOLID -> Box(Modifier.fillMaxSize().background(Color(config.backgroundColor)))
                    BackgroundFill.GRADIENT -> Box(
                        Modifier.fillMaxSize().background(
                            buildComposeGradientBrush(config.gradientStops, config.gradientDirection)
                        )
                    )
                }

                if (loadedMedia?.kind == MediaKind.VIDEO) {
                    var videoPlayer by remember(loadedMedia.uri) { mutableStateOf<MediaPlayer?>(null) }
                    var videoPlaying by remember(loadedMedia.uri) { mutableStateOf(true) }

                    DisposableEffect(loadedMedia.uri) {
                        onDispose {
                            runCatching { videoPlayer?.stop(); videoPlayer?.release() }
                            videoPlayer = null
                        }
                    }

                    // Saltar al nuevo minuto seleccionado sin trabar el reproductor
                    SideEffect {
                        videoIsPlayingMirror = videoPlaying
                        toggleVideoPlayAction = {
                            val mp = videoPlayer
                            if (mp != null) {
                                runCatching {
                                    if (videoPlaying) { mp.pause(); videoPlaying = false }
                                    else { mp.start(); videoPlaying = true }
                                }
                            }
                        }
                    }

                    LaunchedEffect(videoPlayer, videoStartSec) {
                        val mp = videoPlayer ?: return@LaunchedEffect
                        val startMs = (videoStartSec * 1000f).toLong()
                        videoPlaybackPosMs = startMs
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                mp.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
                            } else {
                                mp.seekTo(startMs.toInt())
                            }
                            if (videoPlaying && !mp.isPlaying) mp.start()
                        }
                    }

                    // Loop exacto [videoStartSec .. videoStartSec + videoClipDurationSec] + playhead en vivo
                    LaunchedEffect(videoPlayer, videoStartSec, videoClipDurationSec, videoPlaying) {
                        while (true) {
                            val mp = videoPlayer
                            if (mp != null && videoPlaying && runCatching { mp.isPlaying }.getOrDefault(false)) {
                                val startMs = (videoStartSec * 1000f).toLong()
                                val endMs = ((videoStartSec + videoClipDurationSec) * 1000f).toInt()
                                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                                videoPlaybackPosMs = pos.toLong().coerceIn(startMs, endMs.toLong().coerceAtLeast(startMs))
                                if (pos >= endMs) {
                                    videoPlaybackPosMs = startMs
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            mp.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
                                        } else {
                                            mp.seekTo(startMs.toInt())
                                        }
                                    }
                                    delay(220)
                                }
                            }
                            delay(55)
                        }
                    }

                    // Reproductor sincronizado para cuando el video usa OTRO audio (VideoAudioMode.REPLACE)
                    var customAudioPlayer by remember(loadedMedia.uri, attachedAudio?.absolutePath, videoAudioMode) {
                        mutableStateOf<MediaPlayer?>(null)
                    }
                    DisposableEffect(loadedMedia.uri, attachedAudio?.absolutePath, videoAudioMode) {
                        if (videoAudioMode == VideoAudioMode.REPLACE && attachedAudio != null && attachedAudio.exists()) {
                            runCatching {
                                val amp = MediaPlayer().apply {
                                    setAudioAttributes(
                                        android.media.AudioAttributes.Builder()
                                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                            .build()
                                    )
                                    setDataSource(attachedAudio.absolutePath)
                                    prepare()
                                    seekTo((audioStartSec * 1000f).toInt().coerceAtLeast(0))
                                    if (videoPlaying) start()
                                }
                                customAudioPlayer = amp
                            }
                        }
                        onDispose {
                            runCatching { customAudioPlayer?.stop(); customAudioPlayer?.release() }
                            customAudioPlayer = null
                        }
                    }

                    // Sincronizar play/pause del audio personalizado con el botón de reproducir del video
                    LaunchedEffect(customAudioPlayer, videoPlaying, audioStartSec) {
                        val amp = customAudioPlayer ?: return@LaunchedEffect
                        runCatching {
                            val startMs = (audioStartSec * 1000f).toInt().coerceAtLeast(0)
                            if (videoPlaying) {
                                amp.seekTo(startMs)
                                if (!amp.isPlaying) amp.start()
                            } else {
                                if (amp.isPlaying) amp.pause()
                            }
                        }
                    }

                    // Loop del audio personalizado dentro de [audioStartSec .. audioStartSec + audioClipDurationSec]
                    LaunchedEffect(customAudioPlayer, audioStartSec, audioClipDurationSec, videoPlaying) {
                        while (true) {
                            val amp = customAudioPlayer
                            if (amp != null && videoPlaying) {
                                val startMs = (audioStartSec * 1000f).toInt().coerceAtLeast(0)
                                val endMs = ((audioStartSec + audioClipDurationSec) * 1000f).toInt()
                                val pos = runCatching { amp.currentPosition }.getOrDefault(0)
                                if (!runCatching { amp.isPlaying }.getOrDefault(false) || pos >= endMs) {
                                    runCatching {
                                        amp.seekTo(startMs)
                                        amp.start()
                                    }
                                    kotlinx.coroutines.delay(200)
                                }
                            }
                            kotlinx.coroutines.delay(100)
                        }
                    }

                    LaunchedEffect(videoPlayer, videoAudioMode) {
                        val vol = if (videoAudioMode == VideoAudioMode.ORIGINAL) 1f else 0f
                        runCatching { videoPlayer?.setVolume(vol, vol) }
                    }

                    var videoNativeW by remember(loadedMedia.uri) { mutableFloatStateOf(loadedMedia.previewBitmap.width.toFloat().coerceAtLeast(1f)) }
                    var videoNativeH by remember(loadedMedia.uri) { mutableFloatStateOf(loadedMedia.previewBitmap.height.toFloat().coerceAtLeast(1f)) }

                    fun applyTextureMatrix(tv: TextureView, vw: Float, vh: Float, cfg: StickerEditConfig) {
                        val viewW = tv.width.toFloat().coerceAtLeast(1f)
                        val viewH = tv.height.toFloat().coerceAtLeast(1f)
                        val videoRatio = vw / vh.coerceAtLeast(1f)
                        val viewRatio = viewW / viewH
                        val targetAspect = if (cfg.grid2x2) (cfg.gridLayout.cols.toFloat() / cfg.gridLayout.rows.toFloat()) else 1f
                        val cropW = if (viewRatio > targetAspect) viewH * targetAspect else viewW
                        val cropH = if (viewRatio > targetAspect) viewH else viewW / targetAspect

                        val isFree = cfg.cropMode == CropMode.FREE || (cfg.grid2x2 && cfg.gridFitInside)
                        // Base scale para que el video cubra exactamente (cropW, cropH) en Normal, o encaje en Libre
                        val baseW: Float
                        val baseH: Float
                        if (isFree) {
                            if (videoRatio > cropW / cropH) {
                                baseW = cropW
                                baseH = cropW / videoRatio
                            } else {
                                baseH = cropH
                                baseW = cropH * videoRatio
                            }
                        } else {
                            if (videoRatio > cropW / cropH) {
                                baseH = cropH
                                baseW = cropH * videoRatio
                            } else {
                                baseW = cropW
                                baseH = cropW / videoRatio
                            }
                        }
                        val sx = (baseW / viewW) * cfg.zoom
                        val sy = (baseH / viewH) * cfg.zoom
                        val m = android.graphics.Matrix().apply {
                            setScale(sx, sy, viewW / 2f, viewH / 2f)
                            postRotate(cfg.rotationDeg, viewW / 2f, viewH / 2f)
                            postTranslate(cfg.offsetXFraction * viewW, cfg.offsetYFraction * viewH)
                        }
                        tv.setTransform(m)
                    }

                    key(loadedMedia.uri) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    val tvRef = this
                                    isOpaque = false
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                            runCatching {
                                                val mp = MediaPlayer().apply {
                                                    setDataSource(ctx, loadedMedia.uri)
                                                    setSurface(Surface(st))
                                                    isLooping = true
                                                    setOnPreparedListener { readyMp ->
                                                        videoNativeW = readyMp.videoWidth.toFloat().coerceAtLeast(1f)
                                                        videoNativeH = readyMp.videoHeight.toFloat().coerceAtLeast(1f)
                                                        applyTextureMatrix(tvRef, videoNativeW, videoNativeH, latestConfig)
                                                        val vol = if (videoAudioMode == VideoAudioMode.ORIGINAL) 1f else 0f
                                                        readyMp.setVolume(vol, vol)
                                                        readyMp.seekTo((videoStartSec * 1000f).toInt())
                                                        readyMp.start()
                                                        videoPlayer = readyMp
                                                    }
                                                    prepareAsync()
                                                }
                                                videoPlayer = mp
                                            }
                                        }
                                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                            applyTextureMatrix(tvRef, videoNativeW, videoNativeH, latestConfig)
                                        }
                                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                            runCatching { videoPlayer?.stop(); videoPlayer?.release() }
                                            videoPlayer = null
                                            return true
                                        }
                                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                    }
                                }
                            },
                            update = { tv ->
                                applyTextureMatrix(tv, videoNativeW, videoNativeH, config)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    val effect = if (config.filter == FilterPreset.NORMAL && config.brightness == 0f && config.contrast == 1f && config.saturation == 1f) {
                                        null
                                    } else {
                                        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(androidColorMatrix))
                                    }
                                    tv.setRenderEffect(effect)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Botón flotante discreto Play/Pause en esquina inferior derecha del video
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.52f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                val mp = videoPlayer ?: return@clickable
                                runCatching {
                                    if (videoPlaying) { mp.pause(); videoPlaying = false }
                                    else { mp.start(); videoPlaying = true }
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (videoPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else if (loadedMedia?.kind == MediaKind.GIF && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val isFit = config.cropMode == CropMode.FREE || (config.grid2x2 && config.gridFitInside)
                    key(loadedMedia.uri) {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                android.widget.ImageView(ctx).apply {
                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    scaleType = if (isFit) android.widget.ImageView.ScaleType.FIT_CENTER else android.widget.ImageView.ScaleType.CENTER_CROP
                                    runCatching {
                                        val srcDec = if (loadedMedia.uri.scheme == "file" && loadedMedia.uri.path != null) {
                                            android.graphics.ImageDecoder.createSource(java.io.File(loadedMedia.uri.path!!))
                                        } else {
                                            android.graphics.ImageDecoder.createSource(ctx.contentResolver, loadedMedia.uri)
                                        }
                                        val dr = android.graphics.ImageDecoder.decodeDrawable(srcDec)
                                        setImageDrawable(dr)
                                        if (dr is android.graphics.drawable.AnimatedImageDrawable) {
                                            dr.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                                            dr.start()
                                        }
                                    }.onFailure { if (processedBitmap != null) setImageBitmap(processedBitmap) }
                                }
                            },
                            update = { iv ->
                                iv.scaleType = if (isFit) android.widget.ImageView.ScaleType.FIT_CENTER else android.widget.ImageView.ScaleType.CENTER_CROP
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = config.zoom
                                    scaleY = config.zoom
                                    translationX = config.offsetXFraction * canvasPx.width
                                    translationY = config.offsetYFraction * canvasPx.height
                                    rotationZ = config.rotationDeg
                                }
                        )
                    }
                } else if (processedBitmap != null) {
                    val isFit = config.cropMode == CropMode.FREE || (config.grid2x2 && config.gridFitInside)
                    Image(
                        bitmap = processedBitmap!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = if (isFit) ContentScale.Fit else ContentScale.Crop,
                        colorFilter = composeColorFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = config.zoom
                                scaleY = config.zoom
                                translationX = config.offsetXFraction * canvasPx.width
                                translationY = config.offsetYFraction * canvasPx.height
                                rotationZ = config.rotationDeg
                            }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onPickMedia),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.PermMedia, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(10.dp))
                        Text(tr("Abrí imagen, video o GIF", "Open image, video or GIF"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            tr("Pellizcá para zoom y arrastrá para encuadrar", "Pinch to zoom and drag to frame"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // GRILLA VISUAL LIMPIA EN VIVO CON MÁSCARA GRIS EN LAS PARTES NO SELECCIONADAS (16:9 / 9:16)
                if (config.grid2x2 && loadedMedia != null) {
                    val cols = config.gridLayout.cols
                    val rows = config.gridLayout.rows
                    val targetAspect = cols.toFloat() / rows.toFloat()
                    val gapPxRatio = config.gridGapFraction.coerceIn(0f, 0.12f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Calcular caja exacta de recorte centrada (1:1 en 2x2, 2:1 en 2x1, 1:2 en 1x2)
                        val stageAspect = size.width / size.height.coerceAtLeast(1f)
                        val cropW: Float
                        val cropH: Float
                        if (stageAspect > targetAspect) {
                            cropH = size.height
                            cropW = cropH * targetAspect
                        } else {
                            cropW = size.width
                            cropH = cropW / targetAspect
                        }
                        val left = (size.width - cropW) / 2f
                        val top = (size.height - cropH) / 2f

                        // Sombrear en gris translúcido las partes del video/imagen que quedan fuera de la grilla
                        val scrim = Color(0xAA101216)
                        if (top > 0.5f) {
                            drawRect(scrim, Offset(0f, 0f), Size(size.width, top))
                            drawRect(scrim, Offset(0f, top + cropH), Size(size.width, (size.height - top - cropH).coerceAtLeast(0f)))
                        }
                        if (left > 0.5f) {
                            drawRect(scrim, Offset(0f, top), Size(left, cropH))
                            drawRect(scrim, Offset(left + cropW, top), Size((size.width - left - cropW).coerceAtLeast(0f), cropH))
                        }

                        val cellW = cropW / cols
                        val cellH = cropH / rows
                        val shadowStroke = (4.5f + gapPxRatio * 24f).dp.toPx()
                        val mainStroke = 2.dp.toPx()

                        // Borde exterior nítido del área seleccionada
                        drawRect(
                            color = Color.Black.copy(alpha = 0.65f),
                            topLeft = Offset(left, top),
                            size = Size(cropW, cropH),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = shadowStroke)
                        )
                        drawRect(
                            color = Color.White.copy(alpha = 0.96f),
                            topLeft = Offset(left, top),
                            size = Size(cropW, cropH),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = mainStroke)
                        )

                        // Líneas divisorias verticales
                        for (c in 1 until cols) {
                            val x = left + c * cellW
                            drawLine(Color.Black.copy(alpha = 0.70f), Offset(x, top), Offset(x, top + cropH), strokeWidth = shadowStroke)
                            drawLine(Color.White.copy(alpha = 0.96f), Offset(x, top), Offset(x, top + cropH), strokeWidth = mainStroke)
                        }
                        // Líneas divisorias horizontales
                        for (r in 1 until rows) {
                            val y = top + r * cellH
                            drawLine(Color.Black.copy(alpha = 0.70f), Offset(left, y), Offset(left + cropW, y), strokeWidth = shadowStroke)
                            drawLine(Color.White.copy(alpha = 0.96f), Offset(left, y), Offset(left + cropW, y), strokeWidth = mainStroke)
                        }
                    }
                }

                // TEXTO ARRASTRABLE (sin fondo negro por defecto + arco curvo real + fuente .ttf/.otf personalizada)
                if (loadedMedia != null && config.overlayText.isNotBlank()) {
                    val customTypeface = remember(config.customFontPath, config.textFont) {
                        config.customFontPath?.let { runCatching { android.graphics.Typeface.createFromFile(it) }.getOrNull() }
                            ?: config.textFont.toTypeface()
                    }
                    if (config.curvedText) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val pad = size.width * 0.11f
                            val arc = android.graphics.Path().apply {
                                addArc(android.graphics.RectF(pad, pad, size.width - pad, size.height - pad), 200f, 140f)
                            }
                            val fillP = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                color = config.textColor
                                textSize = config.textSizeSp * (size.width / 380f)
                                typeface = customTypeface
                                textAlign = android.graphics.Paint.Align.CENTER
                                setShadowLayer(5f, 1f, 1f, android.graphics.Color.BLACK)
                            }
                            val strokeP = android.graphics.Paint(fillP).apply {
                                style = android.graphics.Paint.Style.STROKE
                                strokeWidth = 6f
                                color = android.graphics.Color.BLACK
                            }
                            val txt = config.overlayText.uppercase()
                            drawContext.canvas.nativeCanvas.drawTextOnPath(txt, arc, 0f, 0f, strokeP)
                            drawContext.canvas.nativeCanvas.drawTextOnPath(txt, arc, 0f, 0f, fillP)
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    translationX = config.textXFraction * canvasPx.width
                                    translationY = config.textYFraction * canvasPx.height
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val cur = latestConfig
                                        val w = canvasPx.width.coerceAtLeast(1).toFloat()
                                        val h = canvasPx.height.coerceAtLeast(1).toFloat()
                                        latestOnChange(
                                            cur.copy(
                                                textXFraction = (cur.textXFraction + dragAmount.x / w).coerceIn(-0.45f, 0.45f),
                                                textYFraction = (cur.textYFraction + dragAmount.y / h).coerceIn(-0.45f, 0.45f)
                                            )
                                        )
                                    }
                                }
                                .background(
                                    if (config.textBgPill) Color.Black.copy(alpha = 0.68f) else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = config.overlayText.uppercase(),
                                color = Color(config.textColor),
                                fontFamily = FontFamily(customTypeface),
                                fontWeight = FontWeight.Black,
                                fontSize = (config.textSizeSp * 0.52f).sp
                            )
                        }
                    }
                }
            }
        }

        // LÍNEA DE TIEMPO TÁCTIL CON FILMSTRIP (porteada de Simple-Sticker + diseño Material 3 Expressive)
        if ((loadedMedia?.kind == MediaKind.VIDEO || loadedMedia?.kind == MediaKind.GIF)) {
            val totalSec = (loadedMedia.durationMs / 1000f).coerceAtLeast(0.5f)
            val canSplitSeries = loadedMedia.kind == MediaKind.VIDEO && totalSec > 10.5f && !config.grid2x2
            val seriesCappedSec = totalSec.coerceAtMost(120f)
            val seriesParts = kotlin.math.ceil(((seriesCappedSec - 0.35f).coerceAtLeast(1f)) / 10f).toInt().coerceAtLeast(2)
            val seriesActive = splitVideoSeries && canSplitSeries

            VideoTrimTimelineCard(
                uri = loadedMedia.uri,
                mediaKind = loadedMedia.kind,
                totalDurationMs = loadedMedia.durationMs.coerceAtLeast(500L),
                startSec = videoStartSec,
                clipDurationSec = videoClipDurationSec,
                playbackPositionMs = videoPlaybackPosMs,
                isPlaying = videoIsPlayingMirror,
                onTogglePlay = { toggleVideoPlayAction?.invoke() },
                onRangeChange = { newStart, newDur ->
                    onSplitVideoSeriesChange(false)
                    onVideoStartChange(newStart)
                    onVideoDurationChange(newDur)
                },
                canSplitSeries = canSplitSeries,
                seriesActive = seriesActive,
                seriesParts = seriesParts,
                seriesCappedSec = seriesCappedSec,
                onToggleSeries = { onSplitVideoSeriesChange(!splitVideoSeries) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // LÍNEA DE TIEMPO DE AUDIO INDEPENDIENTE (mismo TrimTrack + onda estilizada)
        val showAudioTrimmer = attachedAudio != null && (
            loadedMedia?.kind == MediaKind.IMAGE ||
            loadedMedia?.kind == MediaKind.GIF ||
            (loadedMedia?.kind == MediaKind.VIDEO && videoAudioMode == VideoAudioMode.REPLACE)
        )
        if (showAudioTrimmer && attachedAudioTotalSec > 0.5f) {
            AudioTrimTimelineCard(
                totalSec = attachedAudioTotalSec.coerceAtLeast(0.5f),
                startSec = audioStartSec,
                clipDurationSec = audioClipDurationSec,
                onRangeChange = { newStart, newDur ->
                    onAudioStartChange(newStart)
                    onAudioDurationChange(newDur)
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // PANEL COMPACTO DE HERRAMIENTAS
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = navBottomPaddingDp.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .clickable { showToolsPanel = !showToolsPanel }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(tr("Herramientas", "Tools"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(tr(activeTool.labelEs, activeTool.labelEn), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Icon(if (showToolsPanel) Icons.Rounded.ExpandMore else Icons.Rounded.Tune, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AnimatedVisibility(
                    visible = showToolsPanel,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column {
                        AnimatedContent(targetState = activeTool, label = "tool_panel") { tool ->
                    when (tool) {
                        EditorTool.CROP -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (config.grid2x2) {
                                    // Fila 1: Disposición (2x2 / 2x1 / 1x2 / 3x3) + Encajar/Llenar + Centrar (el encuadre se hace tocando con los dedos)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(GridLayoutMode.entries) { lay ->
                                            val act = config.gridLayout == lay
                                            Surface(
                                                shape = CircleShape,
                                                color = if (act) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.clip(CircleShape).clickable { onConfigChange(config.copy(gridLayout = lay)) }
                                            ) {
                                                Text(lay.labelEs, style = MaterialTheme.typography.labelSmall, color = if (act) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                            }
                                        }
                                        item {
                                            Surface(
                                                shape = CircleShape,
                                                color = if (config.gridFitInside) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.clip(CircleShape).clickable {
                                                    val nextLibre = !config.gridFitInside
                                                    onConfigChange(
                                                        config.copy(
                                                            gridFitInside = nextLibre,
                                                            zoom = if (!nextLibre && config.zoom < 1f) 1f else config.zoom
                                                        )
                                                    )
                                                }
                                            ) {
                                                Text(
                                                    tr("Libre", "Free"),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (config.gridFitInside) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                    // Fila 2: Gap + Audio en una sola fila minimalista
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("Gap", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            listOf(0f to "0%", 0.04f to "4%", 0.08f to "8%").forEach { (gv, lbl) ->
                                                val act = kotlin.math.abs(config.gridGapFraction - gv) < 0.01f
                                                Surface(
                                                    shape = CircleShape,
                                                    color = if (act) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    modifier = Modifier.clip(CircleShape).clickable { onConfigChange(config.copy(gridGapFraction = gv)) }
                                                ) {
                                                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = if (act) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            GridAudioMode.entries.forEach { gm ->
                                                val act = config.gridAudioMode == gm
                                                Surface(
                                                    shape = CircleShape,
                                                    color = if (act) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    modifier = Modifier.clip(CircleShape).clickable { onConfigChange(config.copy(gridAudioMode = gm)) }
                                                ) {
                                                    Text(
                                                        when (gm) {
                                                            GridAudioMode.FIRST_ONLY -> "#1"
                                                            GridAudioMode.ALL_TILES -> "Todos"
                                                            GridAudioMode.MUTE -> "Mudo"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (act) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(CropMode.entries) { mode ->
                                            FilterChip(
                                                selected = config.cropMode == mode,
                                                onClick = { onConfigChange(config.copy(cropMode = mode)) },
                                                label = { Text(tr(mode.labelEs, mode.labelEn)) }
                                            )
                                        }
                                    }
                                    if (config.cropMode != CropMode.CIRCLE) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(tr("Esquinas", "Corners"), style = MaterialTheme.typography.labelLarge)
                                            Slider(
                                                value = config.cornerRadiusFraction,
                                                onValueChange = { onConfigChange(config.copy(cornerRadiusFraction = it)) },
                                                valueRange = 0f..0.5f,
                                                modifier = Modifier.weight(1f).height(28.dp)
                                            )
                                            Text("${(config.cornerRadiusFraction * 200f).toInt()}%", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                        EditorTool.ROTATE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val presets = listOf("0°" to 0f, "+60°" to 60f, "+90°" to 90f, "-90°" to -90f, "180°" to 180f)
                                    items(presets) { (lbl, deg) ->
                                        AssistChip(
                                            onClick = {
                                                val next = if (deg == 0f) 0f else ((config.rotationDeg + deg + 540f) % 360f) - 180f
                                                onConfigChange(config.copy(rotationDeg = next))
                                            },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("${config.rotationDeg.toInt()}°", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        modifier = Modifier.weight(1f).height(28.dp),
                                        value = config.rotationDeg,
                                        onValueChange = { onConfigChange(config.copy(rotationDeg = it)) },
                                        valueRange = -180f..180f
                                    )
                                }
                            }
                        }
                        EditorTool.BG -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    items(BackgroundFill.entries) { fill ->
                                        FilterChip(
                                            selected = config.backgroundFill == fill,
                                            onClick = {
                                                when (fill) {
                                                    BackgroundFill.TRANSPARENT -> onConfigChange(config.copy(backgroundFill = fill, backgroundColor = AndroidColor.TRANSPARENT))
                                                    BackgroundFill.SOLID -> {
                                                        val col = if (config.backgroundColor == AndroidColor.TRANSPARENT) AndroidColor.parseColor("#6366F1") else config.backgroundColor
                                                        onConfigChange(config.copy(backgroundFill = fill, backgroundColor = col))
                                                        colorDialogTarget = "bg"
                                                    }
                                                    BackgroundFill.GRADIENT -> {
                                                        onConfigChange(config.copy(backgroundFill = fill))
                                                        showGradientDialog = true
                                                    }
                                                }
                                            },
                                            label = { Text(tr(fill.labelEs, fill.labelEn)) }
                                        )
                                    }
                                    if (config.backgroundFill == BackgroundFill.SOLID) {
                                        item {
                                            FilledTonalButton(
                                                onClick = { colorDialogTarget = "bg" },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(config.backgroundColor)).border(1.dp, Color.White, CircleShape))
                                                Spacer(Modifier.width(6.dp))
                                                Text(tr("Elegir color", "Pick color"), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    if (config.backgroundFill == BackgroundFill.GRADIENT) {
                                        item {
                                            FilledTonalButton(
                                                onClick = { showGradientDialog = true },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Box(Modifier.size(width = 22.dp, height = 14.dp).clip(RoundedCornerShape(6.dp)).background(buildComposeGradientBrush(config.gradientStops, config.gradientDirection)))
                                                Spacer(Modifier.width(6.dp))
                                                Text(tr("Editar degradado", "Edit gradient"), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        EditorTool.BORDER -> {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(OutlineStyle.entries) { st ->
                                        FilterChip(
                                            selected = config.outlineStyle == st,
                                            onClick = { onConfigChange(config.copy(outlineStyle = st)) },
                                            label = { Text(tr(st.labelEs, st.labelEn)) }
                                        )
                                    }
                                }
                                if (config.outlineStyle == OutlineStyle.COLOR) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        items(textSwatches) { swatch ->
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(swatch))
                                                    .border(if (config.outlineColor == swatch) 2.5.dp else 1.dp, if (config.outlineColor == swatch) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                                    .clickable { onConfigChange(config.copy(outlineColor = swatch)) }
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { colorDialogTarget = "border" },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Box(Modifier.size(14.dp).clip(CircleShape).background(Color(config.outlineColor)).border(1.dp, Color.White, CircleShape))
                                            Spacer(Modifier.width(6.dp))
                                            Text(tr("Selector de color", "Color picker"), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                if (config.outlineStyle != OutlineStyle.NONE) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(tr("Opacidad", "Opacity"), style = MaterialTheme.typography.labelSmall)
                                        Slider(
                                            modifier = Modifier.weight(1f).height(22.dp),
                                            value = config.outlineAlpha,
                                            onValueChange = { onConfigChange(config.copy(outlineAlpha = it)) },
                                            valueRange = 0.1f..1f
                                        )
                                        Text(tr("Grosor", "Width"), style = MaterialTheme.typography.labelSmall)
                                        Slider(
                                            modifier = Modifier.weight(1f).height(22.dp),
                                            value = config.outlineWidthPx,
                                            onValueChange = { onConfigChange(config.copy(outlineWidthPx = it)) },
                                            valueRange = 2f..26f
                                        )
                                    }
                                }
                            }
                        }
                        EditorTool.TEXT -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = config.overlayText,
                                        onValueChange = { onConfigChange(config.copy(overlayText = it)) },
                                        placeholder = { Text(tr("Texto arrastrable...", "Draggable text...")) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterChip(
                                        selected = config.textBgPill,
                                        onClick = { onConfigChange(config.copy(textBgPill = !config.textBgPill)) },
                                        label = { Text(tr("Fondo", "Bg")) }
                                    )
                                    FilterChip(
                                        selected = config.curvedText,
                                        onClick = { onConfigChange(config.copy(curvedText = !config.curvedText)) },
                                        label = { Text(tr("Curvo", "Arc")) }
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    item {
                                        AssistChip(
                                            onClick = onPickCustomFont,
                                            leadingIcon = { Icon(Icons.Rounded.FontDownload, null, Modifier.size(16.dp)) },
                                            label = { Text(if (config.customFontPath != null) tr("Fuente OK", "Custom Font") else tr("+ Fuente .ttf", "+ Font .ttf")) }
                                        )
                                    }
                                    items(StickerFont.entries) { f ->
                                        FilterChip(
                                            selected = config.customFontPath == null && config.textFont == f,
                                            onClick = { onConfigChange(config.copy(textFont = f, customFontPath = null)) },
                                            label = { Text(f.label) }
                                        )
                                    }
                                    item {
                                        FilledTonalButton(
                                            onClick = { colorDialogTarget = "text" },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Box(Modifier.size(13.dp).clip(CircleShape).background(Color(config.textColor)).border(1.dp, Color.Gray, CircleShape))
                                            Spacer(Modifier.width(5.dp))
                                            Text(tr("Color", "Color"), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    items(textSwatches) { swatch ->
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(Color(swatch))
                                                .border(
                                                    width = if (config.textColor == swatch) 2.5.dp else 1.dp,
                                                    color = if (config.textColor == swatch) MaterialTheme.colorScheme.primary else Color.Gray,
                                                    shape = CircleShape
                                                )
                                                .clickable { onConfigChange(config.copy(textColor = swatch)) }
                                        )
                                    }
                                }
                                Slider(
                                    value = config.textSizeSp,
                                    onValueChange = { onConfigChange(config.copy(textSizeSp = it)) },
                                    valueRange = 22f..66f,
                                    modifier = Modifier.height(24.dp)
                                )
                            }
                        }
                        EditorTool.FILTERS -> {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(FilterPreset.entries) { fp ->
                                    FilterChip(
                                        selected = config.filter == fp,
                                        onClick = { onConfigChange(config.copy(filter = fp)) },
                                        label = { Text(tr(fp.labelEs, fp.labelEn)) }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    items(EditorTool.entries) { tool ->
                        val selected = activeTool == tool
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { activeTool = tool }
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                tool.icon,
                                contentDescription = tr(tool.labelEs, tool.labelEn),
                                modifier = Modifier.size(18.dp),
                                tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                tr(tool.labelEs, tool.labelEn),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    }
                }
            }
        }
    }
    }
    // Modal estético Buscador de GIFs (Tenor directo sin API key)
    val cTarget = colorDialogTarget
    if (cTarget != null) {
        val initCol = when (cTarget) {
            "bg" -> config.backgroundColor
            "border" -> config.outlineColor
            else -> config.textColor
        }
        val dlgTitle = when (cTarget) {
            "bg" -> tr("Color de fondo", "Background color")
            "border" -> tr("Color de borde", "Outline color")
            else -> tr("Color de texto", "Text color")
        }
        ColorStudioPickerDialog(
            title = dlgTitle,
            initialColor = initCol,
            initialAlpha = if (cTarget == "border") config.outlineAlpha else 1f,
            showAlpha = (cTarget == "border"),
            onDismiss = { colorDialogTarget = null },
            onConfirm = { picked, pickedAlpha ->
                when (cTarget) {
                    "bg" -> onConfigChange(config.copy(backgroundFill = BackgroundFill.SOLID, backgroundColor = picked))
                    "border" -> onConfigChange(config.copy(outlineStyle = OutlineStyle.COLOR, outlineColor = picked, outlineAlpha = pickedAlpha))
                    else -> onConfigChange(config.copy(textColor = picked))
                }
                colorDialogTarget = null
            }
        )
    }

    if (showGradientDialog) {
        GradientStudioPickerDialog(
            initialStops = config.gradientStops,
            initialDirection = config.gradientDirection,
            onDismiss = { showGradientDialog = false },
            onConfirm = { newStops, newDir ->
                onConfigChange(
                    config.copy(
                        backgroundFill = BackgroundFill.GRADIENT,
                        backgroundColor = newStops.first().color,
                        gradientEndColor = newStops.last().color,
                        gradientStops = newStops,
                        gradientDirection = newDir
                    )
                )
                showGradientDialog = false
            }
        )
    }

    if (showGifDialog) {
        var gifQuery by remember { mutableStateOf("") }
        var gifItems by remember { mutableStateOf<List<TenorGifItem>>(emptyList()) }
        var gifPage by remember { mutableIntStateOf(1) }
        var gifNextPos by remember { mutableStateOf<String?>(null) }
        var gifHasMore by remember { mutableStateOf(true) }
        var gifLoading by remember { mutableStateOf(false) }
        var gifLoadingMore by remember { mutableStateOf(false) }
        var gifError by remember { mutableStateOf<String?>(null) }
        var downloadingId by remember { mutableStateOf<String?>(null) }
        val gifGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val gifScope = rememberCoroutineScope()
        val noGifFoundMsg = tr("No se encontraron GIFs. Probá otra palabra.", "No GIFs found. Try another keyword.")
        val trendingLbl = tr("Tendencias", "Trending")

        fun runSearch(q: String) {
            gifScope.launch {
                gifLoading = true
                gifError = null
                gifPage = 1
                gifNextPos = null
                gifHasMore = true
                val res = runCatching { TenorGifClient.searchGifsPage(q, 1, null, emptySet()) }
                val pageRes = res.getOrNull()
                gifItems = pageRes?.items.orEmpty()
                gifNextPos = pageRes?.nextPos
                gifHasMore = gifItems.isNotEmpty()
                if (gifItems.isEmpty()) gifError = noGifFoundMsg
                gifLoading = false
            }
        }

        fun loadMoreGifs() {
            if (gifLoading || gifLoadingMore || !gifHasMore || gifPage >= 12) return
            gifScope.launch {
                gifLoadingMore = true
                val nextPage = gifPage + 1
                val seenIds = gifItems.map { it.id }.toSet()
                val res = runCatching { TenorGifClient.searchGifsPage(gifQuery, nextPage, gifNextPos, seenIds) }.getOrNull()
                val newOnes = res?.items.orEmpty()
                if (newOnes.isNotEmpty()) {
                    gifItems = gifItems + newOnes
                }
                gifPage = nextPage
                gifNextPos = res?.nextPos
                if (res?.nextPos == null || nextPage >= 11) {
                    gifHasMore = false
                }
                gifLoadingMore = false
            }
        }

        // Scroll infinito automático al acercarse al final de la grilla
        val shouldLoadMore by remember {
            derivedStateOf {
                val lastVisible = gifGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                gifItems.isNotEmpty() && lastVisible >= gifItems.size - 4
            }
        }
        LaunchedEffect(shouldLoadMore) {
            if (shouldLoadMore) loadMoreGifs()
        }

        LaunchedEffect(Unit) { runSearch("") }

        androidx.compose.ui.window.Dialog(
            onDismissRequest = { if (downloadingId == null) showGifDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                shadowElevation = 20.dp,
                modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.80f)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Icon(Icons.Rounded.Gif, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(6.dp).size(20.dp))
                            }
                            Column {
                                Text("Tenor GIFs", style = MaterialTheme.typography.titleMedium)
                                Text(tr("Tocá un GIF para abrirlo en el Editor", "Tap a GIF to load in Editor"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(34.dp).clip(CircleShape).clickable { if (downloadingId == null) showGifDialog = false }
                        ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)) } }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = gifQuery,
                            onValueChange = { gifQuery = it },
                            placeholder = { Text(tr("Buscar en Tenor...", "Search Tenor...")) },
                            singleLine = true,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            shape = CircleShape,
                            onClick = { runSearch(gifQuery) }
                        ) {
                            Icon(Icons.Rounded.Search, null)
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val moods = listOf("" to trendingLbl, "risa" to "Risa", "anime" to "Anime", "gatos" to "Gatos", "memes" to "Memes", "reaccion" to "Reacción")
                        items(moods) { (q, lbl) ->
                            val active = gifQuery.equals(q, ignoreCase = true)
                            Surface(
                                shape = CircleShape,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.clip(CircleShape).clickable { gifQuery = q; runSearch(q) }
                            ) {
                                Text(
                                    lbl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            gifLoading -> CircularProgressIndicator()
                            gifError != null -> Text(gifError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> {
                                LazyVerticalGrid(
                                    state = gifGridState,
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    gridItems(gifItems, key = { it.id }) { item ->
                                        var gifDrawable by remember(item.previewUrl) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
                                        var fallbackBmp by remember(item.previewUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
                                        LaunchedEffect(item.previewUrl) {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                runCatching {
                                                    val bytes = java.net.URL(item.previewUrl).readBytes()
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                                        val srcDec = android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
                                                        val dr = android.graphics.ImageDecoder.decodeDrawable(srcDec) { dec, _, _ ->
                                                            dec.setTargetSize(280, 280)
                                                        }
                                                        gifDrawable = dr
                                                    } else {
                                                        fallbackBmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                    }
                                                }
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(18.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1.1f)
                                                .clip(RoundedCornerShape(18.dp))
                                                .clickable(enabled = downloadingId == null) {
                                                    gifScope.launch {
                                                        downloadingId = item.id
                                                        runCatching {
                                                            val file = TenorGifClient.downloadGifToCache(context, item)
                                                            onLoadGifFile(file)
                                                            showGifDialog = false
                                                        }
                                                        downloadingId = null
                                                    }
                                                }
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                if (gifDrawable != null) {
                                                    androidx.compose.ui.viewinterop.AndroidView(
                                                        factory = { ctx ->
                                                            android.widget.ImageView(ctx).apply {
                                                                layoutParams = android.view.ViewGroup.LayoutParams(
                                                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                                                )
                                                                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                                                            }
                                                        },
                                                        update = { iv ->
                                                            val dr = gifDrawable
                                                            if (iv.drawable !== dr && dr != null) {
                                                                iv.setImageDrawable(dr)
                                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dr is android.graphics.drawable.AnimatedImageDrawable) {
                                                                    dr.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                                                                    dr.start()
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else if (fallbackBmp != null) {
                                                    Image(
                                                        bitmap = fallbackBmp!!.asImageBitmap(),
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                                }
                                                if (downloadingId == item.id) {
                                                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                                                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Color.White)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (gifLoadingMore) {
                                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckerboardBackground(modifier: Modifier) {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val minorLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val majorLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    Canvas(modifier = modifier.background(base)) {
        val step = 20.dp.toPx()
        var x = 0f
        var xi = 0
        while (x <= size.width) {
            drawLine(
                color = if (xi % 4 == 0) majorLine else minorLine,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (xi % 4 == 0) 1.1f else 0.6f
            )
            x += step; xi++
        }
        var y = 0f
        var yi = 0
        while (y <= size.height) {
            drawLine(
                color = if (yi % 4 == 0) majorLine else minorLine,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (yi % 4 == 0) 1.1f else 0.6f
            )
            y += step; yi++
        }
    }
}
