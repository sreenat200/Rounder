package com.rounder.app

import android.app.Activity
import android.app.Application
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
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi", application = Application::class)
class ShellTest {
    private val picked = mutableListOf<StreamApp>()
    private var belowTouched = 0
    private lateinit var root: FrameLayout
    private lateinit var cover: LaunchCover
    private lateinit var switcher: EdgeSwitcher
    private lateinit var panel: ServicesPanel
    private val toggled = mutableListOf<StreamApp>()
    private val edited = mutableListOf<StreamApp>()
    private var websites = 0
    private lateinit var settings: Settings
    private var added = 0
    private var settingsOpened = 0

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        root = FrameLayout(activity).apply { setBackgroundColor(BG) }
        settings = Settings(activity)
        val site = View(activity).apply { setOnTouchListener { _, _ -> belowTouched++; true } }
        cover = LaunchCover(activity) {}
        switcher = EdgeSwitcher(activity, onPick = { picked += it }, onLongPick = { _, _ -> }, onAdd = { added++ }, onSettings = { settingsOpened++ }, onNowPlaying = {})
        switcher.setServices(StreamApp.STARTERS)
        panel = ServicesPanel(activity, settings, chosen = { StreamApp.STARTERS }, onToggle = { toggled += it; true }, onEdit = { edited += it }, onAddWebsite = { websites++ })
        listOf(site, cover, switcher, panel).forEach { root.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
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
    fun whatPeopleTypeBecomesAnAddress() {
        assertEquals("https://example.com", webAddress(" example.com "))
        assertEquals("https://app.plex.tv/desktop/#!/x?a=b", webAddress("https://app.plex.tv/desktop/#!/x?a=b"))
        assertEquals("sites on the internet are always secure", "https://example.com/a", webAddress("http://example.com/a"))
        assertEquals("http://192.168.1.5:8096", webAddress("192.168.1.5:8096"))
        assertEquals("only looks like one at home", "https://192.168.1.5.example", webAddress("http://192.168.1.5.example"))
        assertEquals("https://192.168.1.5:8920", webAddress("https://192.168.1.5:8920"))
        for (wrong in listOf("", "netflix", "two words.com", "javascript:alert(1)", "file:///sdcard/a", "https://a:b@example.com", "192.168.1.300.", "8.8.8.8", "about:config", "intent://x.com#Intent;end")) {
            assertEquals(wrong, null, webAddress(wrong))
        }
    }

    @Test
    fun ownWebsitesAndAddressesAreRemembered() {
        val mine = StreamApp.own("OWN1", "My \"films\", etc", "https://films.example")
        settings.own = listOf(mine)
        settings.services = listOf(StreamApp.ZEE5, mine)
        settings.last = mine
        settings.setAddress(StreamApp.STREMIO, "https://stremio.example/")
        val later = Settings(root.context)
        assertEquals(listOf(StreamApp.ZEE5, mine), later.services)
        assertEquals("My \"films\", etc" to "https://films.example", later.last!!.run { label to url })
        assertEquals("https://stremio.example/", later.address(StreamApp.STREMIO))
        later.setAddress(StreamApp.STREMIO, StreamApp.STREMIO.url)
        assertEquals(StreamApp.STREMIO.url, settings.address(StreamApp.STREMIO))
        later.own = emptyList()
        assertEquals("a removed website is gone everywhere", listOf(StreamApp.ZEE5) to null, later.services to later.last)
    }

    @Test
    fun addingAWebsite() {
        var saved: Pair<String, String>? = null
        val dialog = askForSite(root.context, "Add a website", "", "", null) { url, name -> saved = url to name }
        val save = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
        val address = dialog.findViewById<android.widget.EditText>(R.string.address)
        address.setText("films")
        save.performClick()
        advance(50)
        assertTrue("a mistake can be put right", dialog.isShowing && address.error != null)
        address.setText("www.films.example")
        save.performClick()
        advance(50)
        assertFalse(dialog.isShowing)
        assertEquals("https://www.films.example" to "films.example", saved)
    }

    @Test
    fun ownWebsitesInTheList() {
        val mine = listOf(StreamApp.own("OWN1", "Jellyfin", "http://192.168.1.5:8096"), StreamApp.own("OWN2", "plex.example", "https://plex.example"))
        settings.own = mine
        settings.setAddress(StreamApp.ZEE5, "https://zee.example/")
        switcher.setServices(StreamApp.STARTERS + mine)
        panel.open()
        advance(400)
        shot("websites")
        touch(MotionEvent.ACTION_DOWN, 200f, 180f)
        advance(700)
        touch(MotionEvent.ACTION_UP, 200f, 180f)
        assertEquals(listOf(mine[0]), edited)
        tap(200f, 308f)
        assertEquals(1, websites)
        panel.close()
        switcher.show()
        advance(400)
        shot("websites-sidebar")
        cover.launch(mine[0])
        advance(100)
        shot("websites-cover")
    }

    @Test
    fun siteIconsComeFromTheSite() {
        val manifest = org.json.JSONObject("""{"icons":[{"src":"https://a/48.png","sizes":"48x48"},{"src":"https://a/192.png","sizes":"192x192"},
            {"src":"https://a/m.png","sizes":"512x512","purpose":"maskable"},{"src":"https://a/v.svg","sizes":"512x512","type":"image/svg+xml"},{"src":"data:x","sizes":"256x256"}]}""")
        assertEquals("https://a/192.png", SiteIcon.largestIcon(manifest))
        assertEquals(null, SiteIcon.largestIcon(org.json.JSONObject()))
    }

    @Test
    fun hotstarButtonOpensItsAppOrTheStore() {
        val context = root.context.applicationContext as Application
        openOwnApp(context, StreamApp.HOTSTAR)
        assertEquals("https://play.google.com/store/apps/details?id=in.startv.hotstar", shadowOf(context).nextStartedActivity.dataString)

        val screen = android.content.ComponentName("in.startv.hotstar", "in.startv.hotstar.Main")
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(screen)
            addIntentFilterForActivity(screen, android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory(android.content.Intent.CATEGORY_LAUNCHER) })
        }
        openOwnApp(context, StreamApp.HOTSTAR)
        assertEquals(screen, shadowOf(context).nextStartedActivity.component)

        openOwnApp(context, StreamApp.NETFLIX)
        assertEquals("only services that need it", null, shadowOf(context).nextStartedActivity)
    }

    @Test
    fun libraryClosesOnceSomethingIsChosen() {
        val site = "https://open.spotify.com"
        assertFalse(ServiceSession.leavesLibrary("$site/#rounder-library"))
        assertFalse("folders open in place", ServiceSession.leavesLibrary("$site/folder/1"))
        assertTrue(ServiceSession.leavesLibrary("$site/playlist/1"))
        assertTrue(ServiceSession.leavesLibrary("$site/collection/tracks"))
        assertTrue(ServiceSession.leavesLibrary("$site/#rounder-close"))
        assertFalse("signing in is not choosing", ServiceSession.leavesLibrary("https://accounts.spotify.com/login"))
    }

    @Test
    fun mxPlayerBecomesPrimeVideo() {
        val prefs = root.context.getSharedPreferences("rounder", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("services", "ZEE5,PRIME,MXPLAYER,SPOTIFY").putString("last", "MXPLAYER").commit()
        val settings = Settings(root.context)
        assertEquals(listOf(StreamApp.ZEE5, StreamApp.PRIME, StreamApp.SPOTIFY), settings.services)
        assertEquals(StreamApp.PRIME, settings.last)
        prefs.edit().putString("services", "ZEE5,MXPLAYER").commit()
        assertEquals(listOf(StreamApp.ZEE5, StreamApp.PRIME), settings.services)
    }

    @Test
    fun slowSiteSaysSoAndKeepsTheLaunchScreen() {
        cover.launch(StreamApp.NETFLIX)
        advance(100)
        cover.slow(StreamApp.NETFLIX)
        advance(100)
        assertEquals(View.VISIBLE, cover.visibility)
        shot("slow")
        cover.reveal()
        advance(400)
        cover.slow(StreamApp.NETFLIX)
        assertEquals("a late notice must not cover a site that opened", View.GONE, cover.visibility)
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
        repeat(9) { i -> tap(44f, midY + (i - 4) * 52f) }
        assertEquals(StreamApp.STARTERS, picked)
        assertEquals(1, added)
        assertEquals(1, settingsOpened)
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
    fun aLongListScrollsToTheCurrentService() {
        switcher.setServices(StreamApp.entries)
        switcher.setActive(StreamApp.TIDAL)
        switcher.show()
        advance(400)
        val sidebar = switcher.getChildAt(1)
        assertTrue(sidebar.top >= 0 && sidebar.bottom <= switcher.height)
        assertTrue((sidebar as ViewGroup).getChildAt(1).scrollY > 0)
        shot("many")
    }

    @Test
    fun choosingServices() {
        panel.open()
        advance(400)
        shot("services")
        tap(200f, 363f)
        assertEquals(listOf(StreamApp.ZEE5), toggled)
        assertEquals(0, belowTouched)
        panel.close()
        advance(400)
        assertFalse(panel.isOpen)
    }

    @Test
    fun everyServiceHasASecureAddressAndAnIcon() {
        StreamApp.entries.forEach {
            assertTrue(it.label, it.url.startsWith("https://"))
            root.context.getDrawable(it.logo)!!
        }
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
