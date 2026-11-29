package com.stiksound.studio.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Inyector EXIF exacto de Simple-Sticker (TIFF big-endian + tag 0x5741 "WA"). */
object SimpleStickerWebpExif {
    private const val STICKER_SIZE_PX = 512

    fun whatsAppExif(json: String): ByteArray {
        val js = json.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(26 + js.size).order(ByteOrder.BIG_ENDIAN)
            .put(byteArrayOf(0x4d, 0x4d, 0x00, 0x2a)).putInt(8).putShort(1).putShort(0x5741.toShort())
            .putShort(7).putInt(js.size).putInt(26).putInt(0).put(js)
            .array()
    }

    fun withExif(webp: ByteArray, exif: ByteArray): ByteArray {
        require(webp.size > 20 && String(webp, 0, 4) == "RIFF" && String(webp, 8, 4) == "WEBP") { "Not a WebP file" }
        return inject(if (String(webp, 12, 4) == "VP8X") webp else wrapInVp8x(webp), exif)
    }

    private fun wrapInVp8x(webp: ByteArray): ByteArray {
        val out = ByteArray(webp.size + 18)
        webp.copyInto(out, 0, 0, 12)
        "VP8X".toByteArray().copyInto(out, 12)
        writeLe32(out, 16, 10)
        val last = STICKER_SIZE_PX - 1
        for (k in 0 until 3) {
            out[24 + k] = (last shr (8 * k)).toByte()
            out[27 + k] = (last shr (8 * k)).toByte()
        }
        webp.copyInto(out, 30, 12, webp.size)
        writeLe32(out, 4, out.size - 8)
        return out
    }

    fun inject(webp: ByteArray, exif: ByteArray): ByteArray {
        require(webp.size > 20 && String(webp, 0, 4) == "RIFF" && String(webp, 8, 4) == "WEBP") { "Not a WebP file" }
        require(String(webp, 12, 4) == "VP8X") { "WebP has no VP8X header; cannot add metadata" }
        val padded = exif.size + (exif.size and 1)
        val out = ByteArray(webp.size + 8 + padded)
        webp.copyInto(out)
        out[20] = (out[20].toInt() or 0x08).toByte()
        var o = webp.size
        "EXIF".toByteArray().copyInto(out, o)
        o += 4
        writeLe32(out, o, exif.size)
        o += 4
        exif.copyInto(out, o)
        writeLe32(out, 4, out.size - 8)
        return out
    }

    private fun writeLe32(b: ByteArray, o: Int, v: Int) {
        for (k in 0 until 4) b[o + k] = (v shr (8 * k)).toByte()
    }
}
