package code.name.monkey.retromusic.tags

import java.util.Locale

object MarkerTime {
    fun format(millis: Long): String {
        val seconds = millis / 1000
        return String.format(
            Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60
        )
    }

    /** Reads "ss", "mm:ss" or "hh:mm:ss"; null if invalid. */
    fun parse(text: String): Long? {
        val parts = text.trim().split(":")
        if (parts.size > 3) return null
        val numbers = parts.map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        if (numbers.drop(1).any { it >= 60 }) return null
        return numbers.fold(0L) { total, n -> total * 60 + n } * 1000
    }
}
