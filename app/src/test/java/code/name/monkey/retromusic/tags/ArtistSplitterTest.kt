package code.name.monkey.retromusic.tags

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSplitterTest {
    private fun artists(artist: String, title: String = "Song") = ArtistSplitter.artists(artist, title)

    @Test
    fun splitsOnDefaultSeparatorOnly() {
        assertEquals(listOf("Bigflo", "Oli"), artists("Bigflo & Oli"))
        assertEquals(listOf("R3HAB, Inna", "Sash!"), artists("R3HAB, Inna & Sash!"))
    }

    @Test
    fun overrideAppliesToItsCreditOnly() {
        val overrides = mapOf("R3HAB, Inna & Sash!" to "& ,", "Simon & Garfunkel" to "")
        assertEquals(
            listOf("R3HAB", "Inna", "Sash!"),
            ArtistSplitter.artists("R3HAB, Inna & Sash!", "Song", "&", overrides)
        )
        assertEquals(
            listOf("Simon & Garfunkel"),
            ArtistSplitter.artists("Simon & Garfunkel", "Song", "&", overrides)
        )
    }

    @Test
    fun readsFeaturedArtistsFromTitle() {
        assertEquals(
            listOf("Jonathan Young", "Caleb Hyles"),
            artists("Jonathan Young", "Skyrim Theme (feat. Caleb Hyles)")
        )
        assertEquals(
            listOf("A", "Travis Carte", "ToxicxEternity"),
            artists("A", "Blue (Da Ba Dee) [feat. Travis Carte & ToxicxEternity]")
        )
        assertEquals(listOf("A", "B"), artists("A", "Song ft. B - Remix"))
        assertEquals(listOf("A"), artists("A", "A feat of strength"))
    }

    @Test
    fun readsFeatInArtistTagWithoutDuplicates() {
        assertEquals(listOf("A", "B"), artists("A feat. B", "Song (feat. B)"))
        assertEquals(listOf("A", "B"), artists("A (ft. B)"))
        assertEquals(listOf("Daft Punk"), artists("Daft Punk"))
    }

    @Test
    fun wordSeparatorMustStandAlone() {
        assertEquals(listOf("Alex", "Max"), ArtistSplitter.split("Alex x Max", "x"))
    }
}
