package code.name.monkey.retromusic.jam

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import androidx.appcompat.widget.PopupMenu
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.animation.doOnEnd
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import code.name.monkey.retromusic.extensions.applyAccent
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
import com.google.android.material.tabs.TabLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Host side of a Jam: start it, invite guests, follow the shared playlist. */
class JamFragment : AbsMainActivityFragment(R.layout.fragment_jam) {

    private val repository by inject<Repository>()
    private var _binding: FragmentJamBinding? = null
    private val binding get() = _binding!!
    private var shownLink: String? = null
    private var lastMessage = -1L
    private var read = 0L
    private var trackAdapter: JamTrackAdapter? = null
    private var sortOrder = JamList.Sort.QUEUE
    private var addedBy: String? = null
    private var shownList: List<Any?>? = null
    private var shownTint: Long? = null
    private val sortNames = listOf(
        R.string.jam_sort_queue, R.string.playlist_sort_title,
        R.string.playlist_sort_artist, R.string.jam_added_by
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentJamBinding.bind(view)
        binding.root.applyAccent()
        shownLink = null
        lastMessage = -1
        mainActivity.setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.startEmpty.setOnClickListener { start(emptyList()) }
        binding.startFromPlaylist.setOnClickListener { choosePlaylist() }
        binding.share.setOnClickListener { shownLink?.let(::share) }
        binding.shareLocal.setOnClickListener { localLink()?.let(::share) }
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
        binding.allowRemote.setOnCheckedChangeListener { _, checked ->
            Jam.session?.remote = checked
            render()
        }
        binding.allowListening.setOnCheckedChangeListener { _, checked ->
            Jam.session?.listening = checked
        }
        binding.allowDownloads.setOnCheckedChangeListener { _, checked ->
            Jam.session?.downloads = checked
        }
        setUpChat()
        binding.catalogue.setOnClickListener { chooseCatalogue() }
        shownTint = null
        binding.stop.setOnClickListener { confirmStop() }
        setUpPlaylist()
        setUpTabs()
        keepContentAboveBottomBars()
        // Guests join at any time: refresh while the page is visible.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    render()
                    delay(500)
                }
            }
        }
    }

    private fun setUpTabs() {
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = render()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        // A Jam starts by inviting people; afterwards the playlist comes first.
        val first = if (Jam.session?.guests.isNullOrEmpty()) INVITE else PLAYLIST
        binding.tabs.getTabAt(first)?.select()
    }

    private fun setUpPlaylist() {
        shownList = null
        trackAdapter = JamTrackAdapter(
            songAt = { MusicPlayerRemote.playingQueue.getOrNull(it) },
            onClick = { line -> queueIndex(line)?.let(MusicPlayerRemote::playSongAt) },
            onMenu = ::showSongMenu,
        )
        binding.tracks.adapter = trackAdapter
        binding.tracks.itemAnimator = null
        binding.search.doAfterTextChanged { render() }
        binding.sort.setOnClickListener {
            val names = sortNames.map(::getString).toTypedArray()
            choose(R.string.action_sort_order, names) {
                sortOrder = JamList.Sort.values()[it]
            }
        }
        binding.who.setOnClickListener {
            val session = Jam.session ?: return@setOnClickListener
            val people = listOf(session.hostName) + session.guests
            val names = (listOf(getString(R.string.jam_everyone)) + people).toTypedArray()
            choose(R.string.jam_added_by, names) { addedBy = people.getOrNull(it - 1) }
        }
    }

    /** The list may be half a second behind the player: check before acting on a line. */
    private fun queueIndex(line: JamLine): Int? = line.index.takeIf {
        MusicPlayerRemote.playingQueue.getOrNull(it)?.id == line.track.id
    }

    private fun showSongMenu(anchor: View, line: JamLine) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(Menu.NONE, 1, 1, R.string.action_play_next)
            menu.add(Menu.NONE, 2, 2, R.string.action_remove_from_playing_queue)
            setOnMenuItemClickListener { item ->
                val from = queueIndex(line)
                val current = MusicPlayerRemote.position
                if (from != null && from != current) {
                    if (item.itemId == 1) {
                        MusicPlayerRemote.moveSong(from, if (from > current) current + 1 else current)
                    } else {
                        MusicPlayerRemote.removeFromQueue(from)
                    }
                }
                true
            }
            show()
        }
    }

    private fun chooseCatalogue() {
        val session = Jam.session ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val playlists = repository.fetchPlaylistWithSongs().filter { it.songs.isNotEmpty() }
            val names = listOf(getString(R.string.jam_catalogue_none)) +
                playlists.map { it.playlistEntity.playlistName }
            materialDialog(R.string.jam_catalogue_title)
                .setItems(names.toTypedArray()) { _, index ->
                    val playlist = playlists.getOrNull(index - 1)
                    val songs = playlist?.songs?.toSongs().orEmpty()
                    session.offer(
                        playlist?.playlistEntity?.playlistName.orEmpty(),
                        songs.map {
                            JamTrack(it.id, it.title, it.artistName, it.duration, session.hostName)
                        },
                        songs.associateBy { it.id },
                    )
                    render()
                }
                .create()
                .colorButtons()
                .show()
        }
    }

    /** Colours the page after the cover of what is playing. */
    private fun renderTint(session: JamSession?) {
        val song = session?.let { MusicPlayerRemote.currentSong }
        val id = song?.id?.takeIf { it != -1L }
        if (id == shownTint) return
        shownTint = id
        if (id == null) {
            binding.tint.background = null
            return
        }
        Glide.with(this).asBitmap().load(coverModel(song)).override(100)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    val color = Palette.from(resource).generate().let {
                        it.getVibrantColor(it.getDominantColor(Color.TRANSPARENT))
                    }
                    if (shownTint != id) return
                    _binding?.tint?.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(ColorUtils.setAlphaComponent(color, 110), Color.TRANSPARENT)
                    )
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    _binding?.tint?.background = null
                }

                override fun onLoadCleared(placeholder: Drawable?) = Unit
            })
    }

    private fun choose(title: Int, names: Array<String>, chosen: (Int) -> Unit) {
        materialDialog(title)
            .setItems(names) { _, index ->
                chosen(index)
                render()
            }
            .create()
            .colorButtons()
            .show()
    }

    private fun renderPlaylist(session: JamSession) {
        // The service copies the queue when it changes: only then is the list worked out again.
        val tracks = session.tracks
        val query = binding.search.text.toString()
        val state = listOf(session.queueVersion, session.currentIndex, query, sortOrder, addedBy)
        if (state == shownList) return
        shownList = state
        val lines = JamList.lines(
            tracks, session.currentIndex, query, sortOrder, addedBy
        )
        trackAdapter?.submitList(lines)
        binding.noTrack.isVisible = lines.isEmpty()
        binding.noTrack.show(
            getString(if (tracks.isEmpty()) R.string.jam_empty_playlist else R.string.no_search_results)
        )
        binding.sort.show(getString(sortNames[sortOrder.ordinal]))
        binding.who.show(addedBy ?: getString(R.string.jam_everyone))
    }

    private fun setUpChat() {
        binding.send.setOnClickListener { sendMessage() }
        binding.messageInput.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEND) return@setOnEditorActionListener false
            sendMessage()
            true
        }
        binding.emojis.removeAllViews()
        for (emoji in listOf("❤️", "🔥", "😂", "👏", "🎉", "😍", "😭", "👻")) {
            val view = TextView(requireContext()).apply {
                text = emoji
                textSize = 24f
                gravity = Gravity.CENTER
                setPadding(0, dip(R.dimen.jam_emoji_padding), 0, dip(R.dimen.jam_emoji_padding))
                setOnClickListener {
                    val session = Jam.session ?: return@setOnClickListener
                    session.chat.say(session.hostName, emoji)
                    renderChat(session)
                }
            }
            binding.emojis.addView(view, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun sendMessage() {
        val session = Jam.session ?: return
        if (session.chat.say(session.hostName, binding.messageInput.text.toString())) {
            binding.messageInput.text.clear()
            renderChat(session)
        }
    }

    private fun renderChat(session: JamSession) {
        val messages = session.chat.since(0)
        binding.messages.show(if (messages.isEmpty()) {
            getString(R.string.jam_no_message)
        } else {
            messages.joinToString("\n") { "${it.name} : ${it.text}" }
        })
        val chatShown = binding.tabs.selectedTabPosition == CHAT
        val newest = messages.lastOrNull()?.number ?: 0
        if (chatShown) {
            if (newest > read) binding.messageScroll.post {
                _binding?.messageScroll?.fullScroll(View.FOCUS_DOWN)
            }
            read = newest
        }
        val unread = messages.count { it.number > read }
        binding.tabs.getTabAt(CHAT)?.let {
            if (unread == 0) it.removeBadge() else it.orCreateBadge.number = unread
        }
        // Opening the page does not replay old reactions.
        if (lastMessage >= 0) {
            messages.filter { it.number > lastMessage && it.reaction }.forEach { float(it.text) }
        }
        lastMessage = messages.lastOrNull()?.number ?: 0
    }

    /** A reaction rises like a ghost: swaying, half transparent, then gone. */
    private fun float(emoji: String) {
        val area = binding.reactions
        if (area.width == 0 || area.childCount >= 40) return
        val view = TextView(requireContext()).apply {
            text = emoji
            textSize = 44f
            alpha = 0f
        }
        area.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM))
        view.translationX = Random.nextFloat() * area.width * 0.75f
        val start = view.translationX
        val sway = area.width * 0.08f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4000
            addUpdateListener {
                val t = it.animatedValue as Float
                view.translationY = -t * area.height * 0.85f
                view.translationX = start + sin(t * 3 * PI.toFloat()) * sway
                view.alpha = 0.85f * minOf(1f, t * 6, (1 - t) * 2)
                view.scaleX = 0.7f + 0.7f * t
                view.scaleY = view.scaleX
            }
            doOnEnd { area.removeView(view) }
            start()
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
            binding.pages.updatePadding(bottom = bars + systemBar)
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
        read = 0
        lastMessage = -1
        addedBy = null
        binding.tabs.getTabAt(INVITE)?.select()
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

    /** Ending shows what was played, and is the last chance to keep the guests' songs. */
    private fun confirmStop() {
        val session = Jam.session ?: return
        val played = session.played
        val summary = StringBuilder(getString(R.string.jam_stop_message))
        if (played.isNotEmpty()) {
            summary.append("\n\n").append(getString(R.string.jam_summary, played.size))
            played.groupingBy { it.addedBy }.eachCount()
                .forEach { (name, count) -> summary.append("\n• $name : $count") }
            summary.append("\n")
            played.forEach { summary.append("\n${it.title} — ${it.artist} (${it.addedBy})") }
        }
        // Guests who refused downloads keep their songs to themselves.
        val keepable = session.received.values.filter {
            session.owners[it.id] !in session.keptPrivate
        }
        val dialog = materialDialog(R.string.jam_stop)
            .setMessage(summary)
            .setPositiveButton(R.string.jam_stop) { _, _ -> stopJam() }
            .setNegativeButton(R.string.action_cancel, null)
        if (keepable.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            dialog.setNeutralButton(getString(R.string.jam_keep, keepable.size)) { _, _ ->
                val context = requireContext().applicationContext
                viewLifecycleOwner.lifecycleScope.launch {
                    val kept = withContext(Dispatchers.IO) { keepJamSongs(context, keepable) }
                    showToast(getString(R.string.jam_kept, kept))
                    // The files go with the Jam: keep it open if a copy failed.
                    if (kept == keepable.size) stopJam()
                }
            }
        }
        dialog.create().colorButtons().show()
    }

    private fun stopJam() {
        Jam.stop(requireContext())
        render()
    }

    /** The link for guests on the same network, whatever the QR code shows. */
    private fun localLink(): String? {
        val session = Jam.session ?: return null
        val address = JamNetwork.localAddress()?.hostAddress ?: return null
        return if (Jam.port == 0) null else "http://$address:${Jam.port}/?code=${session.code}"
    }

    private fun share(link: String) {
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
        binding.tabs.isVisible = session != null
        binding.reactions.isVisible = session != null
        renderTint(session)
        if (session == null) {
            binding.playlistPage.isVisible = false
            binding.chatPage.isVisible = false
            binding.invitePage.isVisible = false
            return
        }

        val link = Jam.link()
        if (link != shownLink) {
            shownLink = link
            binding.qrCode.setImageBitmap(link?.let(::qrCode))
        }
        binding.qrCode.isVisible = link != null
        binding.share.isVisible = link != null
        // Computers cannot easily scan: give a short address and the code to type.
        binding.link.show(link?.let {
            val address = it.substringAfter("//").substringBefore("/")
            getString(R.string.jam_manual, address, session.code)
        } ?: getString(R.string.jam_no_network))

        val chip = when (session.votes.control) {
            JamControl.NONE -> R.id.controlNone
            JamControl.VOTE -> R.id.controlVote
            JamControl.FREE -> R.id.controlFree
        }
        if (binding.controlGroup.checkedChipId != chip) binding.controlGroup.check(chip)

        binding.allowRemote.isChecked = session.remote
        binding.remoteHint.isVisible = session.remote
        // Only useful when the main link is the Tailscale one.
        binding.shareLocal.isVisible = session.remote &&
            JamNetwork.tailscaleAddress() != null && localLink() != null
        if (session.remote) {
            val address = JamNetwork.tailscaleAddress()
            // Those on the spot do not need Tailscale: give them the local address too.
            val local = JamNetwork.localAddress()?.hostAddress
            binding.remoteHint.show(
                when {
                    address == null -> getString(R.string.jam_remote_off)
                    local == null -> getString(R.string.jam_remote_on)
                    else -> getString(R.string.jam_remote_on) + "\n" +
                        getString(R.string.jam_remote_nearby, "$local:${Jam.port}")
                }
            )
        }
        binding.allowListening.isChecked = session.listening
        binding.allowDownloads.isChecked = session.downloads
        val offered = session.catalogue.name.ifEmpty { getString(R.string.jam_catalogue_none) }
        binding.catalogue.text.toString().let {
            val label = getString(R.string.jam_catalogue, offered)
            if (it != label) binding.catalogue.text = label
        }
        renderChat(session)
        val guests = session.guests
        binding.guests.show(
            if (guests.isEmpty()) getString(R.string.jam_no_guest) else guests.joinToString(", ")
        )

        val tab = binding.tabs.selectedTabPosition
        binding.playlistPage.isVisible = tab == PLAYLIST
        binding.chatPage.isVisible = tab == CHAT
        binding.invitePage.isVisible = tab == INVITE
        if (tab == PLAYLIST) renderPlaylist(session)
    }

    /** The page refreshes often: setting an unchanged text would lay it out again, and stutter. */
    private fun TextView.show(value: String) {
        if (text.toString() != value) text = value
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
        trackAdapter = null
        _binding = null
    }

    private companion object {
        const val PLAYLIST = 0
        const val CHAT = 1
        const val INVITE = 2
    }
}
