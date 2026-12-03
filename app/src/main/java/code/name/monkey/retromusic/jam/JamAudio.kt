package code.name.monkey.retromusic.jam

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** A song of the Jam as bytes, to be listened to or downloaded. */
class JamAudio(
    val fileName: String,
    val length: Long,
    private val opener: () -> InputStream,
) {
    val mime: String
        get() = when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a", "mp4" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            else -> "application/octet-stream"
        }

    /** Reads from byte [start], without ever going past the announced length. */
    fun open(start: Long = 0): InputStream {
        val input = opener()
        var toSkip = start
        while (toSkip > 0) {
            val skipped = input.skip(toSkip)
            if (skipped <= 0) {
                input.close()
                throw IOException("Cannot skip")
            }
            toSkip -= skipped
        }
        return object : FilterInputStream(input) {
            override fun available() = super.available().coerceAtLeast(0)
        }
    }

    companion object {
        /** First and last byte asked by a Range header; null if it cannot be satisfied. */
        fun range(header: String, length: Long): LongRange? {
            val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(header.trim()) ?: return null
            val (from, to) = match.destructured
            if (from.isEmpty()) {
                val last = to.toLongOrNull() ?: return null
                return if (last <= 0) null else (length - last).coerceAtLeast(0) until length
            }
            val start = from.toLongOrNull() ?: return null
            val end = minOf(to.toLongOrNull() ?: (length - 1), length - 1)
            return if (start > end) null else start..end
        }

        /** Zips the songs while they are being sent: nothing is written on the phone. */
        fun zip(songs: List<JamAudio>): InputStream {
            val output = PipedOutputStream()
            val input = PipedInputStream(output, 64 * 1024)
            thread(name = "jam-zip") {
                runCatching {
                    ZipOutputStream(output).use { zip ->
                        // Audio does not compress: only store it.
                        zip.setLevel(Deflater.NO_COMPRESSION)
                        songs.forEachIndexed { index, song ->
                            val name = "%02d - %s".format(index + 1, song.fileName)
                            zip.putNextEntry(ZipEntry(name))
                            song.open().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
                runCatching { output.close() }
            }
            return input
        }
    }
}
