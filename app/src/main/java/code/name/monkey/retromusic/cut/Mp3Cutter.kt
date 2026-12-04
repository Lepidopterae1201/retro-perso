package code.name.monkey.retromusic.cut

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Cuts an MP3 by copying whole frames, so nothing is encoded again. The ID3 tags are copied as
 * they are, and a new Xing header gives players the length of the result.
 */
object Mp3Cutter {

    private class Frame(val offset: Int, val length: Int, val millis: Double)

    private val BITRATES_1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val BITRATES_2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    private val RATES_1 = intArrayOf(44100, 48000, 32000)

    private fun byte(data: ByteArray, index: Int) = data[index].toInt() and 0xff

    /** The layer III frame starting at [at], if there is a whole one. */
    private fun frameAt(data: ByteArray, at: Int): Frame? {
        if (at + 4 > data.size || byte(data, at) != 0xff || byte(data, at + 1) and 0xe0 != 0xe0) return null
        val version = byte(data, at + 1) shr 3 and 3 // 3: MPEG 1, 2: MPEG 2, 0: MPEG 2.5
        val layer = byte(data, at + 1) shr 1 and 3
        val bitrateIndex = byte(data, at + 2) shr 4
        val rateIndex = byte(data, at + 2) shr 2 and 3
        if (version == 1 || layer != 1 || bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return null
        val bitrate = (if (version == 3) BITRATES_1 else BITRATES_2)[bitrateIndex] * 1000
        val rate = RATES_1[rateIndex] / when (version) {
            3 -> 1
            2 -> 2
            else -> 4
        }
        val samples = if (version == 3) 1152 else 576
        val length = samples / 8 * bitrate / rate + (byte(data, at + 2) shr 1 and 1)
        if (at + length > data.size) return null
        return Frame(at, length, samples * 1000.0 / rate)
    }

    /** Position of "Xing" or "Info" within a frame: after the header and the side information. */
    private fun sideInfoEnd(data: ByteArray, frame: Frame): Int {
        val mpeg1 = byte(data, frame.offset + 1) shr 3 and 3 == 3
        val mono = byte(data, frame.offset + 3) shr 6 == 3
        return 4 + if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
    }

    private fun isInfoFrame(data: ByteArray, frame: Frame): Boolean {
        fun at(position: Int) = if (position + 4 <= frame.length) {
            String(data, frame.offset + position, 4, Charsets.US_ASCII)
        } else ""
        return at(sideInfoEnd(data, frame)).let { it == "Xing" || it == "Info" } || at(36) == "VBRI"
    }

    private fun id3Length(data: ByteArray): Int {
        if (data.size < 10 || String(data, 0, 3, Charsets.US_ASCII) != "ID3") return 0
        var size = 0
        for (i in 6..9) size = size shl 7 or (byte(data, i) and 0x7f)
        val footer = if (byte(data, 5) and 0x10 != 0) 10 else 0
        return (10 + size + footer).coerceAtMost(data.size)
    }

    private fun frames(data: ByteArray, from: Int): List<Frame> {
        val found = mutableListOf<Frame>()
        var at = from
        while (at < data.size - 4) {
            val frame = frameAt(data, at)
            // Away from the previous frame, a lone look-alike is not trusted.
            val trusted = frame != null &&
                (found.lastOrNull()?.let { it.offset + it.length == at } == true ||
                    at + frame.length > data.size - 4 || frameAt(data, at + frame.length) != null)
            if (frame != null && trusted) {
                found += frame
                at += frame.length
            } else {
                at++
            }
        }
        return found
    }

    /** Throws [IOException] when [data] is not an MP3 or nothing would remain. */
    fun cut(data: ByteArray, plan: CutPlan): ByteArray {
        val start = id3Length(data)
        var frames = frames(data, start)
        if (frames.isNotEmpty() && isInfoFrame(data, frames.first())) frames = frames.drop(1)
        if (frames.isEmpty()) throw IOException("Not an MP3 file")

        var time = 0.0
        val kept = frames.filter { frame ->
            val keep = plan.keeps(time.toLong())
            time += frame.millis
            keep
        }
        if (kept.isEmpty()) throw IOException("Nothing left")

        val out = ByteArrayOutputStream(data.size)
        out.write(data, 0, start)
        out.write(xingFrame(data, kept))
        kept.forEach { out.write(data, it.offset, it.length) }
        if (data.size >= 128 && String(data, data.size - 128, 3, Charsets.US_ASCII) == "TAG") {
            out.write(data, data.size - 128, 128)
        }
        return out.toByteArray()
    }

    /** A silent frame carrying the number of frames, of bytes, and a seek table. */
    private fun xingFrame(data: ByteArray, frames: List<Frame>): ByteArray {
        val header = data.copyOfRange(frames[0].offset, frames[0].offset + 4)
        header[1] = (header[1].toInt() or 1).toByte() // no checksum
        // 128 kbit/s (MPEG 1) or 80 kbit/s: always large enough, without padding.
        header[2] = (0x90 or (header[2].toInt() and 0x0c)).toByte()
        val length = frameAt(header + ByteArray(4096), 0)!!.length
        val frame = header.copyOf(length)
        var at = sideInfoEnd(data, frames[0])
        fun put(value: Int) {
            for (shift in 24 downTo 0 step 8) frame[at++] = (value ushr shift).toByte()
        }
        "Xing".forEach { frame[at++] = it.code.toByte() }
        put(7) // frames, bytes and seek table follow
        put(frames.size)
        val total = length + frames.sumOf { it.length.toLong() }
        put(total.toInt())
        var before = length.toLong()
        var next = 0
        for (percent in 0 until 100) {
            while (next < percent * frames.size / 100) before += frames[next++].length
            frame[at++] = (before * 256 / total).coerceAtMost(255).toByte()
        }
        return frame
    }
}
