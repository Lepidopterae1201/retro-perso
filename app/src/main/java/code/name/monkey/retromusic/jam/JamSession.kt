package code.name.monkey.retromusic.jam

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

    @Volatile
    var currentIndex: Int = -1

    @Volatile
    var playing: Boolean = false

    val chat = JamChat()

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

    /** Songs moved up by a vote: guests' new songs queue after them. */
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
