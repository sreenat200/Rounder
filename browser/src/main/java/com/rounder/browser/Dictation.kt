package com.rounder.browser

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.annotation.RequiresApi
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Keeps the phone silent while the microphone is held: music would be heard along with the voice. A speech service that
 * opens the microphone itself also beeps as it starts and stops, as a notification, and offers no way to turn that off.
 */
object Hush {
    private val app get() = Browser.app
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val saved get() = app.getSharedPreferences("hush", Context.MODE_PRIVATE)
    private val over = Runnable { end() }

    /** [beeps] also silences notifications. On many phones that is the ringing too, so it is only done where it has to be. */
    fun begin(beeps: Boolean) {
        Browser.main.removeCallbacks(over)
        mute(AudioManager.STREAM_MUSIC)
        if (beeps && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) mute(AudioManager.STREAM_NOTIFICATION)
    }

    private fun mute(stream: Int) {
        // Someone who keeps the sound off themselves finds it off afterwards too.
        if (saved.getBoolean("$stream", false) || audio.isStreamMute(stream)) return
        saved.edit().putBoolean("$stream", true).apply()
        turn(stream, AudioManager.ADJUST_MUTE)
    }

    /** The last beep comes a moment after the listening ends. */
    fun endSoon() {
        Browser.main.removeCallbacks(over)
        Browser.main.postDelayed(over, 900)
    }

    /** Also called as the app starts, in case it was closed by force in the middle. */
    fun end() {
        for (stream in listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION)) if (saved.getBoolean("$stream", false)) {
            turn(stream, AudioManager.ADJUST_UNMUTE)
            saved.edit().remove("$stream").apply()
        }
    }

    private fun turn(stream: Int, way: Int) { runCatching { audio.adjustStreamVolume(stream, way, 0) } }
}

/**
 * Records what is said and passes it on to the phone's speech service. A service that opens the microphone itself beeps
 * as it does so, and again after every pause; one that is given the sound has nothing to beep about.
 */
@RequiresApi(33)
private class Voice(private val loudness: (Float) -> Unit) {
    private val pipe = ParcelFileDescriptor.createPipe()
    @Volatile private var on = true
    @Volatile private var dropped = false
    /** How often something loud enough to be speech was heard. */
    @Volatile var loud = 0
        private set

    @SuppressLint("MissingPermission") // asked for before this
    private val record = AudioRecord.Builder()
        .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(RATE * 2) // a second, so nothing is lost while the service wakes up
        .build()

    fun start(request: Intent) {
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        thread(isDaemon = true, name = "voice") {
            val part = ByteArray(RATE / 25 * 2) // 40 ms
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                    val copy = if (Log.isLoggable("RounderVoice", Log.DEBUG)) java.io.File(Browser.app.filesDir, "voice.pcm").outputStream() else null
                    // A finger goes up with the last word, not after it, so a little more is taken.
                    var more = 6
                    while (on || !dropped && more-- > 0) {
                        val size = record.read(part, 0, part.size)
                        if (size <= 0) break
                        level(part, size).let { if (it > 0.4f) loud++; loudness(it) }
                        out.write(part, 0, size)
                        copy?.write(part, 0, size)
                    }
                    copy?.close()
                    runCatching { record.stop() }
                    // Services settle on the last word when it is quiet after it.
                    part.fill(0)
                    var quiet = 20
                    while (!dropped && quiet-- > 0) out.write(part)
                }
            }
            record.release()
        }
        request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
        // It goes on for as long as there is sound, however long someone pauses.
        if (!Log.isLoggable("RounderWhole", Log.DEBUG)) request.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
    }

    /** The microphone goes off after a quarter of a second. The service hears the end of what it was given. */
    fun end() {
        on = false
    }

    fun close() {
        dropped = true
        end()
        runCatching { record.stop() }
        runCatching { pipe[0].close() }
    }

    /** From silence, 0, to a clear voice, 1. */
    private fun level(part: ByteArray, size: Int): Float {
        var sum = 0.0
        for (i in 0 until size / 2) { val one = (part[2 * i + 1].toInt() shl 8) or (part[2 * i].toInt() and 0xFF); sum += one.toDouble() * one }
        return ((20 * log10(sqrt(sum / (size / 2).coerceAtLeast(1)) / 32768 + 1e-6) + 52) / 34).toFloat().coerceIn(0f, 1f)
    }

    private companion object { const val RATE = 16_000 }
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
    private var voice: Voice? = null
    private val start = Runnable { begin() }
    private val tooLong = Runnable { finish() }
    private val again = Runnable { pausing = false; if (holding) listen() }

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
        buzz()
        // What is said in a private tab stays on the phone where Android can do that.
        val onPhone = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ui)
        val ears = if (isPrivate && onPhone && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ui) else SpeechRecognizer.createSpeechRecognizer(ui)
        this.ears = ears
        ears.setRecognitionListener(Listener(ears))
        listen()
        hear.onListening("", false)
    }

    /** A short shake, also where the phone doesn't shake for touches: here it says that the microphone is on. */
    private fun buzz() {
        val shaker = ui.getSystemService(Vibrator::class.java) ?: return
        val shake = VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)
        runCatching { if (Build.VERSION.SDK_INT >= 33) shaker.vibrate(shake, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ACCESSIBILITY)) else shaker.vibrate(shake) }
    }

    private fun listen() {
        val ears = ears ?: return
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, isPrivate)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 30_000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 30_000L)
        dropVoice()
        if (Build.VERSION.SDK_INT >= 33 && !needsOwnMicrophone && !Log.isLoggable("RounderBeeps", Log.DEBUG)) voice = runCatching {
            Voice { level -> Browser.main.post { if (this.ears === ears && voice != null) hear.onLoudness(level) } }.also { it.start(request) }
        }.getOrNull()
        Hush.begin(beeps = voice == null)
        ears.startListening(request)
    }

    private fun dropVoice() {
        if (Build.VERSION.SDK_INT >= 33) voice?.close()
        voice = null
    }

    private fun letGo() {
        holding = false
        val ears = ears ?: return
        // Between two breaths nothing is listening, so there is nothing to wait for.
        if (pausing) return finish()
        // The end of the sound says that it is over. Told to stop as well, a service leaves out what it hadn't got to yet.
        if (Build.VERSION.SDK_INT >= 33 && voice != null) voice?.end() else ears.stopListening()
        // The last words take a moment to arrive.
        Browser.main.postDelayed(tooLong, 4000)
    }

    private fun finish() {
        val said = words.trim()
        // Someone spoke, and the service heard nothing: it may be one that doesn't take what it is given.
        if (Build.VERSION.SDK_INT >= 33 && said.isEmpty() && (voice?.loud ?: 0) > 12) needsOwnMicrophone = true
        stop()
        if (said.isEmpty()) ui.say("Nothing was heard") else hear.onSaid(said)
    }

    fun stop() {
        Browser.main.removeCallbacks(tooLong)
        Browser.main.removeCallbacks(again)
        pausing = false
        holding = false
        cancelling = false
        dropVoice()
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

        /** A part of what is said is settled, and more may follow. */
        override fun onSegmentResults(results: Bundle) {
            if (ears !== mine) return
            take(results)
            before = words
            hear.onListening(words, cancelling)
            if (!holding) { Browser.main.removeCallbacks(tooLong); Browser.main.postDelayed(tooLong, 700) }
        }

        override fun onEndOfSegmentedSession() { if (ears === mine) ended() }

        override fun onError(error: Int) {
            if (ears !== mine) return
            if (voice != null && words.isEmpty() && error in NOT_TAKEN) {
                needsOwnMicrophone = true
                if (holding) return ended()
            }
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

        override fun onRmsChanged(rms: Float) { if (ears === mine && voice == null) hear.onLoudness((rms / 10f).coerceIn(0f, 1f)) }
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(type: Int, params: Bundle?) = Unit
    }

    companion object {
        /** Whether the speech service wants to use the microphone itself, beep and all. Tried again when the app restarts. */
        var needsOwnMicrophone = false
        private val NOT_TAKEN = setOf(SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)

        /** Long enough to tell a hold from a touch, short enough not to lose the first word. */
        private const val HOLD = 160L
    }
}
