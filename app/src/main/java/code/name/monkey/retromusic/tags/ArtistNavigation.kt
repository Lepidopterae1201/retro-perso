package code.name.monkey.retromusic.tags

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.Repository
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.get

/** "Go to artist" for a song: asks which one when several are credited. */
fun openSongArtist(activity: FragmentActivity, song: Song, open: (artistId: Long) -> Unit) {
    val names = ArtistSettings.splitter()(song.artistName, song.title)
    if (names.size < 2) {
        open(song.artistId)
        return
    }
    MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.go_to_artist)
        .setItems(names.toTypedArray()) { _, index ->
            val wanted = TagLogic.normalize(names[index])
            val repository = activity.get<Repository>()
            activity.lifecycleScope.launch {
                val artist = withContext(Dispatchers.IO) {
                    repository.fetchArtists().firstOrNull { TagLogic.normalize(it.name) == wanted }
                }
                // The screen may have been left while the library was read.
                if (!activity.supportFragmentManager.isStateSaved) {
                    open(artist?.id ?: song.artistId)
                }
            }
        }
        .create()
        .colorButtons()
        .show()
}
