package code.name.monkey.retromusic.lyricsonline

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcLibTest {

    @Test
    fun readsResultsAndPutsTheMatchingLengthFirst() {
        val json = """[
            {"trackName":"long","artistName":"a","duration":300.5,"syncedLyrics":"[00:01]x","plainLyrics":"x"},
            {"trackName":"plain","artistName":"a","duration":200,"syncedLyrics":null,"plainLyrics":"y"},
            {"trackName":"timed","artistName":"a","duration":201,"syncedLyrics":"[00:01]z","plainLyrics":"z"},
            {"trackName":"none","artistName":"a","duration":200,"instrumental":true}
        ]"""
        val results = LrcLib.rank(LrcLib.parse(json), 200_000)
        assertEquals(listOf("timed", "plain", "long"), results.map { it.title })
        assertEquals(null, results[1].synced)
    }

    @Test
    fun cleansTitles() {
        assertEquals("Addict", LrcLib.cleanTitle("Addict (feat. Someone) [Official Video]"))
        assertEquals("Song (Reprise)", LrcLib.cleanTitle("Song (Reprise)"))
    }
}
