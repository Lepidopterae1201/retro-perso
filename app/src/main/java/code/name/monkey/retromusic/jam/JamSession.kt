package code.name.monkey.retromusic.jam

import code.name.monkey.retromusic.model.Song
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class JamTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val duration: Long,
    val addedBy: String,
)

/** State of one Jam. Read by the server threads and written by the app, hence synchronized. */
class JamSession(val hostName: String) {

    /** Secret carried by the invitation link; nothing is served without it. */
    val code: String = randomText(6)
    private val guestsByToken = LinkedHashMap<String, String>()

    /** Copy of the player queue, which is the Jam playlist. */
    @Volatile
    var tracks: List<JamTrack> = emptyList()
        set(value) {
            field = value
            queueVersion++
        }

    /** Tells pages when to fetch the playlist again. */
    @Volatile
    var queueVersion = 0
        private set

    /** A playlist of the host which guests may pick from; empty until the host opens one. */
    class Catalogue(
        val name: String = "",
        val tracks: List<JamTrack> = emptyList(),
        val songs: Map<Long, Song> = emptyMap(),
        val version: Int = 0,
    )

    @Volatile
    var catalogue = Catalogue()
        private set

    fun offer(name: String, tracks: List<JamTrack>, songs: Map<Long, Song> = emptyMap()) {
        catalogue = Catalogue(name, tracks, songs, catalogue.version + 1)
    }

    /** Adds a song of the catalogue to the queue for a guest; set by the service. */
    @Volatile
    var pick: (Long, String) -> Unit = { _, _ -> }

    /** Songs picked but not yet in the queue, so that a double tap adds one. */
    val picking: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** What was played, in order, for the summary at the end. */
    private val history = ArrayList<JamTrack>()

    val played: List<JamTrack>
        @Synchronized get() = history.toList()

    @Synchronized
    fun record(track: JamTrack) {
        if (history.lastOrNull()?.id != track.id) history.add(track)
    }

    /** Files sent by guests, which the host may keep before ending the Jam. */
    val received = ConcurrentHashMap<Long, Song>()

    /** Lyrics of a song of the playlist, timed (LRC) or plain; set by the service. */
    @Volatile
    var lyrics: (Long) -> String? = { null }

    /** Small picture of a song of the playlist, as JPEG; set by the service. */
    @Volatile
    var cover: (Long) -> ByteArray? = { null }

    @Volatile
    var currentIndex: Int = -1

    @Volatile
    var playing: Boolean = false

    val chat = JamChat()

    /** Whether guests may come through Tailscale. */
    @Volatile
    var remote = false

    /** Both are off until the host turns them on. */
    @Volatile
    var listening = false

    @Volatile
    var downloads = false

    /** Guests who do not want their songs downloaded by the others. */
    val keptPrivate: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Position in the current song, as read at [positionAt]. */
    @Volatile
    var position = 0L

    @Volatile
    var positionAt = 0L

    /** Gives the bytes of a song of the playlist; set by the service. */
    @Volatile
    var audio: (Long) -> JamAudio? = { null }

    fun mayDownload(songId: Long, guest: String): Boolean {
        val owner = owners[songId]
        return downloads && (owner == null || owner == guest || owner !in keptPrivate)
    }

    val votes = JamVotes()

    /** Songs moved up by a vote: later voted songs queue after them. */
    val promoted: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** Applies what guests decided; set by the service. */
    @Volatile
    var perform: (JamAction) -> Unit = {}

    /** Guest who sent each song, by song id. */
    val owners = ConcurrentHashMap<Long, String>()
    private val uploads = HashMap<String, Int>()

    /** Counts a song against the guest's allowance; false once it is used up. */
    @Synchronized
    fun reserveUpload(guest: String): Boolean {
        val count = uploads.getOrDefault(guest, 0)
        if (count >= MAX_SONGS_PER_GUEST) return false
        uploads[guest] = count + 1
        return true
    }

    @Synchronized
    fun cancelUpload(guest: String) {
        uploads[guest] = uploads.getOrDefault(guest, 1) - 1
    }

    val guests: List<String>
        @Synchronized get() = guestsByToken.values.toList()

    /** Returns the new guest's token, or null if the name is empty or the Jam is full. */
    @Synchronized
    fun join(name: String): String? {
        val clean = name.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(MAX_NAME).trim()
        if (clean.isEmpty() || guestsByToken.size >= MAX_GUESTS) return null
        // Two guests with the same name must stay distinguishable.
        val taken = guestsByToken.values.toSet() + hostName
        var unique = clean
        var number = 2
        while (unique in taken) unique = "$clean ${number++}"
        val token = randomText(24)
        guestsByToken[token] = unique
        return token
    }

    @Synchronized
    fun guestName(token: String): String? = guestsByToken[token]

    companion object {
        const val MAX_NAME = 20
        const val MAX_GUESTS = 30
        const val MAX_SONGS_PER_GUEST = 30

        // No 0/O or 1/I, so that the code can be read aloud.
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val random = SecureRandom()

        private fun randomText(length: Int) =
            String(CharArray(length) { ALPHABET[random.nextInt(ALPHABET.length)] })
    }
}
