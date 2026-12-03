package code.name.monkey.retromusic.musicbrainz

import java.io.IOException
import kotlin.math.abs
import org.json.JSONException
import org.json.JSONObject

/** One way MusicBrainz knows a song: on a given album. Empty values are unknown. */
data class TrackInfo(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: String,
    val track: String,
)

object TrackSearch {

    /** Badly tagged downloads often have "Artist - Title" as title and no artist. */
    fun guess(title: String, artist: String): Pair<String, String> {
        val unknown = artist.isBlank() || artist.contains("unknown", ignoreCase = true)
        if (!unknown) return title to artist
        val parts = title.split(" - ", limit = 2)
        return if (parts.size == 2) parts[1].trim() to parts[0].trim() else title to ""
    }

    /** Blocking. [duration] in milliseconds puts the matching recordings first. */
    fun search(title: String, artist: String, duration: Long): List<TrackInfo> {
        val (song, by) = guess(title, artist)
        if (song.isBlank()) return emptyList()
        val query = "recording:" + MusicBrainz.quote(song) +
            if (by.isBlank()) "" else " AND artist:" + MusicBrainz.quote(by)
        return parse(MusicBrainz.search("recording", query), duration)
    }

    private class Candidate(val info: TrackInfo, val gap: Long, val kind: Int)

    fun parse(json: String, duration: Long): List<TrackInfo> = try {
        val recordings = JSONObject(json).getJSONArray("recordings")
        val found = ArrayList<Candidate>()
        for (i in 0 until recordings.length()) {
            val recording = recordings.getJSONObject(i)
            val artist = MusicBrainz.artistOf(recording)
            val length = recording.optLong("length", 0)
            val gap = if (length > 0) abs(length - duration) / 5000 else 100
            val releases = recording.optJSONArray("releases")
            for (j in 0 until (releases?.length() ?: 0)) {
                val release = releases!!.getJSONObject(j)
                val group = release.optJSONObject("release-group")
                // A studio album before singles, and those before compilations and lives.
                val kind = when {
                    group?.has("secondary-types") == true -> 2
                    group?.optString("primary-type") == "Album" -> 0
                    else -> 1
                }
                val track = release.optJSONArray("media")?.optJSONObject(0)
                    ?.optJSONArray("track")?.optJSONObject(0)?.optString("number").orEmpty()
                val info = TrackInfo(
                    recording.optString("title"),
                    artist,
                    release.optString("title"),
                    MusicBrainz.artistOf(release).ifEmpty { artist },
                    release.optString("date").take(4),
                    track.takeIf { it.toIntOrNull() != null }.orEmpty(),
                )
                found.add(Candidate(info, gap, kind))
            }
        }
        found.sortedWith(
            compareBy<Candidate> { it.gap }.thenBy { it.kind }
                .thenBy { it.info.year.ifEmpty { "9999" } }
        ).map { it.info }.distinctBy { listOf(it.album, it.artist, it.year) }.take(15)
    } catch (e: JSONException) {
        throw IOException(e)
    }
}
