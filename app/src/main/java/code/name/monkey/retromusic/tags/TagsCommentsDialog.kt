package code.name.monkey.retromusic.tags

import android.app.Dialog
import android.os.Bundle
import android.text.format.DateUtils
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.extensions.applyAccent
import code.name.monkey.retromusic.EXTRA_SONG
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.DialogTagsCommentsBinding
import code.name.monkey.retromusic.databinding.ItemAnnotationBinding
import code.name.monkey.retromusic.db.CommentEntity
import code.name.monkey.retromusic.db.MarkerEntity
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.ReloadType
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.Song
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.activityViewModel

/** Tags, comments and markers of one song. */
class TagsCommentsDialog : DialogFragment() {

    private val repository by inject<TagRepository>()
    private val libraryViewModel by activityViewModel<LibraryViewModel>()
    private lateinit var binding: DialogTagsCommentsBinding
    private lateinit var song: Song

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        song = BundleCompat.getParcelable(requireArguments(), EXTRA_SONG, Song::class.java)!!
        binding = DialogTagsCommentsBinding.inflate(layoutInflater)
        binding.addTag.setOnClickListener {
            lifecycleScope.launch {
                val names = repository.allTags().map { it.name }
                requireContext().askText(R.string.add_tag, suggestions = names) { name ->
                    change { repository.addTag(name, listOf(song)) }
                }
            }
        }
        binding.addComment.setOnClickListener {
            requireContext().askText(R.string.add_comment, multiline = true) { text ->
                change { repository.addComment(song, text) }
            }
        }
        binding.addMarker.setOnClickListener {
            val position = MusicPlayerRemote.songProgressMillis.toLong().coerceAtLeast(0)
            val label = getString(R.string.marker)
            change { repository.addMarker(song, position, label) }
        }
        // A position only makes sense for the song being played.
        binding.addMarker.isVisible = MusicPlayerRemote.currentSong.id == song.id
        showArtists()
        refresh()
        return materialDialog(R.string.action_tags_comments)
            .setView(binding.root.also { it.applyAccent() })
            .setPositiveButton(android.R.string.ok, null)
            .create()
            .colorButtons()
    }

    private fun change(action: suspend () -> Unit) {
        lifecycleScope.launch {
            action()
            refresh()
        }
    }

    private fun refresh() {
        lifecycleScope.launch {
            val tags = repository.tagsOf(song)
            val comments = repository.commentsOf(song)
            val markers = repository.markersOf(song)
            binding.tagGroup.removeAllViews()
            tags.forEach { tag ->
                binding.tagGroup.addView(Chip(requireContext()).apply {
                    text = tag.name
                    isCloseIconVisible = true
                    setOnCloseIconClickListener { change { repository.removeTag(tag, song) } }
                })
            }
            binding.commentList.removeAllViews()
            comments.forEach { comment -> addCommentRow(comment) }
            binding.markerList.removeAllViews()
            markers.forEach { marker -> addMarkerRow(marker) }
        }
    }

    private fun showArtists() {
        binding.artistList.removeAllViews()
        val custom = ArtistSettings.overrides
        val default = ArtistSettings.defaultSeparators
        ArtistSplitter.credits(song.artistName, song.title).forEach { credit ->
            val separators = custom[credit] ?: default
            val row = ItemAnnotationBinding.inflate(layoutInflater, binding.artistList, true)
            row.label.text = getString(
                R.string.artists_of_song,
                ArtistSplitter.split(credit, separators).joinToString(" • ")
            )
            row.delete.isVisible = false
            row.edit.setOnClickListener {
                requireContext().askSeparators(
                    credit,
                    separators,
                    onReset = { applySeparators(credit, null) },
                    onChosen = { applySeparators(credit, it) }
                )
            }
        }
    }

    private fun applySeparators(credit: String, separators: String?) {
        ArtistSettings.setOverride(credit, separators)
        libraryViewModel.forceReload(ReloadType.Artists)
        showArtists()
    }

    private fun addRow(
        parent: ViewGroup,
        text: String,
        onClick: (() -> Unit)?,
        onEdit: () -> Unit,
        onDelete: () -> Unit
    ) {
        val row = ItemAnnotationBinding.inflate(layoutInflater, parent, true)
        row.label.text = text
        onClick?.let { action -> row.label.setOnClickListener { action() } }
        row.edit.setOnClickListener { onEdit() }
        row.delete.setOnClickListener {
            materialDialog(R.string.action_delete)
                .setMessage(text)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.action_delete) { _, _ -> onDelete() }
                .create()
                .colorButtons()
                .show()
        }
    }

    private fun addCommentRow(comment: CommentEntity) {
        val date = DateUtils.formatDateTime(
            requireContext(),
            comment.createdAt,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR
        )
        addRow(
            binding.commentList,
            getString(R.string.comment_with_date, date, comment.text),
            onClick = null,
            onEdit = {
                requireContext().askText(R.string.edit_comment, comment.text, multiline = true) {
                    change { repository.editComment(comment, it) }
                }
            },
            onDelete = { change { repository.deleteComment(comment) } }
        )
    }

    private fun addMarkerRow(marker: MarkerEntity) {
        addRow(
            binding.markerList,
            "▶ ${MarkerTime.format(marker.position)}  ${marker.label}",
            onClick = {
                if (MusicPlayerRemote.currentSong.id == song.id) {
                    MusicPlayerRemote.seekTo(marker.position.toInt())
                    dismiss()
                }
            },
            onEdit = { editMarker(marker) },
            onDelete = { change { repository.deleteMarker(marker) } }
        )
    }

    private fun editMarker(marker: MarkerEntity) {
        val context = requireContext()
        val label = EditText(context).apply {
            setText(marker.label)
            setHint(R.string.marker)
        }
        val time = EditText(context).apply {
            setText(MarkerTime.format(marker.position))
            hint = "hh:mm:ss"
        }
        val padding = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(label)
            addView(time)
        }
        materialDialog(R.string.edit_marker)
            .setView(column)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val position = MarkerTime.parse(time.text.toString())
                if (position == null || position > song.duration) {
                    showToast(R.string.invalid_time)
                } else {
                    val name = label.text.toString().trim().ifEmpty { marker.label }
                    change { repository.updateMarker(marker.copy(label = name, position = position)) }
                }
            }
            .create()
            .colorButtons()
            .show()
    }

    companion object {
        fun create(song: Song) = TagsCommentsDialog().apply {
            arguments = bundleOf(EXTRA_SONG to song)
        }
    }
}
