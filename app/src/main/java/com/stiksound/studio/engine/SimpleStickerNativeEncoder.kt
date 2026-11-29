package com.stiksound.studio.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Motor v2: Porteo íntegro y sin recortes del motor de racconrad/Simple-Sticker:
 * - StickerRules exactos (512px, 500 KiB estricto, 10s máx, 500ms mín, 950 KB máx Ogg)
 * - AnimatedWebpEncoder: decodificación secuencial por hardware MediaMetadataRetriever.getFramesAtIndex
 *   (DECODE_BATCH = 24), caché RGBA en memoria y escalera EXACTA de Simple-Sticker sin modificaciones:
 *     SMALLER (con audio): 10 FPS q=52 -> 8 FPS q=38 -> 6 FPS q=26 -> 6 FPS q=20
 *     AUTO    (sin audio): 15 FPS q=75 -> 12 FPS q=58 -> 10 FPS q=44 -> 8 FPS q=30 -> 6 FPS q=20
 * - SoundStickerMaker: OpusEncoder por MediaCodec + OggOpus + sound-sha256 en EXIF
 * - Respeta exactamente los límites y mensajes originales de Simple-Sticker
 *   ("El sticker pesa demasiado. Acorta el clip.", "El clip no tiene audio.", etc.).
 */
object SimpleStickerNativeEncoder {
    private const val STICKER_SIZE_PX = 512
    private const val ANIMATED_MAX_BYTES = 500 * 1024
    private const val ANIMATED_MAX_DURATION_MS = 10_000L
    private const val MIN_CLIP_DURATION_MS = 500L
    private const val MIN_FRAME_DURATION_MS = 8
    private const val DEFAULT_ZERO_DELAY_FALLBACK_MS = 40
    private const val MAX_OGG_BYTES = 950_000
    private const val READ_SHARE = 0.55f
    private const val DECODE_BATCH = 24

    private val jniLoaded: Boolean = runCatching {
        System.loadLibrary("webp_anim_jni")
        true
    }.getOrElse { err ->
        AppLogger.log("MOTOR_V2", "JNI webp_anim_jni no disponible: ${err.message}")
        false
    }

    fun isAvailable(): Boolean = jniLoaded

    private external fun nativeEncodeRgbaFrames(
        width: Int,
        height: Int,
        frameBytes: Array<ByteArray>,
        durationsMs: IntArray,
        quality: Int
    ): ByteArray?

    private data class Attempt(val fps: Int, val quality: Int)
    private data class EncodedFrameInput(val rgbaPixels: ByteArray, val durationMs: Int)

    private fun normalizeFrameDelayMs(delayMs: Int): Int = when {
        delayMs <= 0 -> DEFAULT_ZERO_DELAY_FALLBACK_MS
        delayMs < MIN_FRAME_DURATION_MS -> MIN_FRAME_DURATION_MS
        else -> delayMs
    }

    private fun bitmapToRgba(bitmap: Bitmap): ByteArray {
        val target = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val buffer = ByteBuffer.allocate(target.width * target.height * 4)
        target.copyPixelsToBuffer(buffer)
        if (target !== bitmap) runCatching { target.recycle() }
        return buffer.array()
    }

    private fun decodeSequentially(
        retriever: MediaMetadataRetriever,
        startMs: Long,
        stepMs: Int,
        count: Int,
        onFrame: (index: Int, bitmap: Bitmap, delivered: Int) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        runCatching {
            val total = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                ?: return
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: return
            if (total <= 1 || durationMs <= 0L) return
            val fps = total * 1000.0 / durationMs
            val needed = IntArray(count) { i ->
                ((startMs + i.toLong() * stepMs) / 1000.0 * fps).roundToInt().coerceIn(0, total - 1)
            }
            var next = 0
            var index = needed.first()
            val last = needed.last()
            while (index <= last && next < count) {
                val batch = retriever.getFramesAtIndex(index, minOf(DECODE_BATCH, last - index + 1))
                if (batch.isEmpty()) return
                try {
                    batch.forEachIndexed { k, bitmap ->
                        while (next < count && needed[next] <= index + k) {
                            onFrame(next, bitmap, next + 1)
                            next++
                        }
                    }
                } finally {
                    batch.forEach { it.recycle() }
                }
                index += batch.size
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    /** Limpia caché temporal del motor desactivado para mantener la app liviana. */
    fun purgeInactiveCache(context: Context, motorV2Active: Boolean) {
        runCatching {
            if (motorV2Active) {
                com.arthenica.ffmpegkit.FFmpegKit.cancel()
                context.cacheDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("fast_frames_") || f.name.startsWith("anim_fast_") || f.name.startsWith("grid_fast_")) {
                        f.deleteRecursively()
                    }
                }
            } else {
                context.cacheDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("motor_v2_")) f.deleteRecursively()
                }
            }
        }
    }

    /**
     * Extrae y codifica audio exactamente como SoundStickerMaker de Simple-Sticker
     * (MediaCodec Opus + OggOpus + límite estricto 950 KB y mensajes exactos).
     */
    suspend fun extractAudioWithMotorV2(
        context: Context,
        mediaUri: Uri,
        startSec: Float,
        durationSec: Float,
        isBotJob: Boolean = false
    ): File = withContext(Dispatchers.Default) {
        val startMs = (startSec.coerceAtLeast(0f) * 1000f).toLong()
        val durMs = (durationSec.coerceIn(0.5f, 10f) * 1000f).toLong().coerceAtMost(ANIMATED_MAX_DURATION_MS)
        StickerProcessTracker.update("Codificando el audio...", "${"%.1f".format(durMs / 1000f)} s", 0.06f, isBot = isBotJob)
        val pcm = SimpleStickerOpusEncoder.decodePcm(context, mediaUri, startMs, durMs)
        check(pcm.size >= SimpleStickerOpusEncoder.RATE / 4) { "El audio del clip es demasiado corto." }
        val seconds = pcm.size.toDouble() / SimpleStickerOpusEncoder.RATE
        val bitrate = (MAX_OGG_BYTES * 8 * 0.9 / seconds).toInt().coerceIn(12_000, 32_000)
        val ogg = SimpleStickerOpusEncoder.encodeOggOpus(pcm, bitrate)
        check(ogg.size <= MAX_OGG_BYTES) { "El audio es demasiado largo. Acorta el clip." }
        val outDir = File(context.cacheDir, "motor_v2_audio").apply { mkdirs() }
        val outFile = File(outDir, "ss_aud_${System.currentTimeMillis()}.ogg")
        outFile.writeBytes(ogg)
        AppLogger.log("MOTOR_V2_AUDIO", "Opus OK: ${ogg.size / 1024} KiB (${"%.2f".format(seconds)}s, ${bitrate / 1000} kbps)")
        outFile
    }

    /**
     * Convierte video a WebP animado usando 100% el algoritmo exacto de Simple-Sticker
     * (AnimatedWebpEncoder + NativeWebpAnimEncoder + StickerRules, sin modificaciones de límites).
     */
    suspend fun convertVideoOrGifWithMotorV2(
        context: Context,
        mediaUri: Uri,
        isGif: Boolean,
        startSec: Float,
        endSec: Float,
        editConfig: StickerEditConfig,
        packName: String,
        author: String,
        emojis: String,
        isBotJob: Boolean = false,
        withAudioPreset: Boolean = true,
        audioOggForSha256: File? = null
    ): File = withContext(Dispatchers.Default) {
        if (!jniLoaded) {
            throw IllegalStateException("Motor v2 (libwebp JNI) no disponible en este dispositivo.")
        }
        val startedAt = System.currentTimeMillis()
        val outDir = File(context.filesDir, "stickers").apply { mkdirs() }
        val outFile = File(outDir, "anim_v2_${System.currentTimeMillis()}.webp")
        StickerCancelController.checkCancelled(isBotJob)
        val workDir = File(context.cacheDir, "motor_v2_${System.currentTimeMillis()}").apply { mkdirs() }
        if (!isBotJob) StickerCancelController.registerTempDir(workDir)

        StickerProcessTracker.start("Leyendo el clip...", "Motor v2 · Simple-Sticker", 0.02f, isBot = isBotJob)
        AppLogger.log("MOTOR_V2", "Inicio Simple-Sticker: start=${"%.2f".format(startSec)}s, end=${"%.2f".format(endSec)}s, audioPreset=$withAudioPreset, bot=$isBotJob")

        val retriever = MediaMetadataRetriever()
        try {
            val directFile = if (mediaUri.scheme == "file") mediaUri.path?.let { File(it) }?.takeIf { it.exists() } else null
            val localFile = directFile ?: File(workDir, if (isGif) "input.gif" else "input.mp4").also { dst ->
                context.contentResolver.openInputStream(mediaUri)?.use { inp -> dst.outputStream().use { out -> inp.copyTo(out) } }
                    ?: throw IllegalStateException("No se pudo leer el clip.")
            }

            retriever.setDataSource(localFile.absolutePath)
            val mediaDurationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
            val safeStart = (startSec * 1000f).toLong().coerceIn(0L, mediaDurationMs)
            val safeEnd = (endSec * 1000f).toLong().coerceIn(safeStart, mediaDurationMs)
                .coerceAtMost((safeStart + ANIMATED_MAX_DURATION_MS).coerceAtMost(mediaDurationMs))
            val clipDurationMs = (safeEnd - safeStart)
                .coerceAtLeast(MIN_CLIP_DURATION_MS)
                .coerceAtMost(ANIMATED_MAX_DURATION_MS)

            // Escalera EXACTA de Simple-Sticker (SMALLER para SoundStickerMaker, AUTO para mudo/GIF)
            val schedule = if (withAudioPreset) {
                listOf(
                    Attempt(fps = 10, quality = 52),
                    Attempt(fps = 8, quality = 38),
                    Attempt(fps = 6, quality = 26),
                    Attempt(fps = 6, quality = 20)
                )
            } else {
                listOf(
                    Attempt(fps = 15, quality = 75),
                    Attempt(fps = 12, quality = 58),
                    Attempt(fps = 10, quality = 44),
                    Attempt(fps = 8, quality = 30),
                    Attempt(fps = 6, quality = 20)
                )
            }

            val baseDelayMs = normalizeFrameDelayMs((1000.0 / schedule.maxOf { it.fps }).roundToInt())
            val baseCount = (clipDurationMs / baseDelayMs).toInt().coerceAtLeast(1)
            val cache = arrayOfNulls<ByteArray>(baseCount)
            val extracted = BooleanArray(baseCount)

            suspend fun composeAndStore(index: Int, rawFrame: Bitmap) {
                val composed = StickerImageProcessor.renderFinalSticker(rawFrame, editConfig)
                try {
                    cache[index] = bitmapToRgba(composed)
                } finally {
                    runCatching { composed.recycle() }
                }
                extracted[index] = true
            }

            StickerProcessTracker.update("Preparando la imagen...", "Leyendo fotogramas", 0.10f, isBot = isBotJob)
            val seqRaw = arrayOfNulls<Bitmap>(baseCount)
            decodeSequentially(retriever, safeStart, baseDelayMs, baseCount) { index, bitmap, done ->
                seqRaw[index] = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val frac = 0.10f + 0.45f * (done.toFloat() / baseCount.toFloat())
                StickerProcessTracker.update("Leyendo fotogramas", "$done/$baseCount", frac, isBot = isBotJob)
            }
            for (i in 0 until baseCount) {
                val bmp = seqRaw[i]
                if (bmp != null) {
                    try { composeAndStore(i, bmp) } finally { runCatching { bmp.recycle() } }
                    seqRaw[i] = null
                }
            }

            suspend fun frameAt(index: Int): ByteArray? {
                if (!extracted[index]) {
                    extracted[index] = true
                    val timeUs = (safeStart + index * baseDelayMs.toLong()) * 1_000L
                    val rawFrame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (rawFrame != null) {
                        try { composeAndStore(index, rawFrame) } finally { runCatching { rawFrame.recycle() } }
                    }
                }
                return cache[index]
            }

            var smallestBytes = Int.MAX_VALUE
            var finalWebp: ByteArray? = null
            var usedFps = 0
            var usedQuality = 0

            for ((attemptIndex, attempt) in schedule.withIndex()) {
                StickerCancelController.checkCancelled(isBotJob)
                val frameDelayMs = normalizeFrameDelayMs((1000.0 / attempt.fps).roundToInt())
                val frameCount = (clipDurationMs / frameDelayMs).toInt().coerceAtLeast(1)
                val inputs = ArrayList<EncodedFrameInput>(frameCount)
                val frac = READ_SHARE + (1f - READ_SHARE) * attemptIndex.toFloat() / schedule.size.toFloat()
                StickerProcessTracker.update(
                    "Codificando imagen (intento ${attemptIndex + 1} de ${schedule.size})",
                    "${attempt.fps} FPS · calidad ${attempt.quality}",
                    frac.coerceAtMost(0.92f),
                    isBot = isBotJob
                )

                for (i in 0 until frameCount) {
                    currentCoroutineContext().ensureActive()
                    val sourceIndex = Math.round(i.toDouble() * frameDelayMs / baseDelayMs).toInt()
                        .coerceIn(0, baseCount - 1)
                    val pixels = frameAt(sourceIndex) ?: continue
                    inputs.add(EncodedFrameInput(pixels, frameDelayMs))
                }
                if (inputs.isEmpty()) continue
                if (inputs.size == 1) {
                    val only = inputs.first()
                    inputs.add(only.copy(rgbaPixels = only.rgbaPixels.clone()))
                }

                currentCoroutineContext().ensureActive()
                val payloads = Array(inputs.size) { idx -> inputs[idx].rgbaPixels }
                val durations = IntArray(inputs.size) { idx -> inputs[idx].durationMs }
                val encStart = System.currentTimeMillis()
                val encoded = nativeEncodeRgbaFrames(STICKER_SIZE_PX, STICKER_SIZE_PX, payloads, durations, attempt.quality)
                    ?: throw IllegalStateException("Native libwebp animated encoding failed")

                AppLogger.log("MOTOR_V2", "Intento ${attemptIndex + 1}/${schedule.size}: ${encoded.size / 1024} KiB (${attempt.fps}fps, q=${attempt.quality}) en ${System.currentTimeMillis() - encStart}ms")
                if (encoded.size < smallestBytes) smallestBytes = encoded.size
                if (encoded.size <= ANIMATED_MAX_BYTES) {
                    finalWebp = encoded
                    usedFps = attempt.fps
                    usedQuality = attempt.quality
                    break
                }
            }

            // Limitación EXACTA sin modificar de Simple-Sticker:
            val webpBytes = finalWebp ?: error("El sticker pesa demasiado. Acorta el clip.")

            // EXIF exacto estilo Simple-Sticker (con sound-sha256 cuando hay audio)
            val meta = JSONObject()
                .put("sticker-pack-id", "com.stiksound.studio.pack")
                .put("sticker-pack-name", packName.ifBlank { "WAudioSticker" })
                .put("sticker-pack-publisher", author.ifBlank { "WAudioSticker" })
                .put("emojis", if (emojis.trim().isNotEmpty()) JSONArray().put(emojis.trim()) else JSONArray())
            if (audioOggForSha256 != null && audioOggForSha256.exists()) {
                val sha = Base64.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(audioOggForSha256.readBytes()),
                    Base64.NO_WRAP
                )
                meta.put("sound-sha256", sha)
            }
            val tagged = runCatching {
                SimpleStickerWebpExif.inject(webpBytes, SimpleStickerWebpExif.whatsAppExif(meta.toString()))
            }.getOrDefault(webpBytes)

            if (tagged.size > ANIMATED_MAX_BYTES) {
                error("El sticker pesa demasiado. Acorta el clip.")
            }

            outFile.writeBytes(tagged)
            val elapsed = (System.currentTimeMillis() - startedAt) / 1000.0
            AppLogger.log("MOTOR_V2", "OK Simple-Sticker: ${outFile.length() / 1024} KiB (${usedFps}fps, q=$usedQuality) en ${"%.2f".format(elapsed)}s")
            StickerProcessTracker.complete("Sticker listo", "${outFile.length() / 1024} KiB · ${usedFps} FPS · Simple-Sticker", isBot = isBotJob)
            outFile
        } catch (err: Throwable) {
            val msg = err.message ?: "Error en Motor v2"
            AppLogger.log("MOTOR_V2_ERR", msg)
            StickerProcessTracker.fail("Motor v2", msg, isBot = isBotJob)
            throw err
        } finally {
            runCatching { retriever.release() }
            if (!isBotJob) StickerCancelController.unregisterTempDir(workDir)
            runCatching { workDir.deleteRecursively() }
        }
    }
}
