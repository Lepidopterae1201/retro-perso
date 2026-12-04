package code.name.monkey.retromusic.spoken

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.util.MusicUtil
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lists the chapters of the song being played and jumps to the chosen one. */
fun Fragment.showChapters(song: Song) {
    lifecycleScope.launch {
        val chapters = withContext(Dispatchers.IO) { Chapters.read(File(song.data)) }
        if (chapters.isEmpty()) {
            requireContext().showToast(R.string.no_chapters)
            return@launch
        }
        val now = MusicPlayerRemote.songProgressMillis
        val current = chapters.indexOfLast { it.start <= now }
        val labels = chapters.mapIndexed { i, chapter ->
            MusicUtil.getReadableDurationString(chapter.start) + "  " +
                chapter.title.ifBlank { getString(R.string.chapter_number, i + 1) }
        }
        materialDialog(R.string.chapters)
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                if (MusicPlayerRemote.currentSong.id == song.id) {
                    MusicPlayerRemote.seekTo(chapters[which].start.toInt())
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .create()
            .also { it.show() }
            .colorButtons()
    }
}
