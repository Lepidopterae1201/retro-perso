package code.name.monkey.retromusic.radio

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.extensions.applyAccent
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentRadioBinding
import code.name.monkey.retromusic.databinding.ItemStationBinding
import code.name.monkey.retromusic.extensions.dip
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Search for live stations, keep favourites, listen. */
class RadioFragment : AbsMainActivityFragment(R.layout.fragment_radio) {

    private var _binding: FragmentRadioBinding? = null
    private val binding get() = _binding!!

    /** Null while the favourites are shown instead of a search. */
    private var results: List<Station>? = null
    private var searching: Job? = null
    private val adapter = StationAdapter()

    /** Country names in the phone's language, with their codes. */
    private val countries = Locale.getISOCountries()
        .associateBy { Locale("", it).displayCountry }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentRadioBinding.bind(view)
        binding.content.applyAccent()
        mainActivity.setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        binding.country.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, countries.keys.sorted())
        )
        listOf(binding.name, binding.genre, binding.country).forEach { field ->
            field.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) search()
                action == EditorInfo.IME_ACTION_SEARCH
            }
        }
        binding.search.setOnClickListener { search() }
        binding.favourites.setOnClickListener {
            searching?.cancel()
            binding.progress.isVisible = false
            results = null
            show()
        }
        binding.toggle.setOnClickListener { Radio.toggle(requireContext()) }
        binding.stop.setOnClickListener { Radio.stop(requireContext()) }
        keepContentAboveBottomBars()
        Radio.onChange = { showPlaying() }
        show()
        showPlaying()
    }

    private fun keepContentAboveBottomBars() {
        libraryViewModel.getFabMargin().observe(viewLifecycleOwner) { margin ->
            val systemBar = ViewCompat.getRootWindowInsets(binding.root)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            val bars = maxOf(margin, dip(R.dimen.mini_player_height))
            binding.content.updatePadding(bottom = bars + systemBar)
        }
    }

    private fun search() {
        val name = binding.name.text.toString()
        val genre = binding.genre.text.toString()
        val country = binding.country.text.toString().trim()
        val code = countries.entries.firstOrNull { it.key.equals(country, ignoreCase = true) }?.value
        if (country.isNotEmpty() && code == null) {
            requireContext().showToast(R.string.radio_unknown_country)
            return
        }
        searching?.cancel()
        binding.progress.isVisible = true
        searching = viewLifecycleOwner.lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { RadioDirectory.search(name, genre, code.orEmpty()) }
            }
            ensureActive()
            binding.progress.isVisible = false
            found.onSuccess {
                results = it
                show()
            }.onFailure { requireContext().showToast(R.string.radio_search_failed) }
        }
    }

    private fun show() {
        val shown = results ?: RadioFavourites.all()
        binding.heading.setText(if (results == null) R.string.radio_favourites else R.string.radio_results)
        binding.favourites.isVisible = results != null
        binding.empty.isVisible = shown.isEmpty()
        binding.empty.setText(if (results == null) R.string.radio_no_favourite else R.string.radio_no_result)
        adapter.submit(shown)
    }

    private fun showPlaying() {
        val binding = _binding ?: return
        val station = Radio.station
        binding.playingBar.isVisible = station != null
        if (station == null) return
        binding.playingName.text = station.name
        binding.playingTitle.text = Radio.title
        binding.playingTitle.isVisible = Radio.title.isNotBlank()
        binding.toggle.setIconResource(if (Radio.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {}

    override fun onMenuItemSelected(item: MenuItem) = false

    override fun onDestroyView() {
        Radio.onChange = {}
        super.onDestroyView()
        _binding = null
    }

    private inner class StationAdapter : RecyclerView.Adapter<StationHolder>() {
        private var stations = emptyList<Station>()
        private var favourites = emptySet<String>()

        fun submit(list: List<Station>) {
            stations = list
            favourites = RadioFavourites.all().map { it.id }.toSet()
            notifyDataSetChanged()
        }

        override fun getItemCount() = stations.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = StationHolder(
            ItemStationBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun onBindViewHolder(holder: StationHolder, position: Int) {
            val station = stations[position]
            holder.item.favourite.applyAccent()
            holder.item.name.text = station.name
            holder.item.details.text = station.details
            val kept = station.id in favourites
            holder.item.favourite.setIconResource(
                if (kept) R.drawable.ic_favorite else R.drawable.ic_favorite_border
            )
            holder.item.root.setOnClickListener { Radio.play(requireContext(), station) }
            holder.item.favourite.setOnClickListener {
                RadioFavourites.toggle(station)
                show()
            }
        }
    }

    private class StationHolder(val item: ItemStationBinding) : RecyclerView.ViewHolder(item.root)
}
