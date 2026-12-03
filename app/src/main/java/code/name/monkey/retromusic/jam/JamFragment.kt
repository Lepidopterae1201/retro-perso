package code.name.monkey.retromusic.jam

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentJamBinding
import code.name.monkey.retromusic.db.toSongs
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.dip
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.Repository
import code.name.monkey.retromusic.util.PreferenceUtil.userName
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Host side of a Jam: start it, invite guests, follow the shared playlist. */
class JamFragment : AbsMainActivityFragment(R.layout.fragment_jam) {

    private val repository by inject<Repository>()
    private var _binding: FragmentJamBinding? = null
    private val binding get() = _binding!!
    private var shownLink: String? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentJamBinding.bind(view)
        shownLink = null
        mainActivity.setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.startEmpty.setOnClickListener { start(emptyList()) }
        binding.startFromPlaylist.setOnClickListener { choosePlaylist() }
        binding.share.setOnClickListener { share() }
        binding.controlGroup.setOnCheckedStateChangeListener { group, _ ->
            val control = when (group.checkedChipId) {
                R.id.controlNone -> JamControl.NONE
                R.id.controlFree -> JamControl.FREE
                R.id.controlVote -> JamControl.VOTE
                else -> return@setOnCheckedStateChangeListener
            }
            val votes = Jam.session?.votes
            // Setting the same mode again would drop the votes in progress.
            if (votes != null && votes.control != control) votes.control = control
        }
        binding.stop.setOnClickListener { confirmStop() }
        keepContentAboveBottomBars()
        // Guests join at any time: refresh while the page is visible.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    render()
                    delay(1000)
                }
            }
        }
    }

    // The toolbar stays on screen however long the playlist is.
    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menu.add(Menu.NONE, R.id.action_jam_stop, Menu.NONE, R.string.jam_stop_short)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.findItem(R.id.action_jam_stop).isVisible = Jam.session != null
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        if (menuItem.itemId != R.id.action_jam_stop) return false
        confirmStop()
        return true
    }

    private fun keepContentAboveBottomBars() {
        libraryViewModel.getFabMargin().observe(viewLifecycleOwner) { margin ->
            val systemBar = ViewCompat.getRootWindowInsets(binding.root)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            val bars = maxOf(margin, dip(R.dimen.mini_player_height))
            binding.scroll.updatePadding(bottom = bars + systemBar)
        }
    }

    private fun start(songs: List<Song>) {
        val host = userName?.trim().orEmpty().ifEmpty { getString(R.string.jam_host) }
        // The player queue is the Jam playlist. The host decides when the music starts.
        if (songs.isEmpty()) {
            MusicPlayerRemote.pauseSong()
            MusicPlayerRemote.clearQueue()
        } else {
            MusicPlayerRemote.openQueue(songs, 0, false)
        }
        Jam.start(requireContext(), JamSession(host))
        render()
    }

    private fun choosePlaylist() {
        viewLifecycleOwner.lifecycleScope.launch {
            val playlists = repository.fetchPlaylistWithSongs().filter { it.songs.isNotEmpty() }
            if (playlists.isEmpty()) {
                showToast(R.string.jam_no_playlist)
                return@launch
            }
            val names = playlists.map { it.playlistEntity.playlistName }.toTypedArray()
            materialDialog(R.string.jam_from_playlist)
                .setItems(names) { _, index -> start(playlists[index].songs.toSongs()) }
                .setNegativeButton(R.string.action_cancel, null)
                .create()
                .colorButtons()
                .show()
        }
    }

    private fun confirmStop() {
        materialDialog(R.string.jam_stop)
            .setMessage(R.string.jam_stop_message)
            .setPositiveButton(R.string.jam_stop) { _, _ ->
                Jam.stop(requireContext())
                render()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .create()
            .colorButtons()
            .show()
    }

    private fun share() {
        val link = shownLink ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, link)
        startActivity(Intent.createChooser(send, getString(R.string.jam_share)))
    }

    private fun render() {
        val session = Jam.session
        // Shows or hides the stop button of the toolbar.
        if ((session != null) != binding.toolbar.menu.findItem(R.id.action_jam_stop)?.isVisible) {
            requireActivity().invalidateMenu()
        }
        binding.idle.isVisible = session == null
        binding.active.isVisible = session != null
        if (session == null) return

        val link = Jam.link()
        if (link != shownLink) {
            shownLink = link
            binding.qrCode.setImageBitmap(link?.let(::qrCode))
        }
        binding.qrCode.isVisible = link != null
        binding.share.isVisible = link != null
        // Computers cannot easily scan: give a short address and the code to type.
        binding.link.text = link?.let {
            val address = it.substringAfter("//").substringBefore("/")
            getString(R.string.jam_manual, address, session.code)
        } ?: getString(R.string.jam_no_network)

        val chip = when (session.votes.control) {
            JamControl.NONE -> R.id.controlNone
            JamControl.VOTE -> R.id.controlVote
            JamControl.FREE -> R.id.controlFree
        }
        if (binding.controlGroup.checkedChipId != chip) binding.controlGroup.check(chip)

        val guests = session.guests
        binding.guests.text =
            if (guests.isEmpty()) getString(R.string.jam_no_guest) else guests.joinToString(", ")

        val tracks = session.tracks
        val current = session.currentIndex
        binding.tracks.text = if (tracks.isEmpty()) {
            getString(R.string.jam_empty_playlist)
        } else {
            val from = (current - 5).coerceAtLeast(0)
            tracks.drop(from).take(200).withIndex().joinToString("\n\n") { (index, it) ->
                val mark = if (from + index == current) "▶ " else ""
                "$mark${it.title}\n${it.artist} · ${it.addedBy}"
            }
        }
    }

    private fun qrCode(text: String): Bitmap {
        val size = dip(R.dimen.jam_qr_size)
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        // Always black on white, whatever the theme, so that cameras can read it.
        val pixels = IntArray(size * size) {
            if (matrix.get(it % size, it / size)) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
