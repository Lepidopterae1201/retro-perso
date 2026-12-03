package code.name.monkey.retromusic.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkerTimeTest {
    @Test
    fun formatsAndParses() {
        assertEquals("01:02:03", MarkerTime.format(3_723_000))
        assertEquals(3_723_000L, MarkerTime.parse("01:02:03"))
        assertEquals(90_000L, MarkerTime.parse("1:30"))
        assertNull(MarkerTime.parse("1:75"))
        assertNull(MarkerTime.parse("abc"))
        assertNull(MarkerTime.parse("-5"))
    }
}
