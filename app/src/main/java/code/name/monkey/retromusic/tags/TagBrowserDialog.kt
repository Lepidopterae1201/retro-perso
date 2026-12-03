package code.name.monkey.retromusic.tags

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.db.TagEntity
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** All tags: tick several to play the songs having all of them; long press to rename or delete. */
class TagBrowserDialog : DialogFragment() {

    private val repository by inject<TagRepository>()
    private var tags: List<TagEntity> = emptyList()
    private val selected = mutableSetOf<Long>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = materialDialog(R.string.my_tags)
            .setMultiChoiceItems(arrayOf<CharSequence>(), null, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_play, null)
            .create()
        dialog.setOnShowListener {
            dialog.colorButtons()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { play() }
            reload(dialog)
        }
        return dialog
    }

    private fun reload(dialog: AlertDialog) {
        lifecycleScope.launch {
            tags = repository.allTags()
            selected.retainAll(tags.map { it.id }.toSet())
            val list = dialog.listView
            list.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
            list.adapter = android.widget.ArrayAdapter(
                requireContext(),
                android.R.layout.simple_list_item_multiple_choice,
                tags.map { it.name }
            )
            tags.forEachIndexed { index, tag -> list.setItemChecked(index, tag.id in selected) }
            list.setOnItemClickListener { _, _, position, _ ->
                val id = tags[position].id
                if (list.isItemChecked(position)) selected += id else selected -= id
            }
            list.setOnItemLongClickListener { _, _, position, _ ->
                editTag(dialog, tags[position])
                true
            }
            if (tags.isEmpty()) showToast(R.string.no_tags_yet)
        }
    }

    private fun editTag(dialog: AlertDialog, tag: TagEntity) {
        materialDialog(R.string.my_tags)
            .setItems(
                arrayOf(getString(R.string.action_rename), getString(R.string.action_delete))
            ) { _, which ->
                if (which == 0) {
                    requireContext().askText(R.string.action_rename, tag.name) { name ->
                        lifecycleScope.launch {
                            if (!repository.renameTag(tag, name)) showToast(R.string.tag_exists)
                            reload(dialog)
                        }
                    }
                } else {
                    materialDialog(R.string.delete_tag)
                        .setMessage(tag.name)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.action_delete) { _, _ ->
                            lifecycleScope.launch {
                                repository.deleteTag(tag)
                                reload(dialog)
                            }
                        }
                        .create()
                        .colorButtons()
                        .show()
                }
            }
            .show()
    }

    private fun play() {
        lifecycleScope.launch {
            val songs = repository.songsWithAll(selected)
            if (songs.isEmpty()) {
                showToast(R.string.no_results)
            } else {
                MusicPlayerRemote.openQueue(songs, 0, true)
                dismiss()
            }
        }
    }
}
