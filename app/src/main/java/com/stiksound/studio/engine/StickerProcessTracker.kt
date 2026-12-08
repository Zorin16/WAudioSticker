package com.stiksound.studio.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado observable separado para acciones de la App (appState) y trabajos del Bot (botState). */
data class StickerProcessUiState(
    val visible: Boolean = false,
    val title: String = "",
    val detail: String = "",
    val progress: Float = 0f,
    val outcome: String = "running", // running | success | error
    val operationId: Long = 0L
)

object StickerProcessTracker {
    private val mutableAppState = MutableStateFlow(StickerProcessUiState())
    private val mutableBotState = MutableStateFlow(StickerProcessUiState())
    val state: StateFlow<StickerProcessUiState> = mutableAppState.asStateFlow()
    val botState: StateFlow<StickerProcessUiState> = mutableBotState.asStateFlow()
    @Volatile private var nextId = 0L
    @Volatile private var botStateFile: java.io.File? = null

    fun bindBotStateFile(file: java.io.File) {
        botStateFile = file
    }

    private fun persistBotIfNeeded(isBot: Boolean) {
        if (!isBot) return
        val f = botStateFile ?: return
        val s = mutableBotState.value
        runCatching {
            val obj = org.json.JSONObject()
                .put("visible", s.visible)
                .put("title", s.title)
                .put("detail", s.detail)
                .put("progress", s.progress.toDouble())
                .put("outcome", s.outcome)
                .put("operationId", s.operationId)
                .put("updatedAt", System.currentTimeMillis())
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.writeText(obj.toString())
            tmp.renameTo(f)
        }
    }

    @Synchronized
    fun syncBotStateFromFile(file: java.io.File) {
        if (!file.exists()) return
        runCatching {
            val obj = org.json.JSONObject(file.readText())
            val updatedAt = obj.optLong("updatedAt", 0L)
            val ageMs = System.currentTimeMillis() - updatedAt
            val outcome = obj.optString("outcome", "running")
            val visible = obj.optBoolean("visible", false) && !(outcome == "success" && ageMs > 12_000L)
            val next = StickerProcessUiState(
                visible = visible,
                title = obj.optString("title", ""),
                detail = obj.optString("detail", ""),
                progress = obj.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
                outcome = outcome,
                operationId = obj.optLong("operationId", 0L)
            )
            if (mutableBotState.value != next) {
                mutableBotState.value = next
            }
        }
    }

    private fun target(isBot: Boolean) = if (isBot) mutableBotState else mutableAppState

    @Synchronized
    fun start(title: String, detail: String = "", progress: Float = 0.04f, isBot: Boolean = false) {
        nextId += 1L
        target(isBot).value = StickerProcessUiState(
            visible = true,
            title = title,
            detail = detail,
            progress = progress.coerceIn(0f, 1f),
            outcome = "running",
            operationId = nextId
        )
        persistBotIfNeeded(isBot)
    }

    @Synchronized
    fun update(title: String, detail: String = "", progress: Float? = null, isBot: Boolean = false) {
        val flow = target(isBot)
        val current = flow.value
        if (!current.visible || current.outcome != "running") {
            start(title, detail, progress ?: 0.10f, isBot)
            return
        }
        val nextProgress = progress?.coerceIn(0f, 1f)?.let { maxOf(current.progress, it) } ?: current.progress
        flow.value = current.copy(title = title, detail = detail, progress = nextProgress)
        persistBotIfNeeded(isBot)
    }

    @Synchronized
    fun complete(title: String, detail: String = "", isBot: Boolean = false) {
        val flow = target(isBot)
        val current = flow.value
        if (!current.visible || current.outcome != "running") {
            start(title, detail, 1f, isBot)
            flow.value = flow.value.copy(outcome = "success")
        } else {
            flow.value = current.copy(title = title, detail = detail, progress = 1f, outcome = "success")
        }
        persistBotIfNeeded(isBot)
    }

    @Synchronized
    fun fail(title: String, detail: String = "", isBot: Boolean = false) {
        val flow = target(isBot)
        val current = flow.value
        if (!current.visible || current.outcome != "running") start(title, detail, 0f, isBot)
        flow.value = flow.value.copy(title = title, detail = detail.take(180), outcome = "error")
        persistBotIfNeeded(isBot)
    }

    @Synchronized
    fun dismiss(isBot: Boolean = false) {
        val flow = target(isBot)
        flow.value = flow.value.copy(visible = false)
        persistBotIfNeeded(isBot)
    }
}


/** Controlador cooperativo de cancelación real para conversiones de la App (Motor v1 y Motor v2). */
object StickerCancelController {
    private val activeJob = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>(null)
    private val cancelledFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    private val tempDirs = java.util.concurrent.CopyOnWriteArrayList<java.io.File>()

    fun begin(job: kotlinx.coroutines.Job) {
        cancelledFlag.set(false)
        activeJob.set(job)
    }

    fun registerTempDir(dir: java.io.File) {
        tempDirs.add(dir)
    }

    fun unregisterTempDir(dir: java.io.File) {
        tempDirs.remove(dir)
    }

    fun isCancelled(): Boolean = cancelledFlag.get()

    fun checkCancelled(isBot: Boolean = false) {
        if (!isBot && cancelledFlag.get()) {
            throw kotlinx.coroutines.CancellationException("Procesamiento cancelado por el usuario")
        }
    }

    fun finish(job: kotlinx.coroutines.Job) {
        activeJob.compareAndSet(job, null)
    }

    fun cancelCurrent() {
        cancelledFlag.set(true)
        runCatching { com.arthenica.ffmpegkit.FFmpegKit.cancel() }
        val job = activeJob.getAndSet(null)
        runCatching { job?.cancel(kotlinx.coroutines.CancellationException("Cancelado por el usuario")) }
        val dirs = tempDirs.toList()
        tempDirs.clear()
        if (dirs.isNotEmpty()) {
            Thread {
                dirs.forEach { d -> runCatching { if (d.exists()) d.deleteRecursively() } }
            }.start()
        }
        StickerProcessTracker.dismiss(isBot = false)
    }
}
