package code.name.monkey.retromusic.tags

import java.text.Normalizer

object TagLogic {
    private val diacritics = Regex("\\p{Mn}+")

    /** Lowercase without accents: "Crème" and "creme" give the same key. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
            .replace(diacritics, "")
            .lowercase()

    data class SongRef(val id: Long, val path: String, val duration: Long)

    /**
     * Finds the song a stored reference points to: same path first (the system may
     * renumber ids), otherwise same id and duration (the file was moved).
     * Null when the song is currently missing; its data is then kept untouched.
     */
    fun resolve(stored: SongRef, byPath: Map<String, SongRef>, byId: Map<Long, SongRef>): SongRef? =
        byPath[stored.path] ?: byId[stored.id]?.takeIf { it.duration == stored.duration }
}
