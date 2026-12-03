package code.name.monkey.retromusic.jam

import java.text.Normalizer

/** One line of the Jam playlist; [index] is its place in the player queue. */
data class JamLine(val index: Int, val track: JamTrack, val current: Boolean)

/** What is shown of the playlist: searching, filtering and sorting never change the queue. */
object JamList {

    enum class Sort { QUEUE, TITLE, ARTIST, ADDED_BY }

    private val marks = Regex("\\p{Mn}+")

    private fun plain(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()

    fun lines(
        tracks: List<JamTrack>,
        currentIndex: Int,
        query: String = "",
        sort: Sort = Sort.QUEUE,
        addedBy: String? = null,
    ): List<JamLine> {
        val words = plain(query).split(' ').filter { it.isNotBlank() }
        val shown = tracks.indices.map { JamLine(it, tracks[it], it == currentIndex) }.filter {
            val text = plain("${it.track.title} ${it.track.artist}")
            (addedBy == null || it.track.addedBy == addedBy) && words.all { word -> word in text }
        }
        return when (sort) {
            Sort.QUEUE -> shown
            Sort.TITLE -> shown.sortedBy { plain(it.track.title) }
            Sort.ARTIST -> shown.sortedBy { plain(it.track.artist) }
            Sort.ADDED_BY -> shown.sortedBy { plain(it.track.addedBy) }
        }
    }
}
