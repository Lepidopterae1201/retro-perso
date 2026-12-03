package code.name.monkey.retromusic.tags

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.ReloadType
import code.name.monkey.retromusic.model.Song
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.getViewModel

/** Tags, comment and artist separators applied to a whole selection of songs. */
class BatchEditDialog private constructor(
    private val activity: FragmentActivity,
    private val repository: TagRepository,
    private val songs: List<Song>
) {
    private fun showActions() {
        val actions = listOf(
            R.string.add_tag to ::addTag,
            R.string.remove_tag to ::removeTag,
            R.string.add_comment to ::addComment,
            R.string.pref_artist_separators to ::editSeparators
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.selected_songs, songs.size))
            .setItems(actions.map { activity.getString(it.first) }.toTypedArray()) { _, which ->
                actions[which].second()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addTag() {
        activity.lifecycleScope.launch {
            val names = repository.allTags().map { it.name }
            activity.askText(R.string.add_tag, suggestions = names) { name ->
                change { repository.addTag(name, songs) }
            }
        }
    }

    private fun removeTag() {
        activity.lifecycleScope.launch {
            val tags = repository.tagsOfAny(songs)
            if (tags.isEmpty()) {
                activity.showToast(R.string.no_tags_yet)
                return@launch
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.remove_tag)
                .setItems(tags.map { it.name }.toTypedArray()) { _, which ->
                    change { repository.removeTag(tags[which], songs) }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun addComment() {
        activity.askText(R.string.add_comment, multiline = true) { text ->
            change { repository.addComment(songs, text) }
        }
    }

    /** One separator choice for every artist credit found in the selection. */
    private fun editSeparators() {
        val credits = songs.flatMap { ArtistSplitter.credits(it.artistName, it.title) }.distinct()
        fun set(separators: String?) {
            credits.forEach { ArtistSettings.setOverride(it, separators) }
            activity.getViewModel<LibraryViewModel>().forceReload(ReloadType.Artists)
            activity.showToast(R.string.changes_applied)
        }

        fun ask(current: String) {
            activity.askSeparators(
                activity.getString(R.string.pref_artist_separators),
                current,
                onReset = { set(null) },
                onChosen = { chosen ->
                    // Show the resulting names before applying.
                    val names = credits.flatMap { ArtistSplitter.split(it, chosen) }.distinct()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.resulting_artists)
                        .setMessage(names.joinToString("\n"))
                        .setNegativeButton(android.R.string.cancel) { _, _ -> ask(chosen) }
                        .setPositiveButton(android.R.string.ok) { _, _ -> set(chosen) }
                        .show()
                }
            )
        }
        ask(ArtistSettings.defaultSeparators)
    }

    private fun change(action: suspend () -> Unit) {
        activity.lifecycleScope.launch {
            action()
            activity.showToast(R.string.changes_applied)
        }
    }

    companion object {
        fun show(activity: FragmentActivity, repository: TagRepository, songs: List<Song>) {
            // Copied: the adapter clears its selection right after the click.
            BatchEditDialog(activity, repository, songs.distinctBy { it.id }).showActions()
        }
    }
}
