package com.stiksound.studio.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class ExtractedAudioItem(
    val file: File,
    val title: String,
    val mimeType: String,
    val sampleRate: Int,
    val durationMs: Long
)

object LosslessAudioExtractor {

    fun getExtractedDir(context: Context): File =
        File(context.filesDir, "extracted_audios").apply { mkdirs() }

    fun listSavedAudios(context: Context): List<File> =
        getExtractedDir(context).listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    suspend fun extractOriginalAudio(
        context: Context,
        videoUri: Uri,
        customName: String = "audio_${System.currentTimeMillis() % 100000}",
        startMs: Long = 0L,
        endMs: Long = -1L
    ): ExtractedAudioItem = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, videoUri, null)

        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioTrack = i
                audioFormat = fmt
                break
            }
        }
        if (audioTrack == -1 || audioFormat == null) {
            extractor.release()
            throw IllegalStateException("Este video no tiene pista de audio.")
        }

        extractor.selectTrack(audioTrack)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: "audio/mp4a-latm"
        val sampleRate = runCatching { audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(48000)
        val durationUs = runCatching { audioFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)

        val (muxerFormat, ext) = if (mime.contains("opus") || mime.contains("vorbis")) {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG to "ogg"
        } else {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "m4a"
        }

        val outFile = File(getExtractedDir(context), "$customName.$ext")
        val muxer = MediaMuxer(outFile.absolutePath, muxerFormat)
        val dstTrack = muxer.addTrack(audioFormat)
        muxer.start()

        val startUs = startMs * 1000L
        val endUs = if (endMs > 0) endMs * 1000L else Long.MAX_VALUE
        if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

        val maxBuf = runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
            .getOrDefault(256 * 1024).coerceAtLeast(128 * 1024)
        val buffer = ByteBuffer.allocate(maxBuf)
        val info = MediaCodec.BufferInfo()
        var firstUs = -1L
        var lastUs = 0L

        while (true) {
            info.offset = 0
            info.size = extractor.readSampleData(buffer, 0)
            if (info.size < 0) break
            val t = extractor.sampleTime
            if (t > endUs) break
            if (t >= startUs) {
                if (firstUs < 0) firstUs = t
                info.presentationTimeUs = t - firstUs
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buffer, info)
                lastUs = info.presentationTimeUs
            }
            extractor.advance()
        }

        muxer.stop()
        muxer.release()
        extractor.release()

        ExtractedAudioItem(
            file = outFile,
            title = outFile.name,
            mimeType = mime,
            sampleRate = sampleRate,
            durationMs = if (lastUs > 0) lastUs / 1000L else durationUs / 1000L
        )
    }
}
