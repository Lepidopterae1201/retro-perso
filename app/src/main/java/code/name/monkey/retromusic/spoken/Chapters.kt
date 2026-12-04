package code.name.monkey.retromusic.spoken

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

data class Chapter(val start: Long, val title: String)

/** Chapters written inside a file: ID3 CHAP frames (MP3), Nero or QuickTime chapters (M4A, M4B). */
object Chapters {

    private const val LIMIT = 16 * 1024 * 1024

    fun read(file: File): List<Chapter> = try {
        RandomAccessFile(file, "r").use { input ->
            val head = ByteArray(10)
            input.readFully(head)
            val found = if (String(head, 0, 3, Charsets.ISO_8859_1) == "ID3") id3(input, head) else mp4(input)
            found.sortedBy { it.start }
        }
    } catch (e: IOException) {
        emptyList()
    } catch (e: RuntimeException) {
        // A damaged file has no chapters.
        emptyList()
    }

    private fun ByteArray.number(at: Int, length: Int = 4, bits: Int = 8): Long {
        var value = 0L
        for (i in at until at + length) value = (value shl bits) or (this[i].toLong() and 0xff)
        return value
    }

    private fun text(bytes: ByteArray, from: Int, to: Int): String {
        if (to - from < 1) return ""
        val charset = when (bytes[from].toInt()) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(bytes, from + 1, to - from - 1, charset).trim('\u0000', ' ')
    }

    private fun id3(input: RandomAccessFile, head: ByteArray): List<Chapter> {
        val version = head[3].toInt()
        if (version < 3) return emptyList()
        val size = head.number(6, bits = 7).toInt()
        if (size !in 1..LIMIT) return emptyList()
        val tag = ByteArray(size)
        input.readFully(tag)
        // An extended header comes before the frames.
        val first = if (head[5].toInt() and 0x40 == 0) 0
        else if (version == 4) tag.number(0, bits = 7).toInt() else tag.number(0).toInt() + 4
        val chapters = mutableListOf<Chapter>()
        frames(tag, first, tag.size, version) { id, from, to ->
            if (id != "CHAP") return@frames
            var at = from
            while (at < to && tag[at].toInt() != 0) at++
            at++
            if (at + 16 > to) return@frames
            val start = tag.number(at)
            var title = ""
            frames(tag, at + 16, to, version) { sub, a, b -> if (sub == "TIT2") title = text(tag, a, b) }
            chapters.add(Chapter(start, title))
        }
        return chapters
    }

    private fun frames(tag: ByteArray, from: Int, to: Int, version: Int, use: (String, Int, Int) -> Unit) {
        var at = from
        while (at + 10 <= to && tag[at].toInt() != 0) {
            val size = tag.number(at + 4, bits = if (version == 4) 7 else 8).toInt()
            if (size < 0 || at + 10 + size > to) return
            use(String(tag, at, 4, Charsets.ISO_8859_1), at + 10, at + 10 + size)
            at += 10 + size
        }
    }

    /** An MP4 box: where its content starts and ends. */
    private class Box(val type: String, val from: Long, val to: Long)

    private fun boxes(input: RandomAccessFile, from: Long, to: Long): List<Box> {
        val found = mutableListOf<Box>()
        var at = from
        val header = ByteArray(8)
        while (at + 8 <= to) {
            input.seek(at)
            input.readFully(header)
            var size = header.number(0)
            var start = at + 8
            if (size == 1L) {
                size = input.readLong()
                start += 8
            } else if (size == 0L) {
                size = to - at
            }
            if (size < start - at || at + size > to) break
            found.add(Box(String(header, 4, 4, Charsets.ISO_8859_1), start, at + size))
            at += size
        }
        return found
    }

    private fun find(input: RandomAccessFile, parent: Box, vararg path: String): Box? {
        var box = parent
        for (type in path) box = boxes(input, box.from, box.to).firstOrNull { it.type == type } ?: return null
        return box
    }

    private fun content(input: RandomAccessFile, box: Box): ByteArray {
        val size = box.to - box.from
        if (size > LIMIT) throw IOException("box too large")
        input.seek(box.from)
        return ByteArray(size.toInt()).also { input.readFully(it) }
    }

    private fun mp4(input: RandomAccessFile): List<Chapter> {
        val file = Box("", 0, input.length())
        val movie = find(input, file, "moov") ?: return emptyList()
        find(input, movie, "udta", "chpl")?.let { return nero(content(input, it)) }
        return quickTime(input, movie)
    }

    private fun nero(data: ByteArray): List<Chapter> {
        // Version and flags, four more bytes in version 1, then how many.
        var at = if (data[0].toInt() == 1) 8 else 4
        val count = data[at++].toInt() and 0xff
        return List(count) {
            // In units of 100 nanoseconds.
            val start = data.number(at, 8) / 10_000
            val length = data[at + 8].toInt() and 0xff
            val title = String(data, at + 9, length, Charsets.UTF_8)
            at += 9 + length
            Chapter(start, title)
        }
    }

    private fun trackId(input: RandomAccessFile, track: Box): Long {
        val header = content(input, find(input, track, "tkhd")!!)
        return header.number(if (header[0].toInt() == 1) 20 else 12)
    }

    /** A text track that another track points to: one sample for each chapter. */
    private fun quickTime(input: RandomAccessFile, movie: Box): List<Chapter> {
        val tracks = boxes(input, movie.from, movie.to).filter { it.type == "trak" }
        val wanted = tracks.firstNotNullOfOrNull { find(input, it, "tref", "chap") }
            ?.let { content(input, it).number(0) } ?: return emptyList()
        val track = tracks.firstOrNull { trackId(input, it) == wanted } ?: return emptyList()
        val header = content(input, find(input, track, "mdia", "mdhd")!!)
        val scale = header.number(if (header[0].toInt() == 1) 20 else 12)
        val table = find(input, track, "mdia", "minf", "stbl")!!
        fun part(type: String) = find(input, table, type)?.let { content(input, it) }

        val times = part("stts")!!
        val starts = mutableListOf<Long>()
        var time = 0L
        for (run in 0 until times.number(4).toInt()) {
            repeat(times.number(8 + run * 8).toInt().coerceAtMost(10_000)) {
                starts.add(time * 1000 / scale)
                time += times.number(12 + run * 8)
            }
        }
        val sizes = part("stsz")!!
        val sameSize = sizes.number(4)
        val short = part("stco")
        val chunks = short ?: part("co64")!!
        val width = if (short != null) 4 else 8
        val offsets = List(chunks.number(4).toInt()) { chunks.number(8 + it * width, width) }
        val grouping = part("stsc")!!
        val groups = List(grouping.number(4).toInt()) {
            grouping.number(8 + it * 12) to grouping.number(12 + it * 12)
        }
        val chapters = mutableListOf<Chapter>()
        var sample = 0
        for ((index, offset) in offsets.withIndex()) {
            val inChunk = groups.last { it.first <= index + 1 }.second
            var at = offset
            for (i in 0 until inChunk) {
                if (sample >= starts.size) return chapters
                val size = if (sameSize != 0L) sameSize else sizes.number(12 + sample * 4)
                input.seek(at)
                // Two bytes of length, then the title in UTF-8 or marked UTF-16.
                val title = ByteArray(input.readUnsignedShort().coerceAtMost((size - 2).toInt()))
                input.readFully(title)
                val marked = title.size >= 2 && title[0].toInt() and 0xfe == 0xfe
                chapters.add(
                    Chapter(starts[sample], String(title, if (marked) Charsets.UTF_16 else Charsets.UTF_8))
                )
                at += size
                sample++
            }
        }
        return chapters
    }
}
