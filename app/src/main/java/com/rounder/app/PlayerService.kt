package com.rounder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.MediaSession.Feature

/** Keeps music going with the screen off, and puts its controls on the lock screen and headphones. */
class PlayerService : Service() {

    private lateinit var session: MediaSession
    private val main = Handler(Looper.getMainLooper())
    private val update = { refresh() }
    private val giveUp = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Player.init(applicationContext)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.music_playing), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        session = MediaSession(this, "Rounder").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { Player.music?.play() }
                override fun onPause() { Player.music?.pause() }
                override fun onStop() { Player.music?.pause() }
                override fun onSkipToNext() { Player.music?.next() }
                override fun onSkipToPrevious() { Player.music?.previous() }
                override fun onSeekTo(pos: Long) { Player.music?.seekTo(pos / 1000.0) }
            })
            isActive = true
        }
        Player.listen(update)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires this straight after a foreground start, whatever happens next.
        val notification = notification(Player.music)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, notification)
        when (intent?.action) {
            PLAY -> Player.music?.play()
            PAUSE -> Player.music?.pause()
            NEXT -> Player.music?.next()
            PREVIOUS -> Player.music?.previous()
        }
        refresh()
        return START_NOT_STICKY
    }

    private fun refresh() {
        val track = Player.music
        if (track == null) {
            stopSelf()
            return
        }
        main.removeCallbacks(giveUp)
        if (!track.isPlaying) main.postDelayed(giveUp, 10 * 60_000L)

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (track.canSeek) (track.duration * 1000).toLong() else -1)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, track.art)
                .build(),
        )
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (track.has(Feature.NEXT_TRACK)) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (track.has(Feature.PREVIOUS_TRACK)) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (track.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    if (track.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (track.now * 1000).toLong(), 1f, SystemClock.elapsedRealtime(),
                )
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(ID, notification(track))
    }

    private fun notification(track: Player.Track?): Notification {
        val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_SERVICE, track?.app?.name)
        val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(track?.title ?: getString(R.string.app_name))
            .setContentText(track?.artist)
            .setSubText(track?.app?.label)
            .setLargeIcon(track?.art)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(track?.isPlaying == true)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (track != null) {
            val playing = track.isPlaying
            val buttons = listOfNotNull(
                action(R.drawable.ic_previous, R.string.previous, PREVIOUS).takeIf { track.has(Feature.PREVIOUS_TRACK) },
                if (playing) action(R.drawable.ic_pause, R.string.pause, PAUSE) else action(R.drawable.ic_play, R.string.play, PLAY),
                action(R.drawable.ic_next, R.string.next, NEXT).takeIf { track.has(Feature.NEXT_TRACK) },
            )
            buttons.forEach(builder::addAction)
            style.setShowActionsInCompactView(*buttons.indices.toList().toIntArray())
        }
        return builder.setStyle(style).build()
    }

    private fun action(icon: Int, label: Int, name: String): Notification.Action {
        val intent = PendingIntent.getService(this, 0, Intent(name, null, this, PlayerService::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), intent).build()
    }

    /** Rounder was swiped away. The pages go with it, so the music does too. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Player.music?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(giveUp)
        Player.unlisten(update)
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "music"
        private const val ID = 1
        private const val PLAY = "play"
        private const val PAUSE = "pause"
        private const val NEXT = "next"
        private const val PREVIOUS = "previous"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, PlayerService::class.java))
            } catch (_: IllegalStateException) {
                // Android refuses while Rounder is in the background. The music plays without the notification.
            }
        }
    }
}
