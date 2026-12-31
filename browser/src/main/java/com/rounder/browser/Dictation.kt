package com.rounder.browser

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Keeps the phone silent while the microphone is held. Speech services beep when they start and stop listening,
 * which would be heard again after every pause, and they offer no way to turn that off.
 */
object Hush {
    private val app get() = Browser.app
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val saved get() = app.getSharedPreferences("hush", Context.MODE_PRIVATE)
    private val over = Runnable { end() }

    fun begin() {
        Browser.main.removeCallbacks(over)
        // Someone who keeps the sound off themselves finds it off afterwards too.
        if (saved.getBoolean("on", false) || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return
        saved.edit().putBoolean("on", true).apply()
        turn(AudioManager.ADJUST_MUTE)
    }

    /** The last beep comes a moment after the listening ends. */
    fun endSoon() {
        Browser.main.removeCallbacks(over)
        Browser.main.postDelayed(over, 900)
    }

    /** Also called as the app starts, in case it was closed by force in the middle. */
    fun end() {
        if (!saved.getBoolean("on", false)) return
        turn(AudioManager.ADJUST_UNMUTE)
        saved.edit().putBoolean("on", false).apply()
    }

    private fun turn(way: Int) { runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, way, 0) } }
}

/**
 * Talking instead of typing. The microphone is on only while the finger is down: letting go ends it and
 * searches for what was said, and sliding away drops it. It never starts or goes on by itself.
 */
class Dictation(private val ui: MainActivity, private val isPrivate: Boolean, private val hear: Heard) {
    interface Heard {
        /** [words] so far while listening; null when it is over. */
        fun onListening(words: String?, cancelling: Boolean)
        fun onLoudness(level: Float)
        fun onSaid(words: String)
    }

    private var ears: SpeechRecognizer? = null
    private var holding = false
    private var cancelling = false
    private var pausing = false
    private var words = ""
    private var before = "" // what was said before a pause
    private var request: Intent? = null
    private val start = Runnable { begin() }
    private val tooLong = Runnable { finish() }
    private val again = Runnable { pausing = false; if (holding) request?.let { ears?.startListening(it) } }

    /** Makes [button] the thing to hold. */
    @SuppressLint("ClickableViewAccessibility") // performClick explains what to do
    fun attach(button: View) {
        var x = 0f
        var y = 0f
        button.setOnClickListener { ui.say("Hold the microphone while you speak") }
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = event.rawX
                    y = event.rawY
                    button.parent.requestDisallowInterceptTouchEvent(true)
                    button.postDelayed(start, HOLD)
                }
                MotionEvent.ACTION_MOVE -> if (holding) {
                    val away = abs(event.rawX - x) > ui.dp(96) || abs(event.rawY - y) > ui.dp(72)
                    if (away != cancelling) { cancelling = away; hear.onListening(words, away) }
                }
                MotionEvent.ACTION_UP -> {
                    button.removeCallbacks(start)
                    // A touch this short is someone who doesn't know yet that it has to be held.
                    if (event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) { stop(); button.performClick() }
                    else if (cancelling) stop() else if (holding) letGo()
                }
                MotionEvent.ACTION_CANCEL -> { button.removeCallbacks(start); stop() }
            }
            true
        }
        button.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(start); stop() }
        })
    }

    private fun begin() {
        if (!SpeechRecognizer.isRecognitionAvailable(ui)) return ui.say("This phone has no speech recognition")
        if (ui.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return ui.askAndroid(listOf(Manifest.permission.RECORD_AUDIO)) { ok -> ui.say(if (ok) "Now hold the microphone and speak" else "The microphone isn't allowed. You can change that in Android's settings") }
        }
        stop()
        holding = true
        words = ""
        before = ""
        ui.window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // What is said in a private tab stays on the phone where Android can do that.
        val onPhone = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ui)
        val ears = if (isPrivate && onPhone && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ui) else SpeechRecognizer.createSpeechRecognizer(ui)
        this.ears = ears
        ears.setRecognitionListener(Listener(ears))
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, isPrivate)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 30_000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 30_000L)
        this.request = request
        Hush.begin()
        ears.startListening(request)
        hear.onListening("", false)
    }

    private fun letGo() {
        holding = false
        val ears = ears ?: return
        // Between two breaths nothing is listening, so there is nothing to wait for.
        if (pausing) return finish()
        ears.stopListening()
        // The last words take a moment to arrive.
        Browser.main.postDelayed(tooLong, 4000)
    }

    private fun finish() {
        val said = words.trim()
        stop()
        if (said.isEmpty()) ui.say("Nothing was heard") else hear.onSaid(said)
    }

    fun stop() {
        Browser.main.removeCallbacks(tooLong)
        Browser.main.removeCallbacks(again)
        pausing = false
        holding = false
        cancelling = false
        val ears = ears ?: return
        this.ears = null
        ears.cancel()
        ears.destroy()
        Hush.endSoon()
        hear.onListening(null, false)
    }

    private inner class Listener(private val mine: SpeechRecognizer) : RecognitionListener {
        private fun take(results: Bundle?) {
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { words = "$before $it".trim() }
        }

        override fun onPartialResults(results: Bundle?) {
            if (ears !== mine) return
            take(results)
            hear.onListening(words, cancelling)
        }

        override fun onResults(results: Bundle?) {
            if (ears !== mine) return
            take(results)
            ended()
        }

        override fun onError(error: Int) {
            if (ears !== mine) return
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && holding) return ended()
            if (words.isNotEmpty() || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) return ended()
            stop()
            ui.say(if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) "Speech recognition needs a connection" else "The microphone couldn't be used")
        }

        private fun ended() {
            // A pause for breath ends a sentence for Android, but only the finger ends it here.
            if (!holding) return finish()
            before = words
            hear.onListening(words, cancelling)
            pausing = true
            Browser.main.removeCallbacks(again)
            Browser.main.postDelayed(again, 120)
        }

        override fun onRmsChanged(rms: Float) { if (ears === mine) hear.onLoudness((rms / 10f).coerceIn(0f, 1f)) }
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(type: Int, params: Bundle?) = Unit
    }

    private companion object {
        /** Long enough to tell a hold from a touch, short enough not to lose the first word. */
        const val HOLD = 160L
    }
}
