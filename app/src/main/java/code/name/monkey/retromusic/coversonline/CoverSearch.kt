package code.name.monkey.retromusic.coversonline

import code.name.monkey.retromusic.musicbrainz.MusicBrainz
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/** An album as MusicBrainz knows it; its picture, if any, is on the Cover Art Archive. */
data class CoverResult(
    val id: String,
    val title: String,
    val artist: String,
    val year: String,
) {
    private val base get() = "https://coverartarchive.org/release-group/$id"
    val thumbnail get() = "$base/front-250"
    val image get() = "$base/front-1200"
}

/** Only the album or song title and the artist are sent, and only when the user asks. */
object CoverSearch {

    /** Blocking. The album first; the song's title finds the albums it is on otherwise. */
    fun search(album: String, song: String, artist: String): List<CoverResult> {
        val by = if (artist.isBlank()) "" else " AND artist:" + MusicBrainz.quote(artist)
        if (album.isNotBlank()) {
            val query = "releasegroup:" + MusicBrainz.quote(album) + by
            val found = parseAlbums(MusicBrainz.search("release-group", query))
            if (found.isNotEmpty()) return found
        }
        if (song.isBlank()) return emptyList()
        val query = "recording:" + MusicBrainz.quote(song) + by
        return parseRecordings(MusicBrainz.search("recording", query))
    }

    private fun result(group: JSONObject, artist: String, date: String) = CoverResult(
        group.getString("id"), group.optString("title"), artist, date.take(4)
    )

    fun parseAlbums(json: String): List<CoverResult> = try {
        val groups = JSONObject(json).getJSONArray("release-groups")
        (0 until groups.length()).map { groups.getJSONObject(it) }
            .map { result(it, MusicBrainz.artistOf(it), it.optString("first-release-date")) }
    } catch (e: JSONException) {
        throw IOException(e)
    }

    fun parseRecordings(json: String): List<CoverResult> = try {
        val recordings = JSONObject(json).getJSONArray("recordings")
        (0 until recordings.length()).map { recordings.getJSONObject(it) }.flatMap { recording ->
            val releases = recording.optJSONArray("releases")
            (0 until (releases?.length() ?: 0)).mapNotNull {
                val release = releases!!.getJSONObject(it)
                release.optJSONObject("release-group")?.let { group ->
                    result(group, MusicBrainz.artistOf(recording), release.optString("date"))
                }
            }
        }.distinctBy { it.id }.take(20)
    } catch (e: JSONException) {
        throw IOException(e)
    }
}
