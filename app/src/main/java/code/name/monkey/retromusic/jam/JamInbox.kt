package code.name.monkey.retromusic.jam

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Stores the files sent by guests. [accept] returns false for a file that is not playable. */
class JamInbox(
    private val directory: File,
    private val accept: (file: File, name: String, guest: String) -> Boolean,
) {

    enum class Result { ADDED, NOT_AUDIO, TOO_BIG, FULL, FAILED }

    fun receive(input: InputStream, length: Long, name: String, guest: String): Result {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension !in EXTENSIONS) return Result.NOT_AUDIO
        if (length <= 0 || length > MAX_FILE) return Result.TOO_BIG
        directory.mkdirs()
        val used = directory.listFiles()?.sumOf { it.length() } ?: 0
        // Always leave some room on the host phone.
        if (used + length > MAX_TOTAL || directory.usableSpace < length + MARGIN) return Result.FULL

        // The name chosen by the guest is never used as a path.
        var file: File? = null
        return try {
            file = File.createTempFile("song", ".$extension", directory)
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) throw IOException("Upload interrupted")
                    output.write(buffer, 0, read)
                    left -= read
                }
            }
            if (accept(file, name, guest)) {
                Result.ADDED
            } else {
                file.delete()
                Result.NOT_AUDIO
            }
        } catch (e: IOException) {
            file?.delete()
            Result.FAILED
        }
    }

    companion object {
        val EXTENSIONS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")
        const val MAX_FILE = 100L * 1024 * 1024
        private const val MAX_TOTAL = 1024L * 1024 * 1024
        private const val MARGIN = 500L * 1024 * 1024
    }
}
