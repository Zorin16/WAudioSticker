package com.stiksound.studio.engine

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

object AudioTools {
    const val MAX_STATIC_SEC = 10f
    const val MAX_VIDEO_SEC = 10f

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun startRecording(context: Context): File {
        val dir = LosslessAudioExtractor.getExtractedDir(context)
        val out = File(dir, "voz_${System.currentTimeMillis() % 100000}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        rec.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(48000)
            setAudioEncodingBitRate(128000)
            setOutputFile(out.absolutePath)
            prepare()
            start()
        }
        recorder = rec
        currentFile = out
        return out
    }

    fun stopRecording(): File? {
        runCatching { recorder?.stop(); recorder?.release() }
        recorder = null
        return currentFile
    }

    suspend fun computeWaveform(file: File?, bars: Int = 52): List<Float> = withContext(Dispatchers.IO) {
        if (file == null || !file.exists() || file.length() == 0L) {
            return@withContext List(bars) { i -> (0.2f + 0.65f * abs(sin(i * 0.45f))).coerceIn(0.12f, 1f) }
        }
        val bytes = file.readBytes()
        val chunk = (bytes.size / bars).coerceAtLeast(1)
        List(bars) { idx ->
            val s = idx * chunk
            val e = (s + chunk).coerceAtMost(bytes.size)
            var sum = 0L
            for (b in s until e) sum += abs(bytes[b].toInt())
            ((sum.toFloat() / (e - s).coerceAtLeast(1)) / 105f).coerceIn(0.12f, 1f)
        }
    }
}
