package code.name.monkey.retromusic.tags

import code.name.monkey.retromusic.db.ListenEntity
import code.name.monkey.retromusic.helper.StopWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenStatsTest {
    @Test
    fun pickedDaysAreWholeLocalDays() {
        val zone = java.util.TimeZone.getTimeZone("GMT+02:00")
        val day = 86_400_000L
        val range = ListenStats.dayRange(day, 2 * day, zone)
        assertEquals(day - 7_200_000, range.first)
        assertEquals(3 * day - 7_200_000 - 1, range.last)
    }

    @Test
    fun countsAfterHalfOrFourMinutes() {
        assertFalse(ListenStats.isSignificant(49_999, 100_000))
        assertTrue(ListenStats.isSignificant(50_000, 100_000))
        assertTrue(ListenStats.isSignificant(240_000, 3_600_000))
        assertFalse(ListenStats.isSignificant(0, 0))
    }

    @Test
    fun pausingAStoppedWatchAddsNothing() {
        val watch = StopWatch()
        watch.pause()
        assertEquals(0L, watch.elapsedTime)
    }

    @Test
    fun topIsOrderedByCount() {
        val listens = listOf("a", "b", "b").map {
            ListenEntity(songId = 1, path = "", duration = 1, title = it, artist = "x", playedAt = 0)
        }
        assertEquals(listOf("b" to 2, "a" to 1), ListenStats.top(listens, 10) { it.title })
    }

    @Test
    fun timelineKeepsEmptyDays() {
        val day = 86_400_000L
        val now = 1_700_000_000_000L
        val listen = ListenEntity(songId = 1, path = "", duration = 1, title = "a", artist = "x", playedAt = now)
        val slots = ListenStats.filledTimeline(listOf(listen), false, now - 3 * day, now)
        assertEquals(listOf(0, 0, 0, 1), slots.map { it.second })
    }
}
