package com.rounder.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/**
 * Follows whatever is playing in any service, and controls it from outside the page: the
 * Now playing screen, the notification, headphone buttons and other apps' sound all go through here.
 */
@SuppressLint("StaticFieldLeak") // holds the application context only
object Player {

    /** @param owner the running site this belongs to */
    class Track(val owner: Any, val app: StreamApp, private val media: MediaSession) {
        var title = ""
        var artist = ""
        var album = ""
        var art: Bitmap? = null
        var isPlaying = false
        var features = 0L

        /** Seconds, or 0 when the length isn't known, as with radio. */
        var duration = 0.0
        private var position = 0.0
        private var rate = 1.0
        private var measuredAt = 0L

        val canSeek get() = duration > 0
        val now: Double
            get() {
                val moved = if (isPlaying) (SystemClock.elapsedRealtime() - measuredAt) / 1000.0 * rate else 0.0
                return (position + moved).coerceIn(0.0, if (canSeek) duration else Double.MAX_VALUE)
            }

        fun has(feature: Long) = features and feature != 0L

        fun measured(at: Double, length: Double, speed: Double) {
            position = at
            duration = if (length.isFinite()) length.coerceAtLeast(0.0) else 0.0
            rate = if (speed > 0) speed else 1.0
            measuredAt = SystemClock.elapsedRealtime()
        }

        fun play() = media.play()
        fun pause() = media.pause()
        fun next() = media.nextTrack()
        fun previous() = media.previousTrack()

        fun seekTo(seconds: Double) {
            val target = seconds.coerceIn(0.0, duration)
            measured(target, duration, rate)
            media.seekTo(target, false)
            changed()
        }

        fun isFor(other: MediaSession) = media === other
    }

    var track: Track? = null
        private set
    val isPlaying get() = track?.isPlaying == true

    /** Music gets the notification and carries on in the background. Video doesn't. */
    val music: Track? get() = track?.takeIf { it.app.keepsPlaying }

    /** When the sleep timer stops the music, on the uptime clock, or 0 when it is off. */
    var sleepAt = 0L
        private set

    private lateinit var context: Context
    private val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private var pausedForOthers = false
    private var holdingFocus = false

    fun init(app: Context) {
        if (::context.isInitialized) return
        context = app
    }

    fun listen(listener: () -> Unit) { listeners += listener }
    fun unlisten(listener: () -> Unit) { listeners -= listener }
    private fun changed() = listeners.toList().forEach { it() }

    /** What a page reports about its media, for GeckoView. */
    fun delegateFor(owner: Any, app: StreamApp, onMedia: (MediaSession?) -> Unit) = object : MediaSession.Delegate {
        private var mine: Track? = null

        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            onMedia(mediaSession)
            mine = Track(owner, app, mediaSession).apply { title = app.label }
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            onMedia(null)
            mine?.let(::remove)
            mine = null
        }

        override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) = update(mediaSession) {
            title = meta.title?.ifBlank { null } ?: app.label
            artist = meta.artist.orEmpty()
            album = meta.album.orEmpty()
            val artwork = meta.artwork
            if (artwork == null) art = null
            else artwork.getBitmap(ART_SIZE).accept({ art = it; if (this === track) changed() }, { art = null })
        }

        override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) = update(mediaSession) {
            this.features = features
        }

        override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) = update(mediaSession) {
            measured(state.position, state.duration, state.playbackRate)
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            val it = mine ?: return
            if (it !== track) {
                track?.takeIf { old -> old.isPlaying }?.pause() // one thing at a time
                track = it
            }
            it.measured(it.now, it.duration, 1.0)
            it.isPlaying = true
            pausedForOthers = false
            takeFocus()
            changed()
            if (it.app.keepsPlaying) PlayerService.start(context)
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) = stopped(mediaSession)
        override fun onStop(session: GeckoSession, mediaSession: MediaSession) = stopped(mediaSession)

        private fun stopped(mediaSession: MediaSession) = update(mediaSession) {
            measured(now, duration, 1.0)
            isPlaying = false
            if (this === track && !pausedForOthers) dropFocus()
        }

        private fun update(mediaSession: MediaSession, change: Track.() -> Unit) {
            val it = mine?.takeIf { track -> track.isFor(mediaSession) } ?: return
            it.change()
            if (it === track) changed()
        }
    }

    private fun remove(gone: Track) {
        if (track !== gone) return
        track = null
        dropFocus()
        setSleepTimer(0)
        changed()
    }

    /** The service was closed, so its page will not report anything more. */
    fun forget(owner: Any) {
        track?.takeIf { it.owner === owner }?.let(::remove)
    }

    // Sleep timer

    private val fallAsleep = Runnable {
        sleepAt = 0
        track?.pause()
        changed()
    }

    fun setSleepTimer(minutes: Int) {
        main.removeCallbacks(fallAsleep)
        sleepAt = if (minutes == 0) 0 else SystemClock.uptimeMillis() + minutes * 60_000L
        if (minutes > 0) main.postAtTime(fallAsleep, sleepAt)
        changed()
    }

    // Sharing the speaker with other apps

    @VisibleForTesting
    val onFocus = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (pausedForOthers) {
                pausedForOthers = false
                track?.play()
            }
            // A call or a voice message: carry on afterwards.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (isPlaying) {
                pausedForOthers = true
                track?.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedForOthers = false
                track?.pause()
            }
        }
    }

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setOnAudioFocusChangeListener(onFocus, main)
            .build()
    }

    /** Headphones came out: don't carry on through the speaker. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            track?.pause()
        }
    }

    private fun takeFocus() {
        if (holdingFocus) return
        holdingFocus = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (holdingFocus) {
            ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private fun dropFocus() {
        if (!holdingFocus) return
        holdingFocus = false
        pausedForOthers = false
        audio.abandonAudioFocusRequest(focusRequest)
        context.unregisterReceiver(unplugged)
    }

    private const val ART_SIZE = 640
}
