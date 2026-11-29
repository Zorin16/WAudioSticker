package com.stiksound.studio.ui.screens

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stiksound.studio.engine.GradientDirection
import com.stiksound.studio.engine.GradientStop
import com.stiksound.studio.ui.theme.tr
import org.json.JSONArray
import org.json.JSONObject

data class SavedGradientPreset(
    val stops: List<GradientStop>,
    val direction: GradientDirection
)

object ColorStudioPrefs {
    private const val PREFS = "waudiosticker_color_studio"
    private const val KEY_RECENTS = "recent_colors"
    private const val KEY_FAVS = "fav_colors"
    private const val KEY_GRAD_FAVS = "fav_gradients"

    val defaultPalette = listOf(
        AndroidColor.parseColor("#FFFFFF"),
        AndroidColor.parseColor("#0F172A"),
        AndroidColor.parseColor("#EF4444"),
        AndroidColor.parseColor("#F97316"),
        AndroidColor.parseColor("#F59E0B"),
        AndroidColor.parseColor("#EAB308"),
        AndroidColor.parseColor("#22C55E"),
        AndroidColor.parseColor("#10B981"),
        AndroidColor.parseColor("#06B6D4"),
        AndroidColor.parseColor("#3B82F6"),
        AndroidColor.parseColor("#6366F1"),
        AndroidColor.parseColor("#8B5CF6"),
        AndroidColor.parseColor("#EC4899"),
        AndroidColor.parseColor("#F43F5E"),
        AndroidColor.parseColor("#A855F7"),
        AndroidColor.parseColor("#14B8A6")
    )

    val defaultGradients = listOf(
        SavedGradientPreset(listOf(GradientStop(AndroidColor.parseColor("#6366F1"), 0f), GradientStop(AndroidColor.parseColor("#EC4899"), 1f)), GradientDirection.DIAGONAL_TL_BR),
        SavedGradientPreset(listOf(GradientStop(AndroidColor.parseColor("#0EA5E9"), 0f), GradientStop(AndroidColor.parseColor("#22C55E"), 1f)), GradientDirection.DIAGONAL_TL_BR),
        SavedGradientPreset(listOf(GradientStop(AndroidColor.parseColor("#F97316"), 0f), GradientStop(AndroidColor.parseColor("#EF4444"), 0.5f), GradientStop(AndroidColor.parseColor("#8B5CF6"), 1f)), GradientDirection.HORIZONTAL),
        SavedGradientPreset(listOf(GradientStop(AndroidColor.parseColor("#111827"), 0f), GradientStop(AndroidColor.parseColor("#312E81"), 1f)), GradientDirection.RADIAL),
        SavedGradientPreset(listOf(GradientStop(AndroidColor.parseColor("#FDE047"), 0f), GradientStop(AndroidColor.parseColor("#FB7185"), 1f)), GradientDirection.VERTICAL)
    )

    fun loadRecents(ctx: Context): List<Int> = loadIntList(ctx, KEY_RECENTS)
    fun loadFavorites(ctx: Context): List<Int> = loadIntList(ctx, KEY_FAVS)

    fun pushRecent(ctx: Context, color: Int): List<Int> {
        val next = (listOf(color) + loadRecents(ctx).filter { it != color }).take(12)
        saveIntList(ctx, KEY_RECENTS, next)
        return next
    }

    fun toggleFavorite(ctx: Context, color: Int): List<Int> {
        val cur = loadFavorites(ctx)
        val next = if (color in cur) cur.filter { it != color } else (listOf(color) + cur).take(24)
        saveIntList(ctx, KEY_FAVS, next)
        return next
    }

    fun loadFavoriteGradients(ctx: Context): List<SavedGradientPreset> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_GRAD_FAVS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val dir = runCatching { GradientDirection.valueOf(obj.optString("dir")) }.getOrDefault(GradientDirection.DIAGONAL_TL_BR)
                    val sArr = obj.getJSONArray("stops")
                    val stops = buildList {
                        for (j in 0 until sArr.length()) {
                            val so = sArr.getJSONObject(j)
                            add(GradientStop(so.getInt("c"), so.getDouble("p").toFloat()))
                        }
                    }
                    if (stops.size >= 2) add(SavedGradientPreset(stops, dir))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveFavoriteGradient(ctx: Context, preset: SavedGradientPreset): List<SavedGradientPreset> {
        val cur = loadFavoriteGradients(ctx)
        val next = (listOf(preset) + cur).take(16)
        val arr = JSONArray()
        next.forEach { p ->
            val sArr = JSONArray()
            p.stops.forEach { st -> sArr.put(JSONObject().put("c", st.color).put("p", st.position.toDouble())) }
            arr.put(JSONObject().put("dir", p.direction.name).put("stops", sArr))
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_GRAD_FAVS, arr.toString()).apply()
        return next
    }

    private fun loadIntList(ctx: Context, key: String): List<Int> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getInt(it) }
        }.getOrDefault(emptyList())
    }

    private fun saveIntList(ctx: Context, key: String, list: List<Int>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, arr.toString()).apply()
    }
}

fun buildComposeGradientBrush(stops: List<GradientStop>, direction: GradientDirection): Brush {
    val sorted = stops.sortedBy { it.position }
    val safe = if (sorted.size < 2) {
        val c = sorted.firstOrNull()?.color ?: AndroidColor.parseColor("#6366F1")
        listOf(GradientStop(c, 0f), GradientStop(c, 1f))
    } else sorted
    val pairs = safe.map { it.position.coerceIn(0f, 1f) to Color(it.color) }.toTypedArray()
    return when (direction) {
        GradientDirection.HORIZONTAL -> Brush.horizontalGradient(colorStops = pairs)
        GradientDirection.VERTICAL -> Brush.verticalGradient(colorStops = pairs)
        GradientDirection.DIAGONAL_TL_BR -> Brush.linearGradient(colorStops = pairs, start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY))
        GradientDirection.DIAGONAL_BL_TR -> Brush.linearGradient(colorStops = pairs, start = Offset(0f, Float.POSITIVE_INFINITY), end = Offset(Float.POSITIVE_INFINITY, 0f))
        GradientDirection.RADIAL -> Brush.radialGradient(colorStops = pairs)
    }
}

@Composable
fun ColorStudioPickerDialog(
    title: String,
    initialColor: Int,
    initialAlpha: Float = 1f,
    showAlpha: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (color: Int, alpha: Float) -> Unit
) {
    val context = LocalContext.current
    val opaqueInit = if (AndroidColor.alpha(initialColor) == 0) AndroidColor.parseColor("#6366F1") else (initialColor or 0xFF000000.toInt())
    val initHsv = remember(opaqueInit) { FloatArray(3).also { AndroidColor.colorToHSV(opaqueInit, it) } }

    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2]) }
    var alpha by remember { mutableFloatStateOf(initialAlpha.coerceIn(0.1f, 1f)) }

    val currentColor = remember(hue, sat, value) { AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)) }
    val r = AndroidColor.red(currentColor)
    val g = AndroidColor.green(currentColor)
    val b = AndroidColor.blue(currentColor)

    var hexText by remember { mutableStateOf("#%06X".format(0xFFFFFF and currentColor)) }
    var recents by remember { mutableStateOf(ColorStudioPrefs.loadRecents(context)) }
    var favorites by remember { mutableStateOf(ColorStudioPrefs.loadFavorites(context)) }
    val isFav = currentColor in favorites

    fun applyFromRgb(nr: Int, ng: Int, nb: Int) {
        val c = AndroidColor.rgb(nr.coerceIn(0, 255), ng.coerceIn(0, 255), nb.coerceIn(0, 255))
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(c, hsv)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]
        hexText = "#%06X".format(0xFFFFFF and c)
    }

    fun applyFromColor(c: Int) {
        val op = c or 0xFF000000.toInt()
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(op, hsv)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]
        hexText = "#%06X".format(0xFFFFFF and op)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                IconButton(
                    onClick = { favorites = ColorStudioPrefs.toggleFavorite(context, currentColor) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = tr("Favorito", "Favorite"),
                        tint = if (isFav) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Vista previa comparativa
                Row(
                    modifier = Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(opaqueInit)))
                    Box(modifier = Modifier.weight(1.6f).fillMaxHeight().background(Color(currentColor).copy(alpha = alpha)))
                }

                // Panel 2D Saturación x Luminosidad
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                sat = (offset.x / size.width).coerceIn(0f, 1f)
                                value = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                val c = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
                                hexText = "#%06X".format(0xFFFFFF and c)
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                sat = (change.position.x / size.width).coerceIn(0f, 1f)
                                value = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                val c = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
                                hexText = "#%06X".format(0xFFFFFF and c)
                            }
                        }
                ) {
                    val pureHue = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHue)))
                        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        val cx = sat * size.width
                        val cy = (1f - value) * size.height
                        drawCircle(Color.Black.copy(alpha = 0.45f), radius = 10.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(Color.White, radius = 8.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(Color(currentColor), radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                    }
                }

                // Barra de Tonalidad (Hue 0..360)
                val hueColors = remember {
                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(hueColors))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                hue = ((offset.x / size.width).coerceIn(0f, 1f)) * 360f
                                val c = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
                                hexText = "#%06X".format(0xFFFFFF and c)
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                hue = ((change.position.x / size.width).coerceIn(0f, 1f)) * 360f
                                val c = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
                                hexText = "#%06X".format(0xFFFFFF and c)
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val x = (hue / 360f).coerceIn(0f, 1f) * size.width
                        drawCircle(Color.White, radius = 10.dp.toPx(), center = Offset(x, size.height / 2f))
                        drawCircle(Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f))), radius = 7.dp.toPx(), center = Offset(x, size.height / 2f))
                    }
                }

                if (showAlpha) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Opacidad", "Opacity"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(62.dp))
                        Slider(value = alpha, onValueChange = { alpha = it }, valueRange = 0.1f..1f, modifier = Modifier.weight(1f).height(24.dp))
                        Text("${(alpha * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(34.dp))
                    }
                }

                // Campo HEX + resumen RGB
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = { raw ->
                            val clean = raw.uppercase().take(7)
                            hexText = clean
                            if (clean.matches(Regex("^#[0-9A-F]{6}$"))) {
                                runCatching { applyFromColor(AndroidColor.parseColor(clean)) }
                            }
                        },
                        label = { Text("HEX") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            "RGB($r, $g, $b)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                        )
                    }
                }

                // Sliders RGB finos
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("R", style = MaterialTheme.typography.labelSmall, color = Color(0xFFEF4444), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                        Slider(value = r.toFloat(), onValueChange = { applyFromRgb(it.toInt(), g, b) }, valueRange = 0f..255f, modifier = Modifier.weight(1f).height(22.dp))
                        Text("$r", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(28.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("G", style = MaterialTheme.typography.labelSmall, color = Color(0xFF22C55E), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                        Slider(value = g.toFloat(), onValueChange = { applyFromRgb(r, it.toInt(), b) }, valueRange = 0f..255f, modifier = Modifier.weight(1f).height(22.dp))
                        Text("$g", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(28.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("B", style = MaterialTheme.typography.labelSmall, color = Color(0xFF3B82F6), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                        Slider(value = b.toFloat(), onValueChange = { applyFromRgb(r, g, it.toInt()) }, valueRange = 0f..255f, modifier = Modifier.weight(1f).height(22.dp))
                        Text("$b", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(28.dp))
                    }
                }

                // Paleta predefinida
                Text(tr("Paleta", "Palette"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ColorStudioPrefs.defaultPalette) { sw ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(sw))
                                .border(if (sw == currentColor) 2.5.dp else 1.dp, if (sw == currentColor) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f), CircleShape)
                                .clickable { applyFromColor(sw) }
                        )
                    }
                }

                if (favorites.isNotEmpty()) {
                    Text(tr("Favoritos", "Favorites"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(favorites) { sw ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(sw))
                                    .border(if (sw == currentColor) 2.5.dp else 1.dp, if (sw == currentColor) MaterialTheme.colorScheme.primary else Color(0xFFF59E0B), CircleShape)
                                    .clickable { applyFromColor(sw) }
                            )
                        }
                    }
                }

                if (recents.isNotEmpty()) {
                    Text(tr("Recientes", "Recent"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recents) { sw ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(sw))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    .clickable { applyFromColor(sw) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                recents = ColorStudioPrefs.pushRecent(context, currentColor)
                onConfirm(currentColor, alpha)
            }) { Text(tr("Aplicar", "Apply")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancelar", "Cancel")) }
        }
    )
}

@Composable
fun GradientStudioPickerDialog(
    initialStops: List<GradientStop>,
    initialDirection: GradientDirection,
    onDismiss: () -> Unit,
    onConfirm: (stops: List<GradientStop>, direction: GradientDirection) -> Unit
) {
    val context = LocalContext.current
    var stops by remember {
        mutableStateOf(
            if (initialStops.size >= 2) initialStops.sortedBy { it.position }
            else listOf(GradientStop(AndroidColor.parseColor("#6366F1"), 0f), GradientStop(AndroidColor.parseColor("#EC4899"), 1f))
        )
    }
    var direction by remember { mutableStateOf(initialDirection) }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var editingStopColorIdx by remember { mutableStateOf<Int?>(null) }
    var savedGrads by remember { mutableStateOf(ColorStudioPrefs.loadFavoriteGradients(context)) }

    val safeIdx = selectedIdx.coerceIn(0, (stops.size - 1).coerceAtLeast(0))
    val activeStop = stops[safeIdx]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("Editor de degradado", "Gradient studio"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                IconButton(
                    onClick = { savedGrads = ColorStudioPrefs.saveFavoriteGradient(context, SavedGradientPreset(stops.sortedBy { it.position }, direction)) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = tr("Guardar favorito", "Save favorite"), tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Vista previa en vivo del degradado
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(86.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(buildComposeGradientBrush(stops, direction))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                )

                // Dirección (lineales + radial)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GradientDirection.entries) { dir ->
                        FilterChip(
                            selected = direction == dir,
                            onClick = { direction = dir },
                            label = { Text(tr(dir.labelEs, dir.labelEn), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                // Puntos de color (stops)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Puntos (${stops.size}/5)", "Stops (${stops.size}/5)"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = {
                                if (stops.size < 5) {
                                    val midPos = 0.5f
                                    val newColor = AndroidColor.parseColor("#22C55E")
                                    stops = (stops + GradientStop(newColor, midPos)).sortedBy { it.position }
                                    selectedIdx = stops.indexOfFirst { it.position == midPos && it.color == newColor }.coerceAtLeast(0)
                                }
                            },
                            enabled = stops.size < 5,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(tr("Punto", "Stop"), style = MaterialTheme.typography.labelSmall)
                        }
                        if (stops.size > 2) {
                            IconButton(
                                onClick = {
                                    stops = stops.filterIndexed { i, _ -> i != safeIdx }
                                    selectedIdx = (safeIdx - 1).coerceAtLeast(0)
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    itemsIndexed(stops) { idx, st ->
                        val sel = idx == safeIdx
                        Surface(
                            shape = CircleShape,
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clip(CircleShape).clickable { selectedIdx = idx }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(Color(st.color)).border(1.dp, Color.White, CircleShape))
                                Text("${(st.position * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // Controles del punto activo: posición + abrir selector de color completo
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${tr("Posición punto", "Stop position")} #${safeIdx + 1}: ${(activeStop.position * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            FilledTonalButton(
                                onClick = { editingStopColorIdx = safeIdx },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(activeStop.color)))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Cambiar color", "Pick color"), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Slider(
                            value = activeStop.position,
                            onValueChange = { p ->
                                stops = stops.mapIndexed { i, st -> if (i == safeIdx) st.copy(position = p) else st }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.height(24.dp)
                        )
                    }
                }

                // Presets y favoritos
                Text(tr("Degradados predefinidos y favoritos", "Presets & favorites"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(savedGrads + ColorStudioPrefs.defaultGradients) { preset ->
                        Box(
                            modifier = Modifier
                                .size(width = 48.dp, height = 30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(buildComposeGradientBrush(preset.stops, preset.direction))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                .clickable {
                                    stops = preset.stops
                                    direction = preset.direction
                                    selectedIdx = 0
                                }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(stops.sortedBy { it.position }, direction) }) {
                Text(tr("Aplicar", "Apply"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancelar", "Cancel")) }
        }
    )

    val editIdx = editingStopColorIdx
    if (editIdx != null && editIdx in stops.indices) {
        ColorStudioPickerDialog(
            title = tr("Color del punto #${editIdx + 1}", "Stop #${editIdx + 1} color"),
            initialColor = stops[editIdx].color,
            onDismiss = { editingStopColorIdx = null },
            onConfirm = { c, _ ->
                stops = stops.mapIndexed { i, st -> if (i == editIdx) st.copy(color = c) else st }
                editingStopColorIdx = null
            }
        )
    }
}
