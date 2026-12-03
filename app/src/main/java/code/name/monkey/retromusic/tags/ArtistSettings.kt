package code.name.monkey.retromusic.tags

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import code.name.monkey.retromusic.App
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** Stored in the app preferences, so the settings backup includes them. */
object ArtistSettings {
    private const val DEFAULT = "artist_separators"
    private const val OVERRIDES = "artist_separator_overrides"

    private val preferences
        get() = PreferenceManager.getDefaultSharedPreferences(App.getContext())

    var defaultSeparators: String
        get() = preferences.getString(DEFAULT, null) ?: ArtistSplitter.DEFAULT_SEPARATORS
        set(value) = preferences.edit { putString(DEFAULT, value) }

    /** Separators chosen for one particular credit. */
    val overrides: Map<String, String>
        get() = preferences.getString(OVERRIDES, null)?.let {
            Gson().fromJson<Map<String, String>>(it, object : TypeToken<Map<String, String>>() {}.type)
        } ?: emptyMap()

    /** Null goes back to the default. */
    fun setOverride(credit: String, separators: String?) {
        val map = overrides.toMutableMap()
        if (separators == null) map.remove(credit) else map[credit] = separators
        preferences.edit { putString(OVERRIDES, Gson().toJson(map)) }
    }

    /** Reads the settings once, to split many songs. */
    fun splitter(): (artist: String, title: String) -> List<String> {
        val default = defaultSeparators
        val custom = overrides
        return { artist, title -> ArtistSplitter.artists(artist, title, default, custom) }
    }
}
