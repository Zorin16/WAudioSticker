package com.stiksound.studio.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalExpressiveEnabled = staticCompositionLocalOf { true }
val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.ES }

@Composable
fun tr(es: String, en: String): String = if (LocalAppLanguage.current == AppLanguage.EN) en else es

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioTipBox(
    tooltip: String,
    content: @Composable () -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(
                shape = androidx.compose.foundation.shape.CircleShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 6.dp,
                shadowElevation = 10.dp
            ) {
                Text(
                    text = tooltip,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        state = rememberTooltipState(),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TipIconButton(
    tooltip: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    StudioTipBox(tooltip = tooltip) {
        IconButton(onClick = onClick, enabled = enabled, content = content)
    }
}

private fun isBrightColor(color: Color): Boolean {
    val luma = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return luma > 0.62f
}

private fun iosLightScheme(accent: Color): ColorScheme {
    val onAccent = if (isBrightColor(accent)) Color(0xFF0B0D12) else Color.White
    val containerAccent = if (isBrightColor(accent)) Color(0xFF171A21) else accent
    return lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent.copy(alpha = if (isBrightColor(accent)) 0.34f else 0.14f),
        onPrimaryContainer = containerAccent,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = accent.copy(alpha = if (isBrightColor(accent)) 0.28f else 0.12f),
        onSecondaryContainer = containerAccent,
        background = Color(0xFFF3F5F8),
        onBackground = Color(0xFF0D0F14),
        surface = Color(0xFFF3F5F8),
        onSurface = Color(0xFF0D0F14),
        surfaceContainerLow = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFE9ECF2),
        surfaceContainerHighest = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFE7EBF2),
        onSurfaceVariant = Color(0xFF5D6475),
        outlineVariant = Color(0xFFD5DCE6)
    )
}

private fun iosDarkScheme(accent: Color): ColorScheme {
    val onAccent = if (isBrightColor(accent)) Color(0xFF0B0D12) else Color.White
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent.copy(alpha = 0.20f),
        onPrimaryContainer = if (isBrightColor(accent)) accent else Color.White,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = accent.copy(alpha = 0.16f),
        onSecondaryContainer = if (isBrightColor(accent)) accent else Color.White,
        background = Color(0xFF0B0C10),
        onBackground = Color(0xFFF5F7FA),
        surface = Color(0xFF0B0C10),
        onSurface = Color(0xFFF5F7FA),
        surfaceContainerLow = Color(0xFF14161D),
        surfaceContainer = Color(0xFF171A22),
        surfaceContainerHigh = Color(0xFF202430),
        surfaceContainerHighest = Color(0xFF262B38),
        surfaceVariant = Color(0xFF1E222D),
        onSurfaceVariant = Color(0xFF949CAE),
        outlineVariant = Color(0xFF2B3040)
    )
}

private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF121214),
    surfaceContainer = Color(0xFF161618),
    surfaceContainerHigh = Color(0xFF1E1E22),
    surfaceContainerHighest = Color(0xFF242428),
    surfaceVariant = Color(0xFF1C1C1E),
    outlineVariant = Color(0xFF2C2C2E)
)

private val StandardShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(38.dp)
)

private val IosTypography = Typography(
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
)

@Composable
fun StikSoundTheme(
    settings: ThemeSettings,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val useDynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val accentColor = Color(settings.accent.colorHex)

    val effectiveDark = when (settings.mode) {
        AppThemeMode.SYSTEM -> sysDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
    }

    val baseScheme = if (useDynamic) {
        if (effectiveDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (effectiveDark) iosDarkScheme(accentColor) else iosLightScheme(accentColor)
    }

    val finalScheme = if (settings.mode == AppThemeMode.AMOLED) baseScheme.toAmoled() else baseScheme

    CompositionLocalProvider(
        LocalExpressiveEnabled provides settings.material3Expressive,
        LocalAppLanguage provides settings.language
    ) {
        MaterialTheme(
            colorScheme = finalScheme,
            shapes = if (settings.material3Expressive) ExpressiveShapes else StandardShapes,
            typography = IosTypography,
            content = content
        )
    }
}
