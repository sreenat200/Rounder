package com.rounder.browser

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.MediaSession.Feature

/** Keeps a page's sound going with the screen off, with its buttons on the lock screen and headphones. */
class SoundService : Service() {
    private lateinit var session: MediaSession
    private val giveUp = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        session = MediaSession(this, "Browser").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = act(PLAY)
                override fun onPause() = act(PAUSE)
                override fun onStop() = act(PAUSE)
                override fun onSkipToNext() = act(NEXT)
                override fun onSkipToPrevious() = act(PREVIOUS)
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires this straight after a foreground start, whatever happens next.
        ServiceCompat.startForeground(this, ID, notification(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        intent?.action?.let(::act)
        refresh()
        return START_NOT_STICKY
    }

    private fun act(what: String) {
        val media = tab?.media ?: return
        when (what) {
            PLAY -> media.play()
            PAUSE -> media.pause()
            NEXT -> media.nextTrack()
            PREVIOUS -> media.previousTrack()
        }
    }

    private fun refresh() {
        val tab = tab?.takeIf { it.media != null } ?: return stopSelf()
        Browser.main.removeCallbacks(giveUp)
        if (!tab.isPlaying) Browser.main.postDelayed(giveUp, 10 * 60_000L)
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title(tab)).putString(MediaMetadata.METADATA_KEY_ARTIST, about(tab)).build())
        var can = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (tab.can(Feature.NEXT_TRACK)) can = can or PlaybackState.ACTION_SKIP_TO_NEXT
        if (tab.can(Feature.PREVIOUS_TRACK)) can = can or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        session.setPlaybackState(
            PlaybackState.Builder().setActions(can)
                .setState(if (tab.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
        )
        getSystemService(NotificationManager::class.java).notify(ID, notification())
    }

    // The lock screen is for everyone to see, so it doesn't tell what a private tab plays.
    private fun title(tab: Tab) = if (tab.isPrivate) "Private tab" else tab.mediaTitle.ifEmpty { tab.name }
    private fun about(tab: Tab) = if (tab.isPrivate) "" else tab.mediaArtist.ifEmpty { siteOf(tab.url) }

    private fun Tab.can(feature: Long) = mediaFeatures and feature != 0L

    private fun notification(): Notification {
        val tab = tab
        val buttons = listOfNotNull(
            button(R.drawable.ic_previous, "Previous", PREVIOUS).takeIf { tab?.can(Feature.PREVIOUS_TRACK) == true },
            if (tab?.isPlaying == true) button(R.drawable.ic_pause, "Pause", PAUSE) else button(R.drawable.ic_play, "Play", PLAY),
            button(R.drawable.ic_next, "Next", NEXT).takeIf { tab?.can(Feature.NEXT_TRACK) == true },
        )
        return Notification.Builder(this, Channel.SOUND.make(this)).setSmallIcon(R.drawable.ic_volume)
            .setContentTitle(tab?.let(::title) ?: getString(R.string.app_name)).setContentText(tab?.let(::about))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(tab?.isPlaying == true).setContentIntent(openApp(this, "sound"))
            .apply { buttons.forEach(::addAction) }
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(*buttons.indices.toList().toIntArray()))
            .build()
    }

    private fun button(icon: Int, name: String, what: String) = Notification.Action.Builder(
        Icon.createWithResource(this, icon), name,
        PendingIntent.getService(this, 0, Intent(what, null, this, SoundService::class.java), PendingIntent.FLAG_IMMUTABLE),
    ).build()

    /** The app was swiped away, and its pages with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        tab?.media?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        running = null
        Browser.main.removeCallbacks(giveUp)
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val ID = 5
        private const val PLAY = "play"
        private const val PAUSE = "pause"
        private const val NEXT = "next"
        private const val PREVIOUS = "previous"

        private var running: SoundService? = null
        /** The tab that played last. */
        private var tab: Tab? = null

        fun changed(changed: Tab) {
            if (changed.isPlaying) tab = changed
            if (changed !== tab) return
            val service = running
            if (service != null) service.refresh()
            // Android refuses while the app is in the background. The sound plays on without the buttons.
            else if (changed.isPlaying) runCatching { ContextCompat.startForegroundService(Browser.app, Intent(Browser.app, SoundService::class.java)) }
        }

        /** Someone tapped the notification: shows the page that is playing. */
        fun show() {
            tab?.takeIf { it in Browser.tabs.all }?.let(Browser.tabs::select)
        }
    }
}
