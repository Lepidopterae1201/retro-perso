package code.name.monkey.retromusic.jam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JamPartyTest {

    private fun promote(ids: MutableList<Long>, current: Long, id: Long, promoted: MutableSet<Long>) {
        val from = ids.indexOf(id)
        val to = JamSongs.promotionTarget(ids, ids.indexOf(current), from, promoted)
        ids.add(to, ids.removeAt(from))
        promoted.add(id)
    }

    @Test
    fun votedSongsKeepTheirTurn() {
        val ids = mutableListOf(1L, 2L, 3L, 4L, 5L)
        val promoted = mutableSetOf<Long>()
        promote(ids, 2, 4, promoted)
        assertEquals(listOf(1L, 2L, 4L, 3L, 5L), ids)
        promote(ids, 2, 5, promoted)
        assertEquals(listOf(1L, 2L, 4L, 5L, 3L), ids)
        // From before the current song.
        promote(ids, 2, 1, promoted)
        assertEquals(listOf(2L, 4L, 5L, 1L, 3L), ids)
    }

    @Test
    fun pauseAndPreviousNeedTheMajority() {
        val votes = JamVotes { 0L }
        votes.saw("a")
        votes.saw("b")
        votes.onCurrentSong(1)
        votes.onPlaying(true)
        assertEquals(null, votes.requestPlaying("a", false))
        assertEquals(JamAction.SetPlaying(false), votes.requestPlaying("b", false))
        // Already playing: nothing to ask.
        assertEquals(null, votes.requestPlaying("a", true))
        assertEquals(null, votes.requestPrevious("a", 1))
        assertEquals(JamAction.Previous(1), votes.requestPrevious("b", 1))
    }

    @Test
    fun historyIgnoresRepeatsAndQrIsAPicture() {
        val session = JamSession("host")
        val track = JamTrack(1, "a", "b", 0, "host")
        session.record(track)
        session.record(track)
        assertEquals(1, session.played.size)
        assertTrue(JamQr.svg("http://192.168.0.2:8765/?code=ABC").startsWith("<svg"))
    }
}
