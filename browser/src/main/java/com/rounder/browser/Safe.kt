package com.rounder.browser

import android.util.AtomicFile
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Keeps what the browser remembers about someone's browsing locked, if they chose so. Everything is locked with
 * one random key, and that key lies next to it, itself locked by the phone's secure hardware. A copy of
 * the files is worth nothing without the phone. Every file says itself whether it is locked, so changing the
 * setting halfway can't lose anything.
 */
object Safe {
    private val MARK = byteArrayOf(0, 'R'.code.toByte(), 'S'.code.toByte(), 1)
    private val keyFile get() = File(Browser.app.filesDir, "safe-key")
    private var known: SecretKey? = null

    val isOn get() = Browser.prefs.encrypt

    /** Fails rather than making a new key when the phone only doesn't answer just now. */
    @Synchronized private fun key(): SecretKey {
        known?.let { return it }
        val file = AtomicFile(keyFile)
        val bytes = if (keyFile.exists()) runCatching { unseal(Browser.key(), file.readFully()) }.recoverCatching {
            Thread.sleep(60) // the secure hardware is sometimes busy
            unseal(Browser.key(), file.readFully())
        }.getOrElse {
            if (it !is javax.crypto.AEADBadTagException) throw it
            // The phone's own key is gone, and with it what this one had locked.
            keyFile.copyTo(File(keyFile.path + ".unreadable"), overwrite = true)
            null
        } else null
        val raw = bytes ?: ByteArray(32).also(SecureRandom()::nextBytes).also { new -> file.put(seal(Browser.key(), new)) }
        return SecretKeySpec(raw, "AES").also { known = it }
    }

    fun lock(plain: ByteArray): ByteArray = MARK + seal(key(), plain)

    fun open(bytes: ByteArray): ByteArray = if (isLocked(bytes)) unseal(key(), bytes.copyOfRange(MARK.size, bytes.size)) else bytes

    fun isLocked(bytes: ByteArray) = bytes.size > MARK.size && MARK.indices.all { bytes[it] == MARK[it] }

    /** Null if there is no such file. Throws if it can't be opened. */
    fun read(file: File): ByteArray? {
        val bytes = try { AtomicFile(file).readFully() } catch (_: java.io.FileNotFoundException) { return null }
        return open(bytes)
    }

    fun write(file: File, plain: ByteArray, locked: Boolean = isOn) = AtomicFile(file).put(if (locked) lock(plain) else plain)

    /** A file name that doesn't tell which website it is about. */
    fun nameFor(host: String): String = if (!isOn) host else Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key().encoded, algorithm))
        doFinal(host.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun lockText(text: String): String = if (isOn) "\u0000" + android.util.Base64.encodeToString(lock(text.toByteArray()), android.util.Base64.NO_WRAP) else text
    fun openText(text: String): String = if (text.startsWith("\u0000")) String(open(android.util.Base64.decode(text.substring(1), android.util.Base64.NO_WRAP))) else text

    /** Tests have a new phone each time. */
    internal fun forget() { known = null }

    private fun AtomicFile.put(bytes: ByteArray) {
        val out = startWrite()
        try {
            out.write(bytes)
            finishWrite(out)
        } catch (e: Exception) {
            failWrite(out)
            throw e
        }
    }
}
