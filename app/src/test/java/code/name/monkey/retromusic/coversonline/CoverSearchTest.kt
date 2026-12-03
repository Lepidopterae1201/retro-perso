package code.name.monkey.retromusic.coversonline

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSearchTest {

    @Test
    fun readsAlbumsAndTheAlbumsOfASong() {
        val albums = CoverSearch.parseAlbums(
            """{"release-groups":[{"id":"a1","title":"T","first-release-date":"1971-09-09",
                "artist-credit":[{"name":"A","joinphrase":" & "},{"name":"B"}]}]}"""
        )
        assertEquals(CoverResult("a1", "T", "A & B", "1971"), albums.single())
        val fromSong = CoverSearch.parseRecordings(
            """{"recordings":[{"artist-credit":[{"name":"A"}],"releases":[
                {"date":"2000","release-group":{"id":"g","title":"G"}},
                {"date":"2001","release-group":{"id":"g","title":"G"}}]}]}"""
        )
        assertEquals(listOf(CoverResult("g", "G", "A", "2000")), fromSong)
    }
}
