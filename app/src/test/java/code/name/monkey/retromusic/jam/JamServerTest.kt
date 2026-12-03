package code.name.monkey.retromusic.jam

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.file.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JamServerTest {

    private val session = JamSession("Hôte").apply {
        tracks = listOf(JamTrack(1, "Été <b>", "Artiste", 65_000, "Hôte"))
    }
    private val directory = Files.createTempDirectory("jam").toFile()
    private val received = mutableListOf<String>()
    private val inbox = JamInbox(directory) { file, name, guest ->
        received.add("$guest:$name:${file.readText()}")
        file.readText() != "bad"
    }
    private val server = JamServer(0, session, "<p>page é</p>", inbox)

    @Before
    fun start() = server.start()

    @After
    fun stop() {
        server.stop()
        directory.deleteRecursively()
    }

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

        session.currentIndex = 0
        val (status, state) = call("/api/state?code=${session.code}&token=$token")
        assertEquals(200, status)
        val json = JSONObject(state)
        assertEquals("Zoé & co", json.getString("you"))
        val list = JSONObject(call("/api/queue?code=${session.code}&token=$token").second)
        assertEquals(json.getInt("version"), list.getInt("version"))
        val track = list.getJSONArray("tracks").getJSONObject(0)
        assertEquals("Été <b>", track.getString("title"))
        assertEquals(0, json.getInt("currentIndex"))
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

    @Test
    fun guestSendsASong() {
        val token = JSONObject(call("/api/join", "code=${session.code}&name=Zoe").second)
            .getString("token")
        fun send(name: String, content: String, withToken: String = token) =
            call("/api/upload?code=${session.code}&token=$withToken&name=$name", content)

        fun result(name: String, content: String) =
            JSONObject(send(name, content).second).getString("result")

        assertEquals("ADDED", result("a.mp3", "music"))
        assertEquals("NOT_AUDIO", result("a.exe", "music"))
        assertEquals("NOT_AUDIO", result("b.mp3", "bad"))
        assertEquals(401, send("a.mp3", "music", "x").first)
        assertEquals(listOf("Zoe:a.mp3:music", "Zoe:b.mp3:bad"), received)
        // Only the accepted file is kept, under a name of our own.
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test
    fun guestControlsTheMusic() {
        val actions = mutableListOf<JamAction>()
        session.perform = { actions.add(it) }
        val token = JSONObject(call("/api/join", "code=${session.code}&name=Zoe").second)
            .getString("token")
        session.currentIndex = 0
        val form = "code=${session.code}&token=$token&id=1"
        val state = JSONObject(call("/api/state?code=${session.code}&token=$token").second)
        assertEquals("VOTE", state.getString("control"))
        // Alone, one vote is the majority.
        assertEquals(200, call("/api/skip", form).first)
        assertEquals(listOf<JamAction>(JamAction.Skip(1)), actions)
        assertEquals(401, call("/api/skip", "code=${session.code}&token=x&id=1").first)
    }

    private fun join(name: String) =
        JSONObject(call("/api/join", "code=${session.code}&name=$name").second).getString("token")

    private fun get(path: String, range: String? = null): HttpURLConnection {
        val connection = URL("http://127.0.0.1:${server.listeningPort}$path")
            .openConnection() as HttpURLConnection
        range?.let { connection.setRequestProperty("Range", it) }
        return connection
    }

    @Test
    fun listeningAndDownloadingNeedTheHost() {
        val token = join("Zoe")
        session.currentIndex = 0
        session.audio = { JamAudio("é.mp3", 10) { "0123456789".byteInputStream() } }
        val query = "code=${session.code}&token=$token&id=1"
        assertEquals(403, get("/api/audio?$query").responseCode)
        assertEquals(403, get("/api/download?$query").responseCode)
        assertEquals(403, get("/api/zip?$query").responseCode)

        session.listening = true
        val part = get("/api/audio?$query", "bytes=2-5")
        assertEquals(206, part.responseCode)
        assertEquals("bytes 2-5/10", part.getHeaderField("Content-Range"))
        assertEquals("2345", part.inputStream.bufferedReader().readText())

        session.downloads = true
        val file = get("/api/download?$query")
        assertEquals("0123456789", file.inputStream.bufferedReader().readText())
        assertTrue(file.getHeaderField("Content-Disposition").endsWith("%C3%A9.mp3"))
        val zip = java.util.zip.ZipInputStream(get("/api/zip?$query").inputStream)
        assertEquals("01 - é.mp3", zip.nextEntry.name)
        assertEquals("0123456789", zip.readBytes().decodeToString())
    }

    @Test
    fun guestsCanKeepTheirSongs() {
        val owner = join("Ana")
        val other = join("Bob")
        session.downloads = true
        session.owners[1] = "Ana"
        call("/api/share", "code=${session.code}&token=$owner&allow=false")
        assertEquals(false, session.mayDownload(1, "Bob"))
        assertTrue(session.mayDownload(1, "Ana"))
        assertEquals(403, get("/api/download?code=${session.code}&token=$other&id=1").responseCode)
    }

    @Test
    fun guestsChat() {
        val token = join("Zoe")
        val text = URLEncoder.encode("coucou 👻", "UTF-8")
        call("/api/say", "code=${session.code}&token=$token&text=$text")
        val state = JSONObject(call("/api/state?code=${session.code}&token=$token&since=0").second)
        assertEquals("coucou 👻", state.getJSONArray("messages").getJSONObject(0).getString("text"))
    }
}
