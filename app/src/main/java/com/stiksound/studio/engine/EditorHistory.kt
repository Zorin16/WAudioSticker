package com.stiksound.studio.engine

/** Snapshot inmutable y ultraligero del estado real del Editor (sin duplicar bitmaps ni videos). */
data class EditorSnapshot(
    val config: StickerEditConfig,
    val videoStartSec: Float,
    val videoClipDurationSec: Float,
    val videoAudioMode: VideoAudioMode,
    val audioStartSec: Float,
    val audioClipDurationSec: Float,
    val splitVideoSeries: Boolean
)

class EditorHistoryStack(private val maxEntries: Int = 40) {
    private val history = mutableListOf<EditorSnapshot>()
    private var cursor = -1
    private var lastRecordAtMs = 0L
    private var lastCoalesceKey: String? = null

    val canUndo: Boolean get() = cursor > 0
    val canRedo: Boolean get() = cursor in 0 until (history.lastIndex)

    fun reset(initial: EditorSnapshot) {
        history.clear()
        history.add(initial)
        cursor = 0
        lastRecordAtMs = System.currentTimeMillis()
        lastCoalesceKey = null
    }

    fun record(snapshot: EditorSnapshot, coalesceKey: String? = null) {
        if (cursor in history.indices && history[cursor] == snapshot) return
        val now = System.currentTimeMillis()
        // Descarta rama de redo si el usuario edita después de deshacer
        while (history.lastIndex > cursor) {
            history.removeAt(history.lastIndex)
        }
        val shouldCoalesce = coalesceKey != null &&
            coalesceKey == lastCoalesceKey &&
            (now - lastRecordAtMs) < 420L &&
            cursor > 0
        if (shouldCoalesce) {
            history[cursor] = snapshot
        } else {
            history.add(snapshot)
            if (history.size > maxEntries) {
                history.removeAt(0)
            }
            cursor = history.lastIndex
        }
        lastRecordAtMs = now
        lastCoalesceKey = coalesceKey
    }

    fun undo(): EditorSnapshot? {
        if (!canUndo) return null
        cursor -= 1
        lastCoalesceKey = null
        return history[cursor]
    }

    fun redo(): EditorSnapshot? {
        if (!canRedo) return null
        cursor += 1
        lastCoalesceKey = null
        return history[cursor]
    }
}
