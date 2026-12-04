package code.name.monkey.retromusic.spoken

import android.content.Context
import androidx.core.content.edit
import code.name.monkey.retromusic.App
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.util.PreferenceUtil
import org.json.JSONException
import org.json.JSONObject

/** Audiobooks and podcasts: marked folders, where each was left, and their own speed. */
object Spoken {

    private const val FOLDERS = "folders"
    private const val SPEED = "speed"
    private const val FILES = "files"
    private const val EXCLUDED = "excluded"

    private val settings
        get() = App.getContext().getSharedPreferences("spoken", Context.MODE_PRIVATE)
    private val positions
        get() = App.getContext().getSharedPreferences("spoken_positions", Context.MODE_PRIVATE)

    /** Whether the file loaded in the player is spoken audio. */
    @Volatile
    var playing = false

    var folders: Set<String>
        get() = settings.getStringSet(FOLDERS, emptySet())!!.toSet()
        private set(value) = settings.edit { putStringSet(FOLDERS, value) }

    fun toggleFolder(path: String) {
        folders = if (path in folders) folders - path else folders + path
    }

    private fun saved(key: String) = settings.getStringSet(key, emptySet())!!.toSet()

    /** The rules as they are now, to test many paths at once. */
    private fun rule(): (Song) -> Boolean {
        val marked = folders
        val files = saved(FILES)
        val excluded = saved(EXCLUDED)
        return { SpokenRules.isSpoken(it.data, marked, files, excluded) }
    }

    fun isSpoken(song: Song) = rule()(song)

    fun among(songs: List<Song>) = songs.filter(rule())

    fun musicOnly(songs: List<Song>) = songs.filterNot(rule())

    /** Classes several files the same way: in, unless they all already are. */
    fun toggle(songs: List<Song>): Boolean {
        val spoken = !songs.all(rule())
        val paths = songs.map { it.data }.toSet()
        val files = saved(FILES) - paths
        val excluded = saved(EXCLUDED) - paths
        settings.edit {
            putStringSet(FILES, if (spoken) files + paths else files)
            putStringSet(EXCLUDED, if (spoken) excluded else excluded + paths)
        }
        return spoken
    }


    fun forShuffle(songs: List<Song>) = SpokenRules.forShuffle(songs, rule())

    var speed: Float
        get() = settings.getFloat(SPEED, 1f)
        set(value) = settings.edit { putFloat(SPEED, value) }

    /** The speed that applies to what is loaded. */
    val currentSpeed: Float
        get() = if (playing) speed else PreferenceUtil.playbackSpeed

    fun position(song: Song): Long = positions.getLong(song.data, 0)

    fun keep(song: Song, position: Long) {
        val kept = SpokenRules.toKeep(position, song.duration)
        positions.edit { if (kept == null) remove(song.data) else putLong(song.data, kept) }
    }

    fun forget(song: Song) = positions.edit { remove(song.data) }

    fun export(): String = JSONObject()
        .put(FOLDERS, org.json.JSONArray(folders.toList()))
        .put(FILES, org.json.JSONArray(saved(FILES).toList()))
        .put(EXCLUDED, org.json.JSONArray(saved(EXCLUDED).toList()))
        .put(SPEED, speed.toDouble())
        .put("positions", JSONObject(positions.all))
        .toString()

    /** Adds the saved folders and positions; present positions win. */
    fun restore(text: String) {
        try {
            val json = JSONObject(text)
            val saved = json.getJSONArray(FOLDERS)
            folders = folders + (0 until saved.length()).map { saved.getString(it) }
            for (key in listOf(FILES, EXCLUDED)) {
                val paths = json.optJSONArray(key) ?: continue
                val added = (0 until paths.length()).map { paths.getString(it) }
                settings.edit { putStringSet(key, saved(key) + added) }
            }
            speed = json.optDouble(SPEED, 1.0).toFloat()
            val spots = json.getJSONObject("positions")
            positions.edit {
                spots.keys().forEach { if (!positions.contains(it)) putLong(it, spots.getLong(it)) }
            }
        } catch (e: JSONException) {
            e.printStackTrace()
        }
    }
}
