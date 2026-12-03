package code.name.monkey.retromusic.jam

import code.name.monkey.retromusic.model.Song
import java.util.concurrent.atomic.AtomicLong

/**
 * Songs sent by guests live in the app's cache, not in the media library: very negative ids tell
 * them apart (-1 is already the empty song).
 */
object JamSongs {
    private const val FIRST_ID = -1000L
    private val counter = AtomicLong(System.currentTimeMillis())

    fun newId(): Long = -counter.incrementAndGet()

    fun isGuestSong(id: Long): Boolean = id < FIRST_ID

    /**
     * Where [from] moves so that a voted song plays soon: after the current one and after the songs
     * voted before it, which keep their turn. The index counts once the song is taken out.
     */
    fun promotionTarget(ids: List<Long>, current: Int, from: Int, promoted: Set<Long>): Int {
        var after = current + 1
        while (after < ids.size && after != from && ids[after] in promoted) after++
        return if (from < after) after - 1 else after
    }

    /**
     * Where a guest's new song goes among the [upcoming] ones, each given by its guest or null for
     * the host's. Guest songs play before the rest of the host's playlist, taking turns: a guest's
     * second song waits until everyone else's first one.
     */
    fun insertionIndex(upcoming: List<String?>, guest: String): Int {
        val waiting = upcoming.takeWhile { it != null }
        val turn = waiting.count { it == guest }
        val seen = HashMap<String, Int>()
        waiting.forEachIndexed { index, owner ->
            val ownerTurn = seen.getOrDefault(owner!!, 0)
            if (ownerTurn > turn) return index
            seen[owner] = ownerTurn + 1
        }
        return waiting.size
    }
}

val Song.isJamGuestSong: Boolean get() = JamSongs.isGuestSong(id)
