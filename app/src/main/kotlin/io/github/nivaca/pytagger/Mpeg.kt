// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que dice del sonido el primer cuadro MPEG de un MP3: la frecuencia,
 * los canales y la tasa de bits; y la duración, de la cabecera Xing, Info
 * o VBRI si la hay, o calculada con la tasa si no. Solo se lee: el audio
 * nunca se toca.
 */
package io.github.nivaca.pytagger

object Mpeg {
    // kb/s por índice: MPEG-1 capas I, II y III; MPEG-2 y 2.5 capa I, y capas II y III
    private val V1L1 = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
    private val V1L2 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
    private val V1L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val V2L1 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
    private val V2L23 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    /** A frame header: its sample rate, channels, bitrate (kb/s), samples per frame and length in bytes. */
    private class Header(val rate: Int, val channels: Int, val kbps: Int, val samples: Int, val length: Int,
                         val v1: Boolean)

    private fun header(b: ByteArray, i: Int): Header? {
        if (i + 4 > b.size) return null
        val b0 = b[i].toInt() and 0xFF
        val b1 = b[i + 1].toInt() and 0xFF
        val b2 = b[i + 2].toInt() and 0xFF
        val b3 = b[i + 3].toInt() and 0xFF
        if (b0 != 0xFF || b1 and 0xE0 != 0xE0) return null
        val version = b1 shr 3 and 3          // 0: 2.5, 2: 2, 3: 1
        val layer = b1 shr 1 and 3            // 1: III, 2: II, 3: I
        val bitrate = b2 shr 4
        val rateIndex = b2 shr 2 and 3
        if (version == 1 || layer == 0 || bitrate == 0 || bitrate == 15 || rateIndex == 3) return null
        val v1 = version == 3
        val kbps = when {
            v1 && layer == 3 -> V1L1
            v1 && layer == 2 -> V1L2
            v1 -> V1L3
            layer == 3 -> V2L1
            else -> V2L23
        }[bitrate]
        val rate = intArrayOf(44100, 48000, 32000)[rateIndex] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
        val pad = b2 shr 1 and 1
        val samples = when { layer == 3 -> 384; layer == 2 || v1 -> 1152; else -> 576 }
        val length = if (layer == 3) (12 * kbps * 1000 / rate + pad) * 4 else samples / 8 * kbps * 1000 / rate + pad
        return Header(rate, if (b3 shr 6 == 3) 1 else 2, kbps, samples, length, v1)
    }

    /** The sound of the MPEG audio between START and END, or null if none is found near START. */
    fun info(src: Source, start: Long, end: Long): AudioInfo? {
        val b = src.read(start, minOf(65536L, end - start).toInt().coerceAtLeast(0))
        var i = 0
        while (i + 4 <= b.size) {
            val h = header(b, i)
            // (un cuadro de verdad tiene otro justo detrás)
            if (h != null && h.length > 0 && (i + h.length + 4 > b.size || header(b, i + h.length) != null)) {
                return describe(b, i, h, end - start - i)
            }
            i++
        }
        return null
    }

    private fun describe(b: ByteArray, i: Int, h: Header, bytes: Long): AudioInfo {
        // La cabecera Xing o Info va tras la información lateral; VBRI, siempre a 32 bytes
        val side = if (h.v1) (if (h.channels == 1) 17 else 32) else (if (h.channels == 1) 9 else 17)
        var frames = 0L
        val x = i + 4 + side
        if (x + 12 <= b.size) {
            val tag = Bytes.latin1(b, x, 4)
            if ((tag == "Xing" || tag == "Info") && Bytes.be32(b, x + 4) and 1L != 0L) frames = Bytes.be32(b, x + 8)
        }
        val v = i + 36
        if (frames == 0L && v + 18 <= b.size && Bytes.latin1(b, v, 4) == "VBRI") frames = Bytes.be32(b, v + 14)
        val seconds = if (frames > 0) frames * h.samples.toDouble() / h.rate else bytes * 8.0 / (h.kbps * 1000)
        // con la duración, la tasa media (la del primer cuadro engaña en VBR)
        val kbps = if (frames > 0 && seconds > 0) (bytes * 8 / seconds / 1000).toInt() else h.kbps
        return AudioInfo(h.rate, h.channels, kbps, seconds)
    }
}
