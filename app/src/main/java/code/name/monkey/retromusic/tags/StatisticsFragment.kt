package code.name.monkey.retromusic.tags

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentStatisticsBinding
import code.name.monkey.retromusic.databinding.ItemStatBarBinding
import code.name.monkey.retromusic.databinding.ItemStatRankBinding
import code.name.monkey.retromusic.db.ListenEntity
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.dip
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import code.name.monkey.retromusic.tags.ListenStats.Period
import code.name.monkey.retromusic.util.MusicUtil
import kotlinx.coroutines.launch
import com.google.android.material.datepicker.MaterialDatePicker
import org.koin.android.ext.android.inject

/** Listening statistics on their own page. */
class StatisticsFragment : AbsMainActivityFragment(R.layout.fragment_statistics) {

    private val repository by inject<TagRepository>()
    private var _binding: FragmentStatisticsBinding? = null
    private val binding get() = _binding!!
    private var listens: List<ListenEntity> = emptyList()
    private var genres: Map<Long, String> = emptyMap()
    private var range: LongRange? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentStatisticsBinding.bind(view)
        mainActivity.setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.periodGroup.setOnCheckedStateChangeListener { _, _ -> render() }
        binding.chipDates.setOnClickListener { pickDates() }
        keepContentAboveBottomBars()
        load()
    }

    /** Leaves room under the page for the mini player, the tabs and the system navigation bar. */
    private fun keepContentAboveBottomBars() {
        libraryViewModel.getFabMargin().observe(viewLifecycleOwner) { margin ->
            val systemBar = ViewCompat.getRootWindowInsets(binding.root)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            val bars = maxOf(margin, dip(R.dimen.mini_player_height))
            binding.scroll.updatePadding(bottom = bars + systemBar)
        }
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            genres = repository.genresBySong()
            listens = repository.listens()
            render()
        }
    }

    private fun period(): Period = when (binding.periodGroup.checkedChipId) {
        R.id.chipWeek -> Period.WEEK
        R.id.chipYear -> Period.YEAR
        R.id.chipAll -> Period.ALL
        else -> Period.MONTH
    }

    private fun render() {
        val period = period()
        val now = System.currentTimeMillis()
        val dates = range.takeIf { binding.chipDates.isChecked }
        val shown = listens.filter {
            if (dates != null) it.playedAt in dates else it.playedAt >= ListenStats.since(period, now)
        }
        binding.empty.isVisible = shown.isEmpty()
        binding.content.isVisible = shown.isNotEmpty()
        if (shown.isEmpty()) return

        binding.listenCount.text = shown.size.toString()
        // Estimate: each counted listen is taken as the full song.
        binding.listenTime.text =
            MusicUtil.getReadableDurationString(shown.sumOf { it.duration })

        val to = dates?.last?.coerceAtMost(now) ?: now
        val from = dates?.first ?: if (period == Period.ALL) shown.minOf { it.playedAt }
        else ListenStats.since(period, now)
        renderTimeline(shown, from, to)
        renderRanking(binding.topSongs, ListenStats.top(shown, 10) { "${it.title} · ${it.artist}" })
        val split = ArtistSettings.splitter()
        val perArtist = shown.flatMap { listen ->
            split(listen.artist, listen.title).map { listen.copy(artist = it) }
        }
        renderRanking(binding.topArtists, ListenStats.top(perArtist, 10) { it.artist })
        val unknown = getString(R.string.unknown_genre)
        renderRanking(binding.topGenres, ListenStats.top(shown, 10) { genres[it.songId] ?: unknown })

        binding.recent.text = shown.take(20).joinToString("\n\n") {
            val time = DateUtils.getRelativeTimeSpanString(it.playedAt, now, DateUtils.MINUTE_IN_MILLIS)
            "${it.title} · ${it.artist}\n$time"
        }
    }

    private fun pickDates() {
        val picker = MaterialDatePicker.Builder.dateRangePicker().build()
        picker.addOnPositiveButtonClickListener {
            range = ListenStats.dayRange(it.first, it.second)
            render()
        }
        picker.show(childFragmentManager, "DATES")
    }

    private fun renderTimeline(shown: List<ListenEntity>, from: Long, to: Long) {
        val byMonth = to - from > 62 * DateUtils.DAY_IN_MILLIS
        val timeline = ListenStats.filledTimeline(shown, byMonth, from, to)
        val max = timeline.maxOf { it.second }.coerceAtLeast(1)
        val flags = if (byMonth) {
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or
                    DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_MONTH
        } else {
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_MONTH
        }
        val maxHeight = (120 * resources.displayMetrics.density).toInt()
        binding.timeline.removeAllViews()
        timeline.forEach { (date, count) ->
            val column = ItemStatBarBinding.inflate(layoutInflater, binding.timeline, true)
            column.count.text = if (count > 0) count.toString() else ""
            column.date.text = DateUtils.formatDateTime(requireContext(), date, flags)
            column.bar.setBackgroundColor(accentColor())
            column.bar.layoutParams = LinearLayout.LayoutParams(
                column.bar.layoutParams.width, maxHeight * count / max
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }
        // Show the most recent days first.
        binding.timelineScroll.post { _binding?.timelineScroll?.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun renderRanking(parent: LinearLayout, rows: List<Pair<String, Int>>) {
        parent.removeAllViews()
        val max = rows.firstOrNull()?.second ?: return
        rows.forEachIndexed { index, (name, count) ->
            val row = ItemStatRankBinding.inflate(layoutInflater, parent, true)
            row.name.text = "${index + 1}. $name"
            row.count.text = count.toString()
            row.progress.max = max
            row.progress.progress = count
            row.progress.progressTintList = ColorStateList.valueOf(accentColor())
        }
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menu.add(Menu.NONE, R.id.action_clear_statistics, Menu.NONE, R.string.clear_history)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        if (menuItem.itemId != R.id.action_clear_statistics) return false
        materialDialog(R.string.clear_history)
            .setMessage(R.string.clear_history_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    repository.clearListens()
                    load()
                }
            }
            .create()
            .colorButtons()
            .show()
        return true
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
