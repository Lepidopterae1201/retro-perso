package code.name.monkey.retromusic.tags

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.model.Song
import kotlinx.coroutines.launch

/** Adds one tag to a whole selection of songs. */
class AddTagDialog {
    companion object {
        fun show(activity: FragmentActivity, repository: TagRepository, songs: List<Song>) {
            // The selection is cleared by the adapter right after the click.
            val selection = songs.toList()
            activity.lifecycleScope.launch {
                val names = repository.allTags().map { it.name }
                activity.askText(R.string.add_tag, suggestions = names) { name ->
                    activity.lifecycleScope.launch { repository.addTag(name, selection) }
                }
            }
        }
    }
}
