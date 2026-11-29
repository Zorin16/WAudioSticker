package com.stiksound.studio.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Audio de Simple-Sticker: cualquier pista -> mono 48 kHz PCM -> Opus (MediaCodec) -> Ogg. */
object SimpleStickerOpusEncoder {
    const val RATE = 48_000
    private const val TIMEOUT_US = 10_000L

    fun decodePcm(context: Context, uri: Uri, startMs: Long, durMs: Long): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run {
            extractor.release()
            error("El clip no tiene audio.")
        }
        extractor.selectTrack(track)
        val inFormat = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(inFormat, null, null, 0)
        decoder.start()
        val startUs = startMs * 1000
        val endUs = (startMs + durMs) * 1000
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        var rate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val mono = ShortBuilder()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val n = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        if (n < 0 || extractor.sampleTime > endUs + 200_000) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        val buf = decoder.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val frames = info.size / (channels * if (floatPcm) 4 else 2)
                        for (k in 0 until frames) {
                            val tUs = info.presentationTimeUs + k * 1_000_000L / rate
                            var sum = 0f
                            for (c in 0 until channels) sum += if (floatPcm) buf.float * 32767f else buf.short.toFloat()
                            if (tUs in startUs until endUs) {
                                mono.add((sum / channels).roundToInt().coerceIn(-32768, 32767).toShort())
                            }
                        }
                        decoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            decoder.stop()
            decoder.release()
            extractor.release()
        }
        val pcm = resample(mono.toArray(), rate, RATE)
        fade(pcm, RATE * 8 / 1000)
        return pcm
    }

    private fun resample(src: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || src.isEmpty()) return src
        return ShortArray((src.size.toLong() * to / from).toInt()) { i ->
            val pos = i.toDouble() * from / to
            val a = pos.toInt().coerceAtMost(src.lastIndex)
            val b = (a + 1).coerceAtMost(src.lastIndex)
            (src[a] * (1 - (pos - a)) + src[b] * (pos - a)).roundToInt().toShort()
        }
    }

    private fun fade(p: ShortArray, n: Int) {
        val m = minOf(n, p.size / 2)
        for (i in 0 until m) {
            val g = i.toFloat() / m
            p[i] = (p[i] * g).toInt().toShort()
            p[p.size - 1 - i] = (p[p.size - 1 - i] * g).toInt().toShort()
        }
    }

    fun encodeOggOpus(pcm: ShortArray, bitrate: Int): ByteArray {
        check(Build.VERSION.SDK_INT >= 29) { "El audio necesita Android 10 o superior." }
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, RATE, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val packets = ArrayList<ByteArray>()
        var head: ByteArray? = null
        val info = MediaCodec.BufferInfo()
        var pos = 0
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val i = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val buf = encoder.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.clear()
                        val n = minOf(buf.remaining() / 2, pcm.size - pos)
                        if (n <= 0) {
                            encoder.queueInputBuffer(i, 0, 0, pos * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.asShortBuffer().put(pcm, pos, n)
                            encoder.queueInputBuffer(i, 0, n * 2, pos * 1_000_000L / RATE, 0)
                            pos += n
                        }
                    }
                }
                val o = encoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    encoder.outputFormat.getByteBuffer("csd-0")?.let { head = it.toBytes() }
                } else if (o >= 0) {
                    val buf = encoder.getOutputBuffer(o)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val bytes = buf.toBytes()
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        if (bytes.size >= 19 && String(bytes, 0, 8) == "OpusHead") head = bytes.copyOf(19)
                    } else if (bytes.isNotEmpty()) {
                        packets.add(bytes)
                    }
                    encoder.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
        } finally {
            encoder.stop()
            encoder.release()
        }
        check(packets.isNotEmpty()) { "El codificador Opus no produjo audio." }
        val opusHead = head?.takeIf { it.size >= 19 && String(it, 0, 8) == "OpusHead" }?.copyOf(19)
            ?: SimpleStickerOggOpus.opusHead(channels = 1, preSkip = 312)
        return SimpleStickerOggOpus.build(packets, opusHead, pcm.size.toLong())
    }

    private fun ByteBuffer.toBytes(): ByteArray = ByteArray(remaining()).also { get(it) }

    private class ShortBuilder {
        private var a = ShortArray(1 shl 16)
        private var n = 0
        fun add(v: Short) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
        fun toArray() = a.copyOf(n)
    }
}
