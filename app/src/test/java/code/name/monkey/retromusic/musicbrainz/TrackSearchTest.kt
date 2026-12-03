package code.name.monkey.retromusic.musicbrainz

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackSearchTest {

    @Test
    fun guessesTheArtistOfBadlyTaggedSongs() {
        assertEquals("Song" to "Band", TrackSearch.guess("Band - Song", "<unknown>"))
        assertEquals("A - B" to "Known", TrackSearch.guess("A - B", "Known"))
    }

    @Test
    fun putsTheStudioAlbumOfTheSameLengthFirst() {
        val json = """{"recordings":[
          {"title":"S","length":300000,"artist-credit":[{"name":"A"}],"releases":[{"title":"Long"}]},
          {"title":"S","length":200000,"artist-credit":[{"name":"A"}],"releases":[
            {"title":"Best of","date":"1990","release-group":{"primary-type":"Album","secondary-types":["Compilation"]}},
            {"title":"First","date":"1971-02-01","release-group":{"primary-type":"Album"},
             "media":[{"track":[{"number":"4"}]}]}]}]}"""
        val results = TrackSearch.parse(json, 201000)
        assertEquals(listOf("First", "Best of", "Long"), results.map { it.album })
        assertEquals(TrackInfo("S", "A", "First", "A", "1971", "4"), results.first())
    }
}
