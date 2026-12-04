package code.name.monkey.retromusic.spoken

/** What counts as spoken audio and where to resume it. */
object SpokenRules {

    // Folders that Android itself reserves for this.
    private val reserved = listOf("/audiobooks/", "/podcasts/")

    /** Closer than this to either end, there is nothing worth resuming. */
    private const val EDGE = 5_000L

    fun isSpoken(
        path: String, folders: Set<String>,
        files: Set<String> = emptySet(), excluded: Set<String> = emptySet(),
    ) = path !in excluded && (path in files ||
        folders.any { path.startsWith("$it/") } || reserved.any { path.contains(it, ignoreCase = true) })

    /** The position to keep, or null to start over next time. */
    fun toKeep(position: Long, duration: Long): Long? =
        position.takeIf { it >= EDGE && (duration <= 0 || it < duration - EDGE) }

    /** [songs] without spoken ones, unless there is nothing else. */
    fun <T> forShuffle(songs: List<T>, spoken: (T) -> Boolean): List<T> =
        songs.filterNot(spoken).ifEmpty { songs }
}
