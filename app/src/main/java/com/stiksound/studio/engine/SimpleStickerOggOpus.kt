package com.stiksound.studio.engine

import java.io.ByteArrayOutputStream

/** Minimal Ogg/Opus writer (RFC 3533 framing, RFC 7845 Opus mapping) porteado de Simple-Sticker. */
object SimpleStickerOggOpus {
    private const val SERIAL = 0x53544B52
    private const val MAX_PACKETS_PER_PAGE = 50

    fun packetSamples(p: ByteArray): Int {
        if (p.isEmpty()) return 0
        val toc = p[0].toInt() and 0xFF
        val config = toc shr 3
        val tenthMs = when {
            config < 12 -> intArrayOf(100, 200, 400, 600)[config and 3]
            config < 16 -> intArrayOf(100, 200)[config and 1]
            else -> intArrayOf(25, 50, 100, 200)[config and 3]
        }
        val frames = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (p.size > 1) p[1].toInt() and 0x3F else 0
        }
        return frames * tenthMs * 48 / 10
    }

    fun opusHead(channels: Int, preSkip: Int, inputRate: Int = 48_000): ByteArray {
        val b = ByteArray(19)
        "OpusHead".toByteArray().copyInto(b)
        b[8] = 1
        b[9] = channels.toByte()
        le16(b, 10, preSkip)
        le32(b, 12, inputRate)
        return b
    }

    private fun opusTags(): ByteArray {
        val vendor = "simplesticker".toByteArray()
        return ByteArrayOutputStream().apply {
            write("OpusTags".toByteArray())
            write(le32(vendor.size))
            write(vendor)
            write(le32(0))
        }.toByteArray()
    }

    fun build(packets: List<ByteArray>, head: ByteArray, totalSamples: Long): ByteArray {
        val preSkip = (head[10].toInt() and 0xFF) or ((head[11].toInt() and 0xFF) shl 8)
        val out = ByteArrayOutputStream()
        var seq = 0
        writePage(out, listOf(head), 0, seq++, bos = true, eos = false)
        writePage(out, listOf(opusTags()), 0, seq++, bos = false, eos = false)

        var granule = 0L
        val page = ArrayList<ByteArray>()
        var segments = 0
        val endGranule = preSkip + totalSamples
        packets.forEachIndexed { i, p ->
            val need = p.size / 255 + 1
            if (segments + need > 255 || page.size >= MAX_PACKETS_PER_PAGE) {
                writePage(out, page, granule, seq++, bos = false, eos = false)
                page.clear()
                segments = 0
            }
            page.add(p)
            segments += need
            granule += packetSamples(p)
            if (i == packets.lastIndex) {
                writePage(out, page, minOf(granule, endGranule).coerceAtLeast(0), seq++, bos = false, eos = true)
            }
        }
        return out.toByteArray()
    }

    private fun writePage(
        out: ByteArrayOutputStream,
        packets: List<ByteArray>,
        granule: Long,
        seq: Int,
        bos: Boolean,
        eos: Boolean,
    ) {
        val lacing = ByteArrayOutputStream()
        for (p in packets) {
            var n = p.size
            while (n >= 255) {
                lacing.write(255)
                n -= 255
            }
            lacing.write(n)
        }
        val lace = lacing.toByteArray()
        val header = ByteArray(27 + lace.size)
        "OggS".toByteArray().copyInto(header)
        header[5] = ((if (bos) 2 else 0) or (if (eos) 4 else 0)).toByte()
        for (k in 0 until 8) header[6 + k] = (granule shr (8 * k)).toByte()
        le32(header, 14, SERIAL)
        le32(header, 18, seq)
        header[26] = lace.size.toByte()
        lace.copyInto(header, 27)
        val body = ByteArrayOutputStream().also { b -> packets.forEach { b.write(it) } }.toByteArray()
        le32(header, 22, crc(crc(0, header), body))
        out.write(header)
        out.write(body)
    }

    private val TABLE = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    private fun crc(start: Int, data: ByteArray): Int {
        var c = start
        for (b in data) c = (c shl 8) xor TABLE[((c ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        return c
    }

    private fun le16(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte()
        b[o + 1] = (v shr 8).toByte()
    }

    private fun le32(b: ByteArray, o: Int, v: Int) {
        for (k in 0 until 4) b[o + k] = (v shr (8 * k)).toByte()
    }

    private fun le32(v: Int) = ByteArray(4).also { le32(it, 0, v) }
}
