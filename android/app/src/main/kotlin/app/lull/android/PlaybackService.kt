package app.lull.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Keeps a video's sound going while the app is out of sight, with controls on the lock screen. */
class PlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var media: MediaSession
    private var pictureOf: String? = null
    private var picture: Bitmap? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Playing", NotificationManager.IMPORTANCE_LOW))
        media = MediaSession(this, "Lull").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { session?.media("play") }
                override fun onPause() { session?.media("pause") }
                override fun onSeekTo(pos: Long) { session?.media("seek", pos / 1000.0) }
            })
            isActive = true
        }
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "play", "pause" -> session?.media(intent.action!!)
        }
        update()
        return START_NOT_STICKY
    }

    private fun update() {
        val now = state
        val isOn = now.optBoolean("on")
        val video = now.optString("video")
        if (video != pictureOf) {
            pictureOf = video
            picture = null
            scope.launch {
                val found = withContext(Dispatchers.IO) { videoPicture(video) }
                if (pictureOf == video && found != null) {
                    picture = found
                    update()
                }
            }
        }
        media.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, now.optString("title"))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "YouTube")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, (now.optDouble("duration", 0.0) * 1000).toLong())
                .putBitmap(MediaMetadata.METADATA_KEY_ART, picture)
                .build(),
        )
        media.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO)
                .setState(
                    if (isOn) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (now.optDouble("position", 0.0) * 1000).toLong(),
                    now.optDouble("rate", 1.0).toFloat(),
                )
                .build(),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val press = if (isOn) "pause" else "play"
        val button = Notification.Action.Builder(
            Icon.createWithResource(this, if (isOn) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
            if (isOn) "Pause" else "Play",
            PendingIntent.getService(this, 0, Intent(this, PlaybackService::class.java).setAction(press), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        ).build()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.status)
            .setLargeIcon(picture)
            .setContentTitle(now.optString("title"))
            .setContentText("YouTube")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(button)
            .setStyle(Notification.MediaStyle().setMediaSession(media.sessionToken).setShowActionsInCompactView(0))
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(1, notification)
    }

    /** Swiped away from the list of apps. */
    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    override fun onDestroy() {
        running = null
        session = null
        scope.cancel()
        media.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "playing"
        private var running: PlaybackService? = null
        private var session: WebSession? = null
        private var state = JSONObject()

        fun show(context: Context, session: WebSession, state: JSONObject) {
            // Nothing to control until something plays.
            if (running == null && !state.optBoolean("on")) return
            this.session = session
            this.state = state
            running?.update() ?: runCatching { context.startForegroundService(Intent(context, PlaybackService::class.java)) }
        }

        fun stop(context: Context) {
            if (running != null) context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}
