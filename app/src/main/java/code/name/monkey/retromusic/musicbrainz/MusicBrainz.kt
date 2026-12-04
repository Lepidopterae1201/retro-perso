package code.name.monkey.retromusic.musicbrainz

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Access to musicbrainz.org within its rules: who is asking, at most one request a second. */
object MusicBrainz {

    private const val AGENT = "RetroPerso/1.0 ( https://github.com/Lepidopterae1201/retro-perso )"
    private const val ATTEMPTS = 5

    private val client by lazy {
        OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    }
    private var last = 0L

    fun quote(text: String) = "\"" + text.replace(Regex("[\"\\\\]"), " ").trim() + "\""

    fun artistOf(json: JSONObject): String {
        val credits = json.optJSONArray("artist-credit") ?: return ""
        return (0 until credits.length()).joinToString("") {
            val credit = credits.getJSONObject(it)
            credit.optString("name") + credit.optString("joinphrase")
        }
    }

    /** Blocking: call off the main thread. A busy server (503) is asked again. */
    @Synchronized
    fun search(kind: String, query: String): String {
        val url = "https://musicbrainz.org/ws/2/$kind".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "20")
            .build()
        val request = Request.Builder().url(url).header("User-Agent", AGENT).build()
        var attempt = 1
        while (true) {
            // Longer pauses after each refusal.
            val wait = last + 1100L * attempt - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            last = System.currentTimeMillis()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) return response.body?.string().orEmpty()
                if (response.code != 503 || attempt == ATTEMPTS) {
                    throw IOException("HTTP ${response.code}")
                }
            }
            attempt++
        }
    }
}
