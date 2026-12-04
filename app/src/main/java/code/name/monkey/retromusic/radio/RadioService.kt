package code.name.monkey.retromusic.radio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote

/** What the radio is doing. */
object Radio {
    var station: Station? = null
        internal set
    var playing = false
        internal set

    /** What the station says it is broadcasting. */
    var title = ""
        internal set
    var onChange: () -> Unit = {}

    fun play(context: Context, station: Station) {
        MusicPlayerRemote.pauseSong()
        this.station = station
        title = ""
        ContextCompat.startForegroundService(context, intent(context, RadioService.PLAY))
    }

    fun toggle(context: Context) {
        context.startService(intent(context, RadioService.TOGGLE))
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, RadioService::class.java))
    }

    private fun intent(context: Context, action: String) =
        Intent(context, RadioService::class.java).setAction(action)
}

/** Plays a station, also with the screen off. The music player's queue is left alone. */
@OptIn(UnstableApi::class)
class RadioService : Service(), Player.Listener {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSessionCompat

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // Audio focus is handled by the player: starting a song pauses the radio.
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(this)
        session = MediaSessionCompat(this, "Radio")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = resume()
            override fun onPause() = player.pause()
            override fun onStop() = stopSelf()
        })
        session.isActive = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService<NotificationManager>()?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.radio), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val station = Radio.station
        if (station == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        publish()
        when (intent?.action) {
            PLAY -> {
                player.setMediaItem(MediaItem.fromUri(station.url))
                player.prepare()
                player.play()
            }
            TOGGLE -> if (player.playWhenReady && player.playbackState != Player.STATE_IDLE) {
                player.pause()
            } else {
                resume()
            }
            STOP -> stopSelf()
            else -> MediaButtonReceiver.handleIntent(session, intent)
        }
        return START_NOT_STICKY
    }

    /** Live: resuming goes back to what is on air, not to where it was paused. */
    private fun resume() {
        MusicPlayerRemote.pauseSong()
        player.seekToDefaultPosition()
        player.prepare()
        player.play()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = publish()

    override fun onPlaybackStateChanged(playbackState: Int) = publish()

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        Radio.title = mediaMetadata.title?.toString().orEmpty()
        publish()
    }

    override fun onPlayerError(error: PlaybackException) {
        showToast(R.string.radio_failed)
        publish()
    }

    private fun publish() {
        val station = Radio.station ?: return
        val playing = player.playWhenReady && player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        Radio.playing = playing
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, station.name)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, Radio.title)
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f
                )
                .build()
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(station.name)
            .setContentText(Radio.title.ifBlank { station.details })
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                getString(R.string.action_play_pause), command(TOGGLE, 1)
            )
            .addAction(R.drawable.ic_close, getString(R.string.radio_stop), command(STOP, 2))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else 0
        )
        Radio.onChange()
    }

    private fun command(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, RadioService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE
    )

    override fun onDestroy() {
        player.release()
        session.release()
        Radio.station = null
        Radio.playing = false
        Radio.title = ""
        Radio.onChange()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val PLAY = "radio.play"
        const val TOGGLE = "radio.toggle"
        const val STOP = "radio.stop"
        private const val CHANNEL = "radio"
        private const val NOTIFICATION = 7301
    }
}
