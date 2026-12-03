package code.name.monkey.retromusic.jam

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JamServerTest {

    private val session =
        JamSession("Hôte", listOf(JamTrack(1, "Été <b>", "Artiste", 65_000, "Hôte")))
    private val server = JamServer(0, session, "<p>page é</p>")

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.stop()

    private fun call(path: String, form: String? = null): Pair<Int, String> {
        val url = URL("http://127.0.0.1:${server.listeningPort}$path")
        val connection = url.openConnection() as HttpURLConnection
        if (form != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.outputStream.use { it.write(form.toByteArray()) }
        }
        val status = connection.responseCode
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        return status to stream.bufferedReader().use { it.readText() }
    }

    @Test
    fun guestJoinsAndSeesThePlaylist() {
        assertEquals(200 to "<p>page é</p>", call("/"))

        val name = URLEncoder.encode("Zoé & co", "UTF-8")
        // Typed codes may be in lower case.
        val (joined, body) = call("/api/join", "code=${session.code.lowercase()}&name=$name")
        assertEquals(200, joined)
        val token = JSONObject(body).getString("token")

        session.currentId = 1
        val (status, state) = call("/api/state?code=${session.code}&token=$token")
        assertEquals(200, status)
        val json = JSONObject(state)
        assertEquals("Zoé & co", json.getString("you"))
        val track = json.getJSONArray("tracks").getJSONObject(0)
        assertEquals("Été <b>", track.getString("title"))
        assertTrue(track.getBoolean("current"))
    }

    @Test
    fun nothingIsGivenWithoutTheCodeAndAToken() {
        assertEquals(403, call("/api/state?code=nope&token=x").first)
        assertEquals(403, call("/api/join", "code=nope&name=a").first)
        assertEquals(401, call("/api/state?code=${session.code}&token=x").first)
        assertEquals(404, call("/api/other?code=${session.code}").first)
        assertEquals(400, call("/api/join", "code=${session.code}&name=" + "a".repeat(10_000)).first)
        assertTrue(session.guests.isEmpty())
    }
}
