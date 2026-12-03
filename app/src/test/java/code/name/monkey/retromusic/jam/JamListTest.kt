package code.name.monkey.retromusic.jam

import org.junit.Assert.assertEquals
import org.junit.Test

class JamListTest {

    private fun track(title: String, artist: String, by: String) = JamTrack(1, title, artist, 0, by)

    private val tracks = listOf(
        track("Zèbre", "Bob", "Ana"), track("Été indien", "Joe", "Hôte"), track("abri", "Éva", "Ana")
    )

    private fun places(lines: List<JamLine>) = lines.map { it.index }

    @Test
    fun searchesFiltersAndSortsWithoutLosingPlaces() {
        assertEquals(listOf(0, 1, 2), places(JamList.lines(tracks, 0)))
        assertEquals(listOf(1), places(JamList.lines(tracks, 0, "ete joe")))
        assertEquals(listOf(0, 2), places(JamList.lines(tracks, 0, addedBy = "Ana")))
        assertEquals(listOf(2, 1, 0), places(JamList.lines(tracks, 0, sort = JamList.Sort.TITLE)))
        assertEquals(listOf(0, 2, 1), places(JamList.lines(tracks, 0, sort = JamList.Sort.ARTIST)))
        assertEquals(true, JamList.lines(tracks, 2, "abri").single().current)
    }
}
