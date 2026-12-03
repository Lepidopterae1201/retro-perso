package code.name.monkey.retromusic

import code.name.monkey.retromusic.fragments.playlists.PlaylistSort
import code.name.monkey.retromusic.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistSortTest {

    private fun song(id: Long, title: String, artist: String) =
        Song(id, title, 0, 0, 0, "", 0, 0, "", 0, artist, null, null)

    private val songs = listOf(song(1, "zèbre", "B"), song(2, "Été", "A"), song(3, "abri", "B"))

    private fun ids(sort: PlaylistSort, genres: Map<Long, String> = emptyMap()) =
        sort.apply(songs, genres).map { it.id }

    @Test
    fun sortsIgnoringCaseAndAccents() {
        assertEquals(listOf(1L, 2L, 3L), ids(PlaylistSort.MANUAL))
        assertEquals(listOf(3L, 2L, 1L), ids(PlaylistSort.TITLE))
        assertEquals(listOf(2L, 3L, 1L), ids(PlaylistSort.ARTIST))
    }

    @Test
    fun songsWithoutGenreComeLast() {
        assertEquals(listOf(1L, 3L, 2L), ids(PlaylistSort.GENRE, mapOf(1L to "Rock")))
        assertEquals(PlaylistSort.MANUAL, PlaylistSort.of("unknown"))
    }
}
