package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteCredentialTest {

    private fun credential(
        id: String,
        host: String,
        username: String = "",
        lastUsedAt: Long = 0,
        label: String = "",
    ) = SiteCredential(id = id, host = host, username = username, lastUsedAt = lastUsedAt, label = label)

    @Test
    fun `reads the host out of a url`() {
        assertEquals("intranet.example", CredentialMatcher.hostOf("https://intranet.example/a/b?c=d"))
        assertEquals("intranet.example", CredentialMatcher.hostOf("http://intranet.example:8443/"))
        assertEquals("intranet.example", CredentialMatcher.hostOf("https://alice@intranet.example/"))
        assertNull(CredentialMatcher.hostOf("not a url"))
    }

    @Test
    fun `normalises whatever the user typed into the host field`() {
        assertEquals("example.com", CredentialMatcher.normaliseHost("https://example.com/login"))
        assertEquals("example.com", CredentialMatcher.normaliseHost("*.example.com"))
        assertEquals("example.com", CredentialMatcher.normaliseHost(" Example.com:8443 "))
    }

    @Test
    fun `a stored domain covers its subdomains but not the other way round`() {
        assertTrue(CredentialMatcher.matches("example.com", "https://example.com/login"))
        assertTrue(CredentialMatcher.matches("example.com", "https://id.example.com/login"))
        assertFalse(CredentialMatcher.matches("id.example.com", "https://example.com/login"))
        assertFalse(CredentialMatcher.matches("example.com", "https://notexample.com/"))
        assertFalse(CredentialMatcher.matches("example.com", "https://example.com.evil.test/"))
    }

    @Test
    fun `candidates put the exact host and the recently used first`() {
        val credentials = listOf(
            credential("parent", "example.com", username = "parent-user", lastUsedAt = 100),
            credential("old", "id.example.com", username = "old-user", lastUsedAt = 5),
            credential("recent", "id.example.com", username = "recent-user", lastUsedAt = 50),
            credential("any", "id.example.com"),
            credential("elsewhere", "other.test", username = "nobody"),
        )

        val candidates = CredentialMatcher.candidatesFor("https://id.example.com/login", credentials)

        assertEquals(listOf("recent", "old", "any", "parent"), candidates.map(SiteCredential::id))
    }

    @Test
    fun `an entry without a username applies to any id`() {
        val shared = credential("shared", "example.com")
        assertTrue(shared.appliesToAnyUsername)
        assertEquals("example.com", shared.displayName())

        val named = credential("named", "example.com", username = "alice")
        assertFalse(named.appliesToAnyUsername)
        assertEquals("alice", named.displayName())

        val labelled = credential("labelled", "example.com", username = "alice", label = "회사 계정")
        assertEquals("회사 계정", labelled.displayName())
    }

    @Test
    fun `a page we have nothing for yields no candidates`() {
        val credentials = listOf(credential("a", "example.com", username = "alice"))
        assertTrue(CredentialMatcher.candidatesFor("https://unrelated.test/", credentials).isEmpty())
    }
}
