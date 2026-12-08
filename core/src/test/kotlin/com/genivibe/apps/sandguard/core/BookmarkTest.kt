package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkTest {

    @Test
    fun `a bare host becomes an https address`() {
        assertEquals("https://iam.example", Bookmarks.normaliseUrl("iam.example"))
        assertEquals("https://iam.example/a", Bookmarks.normaliseUrl(" iam.example/a "))
        assertEquals("http://iam.example", Bookmarks.normaliseUrl("http://iam.example"))
        assertEquals("", Bookmarks.normaliseUrl("   "))
    }

    @Test
    fun `usable means it has a host`() {
        assertTrue(Bookmarks.isUsable("iam.example/admin"))
        assertTrue(Bookmarks.isUsable("https://iam.example"))
        assertFalse(Bookmarks.isUsable(""))
        assertFalse(Bookmarks.isUsable("https://"))
    }

    @Test
    fun `the list shows a title, or the address without its scheme`() {
        assertEquals("조직도", Bookmark("1", "조직도", "https://iam.example/admin/org").displayName())
        assertEquals("iam.example/admin/org", Bookmark("1", "", "https://iam.example/admin/org/").displayName())
    }

    @Test
    fun `a page with no useful title falls back to its host`() {
        assertEquals("조직도", Bookmarks.titleFor("  조직도 ", "https://iam.example/admin/org"))
        assertEquals("iam.example", Bookmarks.titleFor(null, "https://iam.example/admin/org"))
        assertEquals("iam.example", Bookmarks.titleFor("https://iam.example/admin/org", "https://iam.example/admin/org"))
    }

    @Test
    fun `a page pinned to a profile opens through it`() {
        assertEquals(
            "lab",
            Bookmarks.fallbackProfileId(pinned = "lab", defaultId = "office", known = setOf("office", "lab")),
        )
    }

    @Test
    fun `a page with no profile of its own follows the default`() {
        assertEquals(
            "office",
            Bookmarks.fallbackProfileId(pinned = null, defaultId = "office", known = setOf("office", "lab")),
        )
    }

    @Test
    fun `a profile that was deleted falls back to the default, not to any profile`() {
        assertEquals(
            "office",
            Bookmarks.fallbackProfileId(pinned = "gone", defaultId = "office", known = setOf("office", "lab")),
        )
    }

    @Test
    fun `a saved page decides for itself whether it is wiped`() {
        // The site the wiki lives on is read all day: clearing it means a fresh
        // login, and a fresh OTP, on every visit.
        assertEquals(false, Bookmarks.clearOnExit(asked = null, saved = false, default = true))
        assertEquals(true, Bookmarks.clearOnExit(asked = null, saved = true, default = false))
    }

    @Test
    fun `a page that says nothing follows the app default`() {
        assertEquals(true, Bookmarks.clearOnExit(asked = null, saved = null, default = true))
        assertEquals(false, Bookmarks.clearOnExit(asked = null, saved = null, default = false))
    }

    @Test
    fun `a link that says so outranks the saved page`() {
        assertEquals(true, Bookmarks.clearOnExit(asked = true, saved = false, default = false))
        assertEquals(false, Bookmarks.clearOnExit(asked = false, saved = true, default = true))
    }

    @Test
    fun `a link finds the saved page with the same address`() {
        val wiki = Bookmark("1", "위키", "https://iam.example/wiki", profileId = "office")
        assertEquals(wiki, Bookmarks.matching("https://iam.example/wiki", listOf(wiki)))
    }

    @Test
    fun `a link into the same site finds it too - a host is one network`() {
        val home = Bookmark("1", "포털", "https://iam.example", profileId = "office")
        // 경로·쿼리를 달고 와도, http 로 와도 같은 사이트다.
        assertEquals(home, Bookmarks.matching("https://iam.example/admin/org?tab=1", listOf(home)))
        assertEquals(home, Bookmarks.matching("http://iam.example/admin", listOf(home)))
    }

    @Test
    fun `another site does not borrow a profile`() {
        val home = Bookmark("1", "포털", "https://iam.example", profileId = "office")
        assertNull(Bookmarks.matching("https://other.example/admin", listOf(home)))
    }

    @Test
    fun `among pages on one host, the one naming a profile answers`() {
        val plain = Bookmark("1", "문서", "https://iam.example/docs/deep/page")
        val pinned = Bookmark("2", "포털", "https://iam.example", profileId = "lab")
        assertEquals(pinned, Bookmarks.matching("https://iam.example/anything", listOf(plain, pinned)))
    }
}
