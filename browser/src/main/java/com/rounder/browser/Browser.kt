package com.rounder.browser

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

class BrowserApp : Application(), CameraXConfig.Provider {
    override fun onCreate() {
        super.onCreate()
        // The engine runs its own processes, which need none of this.
        if (getProcessName(this) == packageName) Browser.start(this)
    }

    /** The scanner needs one camera only. Waiting for the others as well takes seconds on some phones. */
    override fun getCameraXConfig(): CameraXConfig = CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig()).apply {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)) setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA)
    }.build()

    private fun getProcessName(context: Context): String {
        if (android.os.Build.VERSION.SDK_INT >= 28) return Application.getProcessName()
        val id = android.os.Process.myPid()
        return context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().firstOrNull { it.pid == id }?.processName ?: packageName
    }
}

/** A person's own space: separate cookies, tabs, bookmarks, history and passwords. */
class Profile(val id: String, val name: String) {
    val isGuest get() = id == GUEST
    /** The first profile uses the engine's ordinary storage. */
    val context get() = if (id.isEmpty() || isGuest) null else "profile-$id"

    companion object {
        const val GUEST = "guest"
    }
}

/** The running browser, which outlives any one screen. */
@SuppressLint("StaticFieldLeak") // the application context; the screen takes itself out when it closes
object Browser {
    lateinit var app: Context
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var profile: Profile
        private set
    lateinit var store: Store
        private set
    lateinit var tabs: Tabs
        private set
    var vault: Vault? = null
        private set

    var ui: MainActivity? = null
    /** Where the passwords' own key comes from. Tests have no phone to ask. */
    internal var key: () -> javax.crypto.SecretKey = ::phoneKey
    val main = Handler(Looper.getMainLooper())

    val profiles: List<Profile>
        get() {
            val saved = JSONArray(prefs.profiles)
            val all = (0 until saved.length()).map { saved.getJSONObject(it) }.map { Profile(it.getString("id"), it.getString("name")) }
            return if (all.any { it.id.isEmpty() }) all else listOf(Profile("", "Personal")) + all
        }

    fun start(context: Context) {
        app = context.applicationContext
        prefs = Prefs(app)
        Look.choose(app, prefs)
        open(profiles.firstOrNull { it.id == prefs.profile } ?: profiles.first())
        store.downloadsInterrupted()
        Hush.end()
        leaving()
    }

    private fun folder(profile: Profile) = File(app.filesDir, "profile-" + profile.id.ifEmpty { "main" })

    /** The current profile's folder; guests write nothing. */
    val folder get() = folder(profile).apply { mkdirs() }

    private fun open(next: Profile) {
        profile = next
        store = Store(app, if (next.isGuest) null else "store-" + next.id.ifEmpty { "main" })
        val store = store
        vault = if (next.isGuest) null else Vault(File(folder, "vault"), { kind, key -> store.noteRemoved(kind, key) }) { this.key() }
        tabs = Tabs(if (next.isGuest) null else File(folder, "tabs"), next)
    }

    fun switchTo(next: Profile) {
        if (next.id == profile.id) return
        if (!profile.isGuest) tabs.save()
        tabs.sleepAll()
        store.close()
        // Leaving guest mode forgets everything done in it; the next start opens the usual profile.
        if (!next.isGuest) prefs.profile = next.id
        open(next)
        ui?.recreate()
    }

    fun addProfile(name: String): Profile {
        val new = Profile(newId().take(8), name)
        saveProfiles(profiles + new)
        return new
    }

    fun renameProfile(profile: Profile, name: String) {
        saveProfiles(profiles.map { if (it.id == profile.id) Profile(it.id, name) else it })
        if (profile.id == this.profile.id) this.profile = Profile(profile.id, name)
    }

    fun removeProfile(gone: Profile) {
        check(gone.id.isNotEmpty() && gone.id != profile.id)
        saveProfiles(profiles.filterNot { it.id == gone.id })
        folder(gone).deleteRecursively()
        app.deleteDatabase("store-" + gone.id)
        gone.context?.let { context -> Engine.start(app).storageController.clearDataForSessionContext(context) }
    }

    private fun saveProfiles(all: List<Profile>) {
        prefs.profiles = JSONArray(all.map { JSONObject().put("id", it.id).put("name", it.name) }).toString()
    }

    /** Someone chose to have nothing kept: runs when the app is closed, and again at the next start in case Android ended it first. */
    fun leaving() {
        if (!prefs.clearOnExit) return
        store.clearHistory()
        if (Engine.runtime != null) Engine.clear(Engine.LEAVING)
    }
}
