package com.rounder.browser

import android.app.Application
import android.graphics.Bitmap
import java.net.Socket
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Someone else on the same network must not get in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RemoteControlTest {
    private val done = mutableListOf<String>()
    private val remote = RemoteControl(object : RemoteControl.Actions {
        override fun state() = JSONObject().put("tabs", "here")
        override fun run(command: String, value: String) = done.add("$command $value")
        override fun picture(): Bitmap? = null
    }, "<title>remote</title>")

    @Before fun start() = remote.start()
    @After fun stop() = remote.stop()

    private fun send(method: String, path: String, body: String = "", host: String = "127.0.0.1:${remote.port}", header: String = "X-Rounder: 1", cookie: String = ""): String =
        Socket("127.0.0.1", remote.port).use { socket ->
            socket.soTimeout = 5000
            socket.getOutputStream().write("$method $path HTTP/1.1\r\nHost: $host\r\n$header\r\nCookie: $cookie\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
            String(socket.getInputStream().readBytes())
        }

    private fun pair(): String = Regex("remote=[0-9a-f]{64}").find(send("POST", "/pair", remote.code))!!.value

    @Test fun `a paired device can look and act`() {
        assertTrue("<title>remote</title>" in send("GET", "/"))
        val cookie = pair()
        assertTrue("here" in send("POST", "/state", cookie = cookie))
        assertTrue("200" in send("POST", "/run", """{"do":"go","value":"example.com"}""", cookie = cookie))
        assertEquals(listOf("go example.com"), done)
    }

    @Test fun `nothing works without the code`() {
        assertTrue("403" in send("POST", "/state"))
        assertTrue("403" in send("POST", "/run", """{"do":"go","value":"x"}""", cookie = "remote=" + "0".repeat(64)))
        assertTrue("403" in send("POST", "/run", "", cookie = "remote="))
        assertTrue(done.isEmpty())
    }

    @Test fun `other websites can't reach it`() {
        val cookie = pair()
        assertTrue("a name pointed at the phone", "403" in send("POST", "/state", host = "evil.example", cookie = cookie))
        assertTrue("a request without the header", "404" in send("POST", "/state", header = "X-Other: 1", cookie = cookie))
        assertTrue("a plain link", "404" in send("GET", "/state", cookie = cookie))
    }

    @Test fun `a code works once and guessing ends it`() {
        val code = remote.code
        pair()
        assertNotEquals(code, remote.code)
        assertTrue("403" in send("POST", "/pair", code.takeIf { it != remote.code } ?: "x"))
        for (i in 1..20) {
            if (!remote.isOn) break
            send("POST", "/pair", "wrong")
        }
        assertFalse("too many guesses switch it off", remote.isOn)
    }
}
