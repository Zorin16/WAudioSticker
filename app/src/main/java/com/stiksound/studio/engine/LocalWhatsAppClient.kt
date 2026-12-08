package com.stiksound.studio.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class EngineStatus(
    val running: Boolean = false,
    val connected: Boolean = false,
    val pairingCode: String? = null,
    val botModeEnabled: Boolean = false,
    val botHandledCount: Int = 0,
    val linked: Boolean = false,
    val label: String = "Servidor detenido"
)

object AppLogger {
    private val entries = mutableListOf<String>()
    @Volatile private var persistentFile: File? = null
    fun bindPersistentLogFile(file: File) {
        persistentFile = file
    }
    fun log(tag: String, msg: String) {
        val line = synchronized(entries) {
            val ts = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
            val thread = Thread.currentThread().name.take(18)
            val formatted = "[$ts][$tag][$thread] $msg"
            entries.add(formatted)
            while (entries.size > 500) entries.removeAt(0)
            formatted
        }
        val f = persistentFile ?: return
        runCatching {
            synchronized(f) {
                if (f.exists() && f.length() > 48_000L) {
                    val tail = f.readText().takeLast(24_000)
                    f.writeText(tail)
                }
                f.appendText(line + System.lineSeparator())
            }
        }
    }
    fun error(tag: String, message: String, error: Throwable) {
        log(tag, "$message | ${error.javaClass.simpleName}: ${error.message ?: "sin mensaje"}\n${error.stackTraceToString().take(2200)}")
    }
    fun dump(): String = synchronized(entries) { entries.joinToString("\n") }
    fun clear() = synchronized(entries) { entries.clear() }
}

class LocalWhatsAppClient {
    private val baseUrl = "http://127.0.0.1:8787"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    suspend fun fetchEngineLogs(context: android.content.Context): String = withContext(Dispatchers.IO) {
        val httpLogs = runCatching {
            val req = Request.Builder().url("$baseUrl/logs").get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) JSONObject(resp.body?.string().orEmpty()).optString("logs", "") else ""
            }
        }.getOrDefault("")
        val fileLogs = runCatching {
            val f = File(context.filesDir, "stiksound_engine.log")
            if (f.exists()) f.readText() else ""
        }.getOrDefault("")
        val appLogs = AppLogger.dump()
        val botWorkerLogs = runCatching {
            val bf = File(context.filesDir, "bot_worker.log")
            if (bf.exists()) bf.readText().trim() else ""
        }.getOrDefault("")
        buildString {
            appendLine("=== APP LOGS ===")
            appendLine(appLogs.ifBlank { "(sin eventos)" })
            if (botWorkerLogs.isNotBlank()) {
                appendLine()
                appendLine("=== BOT WORKER LOGS (:node_engine) ===")
                appendLine(botWorkerLogs)
            }
            appendLine()
            appendLine("=== NODE ENGINE LOGS ===")
            appendLine((httpLogs.ifBlank { fileLogs }).ifBlank { "(sin eventos del motor)" })
        }
    }

    suspend fun getStatus(): EngineStatus = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$baseUrl/status").get().build()
            client.newCall(req).execute().use { resp ->
                val json = JSONObject(resp.body?.string().orEmpty())
                val connected = json.optBoolean("connected", false)
                val linked = json.optBoolean("linked", connected)
                val code = if (json.isNull("pairingCode")) null else json.optString("pairingCode").takeIf { it.isNotBlank() && it != "null" }
                EngineStatus(
                    running = resp.isSuccessful,
                    connected = connected,
                    pairingCode = code,
                    botModeEnabled = json.optBoolean("botModeEnabled", false),
                    botHandledCount = json.optInt("botHandledCount", 0),
                    linked = linked,
                    label = when {
                        connected -> "Online · WhatsApp conectado"
                        linked -> "Online · Sesión vinculada, reconectando"
                        code != null -> "Online · Código listo"
                        else -> "Online y funcionando · Sin vincular"
                    }
                )
            }
        }.getOrElse {
            EngineStatus(running = false, connected = false, pairingCode = null, label = "Servidor detenido (Offline)")
        }
    }

    suspend fun requestShutdown() = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$baseUrl/shutdown").post("{}".toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().close()
        }
    }

    suspend fun setBotMode(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled).toString()
        val req = Request.Builder().url("$baseUrl/bot-mode").post(body.toRequestBody(jsonMedia)).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(raw)
            JSONObject(raw).optBoolean("botModeEnabled", enabled)
        }
    }

    suspend fun resetSignalSessions(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$baseUrl/reset-signal-sessions").post("{}".toRequestBody(jsonMedia)).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(raw)
            "Sesión Signal reparada"
        }
    }

    suspend fun setBotLanguage(languageCode: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("language", if (languageCode.lowercase() == "en") "en" else "es").toString()
        val req = Request.Builder().url("$baseUrl/bot-language").post(body.toRequestBody(jsonMedia)).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(raw)
        }
    }

    suspend fun unlinkNumber(): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$baseUrl/unlink").post("{}".toRequestBody(jsonMedia)).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(raw)
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) throw IllegalStateException(raw)
            json.optBoolean("logoutSent", false)
        }
    }

    suspend fun requestPairingCode(phoneNumber: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("phoneNumber", phoneNumber.filter { it.isDigit() }).toString()
        val req = Request.Builder().url("$baseUrl/pair").post(body.toRequestBody(jsonMedia)).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(raw)
            val json = JSONObject(raw)
            if (json.isNull("pairingCode")) "Conectando..." else json.optString("pairingCode", "Conectando...")
        }
    }

    suspend fun sendSoundSticker(
        targetJid: String,
        webpFile: File,
        audioFile: File?,
        isAnimated: Boolean,
        durationSec: Float = 10f
    ): String = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val normalized = when {
            targetJid == "SELF" || targetJid.isBlank() -> "SELF"
            targetJid.contains("@") -> targetJid
            else -> "${targetJid.filter { it.isDigit() }}@s.whatsapp.net"
        }
        require(webpFile.exists() && webpFile.length() > 0L) { "El archivo WebP no existe o está vacío." }
        val audio = audioFile?.takeIf { it.exists() && it.length() > 0L }
        val safeDuration = durationSec.coerceIn(0.5f, 10f)
        val webpBytes = webpFile.length()
        val audioBytes = audio?.length() ?: 0L
        AppLogger.log("SEND_START", "Destino=$normalized; WebP=${webpBytes}B; Opus=${audioBytes}B; anim=$isAnimated; duración=${"%.2f".format(safeDuration)}s; multipart=stream")
        StickerProcessTracker.update("Enviando a WhatsApp", "Preparando transferencia · ${(webpBytes + audioBytes) / 1024} KiB", 0.88f)
        try {
            val metadata = JSONObject().apply {
                put("jid", normalized)
                put("isAnimated", isAnimated)
                put("durationSec", safeDuration.toDouble())
            }.toString()
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("meta", metadata)
                .addFormDataPart("webp", webpFile.name, webpFile.asRequestBody("image/webp".toMediaType()))
            if (audio != null) multipart.addFormDataPart("audio", audio.name, audio.asRequestBody("audio/ogg".toMediaType()))
            val requestBody = multipart.build()
            AppLogger.log("SEND_HTTP", "POST /send-sound-sticker-binary; body=${requestBody.contentLength()}B; timeout(read=35s, write=30s)")
            val requestStarted = System.currentTimeMillis()
            val req = Request.Builder().url("$baseUrl/send-sound-sticker-binary").post(requestBody).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val elapsedRequest = System.currentTimeMillis() - requestStarted
                if (!resp.isSuccessful) {
                    AppLogger.log("SEND_HTTP_ERROR", "HTTP ${resp.code}; ${elapsedRequest}ms; response=${raw.take(1200)}")
                    throw IllegalStateException("WhatsApp rechazó el envío (HTTP ${resp.code}): ${raw.take(500)}")
                }
                val totalMs = System.currentTimeMillis() - startedAt
                AppLogger.log("SEND_DONE", "OK -> $normalized; HTTP=${elapsedRequest}ms; total=${totalMs}ms; WebP=${webpBytes}B; Opus=${audioBytes}B; response=${raw.take(220)}")
                StickerProcessTracker.complete("Sticker enviado", "WhatsApp · ${totalMs} ms · ${(webpBytes + audioBytes) / 1024} KiB")
                "OK"
            }
        } catch (error: Throwable) {
            AppLogger.error("SEND_ERROR", "Falló el envío a $normalized tras ${System.currentTimeMillis() - startedAt}ms", error)
            StickerProcessTracker.fail("No se pudo enviar el sticker", error.message ?: "Error de conexión")
            throw error
        }
    }

}
