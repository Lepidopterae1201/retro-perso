package code.name.monkey.retromusic.radio

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The community directory radio-browser.info, which has several equivalent servers. */
object RadioDirectory {

    private val servers = listOf("de1", "de2", "fi1")
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    /** Most listened first. Blocking: call off the main thread. */
    fun search(name: String, genre: String, countryCode: String): List<Station> {
        var failure: Exception = IOException()
        for (server in servers) {
            val url = "https://$server.api.radio-browser.info/json/stations/search".toHttpUrl()
                .newBuilder()
                .addQueryParameter("name", name.trim())
                .addQueryParameter("tag", genre.trim().lowercase())
                .addQueryParameter("countrycode", countryCode)
                .addQueryParameter("hidebroken", "true")
                .addQueryParameter("order", "clickcount")
                .addQueryParameter("reverse", "true")
                .addQueryParameter("limit", "60")
                .build()
            try {
                val request = Request.Builder().url(url).header("User-Agent", "RetroPhalene/1.0").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    return Station.list(response.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                failure = e
            }
        }
        throw failure
    }
}
