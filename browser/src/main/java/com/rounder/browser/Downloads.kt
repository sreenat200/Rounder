package com.rounder.browser

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.mozilla.geckoview.WebResponse

/** Files on their way to the phone's Download folder, and what became of earlier ones. */
object Downloads {
    class Running(val id: Long, val name: String, val total: Long, private val body: InputStream) {
        @Volatile var got = 0L
        @Volatile var stopped = false
        /** Bytes a second, over the last moments. */
        @Volatile var speed = 0L
        val percent get() = if (total > 0) (got * 100 / total).toInt().coerceIn(0, 100) else -1

        fun stop() {
            stopped = true
            Icons.work.execute { runCatching { body.close() } } // ends a read that is waiting
        }
    }

    val running = ConcurrentHashMap<Long, Running>()
    private val workers = Executors.newCachedThreadPool()

    fun offer(tab: Tab, response: WebResponse) {
        val body = response.body ?: return
        val headers = response.headers.entries.associate { it.key.lowercase() to it.value }
        val type = headers["content-type"]?.substringBefore(";")?.trim().orEmpty()
        val size = headers["content-length"]?.toLongOrNull() ?: -1
        val name = nameFor(response.uri, headers["content-disposition"], type)
        val ui = Browser.ui
        if (!Browser.prefs.askDownload || response.skipConfirmation || ui == null) return keep(response.uri, name, type, size, body)
        ui.ask("Download this file?", name + if (size > 0) "\n" + sizeText(size) else "", "Download", "Cancel", { runCatching { body.close() } }) {
            keep(response.uri, name, type, size, body)
        }
        // A tab opened only to start a download has nothing to show.
        if (tab.url.isEmpty()) Browser.tabs.close(tab)
    }

    /** Copies [body] to the Download folder. Must be called on the main thread. */
    fun keep(url: String, name: String, type: String, size: Long, body: InputStream) {
        val app = Browser.app
        val store = Browser.store
        val mime = type.ifEmpty { MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream" }
        val id = store.addDownload(if (url.startsWith("data:")) "" else url, name, mime)
        val download = Running(id, name, size, body)
        running[id] = download
        DownloadService.start()
        Browser.ui?.say("Downloading $name", "See") { Browser.ui?.openDownloads() }
        workers.execute {
            var target: Target? = null
            val ok = runCatching {
                target = Target.create(name, mime)
                target!!.open().use { out -> body.use { copy(it, out, download) } }
                // The connection can end early without an error.
                !download.stopped && (size <= 0 || download.got >= size)
            }.getOrDefault(false)
            val file = target?.let { if (ok) it.finish() else { it.discard(); null } }
            Browser.main.post {
                running.remove(id)
                runCatching { store.downloadEnded(id, file, download.got, if (ok) "done" else if (download.stopped) "stopped" else "failed") }
                if (ok) Browser.ui?.say("$name is ready", "Open") { open(Browser.ui!!, file!!, mime) } ?: DownloadService.tellDone(id, name)
                else if (!download.stopped) Browser.ui?.say("$name didn't finish downloading")
                Browser.ui?.onDownloadsChanged()
                if (running.isEmpty()) app.stopService(Intent(app, DownloadService::class.java))
            }
        }
    }

    private fun copy(from: InputStream, to: OutputStream, download: Running) {
        val buffer = ByteArray(128 * 1024)
        var since = SystemClock.elapsedRealtime()
        var before = 0L
        while (!download.stopped) {
            val n = from.read(buffer)
            if (n < 0) return
            to.write(buffer, 0, n)
            download.got += n
            val passed = SystemClock.elapsedRealtime() - since
            if (passed > 1000) {
                download.speed = (download.got - before) * 1000 / passed
                before = download.got
                since += passed
            }
        }
    }

    fun open(ui: MainActivity, file: Uri, type: String) {
        // Android only installs apps handed over by an app that is allowed to, so its own Files app does it.
        val intent = if (type == APK) Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        else Intent(Intent.ACTION_VIEW).setDataAndType(file, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { ui.startActivity(intent) }.onFailure { ui.say("No app on this phone opens this file") }
    }

    fun share(ui: MainActivity, download: Download) {
        val send = Intent(Intent.ACTION_SEND).setType(download.type).putExtra(Intent.EXTRA_STREAM, Uri.parse(download.file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ui.startActivity(Intent.createChooser(send, download.name))
    }

    fun remove(download: Download, andFile: Boolean) {
        if (andFile && download.file.isNotEmpty()) runCatching { Browser.app.contentResolver.delete(Uri.parse(download.file), null, null) }
        Browser.store.removeDownload(download.id)
    }

    /** The name a site gave the file, or one made from its address. Never a path. */
    fun nameFor(url: String, disposition: String?, type: String): String {
        val extended = disposition?.let { Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)'[^']*'([^;]+)""").find(it) }?.groupValues?.get(1)?.trim('"', ' ')
            ?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
        val plain = disposition?.let { Regex("""filename\s*=\s*(?:"([^"]*)"|([^;\s]+))""", RegexOption.IGNORE_CASE).find(it) }?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        val fromUrl = if (isWeb(url)) url.substringBefore("?").substringBefore("#").substringAfter("://").substringAfterLast("/", "")
            .let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) } else ""
        val given = fileName((extended ?: plain ?: fromUrl).substringAfterLast('/').substringAfterLast('\\')).takeUnless { it == "Page" } ?: "download"
        if (given.substringAfterLast('.', "").length in 1..5) return given
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: return given
        return "$given.$extension"
    }

    fun sizeText(bytes: Long): String = when {
        bytes < 1000 -> "$bytes B"
        bytes < 1_000_000 -> "${bytes / 1000} KB"
        bytes < 1_000_000_000 -> "%.1f MB".format(bytes / 1e6)
        else -> "%.2f GB".format(bytes / 1e9)
    }

    /** Where a download is being written: the shared Download folder, or on older phones the app's own. */
    private sealed interface Target {
        fun open(): OutputStream
        fun finish(): Uri
        fun discard()

        class Shared(private val uri: Uri) : Target {
            private val files = Browser.app.contentResolver
            override fun open() = files.openOutputStream(uri)!!
            override fun finish() = uri.also { files.update(it, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
            override fun discard() { files.delete(uri, null, null) }
        }

        class Own(private val file: File) : Target {
            override fun open() = file.outputStream()
            override fun finish(): Uri = FileProvider.getUriForFile(Browser.app, Browser.app.packageName + ".files", file)
            override fun discard() { file.delete() }
        }

        companion object {
            fun create(name: String, type: String): Target {
                if (Build.VERSION.SDK_INT < 29) {
                    val folder = Browser.app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
                    val base = name.substringBeforeLast('.')
                    val end = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
                    return Own(generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) name else "$base ($it)$end") }.first { !it.exists() })
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, type)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                return Shared(Browser.app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!)
            }
        }
    }

    private const val APK = "application/vnd.android.package-archive"
}

/** Keeps downloads going when the browser is in the background, and shows how far they are. */
class DownloadService : Service() {
    private val update = object : Runnable {
        override fun run() {
            if (Downloads.running.isEmpty()) return
            getSystemService(NotificationManager::class.java).notify(ID, notification())
            Browser.main.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, ID, notification(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        Browser.main.removeCallbacks(update)
        Browser.main.post(update)
        if (Downloads.running.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }

    /** Android allows only so many hours of this a day. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        Browser.main.removeCallbacks(update)
    }

    private fun notification(): Notification {
        val all = Downloads.running.values
        val total = all.sumOf { it.total.coerceAtLeast(0) }
        val known = all.isNotEmpty() && all.all { it.total > 0 }
        return Notification.Builder(this, Channel.DOWNLOADS.make(this))
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(all.singleOrNull()?.name ?: "${all.size} downloads")
            .setContentText(Downloads.sizeText(all.sumOf { it.speed }) + " a second")
            .setProgress(100, if (known) (all.sumOf { it.got } * 100 / total).toInt() else 0, !known)
            .setOngoing(true)
            .setContentIntent(openApp(this, "downloads"))
            .build()
    }

    companion object {
        private const val ID = 1

        fun start() {
            // Refused if the browser just went to the background; the download still runs while the app does.
            runCatching { Browser.app.startForegroundService(Intent(Browser.app, DownloadService::class.java)) }
        }

        fun tellDone(id: Long, name: String) {
            val app = Browser.app
            val done = Notification.Builder(app, Channel.DOWNLOADS.make(app)).setSmallIcon(R.drawable.ic_check).setContentTitle(name).setContentText("Downloaded")
                .setAutoCancel(true).setContentIntent(openApp(app, "downloads")).build()
            app.getSystemService(NotificationManager::class.java).notify("download", id.toInt(), done)
        }
    }
}

enum class Channel(private val label: String, private val importance: Int) {
    DOWNLOADS("Downloads", NotificationManager.IMPORTANCE_LOW),
    SOUND("Sound that is playing", NotificationManager.IMPORTANCE_LOW),
    SITES("Websites", NotificationManager.IMPORTANCE_DEFAULT),
    SCHEDULE("Scheduled pages", NotificationManager.IMPORTANCE_HIGH),
    TOOLS("Recording and remote control", NotificationManager.IMPORTANCE_LOW);

    fun make(context: android.content.Context): String {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(name, label, importance))
        return name
    }
}

/** Opens the browser at one of its own [screen]s, or with [extra] details. */
fun openApp(context: android.content.Context, screen: String, code: Int = screen.hashCode(), extra: Intent.() -> Unit = {}): PendingIntent =
    PendingIntent.getActivity(
        context, code,
        Intent(context, MainActivity::class.java).setAction("com.rounder.browser.$screen").putExtra("screen", screen).apply(extra),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
