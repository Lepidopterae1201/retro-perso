package code.name.monkey.retromusic.jam

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.databinding.ItemJamTrackBinding
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.glide.RetroGlideExtension
import code.name.monkey.retromusic.glide.RetroGlideExtension.songCoverOptions
import code.name.monkey.retromusic.glide.audiocover.AudioFileCover
import code.name.monkey.retromusic.model.Song
import com.bumptech.glide.Glide

/** What to load as the cover; guests' songs only have the picture inside their file. */
fun coverModel(song: Song): Any =
    if (song.isJamGuestSong) AudioFileCover(song.data) else RetroGlideExtension.getSongModel(song)

class JamTrackAdapter(
    private val songAt: (Int) -> Song?,
    private val onClick: (JamLine) -> Unit,
    private val onMenu: (View, JamLine) -> Unit,
) : ListAdapter<JamLine, JamTrackAdapter.Holder>(Diff) {

    class Holder(val binding: ItemJamTrackBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        ItemJamTrackBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val line = getItem(position)
        val views = holder.binding
        views.title.text = line.track.title
        views.detail.text = "${line.track.artist} · ${line.track.addedBy}"
        views.card.strokeColor = views.root.context.accentColor()
        views.card.strokeWidth =
            if (line.current) (2 * views.root.resources.displayMetrics.density).toInt() else 0
        views.root.setOnClickListener { onClick(line) }
        views.menu.isInvisible = line.current
        views.menu.setOnClickListener { onMenu(it, line) }
        songAt(line.index)?.let { song ->
            Glide.with(views.cover)
                .load(coverModel(song))
                .songCoverOptions(song)
                .into(views.cover)
        }
    }

    private object Diff : DiffUtil.ItemCallback<JamLine>() {
        override fun areItemsTheSame(oldItem: JamLine, newItem: JamLine) =
            oldItem.index == newItem.index && oldItem.track.id == newItem.track.id

        override fun areContentsTheSame(oldItem: JamLine, newItem: JamLine) = oldItem == newItem
    }
}
