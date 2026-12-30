package com.rounder.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/** What a website may use. The general switches in Settings come first, then what the person chose for the site. */
class Permissions(private val tab: Tab) : PermissionDelegate {
    private val prefs get() = Browser.prefs

    override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
        val ui = Browser.ui ?: return callback.reject()
        ui.askAndroid(permissions.orEmpty().toList()) { if (it) callback.grant() else callback.reject() }
    }

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int>? {
        val site = siteOf(perm.uri)
        return when (perm.permission) {
            PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> answer(prefs.autoplay != "none")
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> answer(prefs.autoplay == "all")
            // Needed to play films and music that are protected, and gives nothing about the person away.
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> answer(!tab.isPrivate)
            PermissionDelegate.PERMISSION_GEOLOCATION -> if (!prefs.location) answer(false) else ask("$site wants to know where you are", Manifest.permission.ACCESS_FINE_LOCATION)
            PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> if (!prefs.notifications || tab.isPrivate) answer(false) else ask("$site wants to send you notifications", "android.permission.POST_NOTIFICATIONS")
            PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> answer(!tab.isPrivate)
            PermissionDelegate.PERMISSION_STORAGE_ACCESS -> ask("Let ${siteOf(perm.thirdPartyOrigin ?: perm.uri)} use its cookies on $site?", null)
            PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS, PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> ask("$site wants to reach other devices on your network", null)
            else -> answer(false)
        }
    }

    private fun answer(yes: Boolean) = GeckoResult.fromValue(if (yes) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)

    private fun ask(question: String, android: String?): GeckoResult<Int> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(ContentPermission.VALUE_PROMPT)
        val result = GeckoResult<Int>()
        ui.ask(question, "You can change this later from the address bar.", "Allow", "Block", { result.complete(ContentPermission.VALUE_DENY) }) {
            if (android == null) result.complete(ContentPermission.VALUE_ALLOW)
            else ui.askAndroid(listOf(android)) { result.complete(if (it) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY) }
        }
        return result
    }

    override fun onMediaPermissionRequest(session: GeckoSession, uri: String, video: Array<out MediaSource>?, audio: Array<out MediaSource>?, callback: PermissionDelegate.MediaCallback) {
        val ui = Browser.ui ?: return callback.reject()
        val cameras = video.orEmpty().filter { it.source == MediaSource.SOURCE_CAMERA }
        val microphones = audio.orEmpty().filter { it.source == MediaSource.SOURCE_MICROPHONE }
        if (video != null && cameras.isEmpty() || audio != null && microphones.isEmpty()) return callback.reject()
        if (cameras.isNotEmpty() && !prefs.camera || microphones.isNotEmpty() && !prefs.microphone) return callback.reject()
        val what = listOfNotNull("camera".takeIf { cameras.isNotEmpty() }, "microphone".takeIf { microphones.isNotEmpty() }).joinToString(" and ")
        val host = hostOf(uri)
        fun allow() = ui.askAndroid(listOfNotNull(Manifest.permission.CAMERA.takeIf { cameras.isNotEmpty() }, Manifest.permission.RECORD_AUDIO.takeIf { microphones.isNotEmpty() })) { ok ->
            // The front camera is what a call expects.
            if (ok) callback.grant(cameras.firstOrNull { "front" in it.name.orEmpty().lowercase() } ?: cameras.firstOrNull(), microphones.firstOrNull()) else callback.reject()
        }
        when (if (tab.isPrivate) null else SiteChoices.get(host, what)) {
            true -> allow()
            false -> callback.reject()
            null -> ui.ask("${siteOf(uri)} wants to use your $what", null, "Allow", "Block", {
                if (!tab.isPrivate) SiteChoices.set(host, what, false)
                callback.reject()
            }) {
                if (!tab.isPrivate) SiteChoices.set(host, what, true)
                allow()
            }
        }
    }
}

/** Camera and microphone answers, which the engine doesn't keep itself. */
object SiteChoices {
    private val saved get() = Browser.app.getSharedPreferences("sites", 0)

    fun get(host: String, what: String): Boolean? = JSONObject(saved.getString(host, "{}")!!).let { if (it.has(what)) it.getBoolean(what) else null }

    fun all(): Map<String, Map<String, Boolean>> = saved.all.mapValues { (_, value) ->
        val json = JSONObject(value as String)
        json.keys().asSequence().associateWith { json.getBoolean(it) }
    }.filterValues { it.isNotEmpty() }

    fun set(host: String, what: String, allow: Boolean?) {
        val json = JSONObject(saved.getString(host, "{}")!!)
        if (allow == null) json.remove(what) else json.put(what, allow)
        saved.edit().apply { if (json.length() == 0) remove(host) else putString(host, json.toString()) }.apply()
    }

    fun clear(host: String) = saved.edit().remove(host).apply()

    fun clear() = saved.edit().clear().apply()
}

/** The names people see for the engine's own permissions. */
val ContentPermission.label: String?
    get() = when (permission) {
        PermissionDelegate.PERMISSION_GEOLOCATION -> "Location"
        PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "Notifications"
        PermissionDelegate.PERMISSION_STORAGE_ACCESS -> "Cookies on other sites"
        PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "Your network"
        PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> "Devices"
        else -> null
    }

/** Notifications websites send, shown as Android's own. */
object SiteNotifications : WebNotificationDelegate {
    private val showing = mutableMapOf<String, WebNotification>()
    private val manager get() = Browser.app.getSystemService(NotificationManager::class.java)

    override fun onShowNotification(notification: WebNotification) {
        val app = Browser.app
        showing[notification.tag] = notification
        val shown = Notification.Builder(app, Channel.SITES.make(app))
            .setSmallIcon(R.drawable.ic_globe)
            .setContentTitle(notification.title)
            .setContentText(notification.text)
            .setStyle(Notification.BigTextStyle().bigText(notification.text))
            .setSubText(siteOf(notification.source.orEmpty()))
            .setAutoCancel(true)
            .setContentIntent(openApp(app, "notification", notification.tag.hashCode()) { putExtra("tag", notification.tag) })
            .build()
        manager.notify(notification.tag, SITE, shown)
        notification.show()
    }

    override fun onCloseNotification(notification: WebNotification) {
        showing.remove(notification.tag)
        manager.cancel(notification.tag, SITE)
    }

    fun tapped(tag: String) {
        showing.remove(tag)?.click()
    }

    private const val SITE = 2
}
