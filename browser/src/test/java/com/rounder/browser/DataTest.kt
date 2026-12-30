package com.rounder.browser

import android.app.Application
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What is kept on the phone, and how two phones agree. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DataTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private inner class Phone {
        val store = Store(app, null)
        val vault = Vault(File.createTempFile("vault", "").apply { delete() }, { kind, one -> store.noteRemoved(kind, one) }) { key }
        fun syncs(file: JSONObject) = SyncFile.merge(JSONObject(file.toString()), store, vault)
    }

    private fun login(user: String, password: String, at: Long, id: String = newId()) = Login(id, "https://a.com", user, password, "", "", at)

    @Test fun `history, bookmarks and search`() {
        val store = Store(app, null)
        store.visited("https://a.com/", 1)
        store.visited("https://a.com/", 2)
        store.visited("https://b.com/", 3)
        store.titled("https://a.com/", "100% A_b")
        assertEquals(listOf("https://b.com/", "https://a.com/"), store.history().map { it.url })
        assertEquals("https://a.com/", store.suggest("com").first().url)
        assertEquals("a percent sign is only itself", 1, store.history("100%").size)
        assertEquals(0, store.history("b%c").size)
        store.clearHistory(since = 3)
        assertEquals(listOf("https://a.com/"), store.history().map { it.url })
        store.addBookmark("https://a.com/", "A", "Work")
        assertEquals(listOf("Work"), store.folders())
        assertEquals(0, store.bookmarks("").size)
        store.removeBookmark("https://a.com/")
        assertNull(store.bookmark("https://a.com/"))
    }

    @Test fun `the vault can't be read without its key`() {
        val path = File.createTempFile("vault", "").apply { delete() }
        fun open(with: javax.crypto.SecretKey) = Vault(path, { _, _ -> }) { with }
        open(key).put(login("me", "hunter2-secret", 1))
        assertFalse("hunter2-secret" in path.readText(Charsets.ISO_8859_1))
        assertEquals("hunter2-secret", open(key).logins.single().password)
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertEquals(0, open(other).logins.size)
        assertTrue("an unreadable vault is set aside", File(path.path + ".unreadable").exists())
    }

    @Test fun `a new password replaces the old one for the same name`() {
        val vault = Phone().vault
        vault.put(login("me", "old", 1))
        vault.put(login("me", "new", 2))
        vault.put(login("you", "other", 2))
        assertEquals(setOf("new", "other"), vault.logins.map { it.password }.toSet())
    }

    @Test fun `the sync file opens only with its password`() {
        val locked = PasswordLock.lock("correct horse", "secret words".toByteArray())
        assertFalse("secret" in String(locked, Charsets.ISO_8859_1))
        assertEquals("secret words", String(PasswordLock.unlock("correct horse", locked)))
        assertThrows(GeneralSecurityException::class.java) { PasswordLock.unlock("wrong", locked) }
        locked[locked.size - 1] = (locked.last().toInt() xor 1).toByte()
        assertThrows("a changed file is refused", GeneralSecurityException::class.java) { PasswordLock.unlock("correct horse", locked) }
        assertThrows(GeneralSecurityException::class.java) { PasswordLock.unlock("correct horse", "just a text file".toByteArray()) }
    }

    @Test fun `two phones end up the same`() {
        val one = Phone()
        val two = Phone()
        one.store.addBookmark("https://a.com/", "A", at = 10)
        one.store.addBookmark("https://both.com/", "Old name", at = 10)
        two.store.addBookmark("https://b.com/", "B", "Work", at = 11)
        two.store.addBookmark("https://both.com/", "New name", at = 12)
        one.vault.put(login("me", "older", 10))
        two.vault.put(login("me", "newer", 20))

        var file = one.syncs(JSONObject())
        file = two.syncs(file)
        file = one.syncs(file)
        fun names(phone: Phone) = phone.store.bookmarks().map { it.title }.sorted()
        assertEquals(listOf("A", "B", "New name"), names(one))
        assertEquals(names(one), names(two))
        assertEquals("newer", one.vault.logins.single().password)

        // Removing on one phone removes on the other, and it doesn't come back.
        one.store.removeBookmark("https://b.com/", at = 30)
        file = one.syncs(file)
        file = two.syncs(file)
        file = one.syncs(file)
        assertEquals(listOf("A", "New name"), names(two))
        assertEquals(names(two), names(one))

        // Added again later, it stays.
        two.store.addBookmark("https://b.com/", "B again", at = 40)
        file = two.syncs(file)
        one.syncs(file)
        assertEquals(listOf("A", "B again", "New name"), names(one))
    }

    @Test fun `file names from websites are safe`() {
        fun name(url: String, disposition: String? = null, type: String = "") = Downloads.nameFor(url, disposition, type)
        assertEquals("report.pdf", name("https://a.com/files/report.pdf?x=1"))
        assertEquals("passwd.txt", name("https://a.com/x", "attachment; filename=\"../../etc/passwd.txt\""))
        assertEquals("naïve plan.pdf", name("https://a.com/x", "attachment; filename=\"x.pdf\"; filename*=UTF-8''na%C3%AFve%20plan.pdf"))
        assertEquals("evil.txt", name("https://a.com/x", "attachment; filename*=UTF-8''..%2F..%2Fevil.txt"))
        assertEquals("download", name("https://a.com/"))
        assertEquals("a b.txt", name("https://a.com/a%20b.txt"))
        assertTrue(name("https://a.com/" + "x".repeat(400) + ".txt").length < 120)
    }

    @Test fun `only published browser releases count as updates`() {
        val json = """[{"tag_name":"v1.6","html_url":"https://x/1"},{"tag_name":"browser-1.2","html_url":"https://x/2"},
            {"tag_name":"browser-1.10","html_url":"https://x/3"},{"tag_name":"browser-9","draft":true,"html_url":"https://x/4"}]"""
        assertEquals("1.10" to "https://x/3", newestRelease(json))
        assertNull(newestRelease("[]"))
    }
}
