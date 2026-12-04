package code.name.monkey.retromusic.spoken

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentSpokenBinding
import code.name.monkey.retromusic.databinding.ItemStationBinding
import code.name.monkey.retromusic.extensions.applyAccent
import code.name.monkey.retromusic.extensions.dip
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.helper.menu.SongMenuHelper
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.SongRepository
import code.name.monkey.retromusic.util.MusicUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/** The audiobooks and podcasts, each with where it was left. */
class SpokenFragment : AbsMainActivityFragment(R.layout.fragment_spoken) {

    private val songRepository by inject<SongRepository>()
    private var _binding: FragmentSpokenBinding? = null
    private val binding get() = _binding!!
    private val adapter = SpokenAdapter()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentSpokenBinding.bind(view)
        mainActivity.setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        libraryViewModel.getFabMargin().observe(viewLifecycleOwner) { margin ->
            val systemBar = ViewCompat.getRootWindowInsets(binding.root)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            val bars = maxOf(margin, dip(R.dimen.mini_player_height))
            binding.content.updatePadding(bottom = bars + systemBar)
        }
        load()
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            val songs = withContext(Dispatchers.IO) {
                Spoken.among(songRepository.allAudio()).sortedBy { it.title.lowercase() }
            }
            binding.empty.isVisible = songs.isEmpty()
            adapter.submit(songs)
        }
    }

    /** The positions move while listening elsewhere. */
    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onPlayingMetaChanged() {
        super.onPlayingMetaChanged()
        if (_binding != null) load()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {}

    override fun onMenuItemSelected(item: MenuItem) = false

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun details(song: Song): String {
        val length = MusicUtil.getReadableDurationString(song.duration)
        val spot = Spoken.position(song)
        val where = if (spot > 0) {
            getString(R.string.spoken_resume, MusicUtil.getReadableDurationString(spot), length)
        } else length
        return listOf(song.artistName, where).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun showMenu(song: Song, anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            inflate(R.menu.menu_item_song)
            setOnMenuItemClickListener {
                if (it.itemId == R.id.action_spoken) {
                    requireContext().toggleSpoken(song)
                    load()
                    true
                } else {
                    SongMenuHelper.handleMenuClick(requireActivity(), song, it.itemId)
                }
            }
            show()
        }
    }

    private inner class SpokenAdapter : RecyclerView.Adapter<SpokenHolder>() {
        private var songs = emptyList<Song>()

        fun submit(list: List<Song>) {
            songs = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = songs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SpokenHolder(
            ItemStationBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun onBindViewHolder(holder: SpokenHolder, position: Int) {
            val song = songs[position]
            holder.item.name.text = song.title
            holder.item.details.text = details(song)
            holder.item.favourite.setIconResource(R.drawable.ic_more_vert)
            holder.item.favourite.contentDescription = getString(R.string.spoken)
            holder.item.favourite.applyAccent()
            holder.item.favourite.setOnClickListener { showMenu(song, it) }
            holder.item.root.setOnClickListener {
                MusicPlayerRemote.openQueue(songs, holder.bindingAdapterPosition, true)
            }
        }
    }

    private class SpokenHolder(val item: ItemStationBinding) : RecyclerView.ViewHolder(item.root)
}
