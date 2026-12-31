package com.rounder.browser

import android.Manifest
import android.content.ComponentName
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer

/** The microphone listens only while it is held. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
class DictationTest {
    private lateinit var ui: MainActivity
    private lateinit var mic: View
    private var down = 0L

    @Before fun open() {
        Browser.start(RuntimeEnvironment.getApplication())
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.reset()
        val service = ComponentName("speech", "speech.Service")
        shadowOf(RuntimeEnvironment.getApplication().packageManager).run { addServiceIfNotPresent(service); addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE)) }
        ui = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        pass(700)
        mic = all().first { it.contentDescription == "Hold to talk" }
    }

    private fun all(view: View = ui.window.decorView): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
    private fun shows(words: String) = all().any { it is TextView && it.text.toString() == words }
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun touch(action: Int, y: Float = 20f) {
        if (action == MotionEvent.ACTION_DOWN) down = SystemClock.uptimeMillis()
        mic.dispatchTouchEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 20f, y, 0))
    }
    private val ears get() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
    private fun words(said: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(said)) }

    @Test fun `a tap doesn't listen`() {
        touch(MotionEvent.ACTION_DOWN); pass(60); touch(MotionEvent.ACTION_UP); pass(1000)
        assertNull(ears)
        assertTrue(shows("Hold the microphone while you speak"))
    }

    @Test fun `letting go searches for what was said`() {
        touch(MotionEvent.ACTION_DOWN); pass(500)
        assertNotNull(ears)
        assertTrue(shows("Listening…"))
        shadowOf(ears).triggerOnPartialResults(words("weather in"))
        assertTrue(shows("weather in"))
        assertEquals("words that stand out on the field", HomeStyle.of(Browser.prefs, false).field!!.ink, all().filterIsInstance<TextView>().first { it.text.toString() == "weather in" }.currentTextColor)
        touch(MotionEvent.ACTION_UP)
        assertEquals("", Browser.tabs.current!!.url)
        shadowOf(ears).triggerOnResults(words("weather in Mysuru")); pass(100)
        assertTrue(Browser.tabs.current!!.url, "weather+in+Mysuru" in Browser.tabs.current!!.url)
    }

    @Test fun `a pause doesn't end it while it is held`() {
        touch(MotionEvent.ACTION_DOWN); pass(500)
        shadowOf(ears).triggerOnResults(words("trains to")); pass(500)
        assertEquals("", Browser.tabs.current!!.url)
        shadowOf(ears).triggerOnPartialResults(words("Hampi"))
        assertTrue(shows("trains to Hampi"))
        touch(MotionEvent.ACTION_UP); pass(4100)
        assertTrue("trains+to+Hampi" in Browser.tabs.current!!.url)
    }

    @Test fun `sliding away drops it`() {
        touch(MotionEvent.ACTION_DOWN); pass(500)
        shadowOf(ears).triggerOnPartialResults(words("never mind"))
        touch(MotionEvent.ACTION_MOVE, -900f)
        assertTrue(shows("Let go to cancel"))
        touch(MotionEvent.ACTION_UP, -900f); pass(5000)
        assertEquals("", Browser.tabs.current!!.url)
        assertFalse(shows("never mind"))
        assertTrue(shows("Search or enter address"))
    }

    @Test fun `no beeps while it is held, and the sound is back afterwards`() {
        val audio = ui.getSystemService(android.media.AudioManager::class.java)
        fun silent() = audio.isStreamMute(android.media.AudioManager.STREAM_MUSIC)
        assertFalse(silent())
        touch(MotionEvent.ACTION_DOWN); pass(500)
        assertTrue(silent())
        shadowOf(ears).triggerOnResults(words("trains to")); pass(500) // a pause
        assertTrue(silent())
        touch(MotionEvent.ACTION_UP)
        shadowOf(ears).triggerOnResults(words("Hampi")); pass(300)
        assertTrue("the last beep is still to come", silent())
        pass(900)
        assertFalse(silent())
    }

    @Test fun `saying nothing goes nowhere`() {
        touch(MotionEvent.ACTION_DOWN); pass(500); touch(MotionEvent.ACTION_UP)
        shadowOf(ears).triggerOnError(SpeechRecognizer.ERROR_NO_MATCH); pass(100)
        assertEquals("", Browser.tabs.current!!.url)
        assertTrue(shows("Nothing was heard"))
    }

    @Test fun `it can be held while typing too`() {
        ui.editAddress(); pass(300)
        mic = all().last { it.contentDescription == "Hold to talk" }
        touch(MotionEvent.ACTION_DOWN); pass(500)
        assertNotNull(ears)
        touch(MotionEvent.ACTION_UP)
        shadowOf(ears).triggerOnResults(words("filter coffee")); pass(400)
        assertTrue(Browser.tabs.current!!.url, "filter+coffee" in Browser.tabs.current!!.url)
        assertEquals(1, all().count { it.contentDescription == "Hold to talk" })
    }
}
