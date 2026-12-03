package code.name.monkey.retromusic.jam

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JamTest {

    private fun ip(text: String) = InetAddress.getByName(text)

    @Test
    fun guestNamesAreCleanedAndUnique() {
        val session = JamSession("Sam")
        val first = session.join("  Sam \n ")!!
        val second = session.join("Sam")!!
        assertEquals("Sam 2", session.guestName(first))
        assertEquals("Sam 3", session.guestName(second))
        assertNull(session.join("   "))
        assertEquals(JamSession.MAX_NAME, session.guestName(session.join("x".repeat(50))!!)!!.length)
        assertNull(session.guestName("unknown"))
    }

    @Test
    fun jamHasAGuestLimit() {
        val session = JamSession("Host")
        repeat(JamSession.MAX_GUESTS) { session.join("guest") }
        assertNull(session.join("one too many"))
    }

    @Test
    fun wifiAddressIsPreferredAndMobileDataIgnored() {
        val picked = JamNetwork.pick(
            listOf(
                "rmnet0" to ip("10.1.2.3"),
                "eth0" to ip("172.16.0.4"),
                "wlan0" to ip("192.168.0.91"),
            )
        )
        assertEquals(ip("192.168.0.91"), picked)
        assertNull(JamNetwork.pick(listOf("rmnet0" to ip("10.1.2.3"), "wlan0" to ip("8.8.8.8"))))
    }

    @Test
    fun tailscaleIsOnlyAllowedWhenTheHostSaysSo() {
        val guest = ip("100.101.102.103")
        assertEquals(false, JamNetwork.isAllowed(guest, false))
        assertEquals(true, JamNetwork.isAllowed(guest, true))
        assertEquals(false, JamNetwork.isAllowed(ip("100.128.0.1"), true))
        assertEquals(false, JamNetwork.isAllowed(ip("8.8.8.8"), true))
        // The same range on mobile data is not Tailscale.
        assertNull(JamNetwork.pickTailscale(listOf("rmnet0" to guest)))
        assertEquals(guest, JamNetwork.pickTailscale(listOf("rmnet0" to ip("100.70.0.1"), "tun0" to guest)))
    }

    @Test
    fun eachGuestHasAnUploadLimit() {
        val session = JamSession("Host")
        repeat(JamSession.MAX_SONGS_PER_GUEST) { assertEquals(true, session.reserveUpload("a")) }
        assertEquals(false, session.reserveUpload("a"))
        session.cancelUpload("a")
        assertEquals(true, session.reserveUpload("a"))
    }
}
