package com.stiksound.studio.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stiksound.studio.R
import com.stiksound.studio.ui.theme.tr
import kotlinx.coroutines.launch

object OnboardingPrefs {
    private const val PREFS = "waudiosticker_onboarding"
    private const val KEY_SEEN = "tutorial_seen_v16"

    fun shouldShow(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SEEN, false)

    fun markSeen(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SEEN, true).apply()
    }
}

private data class TutorialPageSpec(
    val titleEs: String,
    val titleEn: String,
    val bodyEs: String,
    val bodyEn: String,
    val badgeEs: String,
    val badgeEn: String,
    val icon: ImageVector,
    val useAppLogo: Boolean = false
)

@Composable
fun OnboardingTutorialOverlay(
    visible: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pages = remember {
        listOf(
            TutorialPageSpec(
                titleEs = "Bienvenido a WAudioSticker",
                titleEn = "Welcome to WAudioSticker",
                bodyEs = "Creá stickers estáticos, animados y con audio sincronizado para WhatsApp directamente desde tu teléfono.",
                bodyEn = "Create static, animated, and sound-synced WhatsApp stickers directly on your device.",
                badgeEs = "Estudio creativo",
                badgeEn = "Creative studio",
                icon = Icons.Rounded.AutoAwesome,
                useAppLogo = true
            ),
            TutorialPageSpec(
                titleEs = "Editor preciso y rápido",
                titleEn = "Fast, precise editor",
                bodyEs = "Recortá videos en la línea de tiempo con fotogramas, elegí cualquier color o degradado radial, usá Deshacer/Rehacer y cancelá en cualquier momento.",
                bodyEn = "Trim clips on the filmstrip timeline, pick any color or radial gradient, use Undo/Redo, and cancel anytime.",
                badgeEs = "Editor táctil",
                badgeEn = "Touch editor",
                icon = Icons.Rounded.Tune
            ),
            TutorialPageSpec(
                titleEs = "Biblioteca inteligente",
                titleEn = "Smart gallery library",
                bodyEs = "Alterná entre vista compacta, cuadrícula o lista, organizá tus carpetas collage y mantené pulsado un sticker para abrir el menú radial.",
                bodyEn = "Switch between compact, grid, or list view, organize collage folders, and long-press any sticker for the radial menu.",
                badgeEs = "Galería & Carpetas",
                badgeEn = "Gallery & Folders",
                icon = Icons.Rounded.Collections
            ),
            TutorialPageSpec(
                titleEs = "WhatsApp y Bot 24/7",
                titleEn = "WhatsApp & 24/7 Bot",
                bodyEs = "Vinculá tu cuenta en la pestaña WhatsApp para enviar packs a tu chat o activar el Bot público (!s, !sp, !sa) incluso con la app cerrada.",
                bodyEn = "Link your account in the WhatsApp tab to send packs directly or run the public Bot (!s, !sp, !sa) even when the app is closed.",
                badgeEs = "Motor autónomo",
                badgeEn = "On-device engine",
                icon = Icons.Rounded.SmartToy
            )
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)) + scaleIn(initialScale = 0.96f, animationSpec = tween(260)),
        exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.97f, animationSpec = tween(220)),
        modifier = modifier.fillMaxSize()
    ) {
        val pagerState = rememberPagerState(pageCount = { pages.size })
        val scope = rememberCoroutineScope()
        val floatAnim = rememberInfiniteTransition(label = "tut_float")
        val floatY by floatAnim.animateFloat(
            initialValue = -7f,
            targetValue = 7f,
            animationSpec = infiniteRepeatable(
                animation = tween(1900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "tut_float_y"
        )
        val glowScale by floatAnim.animateFloat(
            initialValue = 0.95f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(2100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "tut_glow"
        )

        val bgBrush = Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.colorScheme.background
            )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Botón superior derecho "Skipear" siempre visible
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .clip(CircleShape)
                    .clickable { onFinish() }
            ) {
                Text(
                    text = tr("Skipear", "Skip"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 64.dp, bottom = 26.dp, start = 22.dp, end = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) { pageIdx ->
                    val page = pages[pageIdx]
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Hero visual animado
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(180.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(152.dp)
                                    .graphicsLayer {
                                        scaleX = glowScale
                                        scaleY = glowScale
                                    }
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            Surface(
                                shape = RoundedCornerShape(34.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                shadowElevation = 10.dp,
                                modifier = Modifier
                                    .size(118.dp)
                                    .graphicsLayer { translationY = floatY }
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    if (page.useAppLogo) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                            contentDescription = "WAudioSticker",
                                            modifier = Modifier.size(96.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = page.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(54.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                        ) {
                            Text(
                                text = tr(page.badgeEs, page.badgeEn),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = tr(page.titleEs, page.titleEn),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Spacer(Modifier.height(10.dp))

                        Text(
                            text = tr(page.bodyEs, page.bodyEn),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                }

                // Indicadores tipo pill expansible + botones de navegación
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(pages.size) { idx ->
                            val selected = pagerState.currentPage == idx
                            val w by animateDpAsState(
                                targetValue = if (selected) 26.dp else 8.dp,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "tut_dot_$idx"
                            )
                            Box(
                                modifier = Modifier
                                    .width(w)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                            )
                        }
                    }

                    val isLast = pagerState.currentPage == pages.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (pagerState.currentPage > 0) {
                            OutlinedButton(
                                onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
                                shape = CircleShape,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(tr("Atrás", "Back"))
                            }
                        }
                        Button(
                            onClick = {
                                if (isLast) onFinish()
                                else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            AnimatedContent(
                                targetState = isLast,
                                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                                label = "tut_cta"
                            ) { last ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = if (last) tr("Empezar", "Get started") else tr("Siguiente", "Next"),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        imageVector = if (last) Icons.Rounded.Check else Icons.Rounded.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
