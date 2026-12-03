package code.name.monkey.retromusic.lyricsonline

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

data class LyricsResult(
    val title: String,
    val artist: String,
    val album: String,
    /** In seconds. */
    val duration: Long,
    val synced: String?,
    val plain: String?,
)

/** Lyrics from lrclib.net: free, without account. Only the title and the artist are sent. */
object LrcLib {

    private val client by lazy {
        OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    }

    private val noise = Regex(
        "\\s*[(\\[][^)\\]]*\\b(feat|ft|official|lyrics?|video|audio)\\b[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )

    /** Drops what download sites and credits add to titles. */
    fun cleanTitle(title: String) = title.replace(noise, "").trim().ifEmpty { title }

    /** Blocking: call off the main thread. Throws when the site cannot be reached. */
    fun search(title: String, artist: String, duration: Long): List<LyricsResult> {
        val clean = cleanTitle(title)
        val exact = request("track_name" to clean, "artist_name" to artist)
        val found = exact.ifEmpty { request("q" to "$clean $artist") }
        return rank(found, duration)
    }

    private fun request(vararg parameters: Pair<String, String>): List<LyricsResult> {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply {
            parameters.forEach { addQueryParameter(it.first, it.second) }
        }.build()
        val request = Request.Builder().url(url).header("User-Agent", "RetroPerso/1.0").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return parse(response.body?.string().orEmpty())
        }
    }

    fun parse(json: String): List<LyricsResult> = try {
        val array = JSONArray(json)
        (0 until array.length()).map { array.getJSONObject(it) }.map {
            fun text(key: String) =
                if (it.isNull(key)) null else it.optString(key).ifBlank { null }
            LyricsResult(
                it.optString("trackName"),
                it.optString("artistName"),
                text("albumName").orEmpty(),
                it.optDouble("duration", 0.0).toLong(),
                text("syncedLyrics"),
                text("plainLyrics"),
            )
        }.filter { it.synced != null || it.plain != null }
    } catch (e: org.json.JSONException) {
        throw IOException(e)
    }

    /** Same length as the file first (timed lyrics then fit), timed before plain. */
    fun rank(results: List<LyricsResult>, duration: Long): List<LyricsResult> {
        val seconds = duration / 1000
        return results.sortedWith(
            compareBy<LyricsResult> { abs(it.duration - seconds) > 3 }
                .thenBy { it.synced == null }
                .thenBy { abs(it.duration - seconds) }
        ).distinctBy { it.synced ?: it.plain }.take(15)
    }
}
