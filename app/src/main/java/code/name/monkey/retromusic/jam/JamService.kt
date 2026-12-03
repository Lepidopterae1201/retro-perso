package code.name.monkey.retromusic.jam

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.LruCache
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.uri
import code.name.monkey.retromusic.lyricsonline.SavedLyrics
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.service.MusicService
import code.name.monkey.retromusic.util.LyricUtil
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import com.bumptech.glide.Glide
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The Jam in progress, if any. */
object Jam {
    @Volatile
    var session: JamSession? = null
        private set

    /** Port of the running server, 0 while it is not listening. */
    @Volatile
    var port: Int = 0

    /** The invitation link, or null without a local network or a running server. */
    fun link(): String? {
        val current = session ?: return null
        val remote = if (current.remote) JamNetwork.tailscaleAddress() else null
        val address = (remote ?: JamNetwork.localAddress())?.hostAddress ?: return null
        return if (port == 0) null else "http://$address:$port/?code=${current.code}"
    }

    fun start(context: Context, newSession: JamSession) {
        session = newSession
        ContextCompat.startForegroundService(context, Intent(context, JamService::class.java))
    }

    fun stop(context: Context) {
        session = null
        port = 0
        context.stopService(Intent(context, JamService::class.java))
    }
}

/** Keeps the Jam server reachable while the app is in the background or the screen is off. */
class JamService : Service() {

    private var server: JamServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())

    // Own link to the player: the screens may be closed while guests keep sending songs.
    private var player: MusicService? = null
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            player = (binder as MusicService.MusicBinder).service
        }

        override fun onServiceDisconnected(name: ComponentName) {
            player = null
        }
    }

    /** Songs of the player queue, for the server threads. */
    @Volatile
    private var songs: Map<Long, Song> = emptyMap()
    private var copied: List<Song> = emptyList()
    private var copiedFor: JamSession? = null

    private val covers = LruCache<Long, ByteArray>(40)

    /** Called on a server thread: loading may take a moment. */
    private fun readCover(id: Long): ByteArray? {
        covers.get(id)?.let { return it }
        val song = songs[id] ?: Jam.session?.catalogue?.songs?.get(id) ?: return null
        return runCatching {
            val request = Glide.with(applicationContext).asBitmap().load(coverModel(song))
                .centerCrop().submit(COVER_SIZE, COVER_SIZE)
            try {
                val output = ByteArrayOutputStream()
                request.get(10, TimeUnit.SECONDS).compress(Bitmap.CompressFormat.JPEG, 80, output)
                output.toByteArray().also { covers.put(id, it) }
            } finally {
                Glide.with(applicationContext).clear(request)
            }
        }.getOrNull()
    }

    /** Same sources as the player: an .lrc file first, then the file's own lyrics. */
    private fun readLyrics(id: Long): String? = rawLyrics(id)?.let(JamText::repair)

    private fun rawLyrics(id: Long): String? = runCatching {
        val song = songs[id] ?: return null
        val timed = if (song.isJamGuestSong) {
            null
        } else {
            LyricUtil.getSyncedLyricsFile(song)?.let(LyricUtil::getStringFromLrc)
        }
        timed?.ifBlank { null }
            ?: SavedLyrics.plain(song)
            ?: AudioFileIO.read(File(song.data)).tagOrCreateDefault.getFirst(FieldKey.LYRICS)
                .ifBlank { null }
    }.getOrNull()

    private fun openSong(id: Long): JamAudio? = runCatching {
        val song = songs[id] ?: return null
        val extension = song.data.substringAfterLast('.', "mp3")
        val name = "${song.title} - ${song.artistName}".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .take(120) + ".$extension"
        if (song.isJamGuestSong) {
            val file = File(song.data)
            if (!file.isFile) return null
            JamAudio(name, file.length()) { file.inputStream() }
        } else {
            val uri = song.uri
            val length = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
            if (length <= 0) return null
            JamAudio(name, length) { contentResolver.openInputStream(uri) ?: throw IOException() }
        }
    }.getOrNull()

    // The player may only be read on the main thread: copy what the server needs.
    private val watchPlayer = object : Runnable {
        override fun run() {
            val session = Jam.session
            val music = player
            if (session != null && music != null) {
                // The queue may hold the whole library: copy it only when it changes.
                if (session !== copiedFor || music.playingQueue != copied) {
                    copiedFor = session
                    copied = ArrayList(music.playingQueue)
                    songs = copied.associateBy { it.id }
                    session.tracks = copied.map {
                        JamTrack(
                            it.id, it.title, it.artistName, it.duration,
                            session.owners[it.id] ?: session.hostName
                        )
                    }
                }
                session.currentIndex = music.position
                val current = music.playingQueue.getOrNull(music.position)?.id
                session.votes.onCurrentSong(current)
                // Once played, a voted song may be voted for again.
                current?.let(session.promoted::remove)
                if (music.isPlaying) {
                    session.tracks.getOrNull(music.position)?.takeIf { it.id == current }
                        ?.let(session::record)
                }
                session.playing = music.isPlaying
                session.votes.onPlaying(session.playing)
                session.position = music.songProgressMillis.toLong()
                session.positionAt = System.currentTimeMillis()
            }
            // Often enough for listeners to stay close to the host.
            handler.postDelayed(this, 500)
        }
    }

    /** What guests decided, applied to the player. */
    private fun perform(session: JamSession, action: JamAction) {
        val music = player
        if (Jam.session !== session || music == null) return
        fun indexOf(id: Long) = music.playingQueue.indexOfFirst { it.id == id }
        when (action) {
            is JamAction.Skip ->
                if (music.currentSong.id == action.currentId) music.playNextSong(true)

            is JamAction.Previous ->
                // Like the player's own button: back to the start first, then the song before.
                if (music.currentSong.id == action.currentId) music.back(true)

            is JamAction.SetPlaying -> if (action.playing) music.play() else music.pause()

            is JamAction.PlayNow -> indexOf(action.songId).let {
                if (it >= 0) music.playSongAt(it)
            }

            is JamAction.PlayNext -> {
                val from = indexOf(action.songId)
                val current = music.position
                if (from < 0 || from == current) return
                val to = JamSongs.promotionTarget(
                    music.playingQueue.map { it.id }, current, from, session.promoted
                )
                session.promoted.add(action.songId)
                music.moveSong(from, to)
            }
        }
    }

    private val songsDirectory by lazy { File(cacheDir, "jam") }

    /** Called on a server thread with a complete file. */
    private fun addGuestSong(session: JamSession, file: File, name: String, guest: String): Boolean {
        val song = readSong(file, name, guest) ?: return false
        handler.post {
            val music = player
            if (Jam.session !== session || music == null) {
                file.delete()
                return@post
            }
            session.received[song.id] = song
            enqueue(session, music, song, guest)
        }
        return true
    }

    /** Guests' songs, sent or picked, go to the end of the playlist: a vote can bring one forward. */
    private fun enqueue(session: JamSession, music: MusicService, song: Song, guest: String) {
        session.owners[song.id] = guest
        if (music.playingQueue.isEmpty()) {
            music.openQueue(listOf(song), 0, false)
        } else {
            music.addSong(song)
        }
    }

    private fun pick(session: JamSession, id: Long, guest: String) {
        val music = player
        val song = session.catalogue.songs[id]
        if (Jam.session === session && music != null && song != null &&
            music.playingQueue.none { it.id == id }
        ) {
            enqueue(session, music, song, guest)
        }
        session.picking.remove(id)
    }

    /** Null if the file is not an audio file that can be read. */
    private fun readSong(file: File, name: String, guest: String): Song? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            fun read(key: Int) =
                retriever.extractMetadata(key)?.trim()?.ifEmpty { null }?.let(JamText::repair)
            val duration = read(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val audio = read(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
            val video = read(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null
            if (duration == null || duration <= 0 || !audio || video) return null
            Song(
                id = JamSongs.newId(),
                title = read(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?: JamText.repair(name.substringBeforeLast('.')),
                trackNumber = 0,
                year = 0,
                duration = duration,
                data = file.path,
                dateModified = System.currentTimeMillis() / 1000,
                albumId = -1,
                albumName = read(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                artistId = -1,
                artistName = read(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: guest,
                composer = null,
                albumArtist = null,
            )
        } catch (e: RuntimeException) {
            null
        } finally {
            retriever.release()
        }
    }

    /** Guest songs only last as long as their Jam: out of the queue, then off the disk. */
    private fun forgetGuestSongs() {
        player?.let { music ->
            val songs = music.playingQueue.filter { it.isJamGuestSong }
            if (songs.isNotEmpty()) {
                if (music.currentSong.isJamGuestSong) music.pause()
                music.removeSongs(songs)
            }
        }
        songsDirectory.deleteRecursively()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        val session = Jam.session
        if (intent?.action == ACTION_STOP || session == null) {
            Jam.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        server?.stop()
        session.perform = { action -> handler.post { perform(session, action) } }
        session.audio = ::openSong
        session.cover = ::readCover
        session.lyrics = ::readLyrics
        session.pick = { id, guest -> handler.post { pick(session, id, guest) } }
        if (!bound) {
            // Files of a Jam that ended abruptly.
            songsDirectory.deleteRecursively()
            bound = bindService(
                Intent(this, MusicService::class.java), connection, Context.BIND_AUTO_CREATE
            )
        }
        server = listen(session)
        Jam.port = server?.listeningPort ?: 0
        if (server == null) {
            Jam.stop(this)
            return START_NOT_STICKY
        }
        acquireLocks()
        handler.removeCallbacks(watchPlayer)
        handler.post(watchPlayer)
        return START_NOT_STICKY
    }

    private fun listen(session: JamSession): JamServer? {
        val page = assets.open("jam/index.html").bufferedReader().use { it.readText() }
        // A stable port when possible, any free one otherwise.
        for (port in intArrayOf(PREFERRED_PORT, 0)) {
            try {
                val inbox = JamInbox(songsDirectory) { file, name, guest ->
                    addGuestSong(session, file, name, guest)
                }
                // Generous read timeout: songs are big and party Wi-Fi is slow.
                return JamServer(port, session, page, inbox).apply { start(30_000) }
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
        return null
    }

    private fun showNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService<NotificationManager>()?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, getString(R.string.jam), NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, JamService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.jam_running))
            .setContentIntent(open)
            .addAction(0, getString(R.string.jam_stop), stop)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wakeLock != null) return
        wakeLock = getSystemService<PowerManager>()
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "retro:jam")
            ?.apply { acquire(MAX_DURATION) }
        wifiLock = applicationContext.getSystemService<WifiManager>()
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "retro:jam")
            ?.apply { acquire() }
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchPlayer)
        server?.stop()
        server = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        forgetGuestSongs()
        if (bound) unbindService(connection)
        super.onDestroy()
    }

    private companion object {
        const val COVER_SIZE = 400
        const val CHANNEL = "jam"
        const val NOTIFICATION_ID = 42
        const val PREFERRED_PORT = 8765
        const val ACTION_STOP = "code.name.monkey.retromusic.jam.STOP"
        const val MAX_DURATION = 12 * 60 * 60 * 1000L
    }
}
