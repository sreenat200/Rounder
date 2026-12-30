package com.rounder.browser

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parts that need no phone at all. */
class LogicTest {
    private val engine = SEARCH_ENGINES.first()

    @Test fun `typed text becomes an address or a search`() {
        fun address(typed: String) = addressFor(typed, engine)
        assertEquals("https://example.com", address("example.com"))
        assertEquals("https://example.com/a?b=c", address(" example.com/a?b=c "))
        assertEquals("http://example.com", address("http://example.com"))
        assertEquals("https://भारत.भारत", address("भारत.भारत"))
        for (local in listOf("localhost:8080", "192.168.1.4", "192.168.1.4:3000/x")) assertTrue(local, address(local).endsWith(local) && isWeb(address(local)))
        for (search in listOf("weather", "what is example.com", "1.5", "kotlin?", "a:b", "javascript:alert(1)", "file:///data/data", "node.js tutorial"))
            assertEquals(search, engine.find(search), address(search))
    }

    @Test fun `hosts are read safely`() {
        assertEquals("example.com", hostOf("https://user:pass@Example.com:8443/path"))
        assertEquals("evil.com", hostOf("https://example.com@evil.com/"))
        assertEquals("example.com", siteOf("https://www.example.com/a"))
        assertEquals("evil.com", hostOf("https://evil.com\\@example.com/"))
        assertEquals("evil.com", hostOf("https://evil.com#@example.com/"))
        assertEquals("evil.com", hostOf("https://evil.com?@example.com/"))
        assertEquals("[::1]", hostOf("http://[::1]:8080/a"))
        assertEquals("[::1]", hostOf("http://[::1]/"))
    }

    @Test fun `password sites are origins, never searches`() {
        assertEquals("https://example.com", originOf("example.com/sign-in?x=1"))
        assertEquals("http://localhost:8080", originOf("http://localhost:8080/a"))
        for (bad in listOf("", "example", "my bank", "https://")) assertNull(bad, originOf(bad))
    }

    @Test fun `made passwords are strong and differ`() {
        val made = List(200) { strongPassword() }
        assertEquals(200, made.toSet().size)
        for (one in made) {
            assertEquals(20, one.length)
            assertTrue(one, one.any(Char::isUpperCase) && one.any(Char::isLowerCase) && one.any(Char::isDigit) && one.any { !it.isLetterOrDigit() })
        }
    }

    @Test fun `card numbers are checked`() {
        for (good in listOf("4111111111111111", "5500005555555559", "378282246310005")) assertTrue(good, isCardNumber(good))
        for (bad in listOf("4111111111111112", "", "1234", "4111 1111")) assertFalse(bad, isCardNumber(bad))
    }

    @Test fun `versions compare by number`() {
        assertTrue(isNewer("1.10", "1.9"))
        assertTrue(isNewer("1.0.1", "1.0"))
        assertFalse(isNewer("1.0", "1.0.0"))
        assertFalse(isNewer("1.0", "2.0"))
    }

    @Test fun `scheduled times`() {
        // A Friday.
        val friday = LocalDateTime.of(2027, 1, 1, 9, 0)
        fun next(repeat: String, now: LocalDateTime, on: Boolean = true) = Task("1", "", "", "", friday, repeat, on).next(now)
        assertEquals(friday, next("once", friday.minusDays(3)))
        assertNull(next("once", friday))
        assertEquals(friday, next("daily", friday.minusHours(1)))
        assertEquals(friday.plusDays(1), next("daily", friday))
        assertEquals("over the weekend", friday.plusDays(3), next("weekdays", friday))
        assertEquals(friday.plusDays(7), next("weekly", friday.plusHours(2)))
        assertEquals(friday, next("weekly", friday.minusDays(20)))
        assertNull(next("daily", friday, on = false))
    }

    @Test fun `bookmarks survive being written and read`() {
        val all = listOf(Bookmark("https://a.com/?x=1&y=\"2\"", "A <b> & \"c\"", "", 1000), Bookmark("https://b.com/", "B", "News & more", 2000))
        val back = BookmarkFile.read(BookmarkFile.write(all))
        assertEquals(all.map { Triple(it.url, it.title, it.folder) }.toSet(), back.map { Triple(it.url, it.title, it.folder) }.toSet())
    }

    @Test fun `bookmarks from Chrome keep their folders, and scripts are left out`() {
        val file = """<DL><p>
            <DT><H3 ADD_DATE="1" PERSONAL_TOOLBAR_FOLDER="true">Bookmarks bar</H3>
            <DL><p>
                <DT><A HREF="https://one.example/" ADD_DATE="1" ICON="data:image/png;base64,xx">One&#39;s</A>
                <DT><H3>Work</H3>
                <DL><p><DT><A HREF="https://two.example/">Two</A><DT><A HREF="javascript:alert(1)">Bad</A></DL><p>
                <DT><A HREF="https://three.example/">Three</A>
            </DL><p></DL>"""
        assertEquals(listOf("One's|", "Two|Work", "Three|"), BookmarkFile.read(file).map { it.title + "|" + it.folder })
    }

    @Test fun `the letter of a site ignores its language`() {
        assertEquals("wikipedia.org", nameOf("en.wikipedia.org"))
        assertEquals("bbc.co.uk", nameOf("bbc.co.uk"))
        assertEquals("hp.co.uk", nameOf("hp.co.uk"))
        assertEquals("ft.com", nameOf("ft.com"))
    }
}
