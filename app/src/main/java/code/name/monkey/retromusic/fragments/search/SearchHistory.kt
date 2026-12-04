package code.name.monkey.retromusic.fragments.search

/** Recent searches, newest first. */
object SearchHistory {

    private const val SIZE = 10

    /** [history] with [query] in front; typing further the same search replaces it. */
    fun add(history: List<String>, query: String): List<String> {
        val added = query.trim().replace('\n', ' ')
        if (added.length < 2) return history
        return (listOf(added) + history.filterNot { it.equals(added, ignoreCase = true) }).take(SIZE)
    }

    fun encode(history: List<String>) = history.joinToString("\n")

    fun decode(text: String) = text.split("\n").filter { it.isNotEmpty() }
}
