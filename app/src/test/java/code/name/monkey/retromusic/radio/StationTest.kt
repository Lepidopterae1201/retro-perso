package code.name.monkey.retromusic.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class StationTest {

    private val fip = Station("1", "FIP", "https://a", "jazz,public", "France", "", "AAC", 128)

    @Test
    fun savedStationsComeBackUnchanged() {
        assertEquals(listOf(fip), Station.list(Station.text(listOf(fip))))
    }

    @Test
    fun stationsWithoutNameOrAddressAreIgnored() {
        val text = """[{"name":" ","url":"https://a"},{"name":"B"},{"name":"C","url":"https://c"}]"""
        assertEquals(listOf("C"), Station.list(text).map { it.name })
    }

    @Test
    fun mergingKeepsOneOfEachStation() {
        val other = fip.copy(id = "2")
        assertEquals(listOf(fip, other), Station.merge(listOf(fip), listOf(fip.copy(name = "x"), other)))
    }

    @Test
    fun detailsSkipWhatIsUnknown() {
        assertEquals("France · jazz, public · AAC 128 kb/s", fip.details)
        assertEquals("", Station("3", "n", "u", codec = "UNKNOWN").details)
    }
}
