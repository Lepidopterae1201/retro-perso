package code.name.monkey.retromusic.radio

import org.json.JSONArray
import org.json.JSONObject

/** A live radio station. */
data class Station(
    val id: String,
    val name: String,
    val url: String,
    val tags: String = "",
    val country: String = "",
    val state: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
) {
    /** Where it is, what it plays and how well, for the second line of a list. */
    val details: String
        get() = listOf(
            listOf(state, country).filter { it.isNotBlank() }.joinToString(", "),
            tags.split(",").filter { it.isNotBlank() }.take(3).joinToString(", "),
            listOf(codec, if (bitrate > 0) "$bitrate kb/s" else "")
                .filter { it.isNotBlank() && it != "UNKNOWN" }.joinToString(" ")
        ).filter { it.isNotBlank() }.joinToString(" · ")

    private fun json() = JSONObject()
        .put("stationuuid", id).put("name", name).put("url_resolved", url).put("tags", tags)
        .put("country", country).put("state", state).put("codec", codec).put("bitrate", bitrate)

    companion object {
        /** Reads the directory's answer, which has the same shape as the saved favourites. */
        fun list(text: String): List<Station> {
            val array = JSONArray(text)
            return (0 until array.length()).mapNotNull {
                val json = array.getJSONObject(it)
                val url = json.optString("url_resolved").ifBlank { json.optString("url") }
                val name = json.optString("name").trim()
                if (url.isBlank() || name.isBlank()) return@mapNotNull null
                Station(
                    json.optString("stationuuid").ifBlank { url }, name, url,
                    json.optString("tags"), json.optString("country"), json.optString("state"),
                    json.optString("codec"), json.optInt("bitrate")
                )
            }
        }

        fun text(stations: List<Station>) = JSONArray(stations.map { it.json() }).toString()

        /** [favourites] followed by the [others] not already among them. */
        fun merge(favourites: List<Station>, others: List<Station>) =
            (favourites + others).distinctBy { it.id }
    }
}
