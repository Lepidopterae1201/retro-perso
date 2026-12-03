package code.name.monkey.retromusic.jam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JamVotesTest {

    private var time = 0L
    private val votes = JamVotes { time }.apply {
        onCurrentSong(1)
        listOf("a", "b", "c").forEach { saw(it) }
    }

    @Test
    fun majorityOfPresentGuestsDecides() {
        assertNull(votes.requestSkip("a", 1))
        // Voting twice does not count twice.
        assertNull(votes.requestSkip("a", 1))
        assertEquals(JamAction.Skip(1), votes.requestSkip("b", 1))
        assertNull(votes.requestSong("a", 5))
        assertEquals(JamAction.PlayNext(5), votes.requestSong("c", 5))
    }

    @Test
    fun absentGuestsAndOldVotesDoNotCount() {
        assertNull(votes.requestSkip("a", 1))
        votes.onCurrentSong(2)
        assertEquals(0, votes.skipVotes())
        assertNull(votes.requestSkip("b", 1))
        time += 60_000
        assertEquals(JamAction.Skip(2), votes.requestSkip("a", 2))
    }

    @Test
    fun hostChoosesTheMode() {
        votes.control = JamControl.NONE
        assertNull(votes.requestSkip("a", 1))
        assertNull(votes.requestSong("a", 5))
        votes.control = JamControl.FREE
        assertEquals(JamAction.PlayNow(5), votes.requestSong("a", 5))
        assertEquals(JamAction.Skip(1), votes.requestSkip("a", 1))
        assertNull(votes.requestSkip("b", 1))
    }
}
