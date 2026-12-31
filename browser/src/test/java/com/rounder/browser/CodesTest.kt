package com.rounder.browser

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CodesTest {
    private fun code(text: String, size: Int = 300, dark: Int = 0xFF000000.toInt(), light: Int = -1): Bitmap {
        val dots = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { for (x in 0 until size) for (y in 0 until size) setPixel(x, y, if (dots[x, y]) dark else light) }
    }

    private fun kind(text: String) = when (val found = Codes.sort(text)) {
        is Codes.Web -> "web " + found.address
        is Codes.Wifi -> "wifi " + found.name + " " + found.password
        is Codes.App -> "app " + found.address
        is Codes.Words -> "words " + found.text
    }

    @Test fun `reads a code, also turned, small, or light on dark`() {
        val words = "https://en.wikipedia.org/wiki/Mysore?a=1"
        assertEquals(words, Codes.read(code(words)))
        assertEquals(words, Codes.read(code(words, dark = -1, light = 0xFF101018.toInt())))
        val turned = code(words).let { Bitmap.createBitmap(it, 0, 0, it.width, it.height, Matrix().apply { postRotate(90f) }, false) }
        assertEquals(words, Codes.read(turned))
        assertEquals("ಮೈಸೂರು", Codes.read(code("ಮೈಸೂರು", 160)))
        assertNull(Codes.read(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)))
    }

    /** Cameras put spare room at the end of each line of dots. */
    @Test fun `reads a camera picture`() {
        val picture = code("hello", 240)
        val wide = 320
        val dots = ByteArray(wide * 240) { i -> if (i % wide < 240 && picture.getPixel(i % wide, i / wide) == -1) -1 else 0 }
        assertEquals("hello", Codes.read(PlanarYUVLuminanceSource(dots, wide, 240, 0, 0, 240, 240, false)))
    }

    @Test fun `knows what can be done with it`() {
        assertEquals("web https://EXAMPLE.COM/A", kind("HTTPS://EXAMPLE.COM/A"))
        assertEquals("web https://www.example.com/menu", kind(" www.example.com/menu\n"))
        assertEquals("wifi Lake; House p:1", kind("WIFI:T:WPA;S:Lake\\; House;P:p\\:1;;"))
        assertEquals("app upi://pay?pa=shop@bank&am=10", kind("upi://pay?pa=shop@bank&am=10"))
        assertEquals("app tel:+91123", kind("TEL:+91123"))
        for (text in listOf("javascript:alert(1)", "file:///data/data", "intent://x#Intent;end", "content://a/b", "data:text/html,hi", "about:config", "https://", "just words", "12.50")) assertEquals("words $text", kind(text))
    }

    @Test fun `the site shown is the one that opens`() {
        assertEquals("evil.example", siteOf((Codes.sort("https://bank.com@evil.example/") as Codes.Web).address))
    }
}
