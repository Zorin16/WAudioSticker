package com.stiksound.studio.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class RadialActionSpec(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false
)

/** Calcula posiciones en arco inteligente alrededor del punto de toque sin salirse de la pantalla. */
fun computeRadialButtonCenters(
    anchor: Offset,
    containerSize: IntSize,
    count: Int,
    radiusPx: Float
): List<Offset> {
    if (count <= 0) return emptyList()
    val w = containerSize.width.toFloat().coerceAtLeast(1f)
    val h = containerSize.height.toFloat().coerceAtLeast(1f)
    val margin = (radiusPx * 0.42f).coerceAtLeast(36f)
    val topMargin = (margin * 2.1f).coerceAtMost(h * 0.25f)

    // Orientar el arco hacia el interior más libre cuando estás cerca de cualquier borde o esquina
    val nearEdge = anchor.x < w * 0.34f || anchor.x > w * 0.66f || anchor.y < h * 0.30f || anchor.y > h * 0.78f
    val baseCenterDeg = if (nearEdge) {
        val dx = (w * 0.5f) - anchor.x
        val dy = (h * 0.48f) - anchor.y
        Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
    } else {
        -90f
    }

    val spreadDeg = 138f
    val startDeg = baseCenterDeg - spreadDeg / 2f
    val stepDeg = if (count > 1) spreadDeg / (count - 1) else 0f

    val pts = MutableList(count) { idx ->
        val rad = Math.toRadians((startDeg + stepDeg * idx).toDouble())
        val rx = (anchor.x + cos(rad).toFloat() * radiusPx).coerceIn(margin, (w - margin).coerceAtLeast(margin))
        val ry = (anchor.y + sin(rad).toFloat() * radiusPx).coerceIn(topMargin, (h - margin).coerceAtLeast(topMargin))
        Offset(rx, ry)
    }

    // Solver iterativo de separación mínima garantizada: impide cualquier superposición en bordes/esquinas
    val minDist = radiusPx * 0.68f
    repeat(8) {
        for (i in 0 until count) {
            for (j in i + 1 until count) {
                val dx = pts[j].x - pts[i].x
                val dy = pts[j].y - pts[i].y
                val dist = hypot(dx, dy)
                if (dist < minDist) {
                    val push = (minDist - dist) * 0.54f
                    val nx = if (dist > 0.5f) dx / dist else 0f
                    val ny = if (dist > 0.5f) dy / dist else 1f
                    pts[i] = Offset(
                        (pts[i].x - nx * push).coerceIn(margin, (w - margin).coerceAtLeast(margin)),
                        (pts[i].y - ny * push).coerceIn(topMargin, (h - margin).coerceAtLeast(topMargin))
                    )
                    pts[j] = Offset(
                        (pts[j].x + nx * push).coerceIn(margin, (w - margin).coerceAtLeast(margin)),
                        (pts[j].y + ny * push).coerceIn(topMargin, (h - margin).coerceAtLeast(topMargin))
                    )
                }
            }
        }
    }
    return pts
}

fun findHoveredRadialIndex(
    pointer: Offset,
    centers: List<Offset>,
    hitRadiusPx: Float
): Int {
    var bestIdx = -1
    var bestDist = Float.MAX_VALUE
    centers.forEachIndexed { idx, c ->
        val d = hypot(pointer.x - c.x, pointer.y - c.y)
        if (d <= hitRadiusPx && d < bestDist) {
            bestDist = d
            bestIdx = idx
        }
    }
    return bestIdx
}

@Composable
fun PinterestRadialMenuOverlay(
    visible: Boolean,
    anchor: Offset,
    pointer: Offset,
    containerSize: IntSize,
    actions: List<RadialActionSpec>,
    hoveredIndex: Int,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val radiusPx = with(density) { 96.dp.toPx() }
    val btnSizeDp = 54.dp
    val btnHalfPx = with(density) { (btnSizeDp / 2).toPx() }

    val openProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "radial_open"
    )
    if (openProgress <= 0.01f) return

    val centers = remember(anchor, containerSize, actions.size, radiusPx) {
        computeRadialButtonCenters(anchor, containerSize, actions.size, radiusPx)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Scrim oscuro elegante + anillo bajo el dedo
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(Color.Black.copy(alpha = 0.62f * openProgress))
            drawCircle(
                color = Color.White.copy(alpha = 0.85f * openProgress),
                radius = 18.dp.toPx() * openProgress,
                center = anchor,
                style = Stroke(width = 2.5.dp.toPx())
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.20f * openProgress),
                radius = 16.dp.toPx() * openProgress,
                center = anchor
            )
            // Línea guía sutil hacia el botón activo
            if (hoveredIndex in centers.indices) {
                drawLine(
                    color = Color.White.copy(alpha = 0.32f * openProgress),
                    start = anchor,
                    end = centers[hoveredIndex],
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // Etiqueta grande animada arriba (como "Compartir" / "Guardar" en los videos de Pinterest)
        val activeAction = actions.getOrNull(hoveredIndex)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 28.dp)
        ) {
            AnimatedContent(
                targetState = activeAction?.label,
                transitionSpec = { (fadeIn(tween(120)) + scaleIn(initialScale = 0.9f)) togetherWith fadeOut(tween(100)) },
                label = "radial_label"
            ) { lbl ->
                if (lbl != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.68f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))
                    ) {
                        Text(
                            text = lbl,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Botones circulares en arco con resorte y escala al pasar el dedo
        actions.forEachIndexed { idx, act ->
            val target = centers.getOrElse(idx) { anchor }
            val isHovered = idx == hoveredIndex
            val hoverScale by animateFloatAsState(
                targetValue = if (isHovered) 1.24f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                label = "radial_btn_$idx"
            )
            val curX = anchor.x + (target.x - anchor.x) * openProgress
            val curY = anchor.y + (target.y - anchor.y) * openProgress
            val bgCol = when {
                isHovered && act.destructive -> MaterialTheme.colorScheme.error
                isHovered -> Color.White
                else -> Color(0xFF1C1F26).copy(alpha = 0.90f)
            }
            val fgCol = when {
                isHovered && act.destructive -> Color.White
                isHovered -> Color(0xFF111318)
                else -> Color.White
            }

            Surface(
                shape = CircleShape,
                color = bgCol,
                border = BorderStroke(1.dp, Color.White.copy(alpha = if (isHovered) 0.85f else 0.18f)),
                shadowElevation = if (isHovered) 12.dp else 6.dp,
                modifier = Modifier
                    .offset { IntOffset((curX - btnHalfPx).roundToInt(), (curY - btnHalfPx).roundToInt()) }
                    .size(btnSizeDp)
                    .graphicsLayer {
                        val s = openProgress * hoverScale
                        scaleX = s
                        scaleY = s
                        alpha = openProgress.coerceIn(0f, 1f)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = act.icon,
                        contentDescription = act.label,
                        tint = fgCol,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
