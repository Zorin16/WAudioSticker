package com.stiksound.studio.engine

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class MediaKind(val labelEs: String, val labelEn: String) {
    IMAGE("Imagen", "Image"),
    GIF("GIF", "GIF"),
    VIDEO("Video", "Video")
}

enum class VideoAudioMode(val labelEs: String, val labelEn: String) {
    ORIGINAL("Audio del video", "Video audio"),
    REPLACE("Otro audio", "Other audio"),
    MUTE("Sin audio", "Muted")
}

data class LoadedMedia(
    val uri: Uri,
    val kind: MediaKind,
    val previewBitmap: Bitmap,
    val durationMs: Long = 0L
)

enum class CropMode(val labelEs: String, val labelEn: String) {
    SQUARE("1:1", "1:1"),
    CIRCLE("Circular", "Circle"),
    FREE("Libre", "Free")
}

enum class GridLayoutMode(val labelEs: String, val labelEn: String, val cols: Int, val rows: Int) {
    GRID_2X2("2×2 (4)", "2×2 (4)", 2, 2),
    GRID_2X1("2×1 Horiz", "2×1 Wide", 2, 1),
    GRID_1X2("1×2 Vert", "1×2 Tall", 1, 2)
}

enum class GridAudioMode(val labelEs: String, val labelEn: String) {
    FIRST_ONLY("Solo #1", "#1 Only"),
    ALL_TILES("En todos", "All tiles"),
    MUTE("Sin audio", "Muted")
}

data class GridTileAdjust(
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
)

enum class OutlineStyle(val labelEs: String, val labelEn: String) {
    NONE("Sin borde", "None"),
    WHITE("Blanco", "White"),
    BLACK("Negro", "Black"),
    COLOR("Color", "Color")
}

enum class FilterPreset(val labelEs: String, val labelEn: String) {
    NORMAL("Original", "Original"),
    BW("B&N", "B&W"),
    SEPIA("Sepia", "Sepia"),
    PIXEL("Pixel", "Pixel"),
    INVERT("Invertir", "Invert"),
    MEME("Meme", "Meme")
}

data class GradientStop(val color: Int, val position: Float)

enum class GradientDirection(val labelEs: String, val labelEn: String, val angleDeg: Float, val isRadial: Boolean = false) {
    HORIZONTAL("Horizontal", "Horizontal", 0f, false),
    VERTICAL("Vertical", "Vertical", 90f, false),
    DIAGONAL_TL_BR("Diagonal ↘", "Diagonal ↘", 45f, false),
    DIAGONAL_BL_TR("Diagonal ↗", "Diagonal ↗", 315f, false),
    RADIAL("Radial", "Radial", 0f, true)
}

enum class BackgroundFill(val labelEs: String, val labelEn: String) {
    TRANSPARENT("Transparente", "Transparent"),
    SOLID("Color", "Solid"),
    GRADIENT("Degradado", "Gradient")
}

enum class StickerFont(val label: String) {
    SANS_BOLD("Modern"),
    SERIF("Serif"),
    MONO("Mono"),
    CONDENSED("Impact"),
    CURSIVE("Script");

    fun toTypeface(): Typeface = when (this) {
        SANS_BOLD -> Typeface.create("sans-serif", Typeface.BOLD)
        SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        CURSIVE -> Typeface.create("cursive", Typeface.BOLD)
    }
}

data class StickerEditConfig(
    val cropMode: CropMode = CropMode.SQUARE,
    val cornerRadiusFraction: Float = 0f,
    val grid2x2: Boolean = false,
    val gridLayout: GridLayoutMode = GridLayoutMode.GRID_2X2,
    val gridFitInside: Boolean = false,
    val gridGapFraction: Float = 0.04f,
    val gridAudioMode: GridAudioMode = GridAudioMode.FIRST_ONLY,
    val gridShowBorder: Boolean = false,
    val gridBoxScale: Float = 1.0f,
    val gridBoxX: Float = 0f,
    val gridBoxY: Float = 0f,
    val gridSelectedTile: Int = -1,
    val tileAdjusts: List<GridTileAdjust> = List(9) { GridTileAdjust() },
    val zoom: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val rotationDeg: Float = 0f,
    val backgroundFill: BackgroundFill = BackgroundFill.TRANSPARENT,
    val backgroundColor: Int = Color.TRANSPARENT,
    val gradientEndColor: Int = Color.parseColor("#006A52"),
    val gradientStops: List<GradientStop> = listOf(
        GradientStop(Color.parseColor("#6366F1"), 0f),
        GradientStop(Color.parseColor("#EC4899"), 1f)
    ),
    val gradientDirection: GradientDirection = GradientDirection.DIAGONAL_TL_BR,
    val outlineStyle: OutlineStyle = OutlineStyle.NONE,
    val outlineColor: Int = Color.parseColor("#007AFF"),
    val outlineHue: Float = 211f,
    val outlineAlpha: Float = 1f,
    val outlineWidthPx: Float = 10f,
    val filter: FilterPreset = FilterPreset.NORMAL,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val overlayText: String = "",
    val textXFraction: Float = 0f,
    val textYFraction: Float = 0.36f,
    val textColor: Int = Color.WHITE,
    val textSizeSp: Float = 40f,
    val textFont: StickerFont = StickerFont.SANS_BOLD,
    val customFontPath: String? = null,
    val textStroke: Boolean = true,
    val textBgPill: Boolean = false,
    val curvedText: Boolean = false
)

object StickerImageProcessor {
    const val STICKER_SIZE = 512

    fun buildGradientShader(cfg: StickerEditConfig, width: Float, height: Float): Shader {
        val sorted = cfg.gradientStops
            .sortedBy { it.position }
            .ifEmpty {
                listOf(
                    GradientStop(cfg.backgroundColor, 0f),
                    GradientStop(cfg.gradientEndColor, 1f)
                )
            }
        val safeStops = if (sorted.size == 1) listOf(sorted[0], sorted[0].copy(position = 1f)) else sorted
        val colors = safeStops.map { it.color }.toIntArray()
        val positions = safeStops.map { it.position.coerceIn(0f, 1f) }.toFloatArray()
        return if (cfg.gradientDirection.isRadial) {
            android.graphics.RadialGradient(
                width / 2f,
                height / 2f,
                maxOf(width, height) * 0.62f,
                colors,
                positions,
                Shader.TileMode.CLAMP
            )
        } else {
            val rad = Math.toRadians(cfg.gradientDirection.angleDeg.toDouble())
            val dx = kotlin.math.cos(rad).toFloat()
            val dy = kotlin.math.sin(rad).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val half = maxOf(width, height) / 2f
            android.graphics.LinearGradient(
                cx - dx * half, cy - dy * half,
                cx + dx * half, cy + dy * half,
                colors,
                positions,
                Shader.TileMode.CLAMP
            )
        }
    }

    suspend fun loadMediaFromUri(context: Context, uri: Uri): LoadedMedia? = withContext(Dispatchers.IO) {
        val uriStr = uri.toString().lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val isGif = mime.contains("gif") || uriStr.endsWith(".gif")
        val isVideo = mime.startsWith("video/") || uriStr.endsWith(".mp4") || uriStr.endsWith(".webm") || uriStr.endsWith(".mov")
        when {
            isVideo -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                        ?: return@withContext null
                    LoadedMedia(uri = uri, kind = MediaKind.VIDEO, previewBitmap = scaleDown(frame, 1024), durationMs = duration)
                } finally {
                    runCatching { retriever.release() }
                }
            }
            isGif -> {
                val gifBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
                val raw = BitmapFactory.decodeByteArray(gifBytes, 0, gifBytes.size) ?: return@withContext null
                @Suppress("DEPRECATION")
                val movieDur = runCatching {
                    val mv = android.graphics.Movie.decodeByteArray(gifBytes, 0, gifBytes.size)
                    mv?.duration()?.toLong() ?: 0L
                }.getOrDefault(0L)
                val realDur = if (movieDur in 300L..10000L) movieDur else 3000L
                LoadedMedia(uri = uri, kind = MediaKind.GIF, previewBitmap = scaleDown(raw, 1024), durationMs = realDur)
            }
            else -> {
                val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@withContext null
                LoadedMedia(uri = uri, kind = MediaKind.IMAGE, previewBitmap = scaleDown(raw, 1024))
            }
        }
    }

    private fun scaleDown(raw: Bitmap, maxDim: Int): Bitmap {
        val scale = min(1f, maxDim.toFloat() / max(raw.width, raw.height).toFloat())
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
        } else raw
    }

    fun buildColorMatrix(cfg: StickerEditConfig): ColorMatrix {
        val cm = ColorMatrix()
        when (cfg.filter) {
            FilterPreset.BW -> cm.setSaturation(0f)
            FilterPreset.SEPIA -> cm.set(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            FilterPreset.INVERT -> cm.set(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            FilterPreset.MEME -> {
                cm.setSaturation(1.75f)
                cm.postConcat(ColorMatrix(floatArrayOf(
                    1.45f, 0f, 0f, 0f, -35f,
                    0f, 1.45f, 0f, 0f, -35f,
                    0f, 0f, 1.45f, 0f, -35f,
                    0f, 0f, 0f, 1f, 0f
                )))
            }
            else -> cm.setSaturation(cfg.saturation)
        }
        val k = cfg.contrast
        val t = (-0.5f * k + 0.5f) * 255f + cfg.brightness
        cm.postConcat(ColorMatrix(floatArrayOf(
            k, 0f, 0f, 0f, t,
            0f, k, 0f, 0f, t,
            0f, 0f, k, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )))
        return cm
    }

    suspend fun renderFinalSticker(source: Bitmap, cfg: StickerEditConfig): Bitmap = withContext(Dispatchers.Default) {
        val out = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        when (cfg.backgroundFill) {
            BackgroundFill.TRANSPARENT -> canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            BackgroundFill.SOLID -> canvas.drawColor(cfg.backgroundColor)
            BackgroundFill.GRADIENT -> {
                val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = buildGradientShader(cfg, STICKER_SIZE.toFloat(), STICKER_SIZE.toFloat())
                }
                canvas.drawRect(0f, 0f, STICKER_SIZE.toFloat(), STICKER_SIZE.toFloat(), gp)
            }
        }

        var working = source
        if (cfg.filter == FilterPreset.PIXEL) {
            val tiny = Bitmap.createScaledBitmap(working, 48, 48, false)
            working = Bitmap.createScaledBitmap(tiny, STICKER_SIZE, STICKER_SIZE, false)
            runCatching { tiny.recycle() }
        }

        val pad = if (cfg.outlineStyle != OutlineStyle.NONE) cfg.outlineWidthPx + 8f else 0f
        val innerSize = STICKER_SIZE - pad * 2f
        val cornerPx = (innerSize * 0.5f * cfg.cornerRadiusFraction).coerceIn(0f, innerSize * 0.5f)

        val clipPath = Path().apply {
            when (cfg.cropMode) {
                CropMode.CIRCLE -> addCircle(STICKER_SIZE / 2f, STICKER_SIZE / 2f, innerSize / 2f, Path.Direction.CW)
                CropMode.SQUARE, CropMode.FREE -> addRoundRect(RectF(pad, pad, STICKER_SIZE - pad, STICKER_SIZE - pad), cornerPx, cornerPx, Path.Direction.CW)
            }
        }

        if (cfg.outlineStyle != OutlineStyle.NONE) {
            val baseCol = when (cfg.outlineStyle) {
                OutlineStyle.WHITE -> Color.WHITE
                OutlineStyle.BLACK -> Color.BLACK
                else -> cfg.outlineColor
            }
            val finalAlpha = (cfg.outlineAlpha * 255f).toInt().coerceIn(25, 255)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = cfg.outlineWidthPx * 2f
                strokeJoin = Paint.Join.ROUND
                color = Color.argb(finalAlpha, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
            }
            canvas.drawPath(clipPath, sp)
        }

        canvas.save()
        canvas.clipPath(clipPath)
        val scaleBase = if (cfg.cropMode == CropMode.FREE) {
            min(STICKER_SIZE.toFloat() / working.width, STICKER_SIZE.toFloat() / working.height) * cfg.zoom
        } else {
            max(STICKER_SIZE.toFloat() / working.width, STICKER_SIZE.toFloat() / working.height) * cfg.zoom
        }
        val matrix = Matrix().apply {
            postTranslate(-working.width / 2f, -working.height / 2f)
            postScale(scaleBase, scaleBase)
            postRotate(cfg.rotationDeg)
            postTranslate(
                STICKER_SIZE / 2f + cfg.offsetXFraction * STICKER_SIZE,
                STICKER_SIZE / 2f + cfg.offsetYFraction * STICKER_SIZE
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(cfg))
        }
        canvas.drawBitmap(working, matrix, paint)
        canvas.restore()

        if (cfg.overlayText.isNotBlank()) {
            val labelText = cfg.overlayText.uppercase()
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cfg.textColor
                textSize = cfg.textSizeSp * 1.3f
                typeface = cfg.customFontPath?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: cfg.textFont.toTypeface()
                textAlign = Paint.Align.CENTER
                setShadowLayer(6f, 2f, 2f, Color.argb(190, 0, 0, 0))
            }
            val stroke = Paint(fill).apply {
                style = Paint.Style.STROKE
                strokeWidth = 9f
                color = Color.BLACK
            }
            val tx = STICKER_SIZE / 2f + cfg.textXFraction * STICKER_SIZE
            val ty = STICKER_SIZE / 2f + cfg.textYFraction * STICKER_SIZE
            if (cfg.curvedText) {
                val arc = Path().apply { addArc(RectF(48f, 48f, STICKER_SIZE - 48f, STICKER_SIZE - 48f), 200f, 140f) }
                if (cfg.textStroke) canvas.drawTextOnPath(labelText, arc, 0f, 0f, stroke)
                canvas.drawTextOnPath(labelText, arc, 0f, 0f, fill)
            } else {
                if (cfg.textBgPill) {
                    val tw = fill.measureText(labelText)
                    val fm = fill.fontMetrics
                    val rect = RectF(tx - tw / 2f - 22f, ty + fm.top - 10f, tx + tw / 2f + 22f, ty + fm.bottom + 10f)
                    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(175, 0, 0, 0) }
                    canvas.drawRoundRect(rect, 24f, 24f, pillPaint)
                }
                if (cfg.textStroke) canvas.drawText(labelText, tx, ty, stroke)
                canvas.drawText(labelText, tx, ty, fill)
            }
        }
        if (working !== source) runCatching { working.recycle() }
        out
    }

    /**
     * Renderiza el mosaico Grid Studio (2x2, 2x1 panorámico o 1x2 vertical) con soporte de:
     * - Encuadre Llenar (Cover) o Encajar (Fit) para videos horizontales sin recortar
     * - Ajuste individual de región (zoom + pan X/Y) por cada cuadrante (#1..#4)
     * - Compensación de separación (gap), esquinas y borde por sticker
     */
    suspend fun renderGrid2x2Tiles(source: Bitmap, cfg: StickerEditConfig): List<Bitmap> = withContext(Dispatchers.Default) {
        val cols = cfg.gridLayout.cols
        val rows = cfg.gridLayout.rows
        val totalW = STICKER_SIZE * cols
        val totalH = STICKER_SIZE * rows
        val fullBmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val fullCanvas = Canvas(fullBmp)

        when (cfg.backgroundFill) {
            BackgroundFill.TRANSPARENT -> fullCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            BackgroundFill.SOLID -> fullCanvas.drawColor(cfg.backgroundColor)
            BackgroundFill.GRADIENT -> {
                val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = buildGradientShader(cfg, totalW.toFloat(), totalH.toFloat())
                }
                fullCanvas.drawRect(0f, 0f, totalW.toFloat(), totalH.toFloat(), gp)
            }
        }

        val scaleBase = if (cfg.gridFitInside) {
            min(totalW.toFloat() / source.width, totalH.toFloat() / source.height)
        } else {
            max(totalW.toFloat() / source.width, totalH.toFloat() / source.height)
        }
        val finalScale = scaleBase * cfg.zoom.coerceIn(0.4f, 4.0f)
        val matrix = Matrix().apply {
            postTranslate(-source.width / 2f, -source.height / 2f)
            postScale(finalScale, finalScale)
            postRotate(cfg.rotationDeg)
            postTranslate(
                totalW / 2f + cfg.offsetXFraction * totalW,
                totalH / 2f + cfg.offsetYFraction * totalH
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(cfg))
        }
        fullCanvas.drawBitmap(source, matrix, paint)

        if (cfg.overlayText.isNotBlank()) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cfg.textColor
                textSize = cfg.textSizeSp * 4.2f
                textAlign = Paint.Align.CENTER
                typeface = cfg.customFontPath?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: cfg.textFont.toTypeface()
            }
            val tx = totalW / 2f + cfg.textXFraction * totalW
            val ty = totalH / 2f + cfg.textYFraction * totalH
            if (cfg.textStroke) {
                val sp = Paint(textPaint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 10f
                    color = Color.BLACK
                }
                fullCanvas.drawText(cfg.overlayText, tx, ty, sp)
            }
            fullCanvas.drawText(cfg.overlayText, tx, ty, textPaint)
        }

        // Ventana de recorte móvil/redimensionable de la grilla sobre el lienzo completo
        val boxScale = cfg.gridBoxScale.coerceIn(0.45f, 1.0f)
        val winW = (totalW * boxScale).toInt().coerceAtLeast(256)
        val winH = (totalH * boxScale).toInt().coerceAtLeast(256)
        val maxShiftX = (totalW - winW) / 2f
        val maxShiftY = (totalH - winH) / 2f
        val winLeft = ((totalW - winW) / 2f + cfg.gridBoxX.coerceIn(-1f, 1f) * maxShiftX).toInt().coerceIn(0, (totalW - winW).coerceAtLeast(0))
        val winTop = ((totalH - winH) / 2f + cfg.gridBoxY.coerceIn(-1f, 1f) * maxShiftY).toInt().coerceIn(0, (totalH - winH).coerceAtLeast(0))

        val gapX = if (cols > 1) (winW * cfg.gridGapFraction.coerceIn(0f, 0.14f)).toInt() else 0
        val gapY = if (rows > 1) (winH * cfg.gridGapFraction.coerceIn(0f, 0.14f)).toInt() else 0
        val cellW = ((winW - gapX * (cols - 1)) / cols).coerceAtLeast(64)
        val cellH = ((winH - gapY * (rows - 1)) / rows).coerceAtLeast(64)
        val cornerPx = STICKER_SIZE * cfg.cornerRadiusFraction.coerceIn(0f, 0.35f)

        val tiles = mutableListOf<Bitmap>()
        var idx = 0
        for (r in 0 until rows) {
            for (cIdx in 0 until cols) {
                val adj = cfg.tileAdjusts.getOrElse(idx) { GridTileAdjust() }
                val baseX = winLeft + cIdx * (cellW + gapX)
                val baseY = winTop + r * (cellH + gapY)

                val tileOut = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
                val c = Canvas(tileOut)
                if (cornerPx > 1f) {
                    val clipPath = Path().apply {
                        addRoundRect(RectF(0f, 0f, STICKER_SIZE.toFloat(), STICKER_SIZE.toFloat()), cornerPx, cornerPx, Path.Direction.CW)
                    }
                    c.clipPath(clipPath)
                }

                // Si el usuario ajustó región individual para este cuadrante, aplicamos zoom/pan sobre el mosaico base
                val z = adj.zoom.coerceIn(0.6f, 3.0f)
                val cropW = (cellW / z).toInt().coerceIn(64, totalW)
                val cropH = (cellH / z).toInt().coerceIn(64, totalH)
                val centerX = (baseX + cellW / 2f + adj.offsetX * totalW * 0.5f).toInt()
                val centerY = (baseY + cellH / 2f + adj.offsetY * totalH * 0.5f).toInt()
                val sx = (centerX - cropW / 2).coerceIn(0, (totalW - cropW).coerceAtLeast(0))
                val sy = (centerY - cropH / 2).coerceIn(0, (totalH - cropH).coerceAtLeast(0))

                val srcRect = android.graphics.Rect(sx, sy, (sx + cropW).coerceAtMost(totalW), (sy + cropH).coerceAtMost(totalH))
                val dstRect = android.graphics.Rect(0, 0, STICKER_SIZE, STICKER_SIZE)
                c.drawBitmap(fullBmp, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

                if (cfg.gridShowBorder) {
                    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 10f
                        color = Color.WHITE
                    }
                    c.drawRoundRect(RectF(5f, 5f, STICKER_SIZE - 5f, STICKER_SIZE - 5f), cornerPx, cornerPx, bp)
                }

                tiles.add(tileOut)
                idx++
            }
        }
        fullBmp.recycle()
        tiles
    }

    suspend fun saveAsWebP(
        context: Context,
        bitmap: Bitmap,
        filename: String,
        packName: String = "StikSound Pack",
        author: String = "StikSound Studio",
        emojis: String = "🎵🔥"
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "stickers").apply { mkdirs() }
        val file = File(dir, if (filename.endsWith(".webp")) filename else "$filename.webp")
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else {
            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(file).use { bitmap.compress(fmt, 86, it) }
        runCatching { attachWhatsAppExif(file, packName, author, emojis) }
        file
    }

    /**
     * Inserta el chunk EXIF estándar de WhatsApp (sticker-pack-name, sticker-pack-publisher, emojis)
     * dentro del archivo WebP para que WhatsApp muestre el nombre de pack y autor del sticker.
     */
    fun attachWhatsAppExif(webpFile: File, packName: String, author: String, emojis: String) {
        val raw = webpFile.readBytes()
        if (raw.size < 16 || String(raw, 0, 4) != "RIFF" || String(raw, 8, 4) != "WEBP") return

        val emojiTrimmed = emojis.trim()
        val jsonStr = org.json.JSONObject().apply {
            put("sticker-pack-id", "com.stiksound.studio.pack")
            put("sticker-pack-name", packName)
            put("sticker-pack-publisher", author)
            put("emojis", if (emojiTrimmed.isNotEmpty()) org.json.JSONArray().put(emojiTrimmed) else org.json.JSONArray())
        }.toString()
        val jsonBytes = jsonStr.toByteArray(Charsets.UTF_8)
        val exifHeader = byteArrayOf(
            0x49.toByte(), 0x49.toByte(), 0x2A.toByte(), 0x00.toByte(),
            0x08.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x00.toByte(), 0x41.toByte(), 0x57.toByte(),
            0x07.toByte(), 0x00.toByte(),
            (jsonBytes.size and 0xFF).toByte(),
            ((jsonBytes.size shr 8) and 0xFF).toByte(),
            ((jsonBytes.size shr 16) and 0xFF).toByte(),
            ((jsonBytes.size shr 24) and 0xFF).toByte(),
            0x16.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()
        )
        val exifPayload = exifHeader + jsonBytes
        val paddedExif = if (exifPayload.size % 2 == 1) exifPayload + byteArrayOf(0) else exifPayload

        // Construir chunk EXIF
        fun le32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
        )
        val exifChunk = "EXIF".toByteArray(Charsets.US_ASCII) + le32(exifPayload.size) + paddedExif

        // Si ya es VP8X, solo anexar EXIF y activar el bit de EXIF (0x08); si es VP8 / VP8L, envolver en VP8X
        val firstFourCC = String(raw, 12, 4)
        val bodyAfterWebp = raw.copyOfRange(12, raw.size)
        val newBody = if (firstFourCC == "VP8X") {
            val copy = bodyAfterWebp.copyOf()
            copy[8] = (copy[8].toInt() or 0x08).toByte()
            copy + exifChunk
        } else {
            val vp8xFlags = byteArrayOf(0x08.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte())
            val wMinus1 = STICKER_SIZE - 1
            val hMinus1 = STICKER_SIZE - 1
            val dims = byteArrayOf(
                (wMinus1 and 0xFF).toByte(), ((wMinus1 shr 8) and 0xFF).toByte(), ((wMinus1 shr 16) and 0xFF).toByte(),
                (hMinus1 and 0xFF).toByte(), ((hMinus1 shr 8) and 0xFF).toByte(), ((hMinus1 shr 16) and 0xFF).toByte()
            )
            val vp8xChunk = "VP8X".toByteArray(Charsets.US_ASCII) + le32(10) + vp8xFlags + dims
            vp8xChunk + bodyAfterWebp + exifChunk
        }
        val riffSize = 4 + newBody.size
        val finalBytes = "RIFF".toByteArray(Charsets.US_ASCII) + le32(riffSize) + "WEBP".toByteArray(Charsets.US_ASCII) + newBody
        webpFile.writeBytes(finalBytes)
    }
}
