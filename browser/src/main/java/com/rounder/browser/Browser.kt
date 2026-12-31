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
        // If the app was ended just after the setting changed, the other copy is still there.
        for (one in profiles) if (prefs.encrypt) { if (lockedStore(one).exists() && app.getDatabasePath(plainStore(one)).exists()) app.deleteDatabase(plainStore(one)) } else lockedStore(one).delete()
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
        store = storeOf(next)
        vault = if (next.isGuest) null else Vault(File(folder, "vault"), { kind, key -> store.noteRemoved(kind, key) }) { this.key() }
        tabs = Tabs(if (next.isGuest) null else File(folder, "tabs"), next)
    }

    private fun plainStore(profile: Profile) = "store-" + profile.id.ifEmpty { "main" }
    private fun lockedStore(profile: Profile) = File(folder(profile).apply { mkdirs() }, "store")

    private fun storeOf(profile: Profile) = when {
        profile.isGuest -> Store(app, null)
        prefs.encrypt -> Store(app, null, lockedStore(profile))
        else -> Store(app, plainStore(profile))
    }

    /**
     * Locks what is remembered in every profile, or opens it again. The new copy is written and read back first, then
     * the setting changes, and only then the old copy goes. False if something went wrong; then all is as it was.
     */
    fun encrypt(on: Boolean): Boolean {
        if (prefs.encrypt == on) return true
        val people = profiles
        store.flush()
        val moved = runCatching {
            for (one in people) {
                val old = if (one.id == profile.id && !profile.isGuest) store else storeOf(one)
                val all = old.everything()
                if (old !== store) old.close()
                if (on) {
                    Safe.write(lockedStore(one), all, locked = true)
                    check(Safe.read(lockedStore(one)).contentEquals(all))
                } else {
                    app.deleteDatabase(plainStore(one))
                    Store(app, plainStore(one)).run { fill(all); check(everything().contentEquals(all)); close() }
                }
            }
        }.isSuccess
        if (!moved) return false
        val open = store.takeUnless { profile.isGuest }
        prefs.setEncrypt(on)
        if (open != null) { store = storeOf(profile); open.close() }
        for (one in people) if (on) app.deleteDatabase(plainStore(one)) else lockedStore(one).delete()
        // The rest is small: each file is read as it was and written as it should be now.
        for (one in people) for (name in listOf("tabs", "automations")) File(folder(one), name).let { file -> runCatching { Safe.read(file)?.let { Safe.write(file, it) } } }
        Icons.clear() // under their websites' names; they come back by themselves
        app.cacheDir.listFiles { file -> file.name.startsWith("tab-") }?.forEach { file -> runCatching { Safe.read(file)?.let { Safe.write(file, it) } } }
        SyncFile.keepAgain()
        return true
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
