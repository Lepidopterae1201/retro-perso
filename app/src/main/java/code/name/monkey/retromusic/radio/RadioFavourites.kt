package code.name.monkey.retromusic.radio

import android.content.Context
import androidx.core.content.edit
import code.name.monkey.retromusic.App
import org.json.JSONException

/** Stations kept by the user. */
object RadioFavourites {

    private val preferences
        get() = App.getContext().getSharedPreferences("radio", Context.MODE_PRIVATE)

    fun all(): List<Station> = try {
        Station.list(preferences.getString("favourites", "[]")!!)
    } catch (e: JSONException) {
        emptyList()
    }

    private fun save(stations: List<Station>) =
        preferences.edit { putString("favourites", Station.text(stations)) }

    fun toggle(station: Station) {
        val current = all()
        save(
            if (current.any { it.id == station.id }) current.filter { it.id != station.id }
            else (current + station).sortedBy { it.name.lowercase() }
        )
    }

    fun export() = Station.text(all())

    /** Adds the saved stations to the present ones. */
    fun restore(text: String) {
        try {
            save(Station.merge(all(), Station.list(text)).sortedBy { it.name.lowercase() })
        } catch (e: JSONException) {
            e.printStackTrace()
        }
    }
}
