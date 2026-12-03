package code.name.monkey.retromusic.jam

/** What guests may do to the music; chosen by the host. */
enum class JamControl { NONE, VOTE, FREE }

/** A change decided by the guests, to be applied to the player. */
sealed class JamAction {
    data class Skip(val currentId: Long) : JamAction()
    data class PlayNow(val songId: Long) : JamAction()
    data class PlayNext(val songId: Long) : JamAction()
}

/**
 * Turns guests' requests into actions: at once when control is free, once most of the guests
 * present agree when it goes by vote.
 */
class JamVotes(private val now: () -> Long = System::currentTimeMillis) {

    var control = JamControl.VOTE
        @Synchronized get
        @Synchronized set(value) {
            field = value
            skip.clear()
            next.clear()
        }

    private val seen = HashMap<String, Long>()
    private val skip = HashSet<String>()
    private val next = HashMap<Long, HashSet<String>>()
    private var currentId: Long? = null
    private var lastSkip = Long.MIN_VALUE / 2

    /** Guests whose page asked for news lately: the others do not count. */
    private fun present() = seen.filterValues { now() - it < PRESENCE }.keys

    @Synchronized
    fun saw(guest: String) {
        seen[guest] = now()
    }

    @Synchronized
    fun onCurrentSong(id: Long?) {
        if (id == currentId) return
        currentId = id
        skip.clear()
        next.remove(id)
    }

    /** Votes needed: more than half of the guests present. */
    @Synchronized
    fun needed(): Int = present().size / 2 + 1

    @Synchronized
    fun skipVotes(): Int = skip.count { it in present() }

    @Synchronized
    fun hasVotedSkip(guest: String) = guest in skip

    @Synchronized
    fun nextVotes(id: Long): Int = next[id]?.count { it in present() } ?: 0

    @Synchronized
    fun hasVotedNext(guest: String, id: Long) = next[id]?.contains(guest) == true

    @Synchronized
    fun chosen(): List<Long> = next.keys.toList()

    /** [id] is the song the guest saw playing, so that a late tap does not skip the next one. */
    @Synchronized
    fun requestSkip(guest: String, id: Long): JamAction? {
        saw(guest)
        if (control == JamControl.NONE || id != currentId) return null
        if (control == JamControl.FREE) {
            // Two people tapping together must not skip two songs.
            if (now() - lastSkip < SKIP_PAUSE) return null
        } else {
            skip.add(guest)
            if (skipVotes() < needed()) return null
            skip.clear()
        }
        lastSkip = now()
        return JamAction.Skip(id)
    }

    /** Free control plays the song now; a vote only moves it right after the current one. */
    @Synchronized
    fun requestSong(guest: String, id: Long): JamAction? {
        saw(guest)
        if (control == JamControl.NONE || id == currentId) return null
        if (control == JamControl.FREE) return JamAction.PlayNow(id)
        next.getOrPut(id) { HashSet() }.add(guest)
        if (nextVotes(id) < needed()) return null
        next.remove(id)
        return JamAction.PlayNext(id)
    }

    private companion object {
        const val PRESENCE = 30_000L
        const val SKIP_PAUSE = 3_000L
    }
}
