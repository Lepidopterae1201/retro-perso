package code.name.monkey.retromusic.fragments.playlists

import code.name.monkey.retromusic.model.Song
import java.text.Collator

/** How the songs of one playlist are shown. The manual order stays the one that is saved. */
enum class PlaylistSort {
    MANUAL, TITLE, ARTIST, ALBUM, GENRE, YEAR, DURATION;

    /** [genres] maps song ids to genre names, and is only needed to sort by genre. */
    fun apply(songs: List<Song>, genres: Map<Long, String> = emptyMap()): List<Song> {
        // Ignores case and puts accented letters next to the plain ones.
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        val alphabetical = Comparator<String> { a, b -> collator.compare(a, b) }

        // Songs without the information come last.
        fun text(value: (Song) -> String?): Comparator<Song> =
            compareBy<Song> { value(it).isNullOrBlank() }
                .thenBy(alphabetical) { value(it).orEmpty() }

        val byTitle = text { it.title }
        val order = when (this) {
            MANUAL -> return songs
            TITLE -> byTitle
            ARTIST -> text { it.artistName }.then(byTitle)
            ALBUM -> text { it.albumName }.thenBy { it.trackNumber }.then(byTitle)
            GENRE -> text { genres[it.id] }.then(byTitle)
            YEAR -> compareByDescending<Song> { it.year }.then(byTitle)
            DURATION -> compareBy<Song> { it.duration }.then(byTitle)
        }
        return songs.sortedWith(order)
    }

    companion object {
        fun of(name: String?) = values().firstOrNull { it.name == name } ?: MANUAL
    }
}
