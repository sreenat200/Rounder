package com.rounder.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.min
import org.mozilla.geckoview.MediaSession.Feature

/** The Now playing screen: large controls for whatever is playing, whichever service it is in. */
@SuppressLint("ViewConstructor")
class PlayerPanel(context: Context, private val onOpenService: (StreamApp) -> Unit) : Sheet(context, R.string.now_playing) {

    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var seek: SeekBar
    private lateinit var elapsed: TextView
    private lateinit var length: TextView
    private lateinit var times: View
    private lateinit var previous: View
    private lateinit var back: View
    private lateinit var play: ImageButton
    private lateinit var forward: View
    private lateinit var next: View
    private lateinit var timer: TextView
    private lateinit var service: TextView
    private var dragging = false

    private val onChange = { show() }
    private val tick = object : Runnable {
        override fun run() {
            showTime()
            postDelayed(this, 500)
        }
    }

    override fun open() {
        if (isOpen || Player.track == null) return
        super.open()
        Player.listen(onChange)
        post(tick)
    }

    override fun close() {
        removeCallbacks(tick)
        Player.unlisten(onChange)
        super.close()
    }

    override fun build() {
        val accent = Player.track?.app?.accent ?: -1
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend(accent, 0.26f), BG, BG),
        )
        body.gravity = Gravity.CENTER_HORIZONTAL

        // Room for everything else on a short screen, and not a poster on a tablet.
        val metrics = resources.displayMetrics
        val side = min(min(metrics.widthPixels - dp(72), metrics.heightPixels - dp(480)), dp(360)).coerceAtLeast(dp(120))
        art = ImageView(context).apply {
            background = rounded(white(0.08f), dp(20f))
            clipToOutline = true
        }
        body.addView(art, LinearLayout.LayoutParams(side, side).apply { topMargin = dp(16) })

        title = line(22f, bold = true)
        artist = line(16f, white(0.72f))
        body.addView(title, wide().apply { topMargin = dp(28) })
        body.addView(artist, wide().apply { topMargin = dp(4) })

        seek = SeekBar(context).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(-1)
            thumbTintList = ColorStateList.valueOf(-1)
            progressBackgroundTintList = ColorStateList.valueOf(white(0.5f))
            contentDescription = context.getString(R.string.position)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) elapsed.text = clock(value / 1000.0 * (Player.track?.duration ?: 0.0))
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    Player.track?.let { it.seekTo(bar.progress / 1000.0 * it.duration) }
                }
            })
        }
        body.addView(seek, wide().apply { topMargin = dp(20) })
        elapsed = text("", 13f, white(0.72f))
        length = text("", 13f, white(0.72f))
        times = LinearLayout(context).apply {
            setPadding(dp(16), 0, dp(16), 0)
            addView(elapsed, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(length)
        }
        body.addView(times, wide())

        previous = button(R.drawable.ic_previous, R.string.previous, 52) { it.previous() }
        back = button(R.drawable.ic_back10, R.string.back_10, 52) { it.seekTo(it.now - 10) }
        play = button(R.drawable.ic_play, R.string.play, 72) { if (it.isPlaying) it.pause() else it.play() }.apply {
            background = RippleDrawable(ColorStateList.valueOf(0x33000000), rounded(-1, dp(36f)), null)
            imageTintList = ColorStateList.valueOf(BG)
        }
        forward = button(R.drawable.ic_forward10, R.string.forward_10, 52) { it.seekTo(it.now + 10) }
        next = button(R.drawable.ic_next, R.string.next, 52) { it.next() }
        body.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            listOf(previous, back, play, forward, next).forEachIndexed { i, it ->
                (it.layoutParams as LinearLayout.LayoutParams).leftMargin = if (i > 0) dp(10) else 0
                addView(it)
            }
        }, wide().apply { topMargin = dp(16) })

        timer = pill { chooseTimer() }
        service = pill { Player.track?.let { onOpenService(it.app) } }
        body.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(timer, WRAP_CONTENT, dp(48))
            addView(service, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { leftMargin = dp(10) })
        }, wide().apply { topMargin = dp(28) })
        show()
    }

    private fun show() {
        val track = Player.track
        if (track == null) {
            close()
            return
        }
        if (track.art != null) art.setImageBitmap(track.art) else art.setImageDrawable(track.app.drawable(context))
        val inset = if (track.art != null) 0 else dp(40)
        art.setPadding(inset, inset, inset, inset)
        title.text = track.title
        artist.text = track.artist
        artist.visibility = if (track.artist.isEmpty()) GONE else VISIBLE
        play.setImageResource(if (track.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = context.getString(if (track.isPlaying) R.string.pause else R.string.play)
        previous.visibility = if (track.has(Feature.PREVIOUS_TRACK)) VISIBLE else GONE
        next.visibility = if (track.has(Feature.NEXT_TRACK)) VISIBLE else GONE
        for (view in listOf(seek, times, back, forward)) view.visibility = if (track.canSeek) VISIBLE else GONE
        service.text = context.getString(R.string.open_service, track.app.label)
        showTime()
    }

    private fun showTime() {
        val track = Player.track ?: return
        if (track.canSeek && !dragging) {
            seek.progress = (track.now / track.duration * 1000).toInt()
            elapsed.text = clock(track.now)
            length.text = clock(track.duration)
        }
        val left = Player.sleepAt - SystemClock.uptimeMillis()
        timer.text = if (Player.sleepAt == 0L) context.getString(R.string.sleep_timer)
        else context.getString(R.string.sleep_in, (left / 60_000 + 1).toInt())
    }

    private fun chooseTimer() {
        val minutes = listOf(0, 15, 30, 45, 60, 90)
        val names = minutes.map { if (it == 0) context.getString(R.string.off) else context.getString(R.string.minutes, it) }
        AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.sleep_timer)
            .setItems(names.toTypedArray()) { _, which -> Player.setSleepTimer(minutes[which]) }
            .show()
    }

    private fun wide() = LinearLayout.LayoutParams(min(resources.displayMetrics.widthPixels - dp(40), dp(420)), WRAP_CONTENT)

    private fun line(size: Float, color: Int = white(0.95f), bold: Boolean = false) = text("", size, color, bold).apply {
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(icon: Int, label: Int, size: Int, onClick: (Player.Track) -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(label)
        scaleType = ImageView.ScaleType.FIT_CENTER
        dp(size * 0.27f).toInt().let { setPadding(it, it, it, it) }
        background = RippleDrawable(ColorStateList.valueOf(white(0.16f)), null, rounded(-1, dp(size / 2f)))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { Player.track?.let(onClick) }
    }

    private fun pill(onClick: () -> Unit) = text("", 15f).apply {
        gravity = Gravity.CENTER
        setPadding(dp(18), 0, dp(18), 0)
        background = RippleDrawable(ColorStateList.valueOf(white(0.16f)), rounded(white(0.1f), dp(24f)), rounded(-1, dp(24f)))
        setOnClickListener { onClick() }
    }

    private fun clock(seconds: Double): String {
        val s = seconds.toInt()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun blend(color: Int, amount: Float): Int {
        fun mix(shift: Int): Int {
            val from = BG shr shift and 0xFF
            return from + (((color shr shift and 0xFF) - from) * amount).toInt() shl shift
        }
        return 0xFF shl 24 or mix(16) or mix(8) or mix(0)
    }
}
