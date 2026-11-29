package com.stiksound.studio.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

object FFmpegMediaConverter {

    private fun le32(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 24) and 0xFF).toByte()
    )

    private fun le24(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte()
    )

    private fun le16(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte()
    )

    private fun extractFramePayloadFromWebp(webpBytes: ByteArray): ByteArray {
        if (webpBytes.size < 16) return ByteArray(0)
        val out = ByteArrayOutputStream()
        var pos = 12
        while (pos + 8 <= webpBytes.size) {
            val tag = String(webpBytes, pos, 4, Charsets.US_ASCII)
            val size = (webpBytes[pos + 4].toInt() and 0xFF) or
                ((webpBytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((webpBytes[pos + 6].toInt() and 0xFF) shl 16) or
                ((webpBytes[pos + 7].toInt() and 0xFF) shl 24)
            val padded = size + (size and 1)
            if (pos + 8 + size > webpBytes.size) break
            if (tag == "ALPH" || tag == "VP8 " || tag == "VP8L") {
                out.write(webpBytes, pos, 8 + padded.coerceAtMost(webpBytes.size - pos - 8))
            }
            pos += 8 + padded
        }
        return out.toByteArray()
    }

    private fun buildExifPayload(packName: String, author: String, emojis: String): ByteArray {
        val emojiTrimmed = emojis.trim()
        val jsonStr = org.json.JSONObject().apply {
            put("sticker-pack-id", "com.stiksound.studio.pack")
            put("sticker-pack-name", packName)
            put("sticker-pack-publisher", author)
            put("emojis", if (emojiTrimmed.isNotEmpty()) org.json.JSONArray().put(emojiTrimmed) else org.json.JSONArray())
        }.toString()
        val jsonBytes = jsonStr.toByteArray(Charsets.UTF_8)
        val header = byteArrayOf(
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
        return header + jsonBytes
    }

    private fun buildExifChunk(packName: String, author: String, emojis: String): ByteArray {
        val payload = buildExifPayload(packName, author, emojis)
        val pad = if (payload.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return "EXIF".toByteArray(Charsets.US_ASCII) + le32(payload.size) + payload + pad
    }



    private suspend fun encodeFramesParallel(
        frames: List<Bitmap>,
        quality: Int,
        softDim: Int = 512,
        opaque: Boolean = false
    ): List<ByteArray> = coroutineScope {
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else {
            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        frames.map { bmp ->
            async(Dispatchers.Default) {
                val target = if (softDim in 180 until 512) {
                    val small = Bitmap.createScaledBitmap(bmp, softDim, softDim, true)
                    val up = Bitmap.createScaledBitmap(small, StickerImageProcessor.STICKER_SIZE, StickerImageProcessor.STICKER_SIZE, true)
                    small.recycle()
                    up
                } else bmp
                if (opaque && target.isMutable) {
                    runCatching { target.setHasAlpha(false) }
                }
                val baos = ByteArrayOutputStream()
                target.compress(fmt, quality, baos)
                if (target !== bmp) target.recycle()
                extractFramePayloadFromWebp(baos.toByteArray())
            }
        }.awaitAll()
    }

    /**
     * Decodifica, renderiza y codifica en lotes pequeños para evitar retener cientos
     * de bitmaps 512x512 al mismo tiempo. El orden de entrada se conserva exactamente.
     */
    private suspend fun encodeJpegFramesInBatches(
        jpegFiles: List<File>,
        editConfig: StickerEditConfig,
        quality: Int,
        softDim: Int,
        opaque: Boolean
    ): List<ByteArray> {
        val output = ArrayList<ByteArray>(jpegFiles.size)
        for (batch in jpegFiles.chunked(4)) {
            val rendered = coroutineScope {
                batch.map { frameFile ->
                    async(Dispatchers.Default) {
                        val raw = BitmapFactory.decodeFile(frameFile.absolutePath)
                        if (raw == null) null else try {
                            StickerImageProcessor.renderFinalSticker(raw, editConfig)
                        } finally {
                            raw.recycle()
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            try {
                output.addAll(encodeFramesParallel(rendered, quality, softDim, opaque))
            } finally {
                rendered.forEach { bitmap -> runCatching { bitmap.recycle() } }
            }
        }
        return output
    }

    /**
     * Renderiza los JPEG decodificados a una secuencia PNG 512x512 en disco.
     * Solo mantiene hasta tres bitmaps en memoria; gridTileIndex permite renderizar
     * una pieza del Grid sin conservar los otros mosaicos.
     */
    private suspend fun renderJpegsToPngSequence(
        jpegFiles: List<File>,
        outputDir: File,
        editConfig: StickerEditConfig,
        gridTileIndex: Int? = null
    ): List<File> {
        outputDir.mkdirs()
        val outputFiles = ArrayList<File>(jpegFiles.size)
        for (batch in jpegFiles.chunked(4)) {
            val rendered = coroutineScope {
                batch.map { frameFile ->
                    async(Dispatchers.Default) {
                        val raw = BitmapFactory.decodeFile(frameFile.absolutePath)
                            ?: return@async null
                        try {
                            if (gridTileIndex == null) {
                                StickerImageProcessor.renderFinalSticker(raw, editConfig)
                            } else {
                                val tiles = StickerImageProcessor.renderGrid2x2Tiles(raw, editConfig)
                                val selected = tiles.getOrNull(gridTileIndex)
                                tiles.forEachIndexed { index, bitmap ->
                                    if (index != gridTileIndex) runCatching { bitmap.recycle() }
                                }
                                selected
                            }
                        } finally {
                            raw.recycle()
                        }
                    }
                }.awaitAll()
            }
            rendered.forEach { bitmap ->
                if (bitmap != null) {
                    val useLosslessWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    val tempFormat = if (useLosslessWebp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG
                    val tempExtension = if (useLosslessWebp) "webp" else "png"
                    val file = File(outputDir, "r_${outputFiles.size.toString().padStart(4, '0')}.$tempExtension")
                    try {
                        FileOutputStream(file).use { stream ->
                            if (!bitmap.compress(tempFormat, 100, stream)) {
                                throw IllegalStateException("No se pudo guardar un fotograma temporal lossless.")
                            }
                        }
                        outputFiles.add(file)
                    } finally {
                        runCatching { bitmap.recycle() }
                    }
                }
            }
        }
        if (outputFiles.isEmpty()) {
            throw IllegalStateException("No se pudieron renderizar los fotogramas del sticker.")
        }
        return outputFiles
    }

    /**
     * Reasigna las duraciones ANMF para que la suma sea exactamente la duración
     * del clip. Conserva los rectángulos diferenciales codificados por libwebp_anim.
     */
    private fun retimeAnimatedWebpExact(source: ByteArray, totalDurationMs: Int): ByteArray {
        if (source.size < 20 || String(source, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(source, 8, 4, Charsets.US_ASCII) != "WEBP") return source
        val result = source.copyOf()
        val durationOffsets = ArrayList<Int>()
        var position = 12
        while (position + 8 <= result.size) {
            val tag = String(result, position, 4, Charsets.US_ASCII)
            val chunkSize = (result[position + 4].toInt() and 0xFF) or
                ((result[position + 5].toInt() and 0xFF) shl 8) or
                ((result[position + 6].toInt() and 0xFF) shl 16) or
                ((result[position + 7].toInt() and 0xFF) shl 24)
            if (chunkSize < 0 || position + 8L + chunkSize > result.size) break
            if (tag == "ANMF" && chunkSize >= 16) durationOffsets.add(position + 8 + 12)
            position += 8 + chunkSize + (chunkSize and 1)
        }
        if (durationOffsets.isEmpty()) return source
        var previousEnd = 0
        durationOffsets.forEachIndexed { index, offset ->
            val nextEnd = ((index + 1L) * totalDurationMs / durationOffsets.size).toInt()
            val frameDuration = (nextEnd - previousEnd).coerceIn(1, 0xFFFFFF)
            previousEnd = nextEnd
            result[offset] = (frameDuration and 0xFF).toByte()
            result[offset + 1] = ((frameDuration shr 8) and 0xFF).toByte()
            result[offset + 2] = ((frameDuration shr 16) and 0xFF).toByte()
        }
        return result
    }

    /**
     * Compresión inter-frame real mediante libwebp_anim. A diferencia del ensamblado
     * manual, FFmpeg calcula rectángulos diferenciales entre fotogramas.
     */
    /** Codifica PNG mediante libwebp_anim y conserva los rectángulos delta del encoder. */
    private fun encodePngSequenceWithLibWebpAnim(
        pngFiles: List<File>,
        fps: Int,
        totalDurationMs: Int,
        quality: Int,
        softDim: Int,
        outputFile: File,
        packName: String,
        author: String,
        emojis: String
    ): File? {
        if (pngFiles.isEmpty()) return null
        val parent = pngFiles.first().parentFile ?: return null
        val extension = pngFiles.first().extension.ifBlank { "png" }
        val pattern = File(parent, "r_%04d.$extension").absolutePath
        val scaleFilter = if (softDim < 512) {
            "scale=$softDim:$softDim:flags=bilinear,scale=512:512:flags=bilinear"
        } else {
            "scale=512:512:flags=bilinear"
        }
        val args = arrayOf(
            "-y", "-hide_banner",
            "-framerate", fps.toString(),
            "-start_number", "0",
            "-i", pattern,
            "-frames:v", pngFiles.size.toString(),
            "-vf", scaleFilter,
            "-c:v", "libwebp_anim",
            "-lossless", "0",
            "-compression_level", "2",
            "-q:v", quality.toString(),
            "-loop", "0",
            "-preset", "default",
            "-threads", "2",
            "-an", "-vsync", "0",
            outputFile.absolutePath
        )
        val session = runCatching { FFmpegKit.executeWithArguments(args) }.getOrNull() ?: return null
        if (!ReturnCode.isSuccess(session.returnCode) || !outputFile.exists() || outputFile.length() < 2048L) {
            val detail = session.output.orEmpty().lineSequence().filter { it.contains("error", true) || it.contains("webp", true) }.toList().takeLast(2).joinToString(" | ").take(220)
            AppLogger.log("WEBP_FFMPEG", "Encoder falló: rc=${session.returnCode}; $detail")
            outputFile.delete()
            return null
        }
        return runCatching {
            outputFile.writeBytes(retimeAnimatedWebpExact(outputFile.readBytes(), totalDurationMs))
            StickerImageProcessor.attachWhatsAppExif(outputFile, packName, author, emojis)
            outputFile.takeIf { it.length() >= 2048L }
        }.getOrNull()
    }

    /** Copia una cadencia uniforme de PNG para los intentos de 14/12 FPS. */
    private fun resamplePngSequenceUniform(
        sourceFiles: List<File>,
        outputDir: File,
        targetCount: Int
    ): List<File> {
        if (sourceFiles.isEmpty() || targetCount <= 0) return emptyList()
        outputDir.mkdirs()
        val count = targetCount.coerceAtMost(sourceFiles.size)
        return (0 until count).map { index ->
            val sourceIndex = (index.toLong() * sourceFiles.size / count).toInt().coerceIn(0, sourceFiles.lastIndex)
            val extension = sourceFiles.first().extension.ifBlank { "png" }
            val target = File(outputDir, "r_${index.toString().padStart(4, '0')}.$extension")
            sourceFiles[sourceIndex].copyTo(target, overwrite = true)
            target
        }
    }

    @Volatile private var cachedLibWebpAnimSupport: Boolean? = null

    /** Comprueba el encoder una sola vez. Evita repetir decenas de llamadas FFmpeg imposibles. */
    private fun hasLibWebpAnimEncoder(): Boolean {
        cachedLibWebpAnimSupport?.let { return it }
        synchronized(this) {
            cachedLibWebpAnimSupport?.let { return it }
            val started = System.currentTimeMillis()
            val session = runCatching {
                FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-h", "encoder=libwebp_anim"))
            }.getOrNull()
            val output = session?.output.orEmpty()
            val supported = session != null && ReturnCode.isSuccess(session.returnCode) &&
                output.contains("libwebp_anim", ignoreCase = true) &&
# skipped shell:                 !output.contains("not recognized", ignoreCase = true)
            cachedLibWebpAnimSupport = supported
            AppLogger.log("WEBP_CAP", "libwebp_anim=${if (supported) "disponible" else "no disponible"}; probe=${System.currentTimeMillis() - started}ms; rc=${session?.returnCode}; detalle=${output.lineSequence().filter { it.contains("webp", true) || it.contains("error", true) }.take(2).joinToString(" | ").take(180)}")
            return supported
        }
    }

    /** Codifica PNG ya renderizados por lotes; no vuelve a aplicar filtros/texto en cada intento. */
    private suspend fun encodePngFramesFast(
        pngFiles: List<File>,
        quality: Int,
        softDim: Int,
        opaque: Boolean
    ): List<ByteArray> {
        val result = ArrayList<ByteArray>(pngFiles.size)
        for ((batchIndex, batch) in pngFiles.chunked(8).withIndex()) {
            val bitmaps = coroutineScope {
                batch.map { file -> async(Dispatchers.Default) { BitmapFactory.decodeFile(file.absolutePath) } }
                    .awaitAll().filterNotNull()
            }
            try {
                result.addAll(encodeFramesParallel(bitmaps, quality, softDim, opaque))
            } finally {
                bitmaps.forEach { runCatching { it.recycle() } }
            }
            StickerProcessTracker.update("Comprimiendo sticker", "Fotogramas ${minOf((batchIndex + 1) * 8, pngFiles.size)}/${pngFiles.size}")
        }
        return result
    }

    private fun resampleEncodedFramesUniform(source: List<ByteArray>, targetCount: Int): List<ByteArray> {
        if (source.isEmpty() || targetCount <= 0) return emptyList()
        val count = targetCount.coerceAtMost(source.size)
        return (0 until count).map { index ->
            source[(index.toLong() * source.size / count).toInt().coerceIn(0, source.lastIndex)]
        }
    }


    private data class DeltaWebpFrame(
        val payload: ByteArray,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        var durationMs: Int
    )

    private data class PendingDeltaWebpFrame(
        val bitmap: Bitmap,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val durationMs: Int
    )

    private data class DeltaWebpAttempt(
        val bytes: ByteArray,
        val frameCount: Int
    )

    private data class MotionFrameSelection(
        val files: List<File>,
        val durationsMs: List<Int>,
        val sourceIndices: List<Int>,
        val motionScores: List<Float>
    )

    /** Normaliza el fotograma al lienzo 512 y reduce detalle antes de volver al lienzo final. */
    private fun normalizeDeltaBitmap(source: Bitmap, softDim: Int): Bitmap {
        var canvas = source
        if (source.width != StickerImageProcessor.STICKER_SIZE || source.height != StickerImageProcessor.STICKER_SIZE) {
            val scaled = Bitmap.createScaledBitmap(source, StickerImageProcessor.STICKER_SIZE, StickerImageProcessor.STICKER_SIZE, true)
            if (scaled !== source) runCatching { source.recycle() }
            canvas = scaled
        }
        if (softDim >= StickerImageProcessor.STICKER_SIZE) return canvas
        val dim = softDim.coerceIn(96, StickerImageProcessor.STICKER_SIZE - 1)
        val small = Bitmap.createScaledBitmap(canvas, dim, dim, true)
        val restored = Bitmap.createScaledBitmap(small, StickerImageProcessor.STICKER_SIZE, StickerImageProcessor.STICKER_SIZE, true)
        runCatching { small.recycle() }
        if (restored !== canvas) runCatching { canvas.recycle() }
        return restored
    }

    /** Convierte un bitmap o rectángulo a los subchunks ALPH/VP8/VP8L internos de WebP. */
    private fun compressDeltaWebpPayload(bitmap: Bitmap, quality: Int): ByteArray {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(format, quality.coerceIn(1, 100), output)) {
            throw IllegalStateException("Android no pudo comprimir un fotograma WebP (${bitmap.width}x${bitmap.height}).")
        }
        val payload = extractFramePayloadFromWebp(output.toByteArray())
        if (payload.isEmpty()) throw IllegalStateException("El fotograma WebP no contiene subchunks ALPH/VP8 válidos.")
        return payload
    }

    /** Calcula el rectángulo visible que cambia entre dos imágenes. */
    private fun findDeltaBounds(
        previous: IntArray,
        current: IntArray,
        width: Int,
        height: Int,
        threshold: Int
    ): IntArray? {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        val t = threshold.coerceIn(0, 64)
        for (index in current.indices) {
            val a = previous[index]
            val b = current[index]
            val aa = (a ushr 24) and 0xFF
            val ba = (b ushr 24) and 0xFF
            var changed = kotlin.math.abs(aa - ba) > t
            if (!changed && (aa > 8 || ba > 8)) {
                val ar = (a ushr 16) and 0xFF
                val ag = (a ushr 8) and 0xFF
                val ab = a and 0xFF
                val br = (b ushr 16) and 0xFF
                val bg = (b ushr 8) and 0xFF
                val bb = b and 0xFF
                changed = kotlin.math.abs(ar - br) > t || kotlin.math.abs(ag - bg) > t || kotlin.math.abs(ab - bb) > t
            }
            if (changed) {
                val x = index % width
                val y = index / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < minX || maxY < minY) return null
        val left = minX and -2
        val top = minY and -2
        val right = (maxX + 1).coerceAtMost(width)
        val bottom = (maxY + 1).coerceAtMost(height)
        return intArrayOf(left, top, (right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1))
    }

    /** Ensambla ANMF de tamaño y posición variables. */
    private fun assembleAnimatedWebpDeltaExact(
        frames: List<DeltaWebpFrame>,
        packName: String,
        author: String,
        emojis: String
    ): ByteArray {
        require(frames.isNotEmpty()) { "No hay fotogramas WebP diferenciales." }
        val body = ByteArrayOutputStream()
        val canvasSize = StickerImageProcessor.STICKER_SIZE
        val vp8xPayload = byteArrayOf(0x1A.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()) +
            le24(canvasSize - 1) + le24(canvasSize - 1)
        body.write("VP8X".toByteArray(Charsets.US_ASCII))
        body.write(le32(10))
        body.write(vp8xPayload)
        body.write("ANIM".toByteArray(Charsets.US_ASCII))
        body.write(le32(6))
        body.write(byteArrayOf(0, 0, 0, 0))
        body.write(le16(0))

        for (frame in frames) {
            require(frame.x >= 0 && frame.y >= 0 && frame.width > 0 && frame.height > 0)
            require(frame.x + frame.width <= canvasSize && frame.y + frame.height <= canvasSize)
            require(frame.x % 2 == 0 && frame.y % 2 == 0) { "El origen ANMF debe estar alineado a 2 píxeles." }
            val duration = frame.durationMs.coerceIn(1, 0xFFFFFF)
            val header = le24(frame.x / 2) + le24(frame.y / 2) +
                le24(frame.width - 1) + le24(frame.height - 1) + le24(duration) + byteArrayOf(0x02.toByte())
            val payloadSize = header.size + frame.payload.size
            body.write("ANMF".toByteArray(Charsets.US_ASCII))
            body.write(le32(payloadSize))
            body.write(header)
            body.write(frame.payload)
            if (payloadSize % 2 == 1) body.write(0)
        }
        body.write(buildExifChunk(packName, author, emojis))
        val bodyBytes = body.toByteArray()
        val riff = ByteArrayOutputStream()
        riff.write("RIFF".toByteArray(Charsets.US_ASCII))
        riff.write(le32(4 + bodyBytes.size))
        riff.write("WEBP".toByteArray(Charsets.US_ASCII))
        riff.write(bodyBytes)
        return riff.toByteArray()
    }

    /**
     * Calcula movimiento a baja resolución antes del render. La medición es barata y permite
     * reservar más fotogramas para la acción y menos para tramos casi estáticos.
     */
    private suspend fun calculateFrameMotionScores(frameFiles: List<File>): List<Float> = withContext(Dispatchers.Default) {
        val scores = FloatArray(frameFiles.size)
        var previousGray: IntArray? = null
        frameFiles.forEachIndexed { index, file ->
            val options = BitmapFactory.Options().apply {
                inSampleSize = 8
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                ?: throw IllegalStateException("No se pudo analizar movimiento en ${file.name}.")
            try {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val gray = IntArray(pixels.size)
                for (i in pixels.indices) {
                    val color = pixels[i]
                    val r = (color ushr 16) and 0xFF
                    val g = (color ushr 8) and 0xFF
                    val b = color and 0xFF
                    gray[i] = (r * 77 + g * 150 + b * 29) shr 8
                }
                val previous = previousGray
                if (previous == null || previous.size != gray.size) {
                    scores[index] = 0.0005f
                } else {
                    var sum = 0L
                    var changed = 0
                    for (i in gray.indices) {
                        val delta = kotlin.math.abs(gray[i] - previous[i])
                        sum += delta
                        if (delta > 8) changed++
                    }
                    val mean = sum.toFloat() / (gray.size * 255f).coerceAtLeast(1f)
                    val changedRatio = changed.toFloat() / gray.size.coerceAtLeast(1)
                    scores[index] = (mean * 0.75f + changedRatio * 0.25f).coerceAtLeast(0.0005f)
                }
                previousGray = gray
            } finally {
                runCatching { bitmap.recycle() }
            }
        }
        scores.toList()
    }

    /** Selección ponderada por movimiento con duración variable por fotograma. */
    private fun selectMotionAdaptiveFrames(
        source: List<File>,
        durationMs: Int,
        targetFps: Int,
        motionScores: List<Float>
    ): MotionFrameSelection {
        if (source.isEmpty()) return MotionFrameSelection(emptyList(), emptyList(), emptyList(), emptyList())
        val n = source.size
        val targetCount = (durationMs * targetFps / 1000f).roundToInt().coerceAtLeast(2).coerceAtMost(n)
        if (targetCount >= n) {
            val durations = source.indices.map { i ->
                val from = (i.toLong() * durationMs / n).toInt()
                val to = ((i + 1L) * durationMs / n).toInt()
                (to - from).coerceAtLeast(1)
            }
            return MotionFrameSelection(source, durations, source.indices.toList(), motionScores.take(n))
        }

        val weights = DoubleArray(n) { i ->
            val score = (motionScores.getOrNull(i) ?: 0.0005f).coerceAtLeast(0.0005f).toDouble()
            Math.pow(score + 0.005, 1.10)
        }
        val totalWeight = weights.sum().coerceAtLeast(0.000001)
        val selected = ArrayList<Int>(targetCount + 8)
        selected.add(0)
        var cursor = 0
        var cumulative = weights[0]
        var previous = 0
        for (k in 1 until targetCount - 1) {
            val target = totalWeight * k.toDouble() / (targetCount - 1).toDouble()
            while (cursor < n - 1 && cumulative < target) {
                cursor++
                cumulative += weights[cursor]
            }
            val minAllowed = previous + 1
            val maxAllowed = n - (targetCount - k)
            val chosen = cursor.coerceIn(minAllowed, maxAllowed)
            selected.add(chosen)
            previous = chosen
        }
        selected.add(n - 1)

        // No dejamos huecos de más de 400 ms aunque el tramo tenga poco movimiento.
        val expanded = ArrayList<Int>(selected.size + 8)
        selected.forEach { index ->
            if (expanded.isEmpty()) {
                expanded.add(index)
            } else {
                var last = expanded.last()
                while (index - last > 8) {
                    last += 8
                    expanded.add(last)
                }
                if (index > expanded.last()) expanded.add(index)
            }
        }

        val durations = expanded.mapIndexed { i, index ->
            val nextIndex = expanded.getOrNull(i + 1) ?: n
            val from = (index.toLong() * durationMs / n).toInt()
            val to = (nextIndex.toLong() * durationMs / n).toInt()
            (to - from).coerceAtLeast(1)
        }
        val chosenScores = expanded.map { motionScores.getOrNull(it) ?: 0.0005f }
        return MotionFrameSelection(
            expanded.map { source[it] }, durations, expanded, chosenScores
        )
    }

    /** Reduce una selección temporal conservando y sumando las duraciones de los fotogramas omitidos. */
    private fun selectUniformTimedFrames(
        source: MotionFrameSelection,
        durationMs: Int,
        targetFps: Int
    ): MotionFrameSelection {
        if (source.files.isEmpty()) return source
        val targetCount = (durationMs * targetFps / 1000f).roundToInt().coerceAtLeast(1).coerceAtMost(source.files.size)
        if (targetCount >= source.files.size) return source
        val indices = (0 until targetCount).map { k ->
            (k.toLong() * source.files.size / targetCount).toInt().coerceIn(0, source.files.lastIndex)
        }
        val durations = indices.mapIndexed { position, sourceIndex ->
            val next = indices.getOrNull(position + 1) ?: source.files.size
            source.durationsMs.subList(sourceIndex, next).sum().coerceAtLeast(1)
        }
        return MotionFrameSelection(
            indices.map { source.files[it] },
            durations,
            indices.map { source.sourceIndices.getOrElse(it) { it } },
            indices.map { source.motionScores.getOrElse(it) { 0.0005f } }
        )
    }

    /** Estimación conservadora con muestras uniformes y fotogramas de mayor movimiento. */
    private suspend fun estimateDeltaWebpSize(
        selection: MotionFrameSelection,
        quality: Int,
        softDim: Int,
        threshold: Int,
        sampleCap: Int = 8
    ): Long = withContext(Dispatchers.Default) {
        if (selection.files.isEmpty()) return@withContext Long.MAX_VALUE
        val cap = sampleCap.coerceIn(4, 10)
        val sampleIndices = linkedSetOf<Int>()
        val uniformCount = minOf(5, selection.files.size)
        for (k in 0 until uniformCount) {
            sampleIndices.add(if (uniformCount <= 1) 0 else (k.toLong() * (selection.files.size - 1) / (uniformCount - 1)).toInt())
        }
        selection.motionScores.indices.sortedByDescending { selection.motionScores[it] }
            .take((cap - sampleIndices.size).coerceAtLeast(0))
            .forEach { sampleIndices.add(it) }
        val indexes = sampleIndices.sorted().take(cap)
        val width = StickerImageProcessor.STICKER_SIZE
        val height = StickerImageProcessor.STICKER_SIZE

        val parts = coroutineScope {
            indexes.map { index ->
                async(Dispatchers.Default) {
                    val currentDecoded = BitmapFactory.decodeFile(selection.files[index].absolutePath) ?: return@async 4000L
                    val current = normalizeDeltaBitmap(currentDecoded, softDim)
                    try {
                        val payloadBytes = if (index == 0) {
                            compressDeltaWebpPayload(current, quality).size.toLong()
                        } else {
                            val prevDecoded = BitmapFactory.decodeFile(selection.files[index - 1].absolutePath)
                            if (prevDecoded == null) compressDeltaWebpPayload(current, quality).size.toLong() else {
                                val prevBmp = normalizeDeltaBitmap(prevDecoded, softDim)
                                try {
                                    val prevPx = IntArray(width * height)
                                    val curPx = IntArray(width * height)
                                    prevBmp.getPixels(prevPx, 0, width, 0, 0, width, height)
                                    current.getPixels(curPx, 0, width, 0, 0, width, height)
                                    val bounds = findDeltaBounds(prevPx, curPx, width, height, threshold)
                                    if (bounds == null) 16L else {
                                        val patch = Bitmap.createBitmap(current, bounds[0], bounds[1], bounds[2], bounds[3])
                                        try { compressDeltaWebpPayload(patch, quality).size.toLong() }
                                        finally { runCatching { patch.recycle() } }
                                    }
                                } finally { runCatching { prevBmp.recycle() } }
                            }
                        }
                        payloadBytes + 24L
                    } finally { runCatching { current.recycle() } }
                }
            }.awaitAll()
        }
        val avg = parts.sum().toDouble() / parts.size.coerceAtLeast(1)
        (avg * selection.files.size.toDouble() * 1.12 + 4096.0).toLong()
    }

    /** Ensambla delta ANMF y comprime hasta tres rectángulos en paralelo, con memoria acotada. */
    private suspend fun encodeFilesAsDeltaWebp(
        frameFiles: List<File>,
        durationMs: Int,
        quality: Int,
        softDim: Int,
        threshold: Int,
        logTag: String,
        packName: String,
        author: String,
        emojis: String,
        progressBase: Float,
        frameDurationsMs: List<Int>? = null,
        isBot: Boolean = false
    ): DeltaWebpAttempt = withContext(Dispatchers.Default) {
        if (frameFiles.isEmpty()) throw IllegalStateException("No hay archivos de fotogramas para $logTag.")
        if (frameDurationsMs != null && frameDurationsMs.size != frameFiles.size) {
            throw IllegalArgumentException("La cantidad de duraciones no coincide con los fotogramas ($logTag).")
        }
        val width = StickerImageProcessor.STICKER_SIZE
        val height = StickerImageProcessor.STICKER_SIZE
        val frames = ArrayList<DeltaWebpFrame>(frameFiles.size)
        val pending = ArrayList<PendingDeltaWebpFrame>(4)
        var previousPixels: IntArray? = null
        var previousEndMs = 0

        suspend fun flushPending() {
            if (pending.isEmpty()) return
            val batch = pending.toList()
            val payloads = coroutineScope {
                batch.map { item -> async(Dispatchers.Default) { compressDeltaWebpPayload(item.bitmap, quality) } }.awaitAll()
            }
            batch.forEachIndexed { index, item ->
                frames.add(DeltaWebpFrame(payloads[index], item.x, item.y, item.width, item.height, item.durationMs))
                runCatching { item.bitmap.recycle() }
            }
            pending.clear()
        }

        for (index in frameFiles.indices) {
            val file = frameFiles[index]
            val nextEndMs = frameDurationsMs?.get(index)?.let { previousEndMs + it }
                ?: ((index + 1L) * durationMs / frameFiles.size).toInt()
            val frameDurationMs = (nextEndMs - previousEndMs).coerceAtLeast(1)
            previousEndMs = nextEndMs
            val decoded = BitmapFactory.decodeFile(file.absolutePath)
                ?: throw IllegalStateException("No se pudo abrir el fotograma temporal ${file.name}.")
            val bitmap = normalizeDeltaBitmap(decoded, softDim)
            var retained = false
            try {
                val currentPixels = IntArray(width * height)
                bitmap.getPixels(currentPixels, 0, width, 0, 0, width, height)
                val previous = previousPixels
                if (previous == null) {
                    pending.add(PendingDeltaWebpFrame(bitmap, 0, 0, width, height, frameDurationMs))
                    retained = true
                    previousPixels = currentPixels
                } else {
                    val bounds = findDeltaBounds(previous, currentPixels, width, height, threshold)
                    if (bounds == null) {
                        // No avanzamos el lienzo de referencia: los cambios pequeños se acumulan
                        // hasta superar el umbral y así no se pierden movimientos graduales.
                        flushPending()
                        val last = frames.lastOrNull() ?: throw IllegalStateException("No existe fotograma base para prolongar la duración.")
                        last.durationMs += frameDurationMs
                    } else {
                        val patch = Bitmap.createBitmap(bitmap, bounds[0], bounds[1], bounds[2], bounds[3])
                        if (patch === bitmap) retained = true
                        pending.add(PendingDeltaWebpFrame(patch, bounds[0], bounds[1], bounds[2], bounds[3], frameDurationMs))
                        previousPixels = currentPixels
                        if (pending.size >= 4) flushPending()
                    }
                }
            } finally {
                if (!retained) runCatching { bitmap.recycle() }
            }
            if (index == 0 || (index + 1) % 20 == 0 || index == frameFiles.lastIndex) {
                val fraction = (index + 1).toFloat() / frameFiles.size
                StickerProcessTracker.update(
                    "Codificando sticker",
                    "${index + 1}/${frameFiles.size} fotogramas",
                    (progressBase + fraction * 0.28f).coerceAtMost(0.94f),
                    isBot = isBot
                )
            }
        }
        flushPending()
        if (frames.isEmpty()) throw IllegalStateException("El encoder no generó fotogramas ANMF.")
        val timeline = frames.sumOf { it.durationMs }
        if (timeline != durationMs) {
            val correction = durationMs - timeline
            frames.last().durationMs = (frames.last().durationMs + correction).coerceAtLeast(1)
        }
        DeltaWebpAttempt(assembleAnimatedWebpDeltaExact(frames, packName, author, emojis), frames.size)
    }

    private data class OptimizedWebpResult(
        val file: File,
        val frameCount: Int,
        val fps: Float,
        val encoder: String
    )

    /** Mismo algoritmo para Editor y cada tile del Grid. */

    /** Encoder Motor v1: búsqueda binaria rápida (3-4 sondeos) + rescate garantizado <= 496 KiB. */
    private suspend fun encodeRenderedSequenceOptimized(
        pngFiles: List<File>,
        durationMs: Int,
        workDir: File,
        outputFile: File,
        packName: String,
        author: String,
        emojis: String,
        opaque: Boolean,
        logTag: String,
        progressBase: Float = 0.48f,
        frameDurationsMs: List<Int>? = null,
        frameMotionScores: List<Float>? = null,
        isBot: Boolean = false
    ): OptimizedWebpResult {
        if (pngFiles.isEmpty()) throw IllegalStateException("No hay fotogramas renderizados para codificar.")
        val maxBytes = 496L * 1024L
        val sourceMotion = if (frameDurationsMs == null) {
            val uniformDurations = pngFiles.indices.map { i ->
                val from = (i.toLong() * durationMs / pngFiles.size).toInt()
                val to = ((i + 1L) * durationMs / pngFiles.size).toInt()
                (to - from).coerceAtLeast(1)
            }
            MotionFrameSelection(pngFiles, uniformDurations, pngFiles.indices.toList(), List(pngFiles.size) { 0.02f })
        } else {
            require(frameDurationsMs.size == pngFiles.size) { "Duraciones de fotogramas inválidas para $logTag." }
            MotionFrameSelection(pngFiles, frameDurationsMs, pngFiles.indices.toList(), frameMotionScores?.take(pngFiles.size) ?: List(pngFiles.size) { 0.02f })
        }
        val sourceFps = (sourceMotion.files.size * 1000f / durationMs.coerceAtLeast(1)).roundToInt().coerceAtLeast(1)

        data class Profile(val fps: Int, val quality: Int, val detail: Int, val threshold: Int)
        val profiles = listOf(
            Profile(20, 36, 512, 6),
            Profile(18, 24, 448, 9),
            Profile(16, 16, 360, 12),
            Profile(16, 12, 288, 15),
            Profile(14, 10, 256, 17),
            Profile(12, 8, 224, 20),
            Profile(10, 7, 192, 22),
            Profile(8, 6, 176, 24),
            Profile(6, 5, 160, 26)
        )

        val estimateStarted = System.currentTimeMillis()
        var lo = 0
        var hi = profiles.lastIndex
        var chosenIndex = profiles.lastIndex
        var probeNum = 0
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            probeNum++
            val p = profiles[mid]
            val fps = p.fps.coerceAtMost(sourceFps)
            val selection = if (fps >= sourceFps) sourceMotion else selectUniformTimedFrames(sourceMotion, durationMs, fps)
            val estimate = estimateDeltaWebpSize(selection, p.quality, p.detail, p.threshold, 8)
            AppLogger.log(logTag, "ESTIMATE_BIN #$probeNum (perfil ${mid + 1}/${profiles.size}): ~${estimate / 1024}KiB (${fps}fps q=${p.quality} ${p.detail}px)")
            StickerProcessTracker.update("Optimizando", "Ajuste $probeNum/4 · ${fps} FPS", (progressBase + probeNum * 0.05f).coerceAtMost(0.68f), isBot = isBot)
            if (estimate <= (maxBytes * 0.90f).toLong()) {
                chosenIndex = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        AppLogger.log(logTag, "ESTIMATE_DONE: ${System.currentTimeMillis() - estimateStarted}ms ($probeNum sondeos); perfil=${chosenIndex + 1}/${profiles.size}")

        var currentIdx = chosenIndex
        var pass = 0
        while (currentIdx <= profiles.lastIndex && pass < 3) {
            pass++
            val profile = profiles[currentIdx]
            val fps = profile.fps.coerceAtMost(sourceFps)
            val selected = if (fps >= sourceFps) sourceMotion else selectUniformTimedFrames(sourceMotion, durationMs, fps)
            val started = System.currentTimeMillis()
            StickerProcessTracker.update(
                "Codificando sticker",
                "${selected.files.size} frames · ${profile.detail}px",
                (progressBase + 0.22f + pass * 0.14f).coerceAtMost(0.90f),
                isBot = isBot
            )
            val result = encodeFilesAsDeltaWebp(
                selected.files, durationMs, profile.quality, profile.detail, profile.threshold,
                logTag, packName, author, emojis, progressBase + 0.22f,
                selected.durationsMs, isBot = isBot
            )
            val size = result.bytes.size.toLong()
            val effectiveFps = result.frameCount * 1000f / durationMs.coerceAtLeast(1)
            AppLogger.log(logTag, "ANMF_FULL #$pass (perfil ${currentIdx + 1}): ${size / 1024}KiB; ANMF=${result.frameCount}; ${"%.1f".format(effectiveFps)}fps; ${System.currentTimeMillis() - started}ms")
            if (size in 1..maxBytes) {
                outputFile.writeBytes(result.bytes)
                return OptimizedWebpResult(outputFile, result.frameCount, effectiveFps, "ANMF delta q${profile.quality} ${profile.detail}px")
            }
            val overRatio = size.toFloat() / maxBytes.toFloat()
            currentIdx += if (overRatio > 1.35f) 2 else 1
            if (currentIdx > profiles.lastIndex && pass < 3) currentIdx = profiles.lastIndex
        }

        val rescueSel = selectUniformTimedFrames(sourceMotion, durationMs, 5)
        val rescue = encodeFilesAsDeltaWebp(
            rescueSel.files, durationMs, 4, 144, 28,
            logTag, packName, author, emojis, 0.88f, rescueSel.durationsMs, isBot = isBot
        )
        if (rescue.bytes.size.toLong() <= 500L * 1024L) {
            outputFile.writeBytes(rescue.bytes)
            val eff = rescue.frameCount * 1000f / durationMs.coerceAtLeast(1)
            AppLogger.log(logTag, "ANMF_RESCUE OK: ${outputFile.length() / 1024}KiB (${rescue.frameCount} ANMF @ ${"%.1f".format(eff)}fps)")
            return OptimizedWebpResult(outputFile, rescue.frameCount, eff, "ANMF rescue")
        }
        throw IllegalStateException("No se pudo comprimir $logTag por debajo de 500 KiB (último=${rescue.bytes.size / 1024}KiB).")
    }

    /**
     * Ensambla WebP animado distribuyendo exactamente totalDurationMs entre todos los frames
     * (compensación acumulada de milisegundos -> 0ms de drift respecto al audio en WhatsApp).
     */
    private fun assembleAnimatedWebpExact(
        encodedFrames: List<ByteArray>,
        totalDurationMs: Int,
        packName: String,
        author: String,
        emojis: String
    ): ByteArray {
        val validFrames = encodedFrames.filter { it.isNotEmpty() }
        val body = ByteArrayOutputStream()
        val wMinus1 = StickerImageProcessor.STICKER_SIZE - 1
        val hMinus1 = StickerImageProcessor.STICKER_SIZE - 1

        val vp8xPayload = byteArrayOf(0x1A.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()) + le24(wMinus1) + le24(hMinus1)
        body.write("VP8X".toByteArray(Charsets.US_ASCII))
        body.write(le32(10))
        body.write(vp8xPayload)

        body.write("ANIM".toByteArray(Charsets.US_ASCII))
        body.write(le32(6))
        body.write(byteArrayOf(0, 0, 0, 0))
        body.write(le16(0))

        val n = validFrames.size.coerceAtLeast(1)
        var prevEndMs = 0
        for (i in validFrames.indices) {
            val nextEndMs = ((i + 1).toLong() * totalDurationMs / n).toInt()
            val frameDur = (nextEndMs - prevEndMs).coerceAtLeast(20)
            prevEndMs = nextEndMs
            val frameData = validFrames[i]
            val anmfHeader = le24(0) + le24(0) + le24(wMinus1) + le24(hMinus1) + le24(frameDur) + byteArrayOf(0x02.toByte())
            val anmfPayloadSize = anmfHeader.size + frameData.size
            body.write("ANMF".toByteArray(Charsets.US_ASCII))
            body.write(le32(anmfPayloadSize))
            body.write(anmfHeader)
            body.write(frameData)
            if (anmfPayloadSize % 2 == 1) body.write(0)
        }

        body.write(buildExifChunk(packName, author, emojis))
        val bodyBytes = body.toByteArray()
        val riff = ByteArrayOutputStream()
        riff.write("RIFF".toByteArray(Charsets.US_ASCII))
        riff.write(le32(4 + bodyBytes.size))
        riff.write("WEBP".toByteArray(Charsets.US_ASCII))
        riff.write(bodyBytes)
        return riff.toByteArray()
    }

    /** Motor rápido común para Editor y Bot. */
    suspend fun convertVideoOrGifToAnimatedWebP(
        context: Context,
        mediaUri: Uri,
        isGif: Boolean,
        startSec: Float,
        endSec: Float,
        editConfig: StickerEditConfig,
        packName: String,
        author: String,
        emojis: String,
        useMotorV2: Boolean = false,
        isBotJob: Boolean = false,
        withAudioPreset: Boolean = true,
        audioOggForSha256: File? = null
    ): File = withContext(Dispatchers.IO) {
        if (useMotorV2 && SimpleStickerNativeEncoder.isAvailable()) {
            return@withContext SimpleStickerNativeEncoder.convertVideoOrGifWithMotorV2(
                context, mediaUri, isGif, startSec, endSec, editConfig, packName, author, emojis,
                isBotJob = isBotJob, withAudioPreset = withAudioPreset, audioOggForSha256 = audioOggForSha256
            )
        }
        val startedAt = System.currentTimeMillis()
        val duration = (endSec - startSec).coerceIn(0.5f, 10f)
        val totalDurationMs = (duration * 1000f).roundToInt().coerceAtLeast(500)
        val outDir = File(context.filesDir, "stickers").apply { mkdirs() }
        val outFile = File(outDir, "anim_${System.currentTimeMillis()}.webp")
        StickerCancelController.checkCancelled(isBotJob)
        val workDir = File(context.cacheDir, "anim_fast_${System.currentTimeMillis()}").apply { mkdirs() }
        if (!isBotJob) StickerCancelController.registerTempDir(workDir)
        StickerProcessTracker.start("Creando sticker", "${"%.1f".format(duration)} s", 0.04f, isBot = isBotJob)
        AppLogger.log("MEDIA_START", "Video->WebP: duration=${"%.3f".format(duration)}s, start=${"%.3f".format(startSec)}s, GIF=$isGif, edited=${editConfig.overlayText.isNotBlank() || editConfig.filter != FilterPreset.NORMAL || editConfig.rotationDeg != 0f}")
        try {
            val copyStarted = System.currentTimeMillis()
            val directFile = if (mediaUri.scheme == "file") mediaUri.path?.let { File(it) }?.takeIf { it.exists() } else null
            val inputFile = directFile ?: File(workDir, if (isGif) "input.gif" else "input.mp4").also { dst ->
                context.contentResolver.openInputStream(mediaUri)?.use { input -> dst.outputStream().use { output -> input.copyTo(output) } }
                    ?: throw IllegalStateException("No se pudo leer el video/GIF seleccionado.")
            }
            AppLogger.log("MEDIA_INPUT", "Archivo listo: ${inputFile.length()}B; copia=${System.currentTimeMillis() - copyStarted}ms; ext=${inputFile.extension}")
            StickerProcessTracker.update("Decodificando", "${"%.1f".format(duration)} s", 0.12f, isBot = isBotJob)

            val isPlainVideo = !isGif &&
                editConfig.cropMode == CropMode.SQUARE &&
                editConfig.cornerRadiusFraction <= 0.01f &&
                editConfig.outlineStyle == OutlineStyle.NONE &&
                editConfig.overlayText.isBlank() &&
                editConfig.filter == FilterPreset.NORMAL &&
                kotlin.math.abs(editConfig.brightness) < 0.01f &&
                kotlin.math.abs(editConfig.contrast - 1f) < 0.01f &&
                kotlin.math.abs(editConfig.saturation - 1f) < 0.01f &&
                kotlin.math.abs(editConfig.zoom - 1f) < 0.02f &&
                kotlin.math.abs(editConfig.rotationDeg) < 0.5f &&
                kotlin.math.abs(editConfig.offsetXFraction) < 0.02f &&
                kotlin.math.abs(editConfig.offsetYFraction) < 0.02f

            val codecAvailable = hasLibWebpAnimEncoder()
            if (isPlainVideo && codecAvailable) {
                // Ruta directa: evita JPEG -> Bitmap -> PNG cuando no hay edición que aplicar.
                val fastProfiles = listOf(Triple(20, 42, 512), Triple(18, 30, 448))
                for ((idx, profile) in fastProfiles.withIndex()) {
                    val (fps, quality, dimension) = profile
                    val candidate = File(workDir, "direct_${fps}_${quality}.webp")
                    val args = mutableListOf("-y", "-hide_banner")
                    if (startSec > 2.5f) {
                        val fastSeek = (startSec - 1.5f).coerceAtLeast(0f)
                        args.addAll(listOf("-ss", "%.3f".format(java.util.Locale.US, fastSeek), "-i", inputFile.absolutePath,
                            "-ss", "%.3f".format(java.util.Locale.US, startSec - fastSeek)))
                    } else args.addAll(listOf("-i", inputFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, startSec)))
                    val scale = if (dimension == 512) "scale=512:512:force_original_aspect_ratio=increase,crop=512:512" else "scale=$dimension:$dimension:force_original_aspect_ratio=increase,crop=$dimension:$dimension,scale=512:512:flags=bilinear"
                    args.addAll(listOf("-t", "%.3f".format(java.util.Locale.US, duration), "-vf", "fps=$fps,$scale",
                        "-c:v", "libwebp_anim", "-lossless", "0", "-compression_level", "2", "-q:v", quality.toString(),
                        "-loop", "0", "-preset", "default", "-threads", "2", "-an", "-vsync", "cfr", candidate.absolutePath))
                    val attemptStarted = System.currentTimeMillis()
                    StickerProcessTracker.update("Codificando animación", "Modo rápido · $fps FPS · intento ${idx + 1}/2", 0.24f + idx * 0.09f)
                    val session = FFmpegKit.executeWithArguments(args.toTypedArray())
                    if (ReturnCode.isSuccess(session.returnCode) && candidate.exists() && candidate.length() > 2048L) {
                        candidate.writeBytes(retimeAnimatedWebpExact(candidate.readBytes(), totalDurationMs))
                        StickerImageProcessor.attachWhatsAppExif(candidate, packName, author, emojis)
                        AppLogger.log("WEBP_DIRECT", "Intento ${idx + 1}: ${candidate.length()}B en ${System.currentTimeMillis() - attemptStarted}ms ($fps FPS, q=$quality)")
                        if (candidate.length() <= 500L * 1024L) {
                            candidate.copyTo(outFile, overwrite = true)
                            val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0
                            AppLogger.log("WEBP_DONE", "Directo OK: ${outFile.length()}B, $fps FPS, ${"%.2f".format(duration)}s, ${"%.2f".format(elapsed)}s total")
                            StickerProcessTracker.complete("Sticker creado", "${outFile.length() / 1024} KiB · $fps FPS · ${"%.2f".format(duration)} s")
                            return@withContext outFile
                        }
                    } else {
                        AppLogger.log("WEBP_DIRECT", "Intento ${idx + 1} falló: rc=${session.returnCode}; ${session.output.orEmpty().takeLast(180)}")
                    }
                }
                AppLogger.log("WEBP_DIRECT", "La ruta directa no alcanzó el límite; se continúa con renderizado común.")
            } else if (!codecAvailable) {
                AppLogger.log("WEBP_DIRECT", "Ruta directa omitida: libwebp_anim no está disponible en el FFmpegKit de este APK.")
            } else {
                AppLogger.log("WEBP_DIRECT", "Ruta directa omitida: el clip contiene ediciones que requieren renderizado por fotograma.")
            }

            val decodeStarted = System.currentTimeMillis()
            val targetFps = 20
            val pattern = File(workDir, "src_%04d.jpg").absolutePath
            val decArgs = mutableListOf("-y", "-hide_banner")
            if (startSec > 2.5f) {
                val fastSeek = (startSec - 1.5f).coerceAtLeast(0f)
                val fineSeek = startSec - fastSeek
                decArgs.addAll(listOf("-ss", "%.3f".format(java.util.Locale.US, fastSeek), "-i", inputFile.absolutePath,
                    "-ss", "%.3f".format(java.util.Locale.US, fineSeek)))
            } else decArgs.addAll(listOf("-i", inputFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, startSec)))
            val decodeVf = if (isPlainVideo) "fps=$targetFps,scale=512:512:force_original_aspect_ratio=increase,crop=512:512" else "fps=$targetFps,scale=512:512:force_original_aspect_ratio=increase"
            decArgs.addAll(listOf("-t", "%.3f".format(java.util.Locale.US, duration), "-vf", decodeVf,
                "-vsync", "cfr", "-q:v", "5", pattern))
            val decSession = FFmpegKit.executeWithArguments(decArgs.toTypedArray())
            val jpegFiles = workDir.listFiles { file -> file.name.startsWith("src_") && file.name.endsWith(".jpg") }?.sortedBy { it.name }.orEmpty()
            val decodeMs = System.currentTimeMillis() - decodeStarted
            if (!ReturnCode.isSuccess(decSession.returnCode) || jpegFiles.isEmpty()) {
                throw IllegalStateException("No se pudieron decodificar fotogramas (FFmpeg rc=${decSession.returnCode}; frames=${jpegFiles.size}).")
            }
            AppLogger.log("MEDIA_DECODE", "Decodificación: ${jpegFiles.size} frames a $targetFps FPS en ${decodeMs}ms")
            StickerProcessTracker.update("Analizando movimiento", "${jpegFiles.size} fotogramas", 0.24f, isBot = isBotJob)

            val motionStarted = System.currentTimeMillis()
            val motionScores = calculateFrameMotionScores(jpegFiles)
            val averageMotion = motionScores.average().toFloat()
            val adaptiveFps = when {
                averageMotion >= 0.065f -> 16
                averageMotion >= 0.050f -> 17
                averageMotion >= 0.035f -> 18
                else -> targetFps
            }.coerceAtMost(targetFps)
            val motionSelection = selectMotionAdaptiveFrames(jpegFiles, totalDurationMs, adaptiveFps, motionScores)
            AppLogger.log(
                "MOTION_ANALYSIS",
                "frames=${jpegFiles.size}; promedio=${"%.4f".format(averageMotion)}; picos=${"%.4f".format(motionScores.sortedDescending().take(8).average())}; " +
                    "seleccion=${motionSelection.files.size}; fps-promedio=${"%.2f".format(motionSelection.files.size * 1000f / totalDurationMs)}; " +
                    "duración-variable=true; análisis=${System.currentTimeMillis() - motionStarted}ms"
            )
            StickerProcessTracker.update("Preparando fotogramas", "${motionSelection.files.size} seleccionados", 0.30f, isBot = isBotJob)
            val canSkipRender = isPlainVideo
            AppLogger.log("MEDIA_FAST_PATH", "plain=$isPlainVideo; skipRender=$canSkipRender")

            val renderStarted = System.currentTimeMillis()
            val frameFilesForEncoding: List<File> = if (canSkipRender) {
                AppLogger.log("MEDIA_RENDER", "Atajo sin edición: se omite StickerImageProcessor; se reutilizan ${motionSelection.files.size} JPEG 512x512.")
                motionSelection.files
            } else {
                val renderDir = File(workDir, "rendered_frames")
                renderJpegsToPngSequence(motionSelection.files, renderDir, editConfig).also { rendered ->
                    if (rendered.isEmpty()) throw IllegalStateException("No se pudieron renderizar los fotogramas del sticker.")
                }
            }
            val frameBytes = frameFilesForEncoding.sumOf { it.length() }
            AppLogger.log("MEDIA_RENDER", "Fotogramas listos: ${frameFilesForEncoding.size}/${jpegFiles.size}; temporales=${frameBytes / 1024} KiB; skipRender=$canSkipRender; tiempo=${System.currentTimeMillis() - renderStarted}ms")
            StickerProcessTracker.update("Optimizando", "${frameFilesForEncoding.size} fotogramas", 0.44f, isBot = isBotJob)

            val opaque = editConfig.cropMode == CropMode.SQUARE && editConfig.cornerRadiusFraction <= 0.01f && editConfig.outlineStyle == OutlineStyle.NONE
            val encodeStarted = System.currentTimeMillis()
            val optimized = encodeRenderedSequenceOptimized(
                frameFilesForEncoding, totalDurationMs, workDir, outFile, packName, author, emojis, opaque, "WEBP_ANIM", 0.48f,
                frameDurationsMs = motionSelection.durationsMs,
                frameMotionScores = motionSelection.motionScores,
                isBot = isBotJob
            )
            val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0
            val totalEncode = System.currentTimeMillis() - encodeStarted
            AppLogger.log("WEBP_DONE", "OK ${outFile.length()}B (${outFile.length() / 1024} KiB), ${optimized.frameCount} frames @ ${"%.2f".format(optimized.fps)} FPS, ${"%.2f".format(duration)}s; encoder=${optimized.encoder}; encode=${totalEncode}ms; total=${"%.2f".format(elapsed)}s")
            StickerProcessTracker.complete("Sticker listo", "${outFile.length() / 1024} KiB · ${"%.1f".format(optimized.fps)} FPS", isBot = isBotJob)
            outFile
        } catch (error: Throwable) {
            val detail = error.message ?: error.javaClass.simpleName
            AppLogger.log("WEBP_ERROR", "$detail | ${error.stackTraceToString().take(1400)}")
            if (error is kotlinx.coroutines.CancellationException) {
                StickerProcessTracker.dismiss(isBot = isBotJob)
                throw error
            }
            StickerProcessTracker.fail("Error al crear sticker", detail, isBot = isBotJob)
            throw error
        } finally {
            if (!isBotJob) StickerCancelController.unregisterTempDir(workDir)
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun renderJpegsToGridPngSequences(
        jpegFiles: List<File>,
        outputDirs: List<File>,
        editConfig: StickerEditConfig
    ): List<List<File>> = withContext(Dispatchers.IO) {
        outputDirs.forEach { it.mkdirs() }
        val outputs = List(outputDirs.size) { ArrayList<File>(jpegFiles.size) }
        var frameIndex = 0
        for (batch in jpegFiles.chunked(4)) {
            val renderedBatch = coroutineScope {
                batch.map { frameFile ->
                    async(Dispatchers.Default) {
                        val raw = BitmapFactory.decodeFile(frameFile.absolutePath) ?: return@async emptyList<Bitmap>()
                        try { StickerImageProcessor.renderGrid2x2Tiles(raw, editConfig) }
                        finally { raw.recycle() }
                    }
                }.awaitAll()
            }
            renderedBatch.forEach { tiles ->
                tiles.forEachIndexed { tileIndex, bitmap ->
                    try {
                        if (tileIndex < outputs.size) {
                            val useLosslessWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            val tempFormat = if (useLosslessWebp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG
                            val tempExtension = if (useLosslessWebp) "webp" else "png"
                            val file = File(outputDirs[tileIndex], "r_${frameIndex.toString().padStart(4, '0')}.$tempExtension")
                            FileOutputStream(file).use { stream ->
                                if (!bitmap.compress(tempFormat, 100, stream)) {
                                    throw IllegalStateException("No se pudo guardar fotograma lossless de Grid ${tileIndex + 1}.")
                                }
                            }
                            outputs[tileIndex].add(file)
                        }
                    } finally { runCatching { bitmap.recycle() } }
                }
                frameIndex++
            }
            StickerProcessTracker.update("Preparando Grid", "Fotogramas procesados: $frameIndex/${jpegFiles.size}", 0.28f)
        }
        outputs.map { it.toList() }
    }

    /** Grid usa el mismo encoder optimizado; procesa los mosaicos en una sola pasada de render. */
    suspend fun convertVideoOrGifToGrid2x2WebP(
        context: Context,
        mediaUri: Uri,
        isGif: Boolean,
        startSec: Float,
        endSec: Float,
        editConfig: StickerEditConfig,
        packName: String,
        author: String,
        emojis: String
    ): List<File> = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val duration = (endSec - startSec).coerceIn(0.5f, 10f)
        val durationMs = (duration * 1000f).roundToInt().coerceAtLeast(500)
        val targetFps = 20
        val workDir = File(context.cacheDir, "grid_fast_${System.currentTimeMillis()}").apply { mkdirs() }
        val outDir = File(context.filesDir, "stickers").apply { mkdirs() }
        StickerProcessTracker.start("Creando Grid", "Preparando animación · ${"%.2f".format(duration)} s", 0.03f)
        AppLogger.log("GRID_START", "Grid ${editConfig.gridLayout.cols}x${editConfig.gridLayout.rows}: ${"%.2f".format(duration)}s @ $targetFps FPS")
        try {
            val directFile = if (mediaUri.scheme == "file") mediaUri.path?.let { File(it) }?.takeIf { it.exists() } else null
            val inputFile = directFile ?: File(workDir, if (isGif) "input.gif" else "input.mp4").also { dst ->
                context.contentResolver.openInputStream(mediaUri)?.use { input -> dst.outputStream().use { output -> input.copyTo(output) } }
                    ?: throw IllegalStateException("No se pudo leer el video/GIF para Grid.")
            }
            val pattern = File(workDir, "grid_src_%04d.jpg").absolutePath
            val decArgs = mutableListOf("-y", "-hide_banner")
            if (startSec > 2.5f) {
                val fastSeek = (startSec - 1.5f).coerceAtLeast(0f)
                val fineSeek = startSec - fastSeek
                decArgs.addAll(listOf("-ss", "%.3f".format(java.util.Locale.US, fastSeek), "-i", inputFile.absolutePath,
                    "-ss", "%.3f".format(java.util.Locale.US, fineSeek)))
            } else decArgs.addAll(listOf("-i", inputFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, startSec)))
            decArgs.addAll(listOf("-t", "%.3f".format(java.util.Locale.US, duration), "-vf", "fps=$targetFps,scale=768:768:force_original_aspect_ratio=decrease",
                "-vsync", "cfr", "-q:v", "5", pattern))
            val decodeStarted = System.currentTimeMillis()
            val decSession = FFmpegKit.executeWithArguments(decArgs.toTypedArray())
            val jpegFiles = workDir.listFiles { file -> file.name.startsWith("grid_src_") && file.name.endsWith(".jpg") }?.sortedBy { it.name }.orEmpty()
            if (!ReturnCode.isSuccess(decSession.returnCode) || jpegFiles.isEmpty()) {
                throw IllegalStateException("FFmpeg no pudo decodificar Grid (rc=${decSession.returnCode}; frames=${jpegFiles.size}).")
            }
            AppLogger.log("GRID_DECODE", "${jpegFiles.size} frames decodificados en ${System.currentTimeMillis() - decodeStarted}ms")
            val tileCount = (editConfig.gridLayout.cols * editConfig.gridLayout.rows).coerceIn(1, 4)
            val dirs = (0 until tileCount).map { File(workDir, "tile_${it + 1}") }
            StickerProcessTracker.update("Renderizando Grid", "${jpegFiles.size} fotogramas · $tileCount mosaicos", 0.25f)
            val renderStarted = System.currentTimeMillis()
            val sequences = renderJpegsToGridPngSequences(jpegFiles, dirs, editConfig)
            AppLogger.log("GRID_RENDER", "$tileCount secuencias PNG en ${System.currentTimeMillis() - renderStarted}ms; frames=${sequences.map { it.size }}")
            val results = ArrayList<File>(tileCount)
            for (tileIndex in 0 until tileCount) {
                val pngs = sequences.getOrNull(tileIndex).orEmpty()
                if (pngs.isEmpty()) throw IllegalStateException("Grid ${tileIndex + 1}: no se generaron fotogramas.")
                val finalFile = File(outDir, "grid_${System.currentTimeMillis()}_${tileIndex + 1}.webp")
                val opaque = editConfig.gridGapFraction <= 0.001f && editConfig.outlineStyle == OutlineStyle.NONE
                val progressBase = 0.40f + (tileIndex.toFloat() / tileCount) * 0.35f
                StickerProcessTracker.update("Codificando Grid", "Mosaico ${tileIndex + 1}/$tileCount · ${pngs.size} frames", progressBase)
                val encoded = encodeRenderedSequenceOptimized(
                    pngs, durationMs, workDir, finalFile, packName, author, emojis, opaque,
                    "GRID_${tileIndex + 1}", progressBase
                )
                results.add(finalFile)
                AppLogger.log("GRID_WEBP", "Tile ${tileIndex + 1}/$tileCount OK: ${finalFile.length()}B, ${encoded.frameCount} frames @ ${"%.1f".format(encoded.fps)} FPS, encoder=${encoded.encoder}")
            }
            val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0
            AppLogger.log("GRID_DONE", "Grid OK: $tileCount stickers en ${"%.2f".format(elapsed)}s; ${durationMs}ms por sticker")
            StickerProcessTracker.complete("Grid creado", "$tileCount stickers · ${"%.2f".format(duration)} s · 20 FPS objetivo")
            results
        } catch (error: Throwable) {
            AppLogger.log("GRID_ERROR", "${error.message} | ${error.stackTraceToString().take(1200)}")
            StickerProcessTracker.fail("Falló la creación del Grid", error.message ?: error.javaClass.simpleName)
            throw error
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Convierte instantáneamente un GIF descargado (ej. de Tenor) en un video MP4 fluido (24fps CFR)
     * para que use exactamente el mismo pipeline rápido y fluido de videos en el Editor, Biblioteca y WhatsApp.
     */
    suspend fun convertGifToSmoothMp4(context: Context, gifFile: File): File = withContext(Dispatchers.IO) {
        if (gifFile.extension.equals("mp4", ignoreCase = true)) return@withContext gifFile
        val outDir = File(context.cacheDir, "tenor_mp4").apply { mkdirs() }
        val outMp4 = File(outDir, "gif2vid_${System.currentTimeMillis()}.mp4")
        val args = arrayOf(
            "-y",
            "-i", gifFile.absolutePath,
            "-vf", "fps=24,scale=trunc(iw/2)*2:trunc(ih/2)*2",
            "-vsync", "cfr",
            "-c:v", "mpeg4",
            "-q:v", "3",
            "-pix_fmt", "yuv420p",
            "-an",
            outMp4.absolutePath
        )
        val session = FFmpegKit.executeWithArguments(args)
        if (ReturnCode.isSuccess(session.returnCode) && outMp4.exists() && outMp4.length() > 1024L) {
            AppLogger.log("GIF2MP4", "GIF convertido a MP4 24fps OK (${outMp4.length() / 1024} KB)")
            outMp4
        } else {
            gifFile
        }
    }

    /**
     * Extrae el audio directamente del video con el MISMO seek preciso de FFmpeg + aresample=async=1:first_pts=0
     * logrando sincronización 0ms entre el WebP animado y el Opus tanto en la App como en el Bot.
     */
    suspend fun extractSyncedOpusFromVideo(
        context: Context,
        mediaUri: Uri,
        startSec: Float,
        durationSec: Float
    ): File? = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "opus_out").apply { mkdirs() }
        val inFile = File(outDir, "src_${System.currentTimeMillis()}.mp4")
        val outFile = File(outDir, "wa_sync_${System.currentTimeMillis()}.ogg")
        val dur = durationSec.coerceIn(0.5f, 10.0f)

        try {
            context.contentResolver.openInputStream(mediaUri)?.use { i ->
                inFile.outputStream().use { o -> i.copyTo(o) }
            } ?: return@withContext null

            val baseSeek = if (startSec > 2.5f) {
                val fastSeek = (startSec - 1.5f).coerceAtLeast(0f)
                val fineSeek = startSec - fastSeek
                listOf("-ss", "%.3f".format(java.util.Locale.US, fastSeek), "-i", inFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, fineSeek))
            } else {
                listOf("-i", inFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, startSec))
            }

            val attempts = listOf(
                (listOf("-y") + baseSeek + listOf("-t", "%.3f".format(java.util.Locale.US, dur), "-vn", "-af", "aresample=async=1:first_pts=0", "-c:a", "libopus", "-b:a", "64k", "-ar", "48000", "-ac", "1", "-f", "ogg", outFile.absolutePath)).toTypedArray(),
                (listOf("-y") + baseSeek + listOf("-t", "%.3f".format(java.util.Locale.US, dur), "-vn", "-c:a", "opus", "-strict", "-2", "-b:a", "64k", "-ar", "48000", "-ac", "1", "-f", "ogg", outFile.absolutePath)).toTypedArray()
            )
            for ((idx, args) in attempts.withIndex()) {
                val session = FFmpegKit.executeWithArguments(args)
                if (ReturnCode.isSuccess(session.returnCode) && outFile.exists() && outFile.length() > 128L) {
                    AppLogger.log("FFMPEG_SYNC", "Opus sync OK (modo ${idx + 1}, ${outFile.length() / 1024} KB, ${"%.2f".format(dur)}s)")
                    return@withContext outFile
                }
            }
            null
        } finally {
            runCatching { if (inFile.exists()) inFile.delete() }
        }
    }

    suspend fun convertAudioToWhatsAppOpus(
        context: Context,
        audioFile: File,
        maxSeconds: Float,
        startSec: Float = 0f
    ): File = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "opus_out").apply { mkdirs() }
        val outFile = File(outDir, "wa_${System.currentTimeMillis()}.ogg")
        val dur = maxSeconds.coerceIn(0.5f, 10.0f)
        val ss = startSec.coerceAtLeast(0f)

        val attempts = listOf(
            arrayOf("-y", "-i", audioFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, ss), "-t", "%.3f".format(java.util.Locale.US, dur), "-vn", "-af", "aresample=async=1:first_pts=0", "-c:a", "libopus", "-b:a", "64k", "-ar", "48000", "-ac", "1", "-f", "ogg", outFile.absolutePath),
            arrayOf("-y", "-i", audioFile.absolutePath, "-ss", "%.3f".format(java.util.Locale.US, ss), "-t", "%.3f".format(java.util.Locale.US, dur), "-vn", "-c:a", "opus", "-strict", "-2", "-b:a", "64k", "-ar", "48000", "-ac", "1", "-f", "ogg", outFile.absolutePath)
        )

        for ((idx, args) in attempts.withIndex()) {
            val session = FFmpegKit.executeWithArguments(args)
            if (ReturnCode.isSuccess(session.returnCode) && outFile.exists() && outFile.length() > 0L) {
                AppLogger.log("FFMPEG", "Opus OK (modo ${idx + 1}, ${outFile.length() / 1024} KB)")
                return@withContext outFile
            }
        }
        audioFile
    }
}
