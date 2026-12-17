package app.ambientsounds

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Foreground service that owns one looping ExoPlayer per active sound. */
class AmbientService : LifecycleService() {

    companion object {
        @Volatile
        var running = false
        private const val CHANNEL = "playback"
        private const val NOTIF_ID = 1
        private const val ACTION_TOGGLE = "app.ambientsounds.TOGGLE"
        private const val ACTION_STOP = "app.ambientsounds.STOP"
        private const val CUSTOM_STOP = "stop"
    }

    private val players = mutableMapOf<String, ExoPlayer>()
    private lateinit var session: MediaSessionCompat
    private lateinit var nm: NotificationManager
    private var fade = 1f
    private var lastNotifKey = ""

    override fun onCreate() {
        super.onCreate()
        running = true
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                description = "Shows what is playing and the sleep timer"
            }
        )
        session = MediaSessionCompat(this, "Ambient").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = Mixer.resume()
                override fun onPause() = Mixer.pause()
                override fun onStop() = Mixer.stopAll()
                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    if (action == CUSTOM_STOP) Mixer.stopAll()
                }
            })
            isActive = true
        }
        goForeground()

        lifecycleScope.launch { Mixer.state.collect { sync(it) } }
        lifecycleScope.launch {
            while (isActive) {
                tick()
                delay(if (fade < 1f) 250 else 1000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        running = true
        goForeground()
        when (intent?.action) {
            ACTION_TOGGLE -> Mixer.playPause()
            ACTION_STOP -> Mixer.stopAll()
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val s = Mixer.state.value
        updateSession(s)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(s), type)
    }

    private fun sync(s: MixState) {
        if (s.playing.isEmpty()) {
            running = false
            players.values.forEach { it.release() }
            players.clear()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        (players.keys - s.playing).forEach { players.remove(it)?.release() }
        for (id in s.playing) {
            if (id !in players) create(id)?.let { players[id] = it }
        }
        applyVolumes(s)
        players.values.forEach { it.playWhenReady = !s.paused }
        updateNotification(s)
    }

    private fun create(id: String): ExoPlayer? {
        val sound = Mixer.sound(id) ?: return null
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(this)
            // Many players mix together, so none of them grabs audio focus.
            .setAudioAttributes(attrs, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(sound.uri))
                addListener(object : Player.Listener {
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                            Mixer.pause()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.w("AmbientService", "cannot play $id", error)
                        Mixer.drop(id)
                    }
                })
                prepare()
            }
    }

    private fun applyVolumes(s: MixState) {
        val master = if (s.muted) 0f else s.master / 100f
        players.forEach { (id, p) ->
            val v = (s.volumes[id] ?: 100) / 100f * master * fade
            p.volume = v * v // perceptual curve: finer control at low volume
        }
    }

    private fun tick() {
        val s = Mixer.state.value
        var f = 1f
        if (s.timerEndAt > 0L) {
            val remain = s.timerEndAt - SystemClock.elapsedRealtime()
            if (remain <= 0L) {
                fade = 1f
                Mixer.timerFinished()
                return
            }
            val set = Mixer.settings.value
            val fadeMs = set.fadeMinutes * 60_000L
            if (set.fade && remain < fadeMs) f = remain.toFloat() / fadeMs
            updateNotification(s)
        }
        if (f != fade) {
            fade = f
            applyVolumes(s)
        }
    }

    // ---------- notification + media session ----------

    private fun titleOf(s: MixState) =
        s.playing.mapNotNull { Mixer.sound(it)?.name }.joinToString(", ").ifEmpty { "Ambient" }

    private fun subtitleOf(s: MixState): String {
        val base = when {
            s.paused -> "Paused"
            s.muted -> "Muted"
            else -> "Playing"
        }
        if (s.timerEndAt == 0L) return base
        val remain = (s.timerEndAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        val min = (remain + 59_999) / 60_000
        return "$base · $min min left"
    }

    private fun updateNotification(s: MixState) {
        val key = titleOf(s) + "|" + subtitleOf(s)
        if (key == lastNotifKey) return
        lastNotifKey = key
        updateSession(s)
        nm.notify(NOTIF_ID, buildNotification(s))
    }

    private fun updateSession(s: MixState) {
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, titleOf(s))
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitleOf(s))
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP
                )
                .addCustomAction(CUSTOM_STOP, "Stop", R.drawable.ic_stop)
                .setState(
                    if (s.paused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f
                )
                .build()
        )
    }

    private fun action(name: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, AmbientService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun buildNotification(s: MixState): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(titleOf(s))
            .setContentText(subtitleOf(s))
            .setContentIntent(open)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(
                if (s.paused) R.drawable.ic_play else R.drawable.ic_pause,
                if (s.paused) "Play" else "Pause",
                action(ACTION_TOGGLE, 1)
            )
            .addAction(R.drawable.ic_stop, "Stop", action(ACTION_STOP, 2))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    override fun onDestroy() {
        running = false
        players.values.forEach { it.release() }
        players.clear()
        session.release()
        super.onDestroy()
    }
}

fun formatRemaining(ms: Long): String {
    val total = (ms + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
