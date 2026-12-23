package com.omniplay.player.playback

import android.app.Notification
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
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.omniplay.player.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PlaybackService : Service() {

    private var mediaSession: MediaSessionCompat? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastNotificationUpdateMs = 0L

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createChannel()
        mediaSession = MediaSessionCompat(this, "KMBSVideoPlayerSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = PlayerEngine.play()
                override fun onPause() = PlayerEngine.pause()
                override fun onSkipToNext() = PlayerEngine.playNext(this@PlaybackService)
                override fun onSkipToPrevious() = PlayerEngine.playPrevious(this@PlaybackService)
                override fun onSeekTo(pos: Long) = PlayerEngine.seekTo(pos)
                override fun onStop() {
                    PlayerEngine.stop()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }

        // Observe state changes reactively and update NotificationManager in place —
        // avoids spamming startForegroundService()/startForeground() on every video switch or shuffle!
        serviceScope.launch {
            PlayerEngine.state
                .map { s ->
                    NotificationSnapshot(
                        title = s.currentItem?.title ?: "KMBS Video Player TV",
                        formatBadge = s.currentItem?.formatBadge ?: "Media",
                        durationMs = s.durationMs,
                        isPlaying = s.isPlaying,
                        queueSize = s.queue.size,
                        currentIndex = s.currentIndex,
                        shuffleEnabled = s.shuffleEnabled,
                        activeCastName = s.activeCastName,
                        playbackSpeed = s.playbackSpeed
                    )
                }
                .distinctUntilChanged()
                .collect { snap ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs < 200L && snap.isPlaying) {
                        return@collect
                    }
                    lastNotificationUpdateMs = now
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    runCatching {
                        nm.notify(NOTIFICATION_ID, buildNotification(snap, PlayerEngine.positionMs.value))
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> PlayerEngine.togglePlayPause()
            ACTION_NEXT -> PlayerEngine.playNext(this)
            ACTION_PREV -> PlayerEngine.playPrevious(this)
            ACTION_STOP -> {
                PlayerEngine.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val s = PlayerEngine.state.value
        val snap = NotificationSnapshot(
            title = s.currentItem?.title ?: "KMBS Video Player TV",
            formatBadge = s.currentItem?.formatBadge ?: "Media",
            durationMs = s.durationMs,
            isPlaying = s.isPlaying,
            queueSize = s.queue.size,
            currentIndex = s.currentIndex,
            shuffleEnabled = s.shuffleEnabled,
            activeCastName = s.activeCastName,
            playbackSpeed = s.playbackSpeed
        )
        val notification = buildNotification(snap, PlayerEngine.positionMs.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        serviceScope.cancel()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class NotificationSnapshot(
        val title: String,
        val formatBadge: String,
        val durationMs: Long,
        val isPlaying: Boolean,
        val queueSize: Int,
        val currentIndex: Int,
        val shuffleEnabled: Boolean,
        val activeCastName: String?,
        val playbackSpeed: Float
    )

    private fun buildNotification(snap: NotificationSnapshot, currentTimeMs: Long): Notification {
        val subtitle = buildString {
            append(snap.formatBadge)
            if (snap.activeCastName != null) {
                append(" • Casting to ${snap.activeCastName}")
            } else if (snap.queueSize > 1) {
                append(" • ${snap.currentIndex + 1}/${snap.queueSize}")
            }
            if (snap.shuffleEnabled) append(" • Shuffle")
        }

        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, snap.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, snap.durationMs)
                .build()
        )
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (snap.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    currentTimeMs,
                    snap.playbackSpeed
                )
                .build()
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_PLAYER, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = servicePendingIntent(ACTION_PREV, 1)
        val playPauseIntent = servicePendingIntent(ACTION_PLAY_PAUSE, 2)
        val nextIntent = servicePendingIntent(ACTION_NEXT, 3)
        val stopIntent = servicePendingIntent(ACTION_STOP, 4)

        val playPauseIcon = if (snap.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(snap.title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(snap.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(playPauseIcon, if (snap.isPlaying) "Pause" else "Play", playPauseIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KMBS Video Player Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background media playback controls"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "omniplay_playback_channel"
        private const val NOTIFICATION_ID = 1001

        const val EXTRA_OPEN_PLAYER = "extra_open_player"
        const val ACTION_PLAY_PAUSE = "com.omniplay.player.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.omniplay.player.ACTION_NEXT"
        const val ACTION_PREV = "com.omniplay.player.ACTION_PREV"
        const val ACTION_STOP = "com.omniplay.player.ACTION_STOP"

        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Starts PlaybackService as a foreground service ONLY once.
         * Subsequent track/play/pause/shuffle updates are delivered automatically via PlayerEngine.state flow.
         */
        fun ensureStarted(context: Context) {
            if (isRunning) return
            runCatching {
                val intent = Intent(context, PlaybackService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stopService(context: Context) {
            isRunning = false
            runCatching {
                context.stopService(Intent(context, PlaybackService::class.java))
            }
        }
    }
}
