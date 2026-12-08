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
 * Micro-servidor local en 127.0.0.1:8788 para que el Bot Público (Node.js)
 * convierta imágenes a WebP 512x512 con EXIF y videos a WebP animado + Opus
 * usando el mismo motor rápido nativo de Android.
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
     * - MP4/M4V with H.264/HEVC + AAC (or no audio) -> returns the same file, byte for byte.
     * - Dolby Vision Profile 8 (HDR10/HLG-compatible HEVC base, e.g. iPhone 8.4) -> stream-copy remux to hvc1.
     * - Other containers (MKV/MOV/...) with H.264/HEVC -> stream-copy remux (audio to AAC only if not AAC).
     * - Any other video codec -> "unsupported" plan (cannot be sent losslessly).
     */
    private fun prepareHdVideo(inFile: File, downscale1080: Boolean = false): JSONObject {
        if (!inFile.exists()) error("Temporary video not found")
        StickerProcessTracker.start("Bot · HD Video", "Analyzing", 0.05f, isBot = true)

        var vMime = ""
        var aMime = ""
        var vProfile = -1
        var vTransfer = -1
        var vFps = 0
        runCatching {
            val ex = android.media.MediaExtractor()
            try {
                ex.setDataSource(inFile.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val format = ex.getTrackFormat(i)
                    val mime = format.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (vMime.isEmpty() && mime.startsWith("video/")) {
                        vMime = mime
                        vProfile = runCatching { format.getInteger(android.media.MediaFormat.KEY_PROFILE) }.getOrDefault(-1)
                        vTransfer = runCatching { format.getInteger(android.media.MediaFormat.KEY_COLOR_TRANSFER) }.getOrDefault(-1)
                        vFps = runCatching { format.getInteger(android.media.MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0)
                    } else if (aMime.isEmpty() && mime.startsWith("audio/")) aMime = mime
                }
            } finally {
                ex.release()
            }
        }
        if (vMime.isEmpty()) error("Could not read the video (unsupported format)")

        val isH264 = vMime == "video/avc"
        val isDolbyVision = vMime == "video/dolby-vision"
        // Profile 8 = single-layer HEVC with an HDR10-compatible (8.1) or HLG-compatible (8.4, iPhone) base.
        // It can be repackaged as hvc1 with stream copy: same frames/FPS/resolution.
        // Other profiles (5 with no compatible base, dual-layer 7) cannot be sent without losing quality/color.
        val isDvProfile8 = isDolbyVision &&
            vProfile == android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt
        val isHevc = vMime == "video/hevc" || isDvProfile8
        if (!isH264 && !isHevc && !(downscale1080 && !isDolbyVision)) {
            StickerProcessTracker.complete("Bot · HD Video", "Unsupported codec: $vMime", isBot = true)
            return JSONObject().put("ok", true).put("plan", "unsupported")
                .put("videoMime", vMime).put("videoProfile", vProfile).put("videoTransfer", vTransfer)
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
            AppLogger.log("BOT_HD", "plan=$plan; v=$vMime; profile=$vProfile; transfer=$vTransfer; a=${aMime.ifEmpty { "-" }}; ${width}x$height; ${"%.1f".format(durationSec)}s; out=${out.length() / 1024}KiB")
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

        // !hd1080: shrink 2K/4K (or >60fps) video to max 1080p60 so WhatsApp plays it as HD
        // and the file uploads much faster. HDR/Dolby Vision Profile 8 stays HEVC 10-bit with
        // its color metadata; SDR becomes H.264. Already-1080p60 video falls through to lossless.
        val boxW = if (width >= height) 1920 else 1080
        val boxH = if (width >= height) 1080 else 1920
        if (downscale1080 && width > 0 && height > 0 && (width > boxW || height > boxH || vFps > 60)) {
            val out = File(inFile.parentFile, "bot_hd1080_out_${System.currentTimeMillis()}.mp4")
            val isHdr = isDolbyVision || vTransfer == 6 || vTransfer == 7
            val vf = "scale=w='if(gt(iw,ih),min(1920,iw),min(1080,iw))':h=-2,fps=60"
            val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn", "-vf", vf)
            if (isHdr) {
                args += listOf("-c:v", "libx265", "-crf", "20", "-preset", "medium", "-pix_fmt", "yuv420p10le", "-tag:v", "hvc1",
                    "-color_primaries", "bt2020", "-colorspace", "bt2020nc",
                    "-color_trc", if (vTransfer == 6) "smpte2084" else "arib-std-b67")
            } else {
                args += listOf("-c:v", "libx264", "-crf", "18", "-preset", "medium", "-pix_fmt", "yuv420p", "-profile:v", "high")
            }
            if (aMime.isNotEmpty()) {
                args += if (audioIsAac) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "192k")
            }
            args += listOf("-movflags", "+faststart", out.absolutePath)
            StickerProcessTracker.update("Bot · HD Video", "downscale-1080p60", 0.30f, isBot = true)
            val session = FFmpegKit.executeWithArguments(args.toTypedArray())
            if (!ReturnCode.isSuccess(session.returnCode) || !out.exists() || out.length() < 1024L) {
                runCatching { if (out.exists()) out.delete() }
                AppLogger.log("BOT_HD", "FFmpeg failed (plan=downscale-1080p60, rc=${session.returnCode}): ${session.output.orEmpty().takeLast(400)}")
                error("FFmpeg could not downscale the video to 1080p")
            }
            val scaleFactor = minOf(boxW.toDouble() / width, boxH.toDouble() / height, 1.0)
            width = (width * scaleFactor).toInt() / 2 * 2
            height = (height * scaleFactor).toInt() / 2 * 2
            return result(out, "downscale-1080p60")
        }

        // Already MP4 H.264/HEVC + AAC: send the same file without touching a byte.
        // Dolby Vision is always repackaged to hvc1 so WhatsApp plays it as HEVC/HDR.
        if (!isDolbyVision && isMp4Container && audioIsAac) {
            return result(inFile, "passthrough")
        }

        // Remux without re-encoding the video (same frames, same FPS, same resolution).
        val out = File(inFile.parentFile, "bot_hd_out_${System.currentTimeMillis()}.mp4")
        val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn", "-c:v", "copy")
        if (isDvProfile8) args += listOf("-strict", "unofficial", "-tag:v", "hvc1")
        else if (isHevc) args += listOf("-tag:v", "hvc1")
        if (aMime.isNotEmpty()) {
            args += if (audioIsAac) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "256k")
        }
        args += listOf("-movflags", "+faststart", out.absolutePath)
        val plan = when {
            isDvProfile8 && audioIsAac -> "remux-dolby-vision"
            isDvProfile8 -> "remux-dolby-vision+aac"
            audioIsAac -> "remux"
            else -> "remux+aac"
        }

        StickerProcessTracker.update("Bot · HD Video", plan, 0.30f, isBot = true)
        val session = FFmpegKit.executeWithArguments(args.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode) || !out.exists() || out.length() < 1024L) {
            runCatching { if (out.exists()) out.delete() }
            AppLogger.log("BOT_HD", "FFmpeg failed (plan=$plan, rc=${session.returnCode}): ${session.output.orEmpty().takeLast(400)}")
            error("FFmpeg could not prepare the video (plan=$plan)")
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
            AppLogger.log("BOT_HTTP_START", "Route=$path; remote=${s.remoteSocketAddress}; request=$reqLine")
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
            AppLogger.log("BOT_HTTP_BODY", "Route=$path; contentLength=$contentLength; bytesRead=$read")

            val respJson = runCatching {
                when (path) {
                    "/convert-image" -> {
                        val inFile = File(bodyJson.optString("inputPath"))
                        if (!inFile.exists()) error("Temporary image not found")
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
                        AppLogger.log("BOT_VIDEO_START", "Input=${inFile.name}; size=${inFile.length()}B; withSound=$withSound; isGif=$isGif; mode=$mode")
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
                            // Engine v2 completo (Simple-Sticker): audio MediaCodec primero (para sound-sha256) y luego AnimatedWebpEncoder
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
                        if (!imgFile.exists() || !audFile.exists()) error("Missing temporary image or audio")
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
                        prepareHdVideo(File(bodyJson.optString("inputPath")), bodyJson.optBoolean("downscale1080", false))
                    }
                    else -> JSONObject().put("ok", false).put("error", "Ruta desconocida")
                }
            }.getOrElse { error ->
                AppLogger.error("BOT_HTTP_ERROR", "Route failed $path", error)
                StickerProcessTracker.fail("Bot · Error", error.message ?: error.javaClass.simpleName, isBot = true)
                JSONObject().put("ok", false).put("error", error.message ?: "Error interno")
            }

            val bytes = respJson.toString().toByteArray(Charsets.UTF_8)
            AppLogger.log("BOT_HTTP_DONE", "Route=$path; total=${System.currentTimeMillis() - requestStartedAt}ms; response=${bytes.size}B; ok=${respJson.optBoolean("ok", false)}")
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
