package com.rounder.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The switcher and launch screen, drawn and touched for real. Site loading needs a device. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
class ShellTest {
    private val picked = mutableListOf<StreamApp>()
    private var belowTouched = 0
    private lateinit var root: FrameLayout
    private lateinit var cover: LaunchCover
    private lateinit var switcher: EdgeSwitcher

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        root = FrameLayout(activity).apply { setBackgroundColor(BG) }
        val site = View(activity).apply { setOnTouchListener { _, _ -> belowTouched++; true } }
        cover = LaunchCover(activity) {}
        switcher = EdgeSwitcher(activity, onPick = { picked += it }, onLongPick = { _, _ -> })
        listOf(site, cover, switcher).forEach { root.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        activity.setContentView(root)
        advance(50)
    }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun touch(action: Int, xDp: Float, yDp: Float) {
        val event = MotionEvent.obtain(0, 0, action, root.dp(xDp), root.dp(yDp), 0)
        root.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(xDp: Float, yDp: Float) {
        touch(MotionEvent.ACTION_DOWN, xDp, yDp)
        touch(MotionEvent.ACTION_UP, xDp, yDp)
        advance(20)
    }

    private val midY get() = root.height / root.resources.displayMetrics.density / 2

    private fun shot(name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun edgeTapOpensAndItHidesByItself() {
        tap(8f, midY)
        assertTrue(switcher.isOpen)
        advance(3000)
        assertTrue(switcher.isOpen)
        advance(1500)
        assertFalse(switcher.isOpen)
    }

    @Test
    fun edgeSwipeOpens() {
        touch(MotionEvent.ACTION_DOWN, 4f, midY)
        touch(MotionEvent.ACTION_MOVE, 30f, midY)
        assertTrue(switcher.isOpen)
    }

    @Test
    fun touchesElsewhereReachTheSite() {
        tap(200f, midY)
        tap(8f, 60f)
        assertFalse(switcher.isOpen)
        assertEquals(4, belowTouched)
    }

    @Test
    fun tapOutsideOnlyClosesTheSidebar() {
        switcher.show()
        advance(400)
        tap(300f, midY)
        assertFalse(switcher.isOpen)
        assertEquals(0, belowTouched)
    }

    @Test
    fun everyButtonPicksItsApp() {
        switcher.show()
        advance(400)
        StreamApp.entries.indices.forEach { i -> tap(44f, midY + (i - 3) * 52f) }
        assertEquals(StreamApp.entries.toList(), picked)
    }

    @Test
    @Config(qualifiers = "w740dp-h360dp-land-xhdpi")
    fun sidebarFitsAShortLandscapeScreen() {
        switcher.show()
        advance(400)
        val sidebar = switcher.getChildAt(1)
        assertTrue(sidebar.top >= 0 && sidebar.bottom <= switcher.height)
        shot("landscape")
    }

    @Test
    fun screens() {
        switcher.setActive(StreamApp.PRIME)
        cover.launch(StreamApp.PRIME)
        advance(700)
        shot("launch")
        switcher.show()
        advance(400)
        shot("sidebar")
        switcher.hide()
        cover.fail(StreamApp.HOTSTAR)
        advance(400)
        shot("offline")
        cover.launch(StreamApp.SPOTIFY)
        cover.reveal()
        advance(400)
        assertEquals(View.GONE, cover.visibility)
    }
}
