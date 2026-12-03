package code.name.monkey.retromusic.jam

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Repairs UTF-8 text which a file declared, or a tool read, as Windows-1252 ("rÃ©" for "ré"). */
object JamText {

    private val windows = Charset.forName("windows-1252")

    /** An UTF-8 first byte followed by what a continuation byte looks like once misread. */
    private val suspicious = Regex("[Â-ô][\\u0080-¿ŒœŠšŸŽžƒˆ˜–—‘-‚“-„†-•…‰‹›€™]")

    fun repair(text: String): String =
        text.split('\n').joinToString("\n") { line ->
            if (suspicious.containsMatchIn(line)) decode(line) ?: line else line
        }

    /** Null when the line is not entirely misread UTF-8: it is then left as it is. */
    private fun decode(line: String): String? {
        val bytes = ByteArray(line.length)
        line.forEachIndexed { index, char ->
            bytes[index] = if (char.code <= 0xFF) {
                char.code.toByte()
            } else {
                val encoded = char.toString().toByteArray(windows)
                if (String(encoded, windows) != char.toString()) return null
                encoded[0]
            }
        }
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            null
        }
    }
}
