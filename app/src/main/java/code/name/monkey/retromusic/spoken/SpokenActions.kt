package code.name.monkey.retromusic.spoken

import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.ReloadType
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.Song
import org.koin.androidx.viewmodel.ext.android.getViewModel

/** Moves songs in or out of the audiobooks and podcasts, from any menu. */
fun Context.toggleSpoken(songs: List<Song>) {
    if (songs.isEmpty()) return
    val spoken = Spoken.toggle(songs)
    // The one being played changes speed and starts or stops being remembered.
    if (songs.any { it.id == MusicPlayerRemote.currentSong.id }) {
        Spoken.playing = spoken
        MusicPlayerRemote.musicService?.applySpeed()
    }
    showToast(if (spoken) R.string.added_spoken else R.string.removed_spoken)
    reloadLibrary()
}

fun Context.toggleSpoken(song: Song) = toggleSpoken(listOf(song))

/** They leave or join the music library at once. */
fun Context.reloadLibrary() {
    var context: Context? = this
    while (context is ContextWrapper && context !is FragmentActivity) context = context.baseContext
    val library = (context as? FragmentActivity)?.getViewModel<LibraryViewModel>() ?: return
    listOf(
        ReloadType.Songs, ReloadType.Albums, ReloadType.Artists,
        ReloadType.Genres, ReloadType.HomeSections, ReloadType.Suggestions
    ).forEach { library.forceReload(it) }
}
