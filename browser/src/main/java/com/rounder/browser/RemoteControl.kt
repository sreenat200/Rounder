package com.rounder.browser

import android.graphics.Bitmap
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lets another device on the same Wi-Fi drive this browser from its own browser. It is off until switched
 * on, needs a code shown on this phone, stops when the app closes or after half an hour without use, and
 * never shows private tabs.
 */
class RemoteControl(private val act: Actions, private val page: String) {
    /** What the other device can do. Called on the server's own threads. */
    interface Actions {
        fun state(): JSONObject
        fun run(command: String, value: String): Boolean
        fun picture(): Bitmap?
    }

    private var server: ServerSocket? = null
    private val random = SecureRandom()
    @Volatile private var token: String? = null
    private var wrong = 0
    @Volatile private var lastUsed = 0L
    @Volatile var code = ""
        private set
    val isOn get() = server?.isClosed == false
    val isPaired get() = token != null
    val port get() = server?.localPort ?: 0
    var onChange: () -> Unit = {}

    fun start() {
        if (isOn) return
        val socket = runCatching { ServerSocket(8642) }.getOrElse { ServerSocket(0) }
        server = socket
        newCode()
        wrong = 0
        lastUsed = System.nanoTime()
        val workers = Executors.newFixedThreadPool(4)
        Thread {
            socket.soTimeout = 30_000
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: java.net.SocketTimeoutException) {
                    if (System.nanoTime() - lastUsed > IDLE_NS) stop()
                    continue
                } catch (_: java.io.IOException) { break }
                workers.execute { runCatching { client.use(::answer) } }
            }
            workers.shutdown()
        }.apply { isDaemon = true; name = "Remote control" }.start()
    }

    fun stop() {
        server?.close()
        server = null
        token = null
        onChange()
    }

    private fun newCode() {
        code = "%06d".format(random.nextInt(1_000_000))
    }

    private fun answer(client: Socket) {
        client.soTimeout = 10_000
        // Only the local network: never someone further away who got through.
        if (!client.inetAddress.run { isSiteLocalAddress || isLoopbackAddress || isLinkLocalAddress }) return
        val input = BufferedInputStream(client.getInputStream())
        val (method, path) = input.line().split(" ").let { (it.getOrNull(0) ?: return) to (it.getOrNull(1) ?: return) }
        val headers = mutableMapOf<String, String>()
        while (headers.size < 60) {
            val line = input.line().ifEmpty { break }
            headers[line.substringBefore(":").trim().lowercase()] = line.substringAfter(":").trim()
        }
        val length = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 20_000)
        val body = String(ByteArray(length).also { input.readFully(it) })

        fun reply(status: String, type: String, content: ByteArray, extra: String = "") = client.getOutputStream().run {
            write(
                ("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${content.size}\r\nConnection: close\r\nCache-Control: no-store\r\n" +
                    "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n" +
                    "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; connect-src 'self'; base-uri 'none'; form-action 'none'\r\n$extra\r\n").toByteArray(),
            )
            write(content)
            flush()
        }
        fun no(status: String = "403 Forbidden") = reply(status, "text/plain", ByteArray(0))

        // A website on the other device must not be able to reach this: the address has to be a plain
        // number (not a name pointed here), and requests have to carry a header other sites can't send.
        val host = headers["host"].orEmpty().substringBefore(":")
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return no()
        if (method == "GET" && path == "/") return reply("200 OK", "text/html; charset=utf-8", page.toByteArray())
        if (method != "POST" || headers["x-rounder"] != "1") return no("404 Not Found")

        if (path == "/pair") {
            synchronized(this) {
                if (!same(body.trim(), code)) {
                    // Someone guessing gets a new code after a few tries, and soon nothing at all.
                    if (++wrong % 4 == 0) newCode().also { onChange() }
                    no()
                    if (wrong >= 12) stop()
                    return
                }
                wrong = 0
                val new = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }
                token = new
                newCode() // one code lets in one device
                lastUsed = System.nanoTime()
                onChange()
                return reply("200 OK", "text/plain", ByteArray(0), "Set-Cookie: remote=$new; HttpOnly; SameSite=Strict; Path=/\r\n")
            }
        }
        val cookie = headers["cookie"].orEmpty().split(";").map { it.trim() }.firstOrNull { it.startsWith("remote=") }?.removePrefix("remote=").orEmpty()
        val expected = token
        if (expected == null || !same(cookie, expected)) return no()
        lastUsed = System.nanoTime()
        when (path) {
            "/state" -> reply("200 OK", "application/json", act.state().toString().toByteArray())
            "/run" -> {
                val message = JSONObject(body)
                if (act.run(message.getString("do"), message.optString("value"))) reply("200 OK", "text/plain", ByteArray(0)) else no("400 Bad Request")
            }
            "/picture" -> act.picture()?.let { image ->
                val out = ByteArrayOutputStream()
                image.compress(Bitmap.CompressFormat.JPEG, 60, out)
                reply("200 OK", "image/jpeg", out.toByteArray())
            } ?: no("404 Not Found")
            else -> no("404 Not Found")
        }
    }

    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun InputStream.line(): String {
        val line = StringBuilder()
        while (line.length < 8000) {
            val c = read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }

    private fun InputStream.readFully(into: ByteArray) {
        var at = 0
        while (at < into.size) at += read(into, at, into.size - at).also { if (it < 0) return }
    }

    companion object {
        private const val IDLE_NS = 30L * 60 * 1_000_000_000

        /** This phone's address on the Wi-Fi. */
        fun address(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
                .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("ap") }
                .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}

/** What remote control does to the real browser. The server's threads wait for the screen's. */
object RemoteActions : RemoteControl.Actions {
    val remote by lazy { RemoteControl(this, Browser.app.assets.open("remote.html").use { String(it.readBytes()) }) }

    private fun <T> onScreen(action: () -> T): T {
        val answer = CompletableFuture<T>()
        Browser.main.post { runCatching(action).fold(answer::complete, answer::completeExceptionally) }
        return answer.get(5, TimeUnit.SECONDS)
    }

    private val open get() = Browser.tabs.visible(false)

    override fun state() = onScreen {
        val current = Browser.tabs.current
        JSONObject()
            .put("private", current?.isPrivate == true)
            .put("tabs", JSONArray(open.map { JSONObject().put("id", it.id).put("title", it.name).put("url", it.url).put("current", it === current).put("playing", it.isPlaying) }))
    }

    override fun run(command: String, value: String) = onScreen {
        val current = Browser.tabs.current?.takeUnless { it.isPrivate }
        when (command) {
            "open" -> Browser.tabs.open(addressFor(value, searchEngine(Browser.prefs)), false)
            "go" -> (current ?: Browser.tabs.open(null, false)).load(addressFor(value, searchEngine(Browser.prefs)))
            "select" -> open.firstOrNull { it.id == value }?.let(Browser.tabs::select)
            "close" -> open.firstOrNull { it.id == value }?.let(Browser.tabs::close)
            "back" -> current?.session?.goBack()
            "forward" -> current?.session?.goForward()
            "reload" -> current?.reload()
            "down" -> current?.scroll(0.8)
            "up" -> current?.scroll(-0.8)
            "play" -> current?.media?.let { if (current.isPlaying) it.pause() else it.play() }
            else -> null
        } != null
    }

    override fun picture(): Bitmap? {
        val answer = CompletableFuture<Bitmap?>()
        Browser.main.post {
            val ui = Browser.ui
            if (ui == null || Browser.tabs.current?.isPrivate != false) answer.complete(null) else ui.capture(720, answer::complete)
        }
        return answer.get(5, TimeUnit.SECONDS)
    }
}
