package com.stiksound.studio.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Local micro-server on 127.0.0.1:8788 so the Public Bot (Node.js)
 * converts images to 512x512 WebP with EXIF and videos to animated WebP + Opus
 * using the same fast native Android engine.
 */
object LocalBotMediaServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    fun ensureStarted(context: Context) {
        if (running) return
        running = true
        val appCtx = context.applicationContext
        scope.launch {
            while (running) {
                try {
                    val ss = ServerSocket().apply {
                        reuseAddress = true
                        bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), 8788), 32)
                    }
                    serverSocket = ss
                    AppLogger.log("BOT_WORKER", "Media worker active on 127.0.0.1:8788 (foreground process)")
                    while (running && !ss.isClosed) {
                        val client = ss.accept()
                        launch { handleClient(appCtx, client) }
                    }
                } catch (e: Throwable) {
                    if (!running) break
                    AppLogger.log("BOT_WORKER", "Retrying bind 127.0.0.1:8788: ${e.message}")
                    kotlinx.coroutines.delay(500)
                } finally {
                    runCatching { serverSocket?.close() }
                    serverSocket = null
                }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    /**
     * !hd: prepares a video received as a document to send back as an MP4 video message
     * WITHOUT quality loss. It never re-encodes the video:
     * - MP4/M4V con H.264/HEVC + AAC (o sin audio) -> returns the same file, byte for byte.
     * - Other containers (MKV/MOV/...) with H.264/HEVC -> stream-copy remux (audio to AAC only if not AAC).
     * - Dolby Vision (iPhone HDR): Android reports "video/dolby-vision"; underneath it is a
     *   10-bit HEVC/HLG base layer plus Dolby Vision RPU metadata. A lossless remux to plain
     *   HEVC was tried first (v17.0.2) and WhatsApp on the bot phone still could not decode
     *   the picture (audio played over a placeholder), because WhatsApp playback needs
     *   8-bit H.264. So Dolby Vision is transcoded once to high-quality H.264 SDR
     *   (tone-mapped from HLG, high bitrate, original FPS, resolution kept up to 1920px) which
     *   plays on every WhatsApp client. This is the one !hd case that re-encodes.
     * - Any other video codec -> "unsupported" plan (cannot be sent losslessly).
     */
    private fun prepareHdVideo(inFile: File): JSONObject {
        if (!inFile.exists()) error("Temporary video not found")
        StickerProcessTracker.start("Bot · HD Video", "Analyzing", 0.05f, isBot = true)

        var vMime = ""
        var aMime = ""
        runCatching {
            val ex = android.media.MediaExtractor()
            try {
                ex.setDataSource(inFile.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val mime = ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (vMime.isEmpty() && mime.startsWith("video/")) vMime = mime
                    else if (aMime.isEmpty() && mime.startsWith("audio/")) aMime = mime
                }
            } finally {
                ex.release()
            }
        }
        if (vMime.isEmpty()) error("Could not read the video (unsupported format)")

        val isH264 = vMime == "video/avc"
        val isDolbyVision = vMime == "video/dolby-vision"
        // Dolby Vision from iPhone is an HEVC base layer + RPU metadata: remuxable losslessly.
        val isHevc = vMime == "video/hevc" || isDolbyVision
        if (!isH264 && !isHevc) {
            StickerProcessTracker.complete("Bot · HD Video", "Unsupported codec: $vMime", isBot = true)
            return JSONObject().put("ok", true).put("plan", "unsupported").put("videoMime", vMime)
        }

        var width = 0
        var height = 0
        var durationMs = 0L
        var thumbFile: File? = null
        runCatching {
            val mmr = android.media.MediaMetadataRetriever()
            try {
                mmr.setDataSource(inFile.absolutePath)
                width = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                durationMs = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (rotation == 90 || rotation == 270) { val t = width; width = height; height = t }
                runCatching {
                    val frame = mmr.getFrameAtTime(
                        minOf(1_000_000L, durationMs * 500L),
                        android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                    if (frame != null) {
                        val tw = 320
                        val th = (frame.height * tw / frame.width.coerceAtLeast(1)).coerceAtLeast(1)
                        val small = android.graphics.Bitmap.createScaledBitmap(frame, tw, th, true)
                        val tf = File(inFile.parentFile, "bot_hd_thumb_${System.currentTimeMillis()}.jpg")
                        tf.outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it) }
                        if (small !== frame) small.recycle()
                        frame.recycle()
                        thumbFile = tf
                    }
                }
            } finally {
                runCatching { mmr.release() }
            }
        }
        val durationSec = durationMs / 1000.0
        val audioIsAac = aMime.isEmpty() || aMime == "audio/mp4a-latm"

        // Real MP4 container: "ftyp" box with a brand other than QuickTime ("qt  ").
        val isMp4Container = runCatching {
            val head = ByteArray(12)
            val n = inFile.inputStream().use { it.read(head) }
            n == 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp" &&
                String(head, 8, 4, Charsets.US_ASCII) != "qt  "
        }.getOrDefault(false)

        fun result(out: File, plan: String): JSONObject {
            AppLogger.log("BOT_HD", "plan=$plan; v=$vMime; a=${aMime.ifEmpty { "-" }}; ${width}x$height; ${"%.1f".format(durationSec)}s; out=${out.length() / 1024}KiB")
            StickerProcessTracker.complete("Bot · HD video sent", "${out.length() / (1024 * 1024)} MiB", isBot = true)
            return JSONObject()
                .put("ok", true)
                .put("plan", plan)
                .put("outputPath", out.absolutePath)
                .put("thumbPath", thumbFile?.absolutePath ?: "")
                .put("width", width)
                .put("height", height)
                .put("durationSec", durationSec)
        }

        // Already MP4 H.264/HEVC + AAC: send the same file without touching a byte.
        // Dolby Vision must never pass through: WhatsApp can't play the dvh1/RPU stream,
        // so it always goes through the H.264 conversion below.
        if (isMp4Container && audioIsAac && !isDolbyVision) {
            return result(inFile, "passthrough")
        }

        val out = File(inFile.parentFile, "bot_hd_out_${System.currentTimeMillis()}.mp4")
        val plan = when {
            isDolbyVision && audioIsAac -> "dolby-vision-h264"
            isDolbyVision -> "dolby-vision-h264+aac"
            audioIsAac -> "remux"
            else -> "remux+aac"
        }

        var lastFfmpegError = ""
        fun runFfmpeg(args: List<String>, label: String): Boolean {
            runCatching { if (out.exists()) out.delete() }
            val session = FFmpegKit.executeWithArguments(args.toTypedArray())
            val ok = ReturnCode.isSuccess(session.returnCode) && out.exists() && out.length() >= 1024L
            if (!ok) {
                lastFfmpegError = session.output.orEmpty().trim().lines()
                    .lastOrNull { it.isNotBlank() }?.take(200).orEmpty()
                AppLogger.log(
                    "BOT_HD",
                    "FFmpeg failed (plan=$plan, $label, rc=${session.returnCode}): " +
                        session.output.orEmpty().takeLast(400)
                )
                runCatching { if (out.exists()) out.delete() }
            }
            return ok
        }

        fun audioArgs(): List<String> = when {
            aMime.isEmpty() -> emptyList()
            audioIsAac -> listOf("-c:a", "copy")
            else -> listOf("-c:a", "aac", "-b:a", "256k", "-ac", "2")
        }

        // Remux without re-encoding the video (same frames, same FPS, same resolution).
        fun runRemux(): Boolean {
            val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn", "-c:v", "copy")
            if (isHevc) args += listOf("-tag:v", "hvc1")
            args += audioArgs()
            args += listOf("-movflags", "+faststart", out.absolutePath)
            return runFfmpeg(args, "remux")
        }

        // Dolby Vision -> H.264 SDR. WhatsApp's player cannot decode 10-bit HEVC/HLG on
        // many phones (v17.0.2's lossless HEVC remux played audio over a placeholder), so
        // convert once at high quality: tone-map HLG to SDR bt709, 8-bit yuv420p,
        // original FPS, resolution kept up to a 1920px box (4K is scaled to 1080p-class
        // so phones can actually decode it).
        //
        // Encoder choice matters, learned the hard way:
        // - v17.0.3 used libx264 with the LGPL ffmpeg-kit-full, which does not include
        //   it (GPL-only): every attempt failed with "Unknown encoder 'libx264'".
        // - v17.0.4 used h264_mediacodec: it produced a file, but WhatsApp rejected it
        //   ("something is wrong with the video file", grey thumbnail).
        // So the app now ships ffmpeg-kit-full-gpl and libx264 goes first — it produces
        // the most compatible H.264 (High profile, level 4.2). MediaCodec/OpenH264 stay
        // as fallbacks. Filter chains likewise fall back if zscale/tonemap/colorspace
        // are missing; the plain chain always works (flatter colours).
        fun runDolbyVisionTranscode(): Boolean {
            val scale = "scale=w='min(1920,iw)':h='min(1920,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2"
            val filterChains = listOf(
                "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv,format=yuv420p,$scale",
                "colorspace=all=bt709:iall=bt2020:fast=0,format=yuv420p,$scale",
                "format=yuv420p,$scale"
            )
            // H.264 needs roughly twice the HEVC bitrate for the same quality; floor at
            // 6 Mbps so short/low-bitrate clips still look clean, cap at 16 Mbps.
            val inputBps = if (durationSec > 0) (inFile.length() * 8.0 / durationSec).toLong() else 4_000_000L
            val targetBps = (inputBps * 2).coerceIn(6_000_000L, 16_000_000L)
            val encoders = listOf(
                "libx264" to listOf(
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "18",
                    "-profile:v", "high", "-level:v", "4.2", "-g", "60"
                ),
                "h264_mediacodec" to listOf("-c:v", "h264_mediacodec", "-b:v", targetBps.toString()),
                "libopenh264" to listOf("-c:v", "libopenh264", "-b:v", targetBps.toString(), "-profile:v", "high")
            )
            for ((encoderName, encoderArgs) in encoders) {
                for ((index, vf) in filterChains.withIndex()) {
                    val args = mutableListOf(
                        "-y", "-i", inFile.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn",
                        "-vf", vf
                    )
                    args += encoderArgs
                    args += listOf(
                        "-pix_fmt", "yuv420p",
                        "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709"
                    )
                    if (aMime.isNotEmpty()) {
                        args += listOf("-c:a", "aac", "-b:a", "192k", "-ac", "2", "-ar", "48000")
                    }
                    args += listOf("-movflags", "+faststart", out.absolutePath)
                    if (runFfmpeg(args, "dolby-vision $encoderName chain ${index + 1}/${filterChains.size}")) return true
                }
            }
            return false
        }

        StickerProcessTracker.update("Bot · HD Video", plan, 0.30f, isBot = true)
        val prepareOk = if (isDolbyVision) runDolbyVisionTranscode() else runRemux()
        if (!prepareOk) {
            error(
                "FFmpeg could not prepare the video (plan=$plan)" +
                    if (lastFfmpegError.isNotEmpty()) ": $lastFfmpegError" else ""
            )
        }

        if (isDolbyVision) {
            // The thumbnail grabbed from the Dolby Vision input comes out grey/blank;
            // take a real frame from the converted H.264 output instead.
            runCatching {
                val tf = File(inFile.parentFile, "bot_hd_thumb_${System.currentTimeMillis()}.jpg")
                val thumbSession = FFmpegKit.executeWithArguments(
                    arrayOf(
                        "-y", "-ss", "1", "-i", out.absolutePath, "-frames:v", "1",
                        "-vf", "scale=320:-2", "-q:v", "5", tf.absolutePath
                    )
                )
                if (ReturnCode.isSuccess(thumbSession.returnCode) && tf.exists() && tf.length() > 0L) {
                    thumbFile?.let { old -> runCatching { if (old.exists()) old.delete() } }
                    thumbFile = tf
                } else {
                    runCatching { if (tf.exists()) tf.delete() }
                }
            }
        }

        // Verify what we are about to send: log the output codec so a still-Dolby-Vision
        // result is visible in logs instead of failing silently inside WhatsApp.
        runCatching {
            val ex = android.media.MediaExtractor()
            try {
                ex.setDataSource(out.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val mime = ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        AppLogger.log("BOT_HD", "output video mime=$mime (input=$vMime, plan=$plan)")
                        break
                    }
                }
            } finally {
                ex.release()
            }
        }
        return result(out, plan)
    }

    private suspend fun handleClient(context: Context, socket: Socket) {
        val pm = runCatching { context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager }.getOrNull()
        val wakeLock = runCatching {
            pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "WAudioSticker:BotMediaWorker")?.apply {
                setReferenceCounted(false)
                acquire(120_000L)
            }
        }.getOrNull()
        val wifiLock = runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            val mode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wm?.createWifiLock(mode, "WAudioSticker:BotWifiWorker")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val prevPriority = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrDefault(0)
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE) }
        try {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val requestStartedAt = System.currentTimeMillis()
            val reqLine = reader.readLine() ?: return
            val path = reqLine.split(" ").getOrNull(1) ?: "/"
            AppLogger.log("BOT_HTTP_START", "Ruta=$path; remote=${s.remoteSocketAddress}; request=$reqLine")
            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            val bodyChars = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val r = reader.read(bodyChars, read, contentLength - read)
                if (r <= 0) break
                read += r
            }
            val bodyJson = runCatching { JSONObject(String(bodyChars)) }.getOrDefault(JSONObject())
            AppLogger.log("BOT_HTTP_BODY", "Ruta=$path; contentLength=$contentLength; bytesLeidos=$read")

            val respJson = runCatching {
                when (path) {
                    "/convert-image" -> {
                        val inFile = File(bodyJson.optString("inputPath"))
                        if (!inFile.exists()) error("Imagen temporal no encontrada")
                        val mode = bodyJson.optString("mode", "normal")
                        val raw = BitmapFactory.decodeFile(inFile.absolutePath) ?: error("Invalid image")
                        val cfg = StickerEditConfig(
                            cropMode = if (mode == "circle") CropMode.CIRCLE else CropMode.SQUARE
                        )
                        val rendered = StickerImageProcessor.renderFinalSticker(raw, cfg)
                        raw.recycle()
                        val outFile = StickerImageProcessor.saveAsWebP(context, rendered, "bot_out_${System.currentTimeMillis()}.webp", "WAudioSticker", "WAudioSticker", "")
                        rendered.recycle()
                        JSONObject().put("ok", true).put("webpPath", outFile.absolutePath)
                    }
                    "/probe-video" -> {
                        val inFile = File(bodyJson.optString("inputPath"))
                        if (!inFile.exists()) error("Temporary video not found")
                        val durationSec = runCatching {
                            val mmr = android.media.MediaMetadataRetriever()
                            mmr.setDataSource(inFile.absolutePath)
                            val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
                            mmr.release()
                            (ms / 1000.0).coerceAtLeast(0.5)
                        }.getOrDefault(5.0)
                        JSONObject().put("ok", true).put("durationSec", durationSec)
                    }
                    "/convert-video" -> {
                        val inFile = File(bodyJson.optString("inputPath"))
                        if (!inFile.exists()) error("Temporary video not found")
                        val withSound = bodyJson.optBoolean("withSound", true)
                        val isGif = bodyJson.optBoolean("isGif", false)
                        val mode = bodyJson.optString("mode", "normal")
                        AppLogger.log("BOT_VIDEO_START", "Entrada=${inFile.name}; size=${inFile.length()}B; withSound=$withSound; isGif=$isGif; mode=$mode")
                        val cfg = StickerEditConfig(
                            cropMode = if (mode == "circle") CropMode.CIRCLE else CropMode.SQUARE
                        )
                        val uri = Uri.fromFile(inFile)
                        val mediaDurationSec = runCatching {
                            val mmr = android.media.MediaMetadataRetriever()
                            try {
                                mmr.setDataSource(inFile.absolutePath)
                                val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10000L
                                (ms / 1000f).coerceAtLeast(0.5f)
                            } finally {
                                mmr.release()
                            }
                        }.getOrDefault(10f).coerceAtLeast(0.5f)
                        val requestedStart = bodyJson.optDouble("startSec", 0.0).toFloat().coerceAtLeast(0f)
                        val startSec = requestedStart.coerceAtMost((mediaDurationSec - 0.5f).coerceAtLeast(0f))
                        val reqEnd = bodyJson.optDouble("endSec", -1.0).toFloat()
                        val maxEndSec = minOf(mediaDurationSec, startSec + 10f)
                        val endSec = if (reqEnd > startSec + 0.4f) {
                            reqEnd.coerceAtMost(maxEndSec)
                        } else {
                            maxEndSec
                        }
                        val segDur = (endSec - startSec).coerceIn(0.5f, 10f)
                        val botMotorV2 = runCatching { File(context.filesDir, "bot_motor_v2.flag").readText().trim() == "1" }.getOrDefault(false)
                        val (webp, syncedOpus) = if (botMotorV2 && SimpleStickerNativeEncoder.isAvailable()) {
                            // Full Engine v2 (Simple-Sticker): MediaCodec audio first (for sound-sha256), then AnimatedWebpEncoder
                            val v2Audio = if (withSound) {
                                runCatching {
                                    SimpleStickerNativeEncoder.extractAudioWithMotorV2(context, uri, startSec, segDur, isBotJob = true)
                                }.getOrNull()
                            } else null
                            val v2Webp = SimpleStickerNativeEncoder.convertVideoOrGifWithMotorV2(
                                context, uri, isGif, startSec, endSec, cfg, "WAudioSticker", "WAudioSticker", "",
                                isBotJob = true, withAudioPreset = (v2Audio != null), audioOggForSha256 = v2Audio
                            )
                            v2Webp to v2Audio
                        } else {
                            coroutineScope {
                                val webpDef = async {
                                    FFmpegMediaConverter.convertVideoOrGifToAnimatedWebP(
                                        context, uri, isGif, startSec, endSec, cfg, "WAudioSticker", "WAudioSticker", "",
                                        useMotorV2 = false, isBotJob = true
                                    )
                                }
                                val opusDef = if (withSound) {
                                    async {
                                        runCatching {
                                            FFmpegMediaConverter.extractSyncedOpusFromVideo(context, uri, startSec, segDur)
                                        }.getOrNull()
                                    }
                                } else null
                                val w = webpDef.await()
                                if (withSound) StickerProcessTracker.update("Bot · Audio", "${"%.1f".format(segDur)} s", 0.90f, isBot = true)
                                val a = opusDef?.await()
                                w to a
                            }
                        }
                        val audioPath = if (syncedOpus != null && syncedOpus.exists()) syncedOpus.absolutePath else ""
                        val botElapsed = System.currentTimeMillis() - requestStartedAt
                        AppLogger.log("BOT_VIDEO_DONE", "OK · WebP=${webp.length()}B; Opus=${syncedOpus?.length() ?: 0L}B; duration=${"%.2f".format(segDur)}s; total=${botElapsed}ms")
                        StickerProcessTracker.complete("Bot · Sticker sent", "${webp.length() / 1024} KiB", isBot = true)
                        JSONObject().put("ok", true).put("webpPath", webp.absolutePath).put("audioPath", audioPath).put("durationSec", segDur.toDouble())
                    }
                    "/convert-image-audio" -> {
                        val imgFile = File(bodyJson.optString("imagePath"))
                        val audFile = File(bodyJson.optString("audioPath"))
                        if (!imgFile.exists() || !audFile.exists()) error("Falta imagen o audio temporal")
                        val raw = BitmapFactory.decodeFile(imgFile.absolutePath) ?: error("Invalid image")
                        val rendered = StickerImageProcessor.renderFinalSticker(raw, StickerEditConfig())
                        raw.recycle()
                        val outWebp = StickerImageProcessor.saveAsWebP(context, rendered, "bot_sa_${System.currentTimeMillis()}.webp", "WAudioSticker", "WAudioSticker", "")
                        rendered.recycle()
                        val audioDurationSec = runCatching {
                            val mmr = android.media.MediaMetadataRetriever()
                            try {
                                mmr.setDataSource(audFile.absolutePath)
                                val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10000L
                                (ms / 1000f).coerceIn(0.5f, 10f)
                            } finally {
                                mmr.release()
                            }
                        }.getOrDefault(10f).coerceIn(0.5f, 10f)
                        val opus = FFmpegMediaConverter.convertAudioToWhatsAppOpus(context, audFile, audioDurationSec)
                        JSONObject().put("ok", true).put("webpPath", outWebp.absolutePath).put("audioPath", opus.absolutePath).put("durationSec", audioDurationSec.toDouble())
                    }
                    "/prepare-hd-video" -> {
                        // Un remux grande puede superar los 120 s del WakeLock por defecto.
                        runCatching { wakeLock?.acquire(30 * 60_000L) }
                        prepareHdVideo(File(bodyJson.optString("inputPath")))
                    }
                    else -> JSONObject().put("ok", false).put("error", "Ruta desconocida")
                }
            }.getOrElse { error ->
                AppLogger.error("BOT_HTTP_ERROR", "Route failed $path", error)
                StickerProcessTracker.fail("Bot · Error", error.message ?: error.javaClass.simpleName, isBot = true)
                JSONObject().put("ok", false).put("error", error.message ?: "Error interno")
            }

            val bytes = respJson.toString().toByteArray(Charsets.UTF_8)
            AppLogger.log("BOT_HTTP_DONE", "Ruta=$path; total=${System.currentTimeMillis() - requestStartedAt}ms; response=${bytes.size}B; ok=${respJson.optBoolean("ok", false)}")
            val crlf = "${13.toChar()}${10.toChar()}"
            val httpResp = "HTTP/1.1 200 OK${crlf}Content-Type: application/json${crlf}Content-Length: ${bytes.size}${crlf}Connection: close${crlf}${crlf}"
            s.getOutputStream().write(httpResp.toByteArray(Charsets.US_ASCII))
            s.getOutputStream().write(bytes)
            s.getOutputStream().flush()
        }
        } finally {
            runCatching { android.os.Process.setThreadPriority(prevPriority) }
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
            runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
        }
    }
}
