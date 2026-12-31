package com.rounder.browser

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Finds QR codes in pictures. It all happens on the phone. */
object Codes {
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    fun read(source: LuminanceSource): String? = listOf(source, source.invert()).firstNotNullOfOrNull { one ->
        // A picture without a code, or with half of one, is an ordinary thing here.
        runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(one)), hints).text }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun read(picture: Bitmap): String? {
        val dots = IntArray(picture.width * picture.height)
        picture.getPixels(dots, 0, picture.width, 0, 0, picture.width, picture.height)
        return read(RGBLuminanceSource(picture.width, picture.height, dots))
    }

    /** What a code says, sorted by what can be done with it. */
    sealed interface Found
    class Web(val address: String) : Found
    class Wifi(val name: String, val password: String) : Found
    class App(val address: Uri) : Found
    class Words(val text: String) : Found

    // Only what hands over to an app that asks again before it does anything.
    private val APPS = setOf("tel", "mailto", "sms", "smsto", "geo", "upi")
    private val BARE = Regex("""(?i)([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}(:\d+)?([/?#]\S*)?""")

    fun sort(code: String): Found {
        val text = code.trim()
        val scheme = text.substringBefore(":", "").lowercase()
        val rest = text.substringAfter(":")
        return when {
            // Codes are often in capitals, which take less room.
            (scheme == "http" || scheme == "https") && rest.startsWith("//") && hostOf("$scheme:$rest").isNotEmpty() && text.none { it.isWhitespace() } -> Web("$scheme:$rest")
            BARE.matches(text) -> Web("https://$text")
            scheme == "wifi" -> parts(rest).let { all -> all["S"]?.let { Wifi(it, all["P"].orEmpty()) } ?: Words(text) }
            scheme in APPS && rest.isNotBlank() -> App(Uri.parse("$scheme:$rest"))
            else -> Words(text)
        }
    }

    /** "T:WPA;S:name;P:secret;;", where a backslash goes before a sign that is part of a value. */
    private fun parts(text: String): Map<String, String> = Regex("""([A-Z]+):((?:\\.|[^;\\])*);?""").findAll(text).associate { it.groupValues[1] to it.groupValues[2].replace(Regex("""\\(.)"""), "$1") }
}

/** The camera, looking for a QR code. */
@SuppressLint("ViewConstructor")
class Scanner(ui: MainActivity) : Overlay(ui, Look.PLAIN.getValue("clock").first) {
    private val preview = PreviewView(ui).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val window = Window()
    private val words: TextView = ui.label("Point the camera at a QR code", 17f, look.ink).apply { gravity = Gravity.CENTER; setPadding(dp(32), 0, dp(32), dp(18)); accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }
    private val torch = ui.iconButton(R.drawable.ic_torch, "Light", look.ink) { camera?.run { cameraControl.enableTorch(cameraInfo.torchState.value != TorchState.ON) } }.apply { visibility = GONE }
    private val allow = ui.pillButton("Allow the camera", look, true) { ui.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ui.packageName))); ui.close(this) }.apply { visibility = GONE }
    // Never shut down, as the camera may hand over one last picture; its thread ends by itself.
    private val worker = ThreadPoolExecutor(1, 1, 3, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var done = false

    init {
        setBackgroundColor(look.back)
        addView(preview, MATCH_PARENT, MATCH_PARENT)
        addView(window, MATCH_PARENT, MATCH_PARENT)
        addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(ui.iconButton(R.drawable.ic_back, "Back", look.ink) { ui.close(this@Scanner) })
            addView(View(ui), LinearLayout.LayoutParams(0, 1, 1f))
            addView(torch)
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(words, MATCH_PARENT, WRAP_CONTENT)
            addView(allow, LinearLayout.LayoutParams(WRAP_CONTENT, dp(52)).apply { bottomMargin = dp(10) })
            addView(ui.pillButton("Choose a photo", look, false) { choose() }, WRAP_CONTENT, dp(52))
            setPadding(0, 0, 0, ui.bottomInset + dp(if (resources.configuration.screenHeightDp < 560) 12 else 36))
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        ui.askAndroid(listOf(Manifest.permission.CAMERA)) { ok -> if (!done) if (ok) watch() else { words.text = "Rounder Browser may not use the camera. You can allow it, or choose a photo of the code."; allow.visibility = VISIBLE } }
    }

    private fun watch() {
        val coming = ProcessCameraProvider.getInstance(ui)
        coming.addListener({
            if (done) return@addListener
            runCatching {
                val provider = coming.get().also { this.provider = it }
                val which = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).first(provider::hasCamera)
                val size = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
                val frames = ImageAnalysis.Builder().setResolutionSelector(size).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                frames.setAnalyzer(worker) { image -> image.use { if (!done) read(it)?.let { text -> post { found(text) } } } }
                provider.unbindAll()
                camera = provider.bindToLifecycle(ui, which, Preview.Builder().build().apply { surfaceProvider = preview.surfaceProvider }, frames).also { torch.visibility = if (it.cameraInfo.hasFlashUnit()) VISIBLE else GONE }
            }.onFailure { words.text = "The camera can't be used now. You can choose a photo of the code." }
        }, ui.mainExecutor)
    }

    /** The first plane of a camera picture is how bright each dot is, and that is all a code needs. */
    private fun read(image: ImageProxy): String? {
        val plane = image.planes[0]
        val dots = ByteArray(plane.rowStride * image.height)
        plane.buffer.run { rewind(); get(dots, 0, minOf(remaining(), dots.size)) }
        return Codes.read(PlanarYUVLuminanceSource(dots, plane.rowStride, image.height, 0, 0, image.width, image.height, false))
    }

    private fun choose() = ui.forResult(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")) { result ->
        val file = result?.data ?: return@forResult
        if (done) return@forResult
        words.text = "Looking for a code"
        worker.execute {
            val text = runCatching {
                // A large photo is easier to read when it is smaller, and a small code when it isn't.
                listOf(1200, 2400).firstNotNullOfOrNull { most -> open(file, most)?.let(Codes::read) }
            }.getOrNull()
            post { if (text != null) found(text) else words.text = "There's no QR code to be read in that photo" }
        }
    }

    private fun open(file: Uri, most: Int): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ui.contentResolver.openInputStream(file)?.use { BitmapFactory.decodeStream(it, null, size) }
        var part = 1
        while (maxOf(size.outWidth, size.outHeight) / part > most) part *= 2
        return ui.contentResolver.openInputStream(file)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = part }) }
    }

    private fun found(text: String) {
        if (done) return
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        ui.close(this)
        ui.showCode(text)
    }

    override fun enter() {
        alpha = 0f
        animate().alpha(1f).setDuration(160)
    }

    override fun leave(done: () -> Unit) {
        stop()
        animate().alpha(0f).setDuration(120).withEndAction(done)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    private fun stop() {
        if (done) return
        done = true
        provider?.unbindAll()
    }

    /** Darkens everything but a square to hold the code in, and marks its corners. */
    private inner class Window : View(ui) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = dp(4f) }
        private val shade = Path()

        override fun onDraw(canvas: Canvas) {
            val side = minOf(width * 0.68f, height * 0.42f, dp(320f))
            val square = RectF(0f, 0f, side, side).apply { offset((this@Window.width - side) / 2, (this@Window.height - side) * 0.42f) }
            val round = dp(28f)
            shade.rewind()
            shade.fillType = Path.FillType.EVEN_ODD // rewinding forgets it, and the square would be dark too
            shade.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            shade.addRoundRect(square, round, round, Path.Direction.CW)
            paint.style = Paint.Style.FILL
            paint.color = 0x8C000000.toInt()
            canvas.drawPath(shade, paint)
            paint.style = Paint.Style.STROKE
            paint.color = -1
            for (turn in 0..3) canvas.drawArc(when (turn) {
                0 -> RectF(square.right - 2 * round, square.bottom - 2 * round, square.right, square.bottom)
                1 -> RectF(square.left, square.bottom - 2 * round, square.left + 2 * round, square.bottom)
                2 -> RectF(square.left, square.top, square.left + 2 * round, square.top + 2 * round)
                else -> RectF(square.right - 2 * round, square.top, square.right, square.top + 2 * round)
            }, turn * 90f, 90f, false, paint)
        }
    }
}

fun MainActivity.openScanner() = open(Scanner(this))

/** What was found. Nothing opens by itself: a code can't be read by eye, so the address is shown first. */
fun MainActivity.showCode(text: String) {
    val tab = Browser.tabs.current
    val look = Look.of(tab)
    fun load(address: String) { if (tab == null || tab.url.isNotEmpty()) Browser.tabs.open(address, tab?.isPrivate == true || Browser.profile.isGuest, after = tab) else tab.load(address) }
    when (val found = Codes.sort(text)) {
        is Codes.Web -> sheet(siteOf(found.address), look) { close ->
            note(found.address.let { if (it.length > 400) it.take(400) + "…" else it })
            if (found.address.startsWith("http://")) note("This address isn't secure. Don't type a password there.")
            button("Open") { close(); load(found.address) }
            if (tab?.isPrivate != true) row("Open in a private tab", icon = R.drawable.ic_mask) { close(); Browser.tabs.open(found.address, true) }
            row("Copy", icon = R.drawable.ic_copy) { close(); copy(found.address) }
        }
        is Codes.Wifi -> sheet(found.name, look) { close ->
            note("A Wi-Fi network")
            button(if (found.password.isEmpty()) "Open Wi-Fi settings" else "Copy the password and open Wi-Fi settings") {
                close()
                if (found.password.isNotEmpty()) copy(found.password, secret = true)
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        }
        is Codes.App -> sheet(if (found.address.scheme == "upi") "A payment" else "For another app", look) { close ->
            note(Uri.decode(found.address.toString()).take(400))
            if (found.address.scheme == "upi") note("Check the name and the amount in your payment app before you pay.")
            button("Open the app") { close(); runCatching { startActivity(Intent(Intent.ACTION_VIEW, found.address)) }.onFailure { say("No app on this phone can open that") } }
            row("Copy", icon = R.drawable.ic_copy) { close(); copy(text) }
        }
        is Codes.Words -> sheet("Text", look) { close ->
            note(found.text.take(1500))
            button("Copy") { close(); copy(found.text) }
            row("Search for it", icon = R.drawable.ic_search) { close(); load(searchEngine(Browser.prefs).find(found.text.take(300))) }
        }
    }
}
