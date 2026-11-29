package com.stiksound.studio.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stiksound.studio.engine.MediaKind
import com.stiksound.studio.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sin

data class StudioTrimRange(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

enum class StudioTrimDrag { NONE, START, END, MOVE }

internal fun pickStudioTrimDrag(
    x: Float,
    widthPx: Float,
    range: StudioTrimRange,
    totalMs: Long,
    slopPx: Float
): StudioTrimDrag {
    val safeTotal = totalMs.coerceAtLeast(1L)
    val left = range.startMs.toFloat() / safeTotal * widthPx
    val right = range.endMs.toFloat() / safeTotal * widthPx
    val toLeft = abs(x - left)
    val toRight = abs(x - right)
    return when {
        toLeft <= slopPx && toLeft <= toRight -> StudioTrimDrag.START
        toRight <= slopPx -> StudioTrimDrag.END
        x in left..right -> StudioTrimDrag.MOVE
        else -> StudioTrimDrag.NONE
    }
}

internal fun dragStudioTrimRange(
    mode: StudioTrimDrag,
    base: StudioTrimRange,
    deltaMs: Long,
    totalMs: Long,
    minMs: Long,
    maxMs: Long
): StudioTrimRange = when (mode) {
    StudioTrimDrag.START -> {
        val lowest = (base.endMs - maxMs).coerceAtLeast(0L)
        val highest = (base.endMs - minMs).coerceAtLeast(0L)
        StudioTrimRange((base.startMs + deltaMs).coerceIn(lowest, highest), base.endMs)
    }
    StudioTrimDrag.END -> {
        val lowest = minOf(base.startMs + minMs, totalMs)
        val highest = minOf(totalMs, base.startMs + maxMs)
        StudioTrimRange(base.startMs, (base.endMs + deltaMs).coerceIn(lowest, highest))
    }
    StudioTrimDrag.MOVE -> {
        val length = base.durationMs.coerceIn(minMs.coerceAtMost(totalMs), maxMs.coerceAtMost(totalMs))
        val maxStart = (totalMs - length).coerceAtLeast(0L)
        val start = (base.startMs + deltaMs).coerceIn(0L, maxStart)
        StudioTrimRange(start, (start + length).coerceAtMost(totalMs))
    }
    StudioTrimDrag.NONE -> base
}

@Composable
fun StudioTrimTrack(
    totalMs: Long,
    range: StudioTrimRange,
    minMs: Long,
    maxMs: Long,
    accent: Color,
    handleGripColor: Color,
    onRangeChange: (startMs: Long, endMs: Long) -> Unit,
    onDragModeChange: (StudioTrimDrag) -> Unit = {},
    modifier: Modifier = Modifier,
    playheadMs: Long? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val currentRange by rememberUpdatedState(range)
    val currentOnChange by rememberUpdatedState(onRangeChange)
    val currentOnDragMode by rememberUpdatedState(onDragModeChange)
    val safeTotal = totalMs.coerceAtLeast(1L)
    var activeDrag by remember { mutableStateOf(StudioTrimDrag.NONE) }

    val leftScale by animateFloatAsState(
        targetValue = if (activeDrag == StudioTrimDrag.START) 1.28f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "trim_left_scale"
    )
    val rightScale by animateFloatAsState(
        targetValue = if (activeDrag == StudioTrimDrag.END) 1.28f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "trim_right_scale"
    )
    val frameGlow by animateFloatAsState(
        targetValue = if (activeDrag != StudioTrimDrag.NONE) 1f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "trim_frame_glow"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .pointerInput(safeTotal, minMs, maxMs) {
                var mode = StudioTrimDrag.NONE
                var base = StudioTrimRange(0L, 0L)
                var travelPx = 0f
                detectDragGestures(
                    onDragStart = { pos ->
                        base = currentRange
                        travelPx = 0f
                        mode = pickStudioTrimDrag(pos.x, size.width.toFloat(), base, safeTotal, 28.dp.toPx())
                        activeDrag = mode
                        currentOnDragMode(mode)
                    },
                    onDragEnd = {
                        mode = StudioTrimDrag.NONE
                        activeDrag = StudioTrimDrag.NONE
                        currentOnDragMode(StudioTrimDrag.NONE)
                    },
                    onDragCancel = {
                        mode = StudioTrimDrag.NONE
                        activeDrag = StudioTrimDrag.NONE
                        currentOnDragMode(StudioTrimDrag.NONE)
                    },
                    onDrag = { change, drag ->
                        if (mode == StudioTrimDrag.NONE) return@detectDragGestures
                        change.consume()
                        travelPx += drag.x
                        val deltaMs = (travelPx / size.width.coerceAtLeast(1) * safeTotal).roundToLong()
                        val next = dragStudioTrimRange(mode, base, deltaMs, safeTotal, minMs, maxMs)
                        currentOnChange(next.startMs, next.endMs)
                    }
                )
            }
    ) {
        content()
        Canvas(modifier = Modifier.fillMaxSize()) {
            val leftX = (range.startMs.toFloat() / safeTotal).coerceIn(0f, 1f) * size.width
            val rightX = (range.endMs.toFloat() / safeTotal).coerceIn(0f, 1f) * size.width
            val dim = Color.Black.copy(alpha = 0.62f)
            if (leftX > 0f) drawRect(dim, Offset.Zero, Size(leftX, size.height))
            if (rightX < size.width) drawRect(dim, Offset(rightX, 0f), Size(size.width - rightX, size.height))

            val selWidth = (rightX - leftX).coerceAtLeast(4f)
            if (frameGlow > 0.01f) {
                drawRect(
                    color = accent.copy(alpha = 0.14f * frameGlow),
                    topLeft = Offset(leftX, 0f),
                    size = Size(selWidth, size.height)
                )
            }

            val borderW = (2.2f + 0.8f * frameGlow).dp.toPx()
            drawRect(
                color = accent,
                topLeft = Offset(leftX, borderW / 2f),
                size = Size(selWidth, (size.height - borderW).coerceAtLeast(2f)),
                style = Stroke(width = borderW)
            )

            val baseHandleW = 10.dp.toPx()
            val leftW = baseHandleW * leftScale
            val rightW = baseHandleW * rightScale
            val corner = CornerRadius(4.dp.toPx())
            val lX = (leftX - leftW / 2f).coerceIn(0f, (size.width - leftW).coerceAtLeast(0f))
            val rX = (rightX - rightW / 2f).coerceIn(0f, (size.width - rightW).coerceAtLeast(0f))

            drawRoundRect(accent, Offset(lX, 0f), Size(leftW, size.height), corner)
            drawRoundRect(accent, Offset(rX, 0f), Size(rightW, size.height), corner)

            val gripH = size.height * 0.36f
            val gripY0 = (size.height - gripH) / 2f
            val gripY1 = gripY0 + gripH
            drawLine(
                color = handleGripColor.copy(alpha = 0.9f),
                start = Offset(lX + leftW / 2f, gripY0),
                end = Offset(lX + leftW / 2f, gripY1),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = handleGripColor.copy(alpha = 0.9f),
                start = Offset(rX + rightW / 2f, gripY0),
                end = Offset(rX + rightW / 2f, gripY1),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )

            playheadMs?.let { ms ->
                val headX = (ms.toFloat() / safeTotal).coerceIn(0f, 1f) * size.width
                drawLine(
                    color = Color.White.copy(alpha = 0.35f),
                    start = Offset(headX, 2.dp.toPx()),
                    end = Offset(headX, size.height - 2.dp.toPx()),
                    strokeWidth = 5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(headX, 2.dp.toPx()),
                    end = Offset(headX, size.height - 2.dp.toPx()),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
fun StudioWaveformBackdrop(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val bars = 40
        val step = size.width / bars
        val barW = (step * 0.52f).coerceAtLeast(2f)
        for (i in 0 until bars) {
            val amp = 0.24f + 0.58f * abs(sin(i * 0.68f + 0.4f))
            val barH = size.height * amp
            val x = (i + 0.5f) * step
            drawLine(
                color = color,
                start = Offset(x, (size.height - barH) / 2f),
                end = Offset(x, (size.height + barH) / 2f),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun VideoTrimTimelineCard(
    uri: Uri,
    mediaKind: MediaKind,
    totalDurationMs: Long,
    startSec: Float,
    clipDurationSec: Float,
    playbackPositionMs: Long,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onRangeChange: (startSec: Float, durationSec: Float) -> Unit,
    canSplitSeries: Boolean,
    seriesActive: Boolean,
    seriesParts: Int,
    seriesCappedSec: Float,
    onToggleSeries: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalMs = totalDurationMs.coerceAtLeast(500L)
    val minMs = 500L.coerceAtMost(totalMs)
    val maxMs = 10_000L.coerceAtMost(totalMs)
    val safeStartMs = (startSec * 1000f).roundToLong().coerceIn(0L, (totalMs - minMs).coerceAtLeast(0L))
    val safeEndMs = (safeStartMs + (clipDurationSec * 1000f).roundToLong().coerceIn(minMs, maxMs))
        .coerceIn(safeStartMs + minMs, totalMs)
    val trimRange = StudioTrimRange(safeStartMs, safeEndMs)

    var dragMode by remember { mutableStateOf(StudioTrimDrag.NONE) }
    var showFineDialog by remember { mutableStateOf(false) }

    val filmstrip by produceState<List<Bitmap>>(initialValue = emptyList(), uri, mediaKind, totalMs) {
        value = if (mediaKind == MediaKind.VIDEO) {
            withContext(Dispatchers.IO) { extractVideoFilmstrip(context, uri, totalMs, count = 8) }
        } else {
            emptyList()
        }
    }

    fun fmtTime(ms: Long): String {
        val sec = (ms / 1000f).coerceAtLeast(0f)
        val mins = (sec / 60f).toInt()
        val rem = sec - mins * 60f
        return if (mins > 0) "%d:%04.1f".format(java.util.Locale.US, mins, rem)
        else "%.1fs".format(java.util.Locale.US, rem)
    }

    val isScrubbing = dragMode != StudioTrimDrag.NONE
    val pillBg by animateColorAsState(
        targetValue = if (isScrubbing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        animationSpec = tween(180),
        label = "trim_pill_bg"
    )
    val pillFg by animateColorAsState(
        targetValue = if (isScrubbing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
        animationSpec = tween(180),
        label = "trim_pill_fg"
    )
    val borderCol by animateColorAsState(
        targetValue = if (isScrubbing) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
        animationSpec = tween(180),
        label = "trim_card_border"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderCol),
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (mediaKind == MediaKind.VIDEO) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onTogglePlay)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                AnimatedContent(
                                    targetState = isPlaying,
                                    transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(140)) },
                                    label = "play_icon"
                                ) { playing ->
                                    Icon(
                                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (seriesActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else pillBg,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !seriesActive) { showFineDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (seriesActive) Icons.Rounded.BurstMode else Icons.Rounded.ContentCut,
                                contentDescription = null,
                                tint = if (seriesActive) MaterialTheme.colorScheme.primary else pillFg,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (seriesActive) {
                                    "${tr("Serie 10s", "10s Series")} · ×$seriesParts (${(seriesCappedSec.toInt() / 60)}:%02d)".format(seriesCappedSec.toInt() % 60)
                                } else {
                                    "${fmtTime(trimRange.startMs)} – ${fmtTime(trimRange.endMs)} · ${"%.1f".format(java.util.Locale.US, trimRange.durationMs / 1000f)}s"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (seriesActive) MaterialTheme.colorScheme.primary else pillFg
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (canSplitSeries) {
                        Surface(
                            shape = CircleShape,
                            color = if (seriesActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onToggleSeries)
                        ) {
                            Text(
                                text = "${tr("Serie", "Series")} ×$seriesParts",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (seriesActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    if (!seriesActive) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { showFineDialog = true }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = tr("Ajuste exacto", "Exact time"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !seriesActive,
                enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
            ) {
                StudioTrimTrack(
                    totalMs = totalMs,
                    range = trimRange,
                    minMs = minMs,
                    maxMs = maxMs,
                    accent = MaterialTheme.colorScheme.primary,
                    handleGripColor = MaterialTheme.colorScheme.onPrimary,
                    onRangeChange = { sMs, eMs ->
                        onRangeChange(sMs / 1000f, (eMs - sMs).coerceIn(minMs, maxMs) / 1000f)
                    },
                    onDragModeChange = { dragMode = it },
                    playheadMs = playbackPositionMs.coerceIn(trimRange.startMs, trimRange.endMs),
                    modifier = Modifier.height(48.dp)
                ) {
                    StudioWaveformBackdrop(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        modifier = Modifier.fillMaxSize()
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = filmstrip.isNotEmpty(),
                        enter = fadeIn(tween(260))
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            filmstrip.forEach { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFineDialog) {
        val totalSec = totalMs / 1000f
        val minClipDur = minMs / 1000f
        val maxClipDur = maxMs / 1000f
        var draftStart by remember(showFineDialog) { mutableFloatStateOf(trimRange.startMs / 1000f) }
        var draftDur by remember(showFineDialog) { mutableFloatStateOf(trimRange.durationMs / 1000f) }
        val maxDraftStart = (totalSec - minClipDur).coerceAtLeast(0f)
        val maxAvail = (totalSec - draftStart).coerceIn(minClipDur, maxClipDur)
        val clampedDur = draftDur.coerceIn(minClipDur, maxAvail)
        val draftEnd = (draftStart + clampedDur).coerceAtMost(totalSec)
        val mins = (draftStart / 60f).toInt()
        val remSec = draftStart - mins * 60f

        fun updateStart(ns: Float) {
            val s = ns.coerceIn(0f, maxDraftStart)
            draftStart = s
            val avail = (totalSec - s).coerceIn(minClipDur, maxClipDur)
            if (draftDur > avail) draftDur = avail
        }

        AlertDialog(
            onDismissRequest = { showFineDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr("Ajuste exacto del tramo", "Exact clip range"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${fmtTime((draftStart * 1000f).roundToLong())} → ${fmtTime((draftEnd * 1000f).roundToLong())} · ${"%.1f".format(java.util.Locale.US, clampedDur)}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(tr("Inicio", "Start"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (totalSec >= 60f) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(onClick = { updateStart(draftStart - 60f) }, enabled = draftStart >= 1f, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Rounded.Remove, null, modifier = Modifier.size(15.dp))
                                        }
                                        Text("${mins}m", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        FilledTonalIconButton(onClick = { updateStart(draftStart + 60f) }, enabled = draftStart + 60f <= maxDraftStart, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilledTonalIconButton(onClick = { updateStart(draftStart - 1f) }, enabled = draftStart > 0f, modifier = Modifier.size(30.dp)) {
                                        Text("-1", style = MaterialTheme.typography.labelSmall)
                                    }
                                    FilledTonalIconButton(onClick = { updateStart(draftStart - 0.5f) }, enabled = draftStart > 0f, modifier = Modifier.size(30.dp)) {
                                        Text("-.5", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text("${"%.1f".format(java.util.Locale.US, remSec)}s", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                                    FilledTonalIconButton(onClick = { updateStart(draftStart + 0.5f) }, enabled = draftStart < maxDraftStart, modifier = Modifier.size(30.dp)) {
                                        Text("+.5", style = MaterialTheme.typography.labelSmall)
                                    }
                                    FilledTonalIconButton(onClick = { updateStart(draftStart + 1f) }, enabled = draftStart < maxDraftStart, modifier = Modifier.size(30.dp)) {
                                        Text("+1", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (maxDraftStart > 0.05f) {
                                Slider(
                                    value = draftStart.coerceIn(0f, maxDraftStart),
                                    onValueChange = { updateStart(it) },
                                    valueRange = 0f..maxDraftStart,
                                    modifier = Modifier.height(26.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Duración", "Duration"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilledTonalIconButton(onClick = { draftDur = (clampedDur - 0.5f).coerceAtLeast(minClipDur) }, enabled = clampedDur > minClipDur + 0.05f, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Remove, null, modifier = Modifier.size(14.dp))
                                    }
                                    Text("${"%.1f".format(java.util.Locale.US, clampedDur)}s", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    FilledTonalIconButton(onClick = { draftDur = (clampedDur + 0.5f).coerceAtMost(maxAvail) }, enabled = clampedDur < maxAvail - 0.05f, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                            val quickDurs = listOf(1f, 2f, 3f, 4f, 5f, 8f, 10f).filter { it <= maxAvail + 0.01f }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(quickDurs) { qd ->
                                    val sel = abs(clampedDur - qd) < 0.08f
                                    Surface(
                                        shape = CircleShape,
                                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                                        modifier = Modifier.clip(CircleShape).clickable { draftDur = qd }
                                    ) {
                                        Text("${qd.toInt()}s", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                }
                                item {
                                    val selEnd = abs(clampedDur - maxAvail) < 0.08f
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selEnd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                                        modifier = Modifier.clip(CircleShape).clickable { draftDur = maxAvail }
                                    ) {
                                        Text(tr("Hasta el fin", "To end"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = if (selEnd) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                }
                            }
                            if (maxAvail > minClipDur + 0.05f) {
                                Slider(
                                    value = clampedDur.coerceIn(minClipDur, maxAvail),
                                    onValueChange = { draftDur = it },
                                    valueRange = minClipDur..maxAvail,
                                    modifier = Modifier.height(26.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRangeChange(draftStart, clampedDur)
                    showFineDialog = false
                }) { Text(tr("Aplicar", "Apply")) }
            },
            dismissButton = {
                TextButton(onClick = { showFineDialog = false }) { Text(tr("Cerrar", "Close")) }
            }
        )
    }
}

@Composable
fun AudioTrimTimelineCard(
    totalSec: Float,
    startSec: Float,
    clipDurationSec: Float,
    onRangeChange: (startSec: Float, durationSec: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val totalMs = (totalSec * 1000f).roundToLong().coerceAtLeast(500L)
    val minMs = 500L.coerceAtMost(totalMs)
    val maxMs = 10_000L.coerceAtMost(totalMs)
    val safeStartMs = (startSec * 1000f).roundToLong().coerceIn(0L, (totalMs - minMs).coerceAtLeast(0L))
    val safeEndMs = (safeStartMs + (clipDurationSec * 1000f).roundToLong().coerceIn(minMs, maxMs))
        .coerceIn(safeStartMs + minMs, totalMs)
    val range = StudioTrimRange(safeStartMs, safeEndMs)

    fun fmt(ms: Long): String {
        val tot = (ms / 1000f).coerceAtLeast(0f)
        val m = (tot / 60f).toInt()
        val r = tot - m * 60f
        return if (m > 0) "%d:%04.1f".format(java.util.Locale.US, m, r) else "%.1fs".format(java.util.Locale.US, r)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                    Text(
                        "${tr("Audio", "Audio")}  ${fmt(range.startMs)} – ${fmt(range.endMs)} · ${"%.1f".format(java.util.Locale.US, range.durationMs / 1000f)}s",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Text(
                    tr("Máx. 10s", "Max 10s"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StudioTrimTrack(
                totalMs = totalMs,
                range = range,
                minMs = minMs,
                maxMs = maxMs,
                accent = MaterialTheme.colorScheme.secondary,
                handleGripColor = MaterialTheme.colorScheme.onSecondary,
                onRangeChange = { sMs, eMs ->
                    onRangeChange(sMs / 1000f, (eMs - sMs).coerceIn(minMs, maxMs) / 1000f)
                },
                modifier = Modifier.height(36.dp)
            ) {
                StudioWaveformBackdrop(
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun extractVideoFilmstrip(context: Context, uri: Uri, totalMs: Long, count: Int): List<Bitmap> {
    return runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            buildList(count) {
                for (i in 0 until count) {
                    val tUs = if (count <= 1) 0L else (totalMs * i / (count - 1)) * 1_000L
                    val raw = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: continue
                    val thumb = Bitmap.createScaledBitmap(raw, 96, 96, true)
                    if (thumb !== raw) raw.recycle()
                    add(thumb)
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(emptyList())
}
