package com.rounder.app

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.os.Looper
import android.view.View
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Music controls, driven by a stand-in for a page that plays something. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi", application = Application::class)
class PlayerTest {

    /** Does what a page does: carries the command out, then reports it. */
    private class Page(val app: StreamApp) {
        val session = GeckoSession()
        val done = mutableListOf<String>()
        val delegate = Player.delegateFor(this, app) {}
        val media: MediaSession = object : MediaSession(session) {
            override fun play() { done += "play"; report { onPlay(session, it) } }
            override fun pause() { done += "pause"; report { onPause(session, it) } }
            override fun nextTrack() { done += "next" }
            override fun previousTrack() { done += "previous" }
            override fun seekTo(time: Double, fast: Boolean) { done += "seek ${time.toInt()}" }
        }

        private fun report(what: MediaSession.Delegate.(MediaSession) -> Unit) = delegate.what(media)

        fun start(title: String = "Song", artist: String = "Singer", length: Double = 200.0) {
            delegate.onActivated(session, media)
            delegate.onMetadata(session, media, object : MediaSession.Metadata(title, artist, "Album", null) {})
            delegate.onFeatures(session, media, MediaSession.Feature.NEXT_TRACK or MediaSession.Feature.PREVIOUS_TRACK)
            delegate.onPositionState(session, media, object : MediaSession.PositionState(length, 0.0, 1.0) {})
            delegate.onPlay(session, media)
        }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val music = Page(StreamApp.SPOTIFY)

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before
    fun setUp() = Player.init(app)

    @After
    fun tearDown() {
        Player.track?.let { Player.forget(it.owner) }
    }

    private fun focus(change: Int) = Player.onFocus.onAudioFocusChange(change)

    @Test
    fun aCallPausesTheMusicAndItCarriesOnAfterwards() {
        music.start()
        assertTrue(Player.isPlaying)
        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(Player.isPlaying)
        focus(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(Player.isPlaying)
        assertEquals(listOf("pause", "play"), music.done)
    }

    @Test
    fun anotherAppsMusicStopsOursForGood() {
        music.start()
        focus(AudioManager.AUDIOFOCUS_LOSS)
        focus(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(Player.isPlaying)
    }

    @Test
    fun unpluggingHeadphonesPauses() {
        music.start()
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        advance(10)
        assertFalse(Player.isPlaying)
    }

    @Test
    fun theSleepTimerPauses() {
        music.start()
        Player.setSleepTimer(15)
        advance(14 * 60_000)
        assertTrue(Player.isPlaying)
        advance(61_000)
        assertFalse(Player.isPlaying)
        assertEquals(0, Player.sleepAt)
    }

    @Test
    fun startingAVideoStopsTheMusic() {
        music.start()
        Page(StreamApp.YOUTUBE).start("Video")
        assertEquals(listOf("pause"), music.done)
        assertEquals("Video", Player.track?.title)
        assertNull("video has no music notification", Player.music)
    }

    @Test
    fun theServiceShowsAndObeysItsControls() {
        music.start()
        assertEquals(PlayerService::class.java.name, shadowOf(app).nextStartedService.component?.className)
        val service = Robolectric.buildService(PlayerService::class.java, Intent()).create().startCommand(0, 1)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Song", shown.extras.getString("android.title"))
        assertEquals(listOf("Previous", "Pause", "Next"), shown.actions.map { it.title })
        service.get().onStartCommand(Intent("next"), 0, 2)
        service.get().onStartCommand(Intent("pause"), 0, 3)
        assertEquals(listOf("next", "pause"), music.done)
        Player.forget(music)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test
    fun screens() {
        val activity = Robolectric.buildActivity(Activity::class.java).also { it.get().setTheme(R.style.Theme_Rounder) }.setup().get()
        music.start("Malare Ninne", "Vijay Yesudas", 314.0)
        Player.track!!.art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E7D6B.toInt()) }
        Player.track!!.seekTo(97.0)
        val player = PlayerPanel(activity) {}
        activity.setContentView(player)
        player.open()
        advance(600)
        shot(player, "player")
        player.close()
        advance(400)
        assertFalse(player.isOpen)

        val settings = SettingsPanel(activity, Settings(activity), object : SettingsPanel.Actions {
            override fun chooseServices() = Unit
            override fun setLock(on: Boolean) = on
            override fun openLimitChanged() = Unit
            override fun freeMemory() = Unit
            override fun idleServices() = 2
            override fun fastScreenChanged() = Unit
            override fun edgeLineChanged() = Unit
            override fun textSizeChanged() = Unit
            override fun clearCache() = Unit
            override fun signOutEverywhere() = Unit
            override fun openEqualizer() = Unit
        })
        activity.setContentView(settings)
        settings.open()
        advance(600)
        shot(settings, "settings")
        ((settings.getChildAt(0) as android.view.ViewGroup).getChildAt(1) as android.widget.ScrollView).scrollTo(0, 9999)
        shot(settings, "settings-end")
    }

    private fun shot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
