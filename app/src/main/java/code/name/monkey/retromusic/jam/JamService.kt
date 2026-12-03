package code.name.monkey.retromusic.jam

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import java.io.IOException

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
        val address = JamNetwork.localAddress()?.hostAddress ?: return null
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

    // The player may only be read on the main thread: copy what the server needs.
    private val watchPlayer = object : Runnable {
        override fun run() {
            Jam.session?.apply {
                currentId = MusicPlayerRemote.currentSong.id
                playing = MusicPlayerRemote.isPlaying
            }
            handler.postDelayed(this, 1000)
        }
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
                return JamServer(port, session, page).apply { start() }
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
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "jam"
        const val NOTIFICATION_ID = 42
        const val PREFERRED_PORT = 8765
        const val ACTION_STOP = "code.name.monkey.retromusic.jam.STOP"
        const val MAX_DURATION = 12 * 60 * 60 * 1000L
    }
}
