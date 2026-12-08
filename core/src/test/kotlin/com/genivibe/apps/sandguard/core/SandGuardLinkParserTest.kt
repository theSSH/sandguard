package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SandGuardLinkParserTest {

    @Test
    fun `parses an open link with every option, and ignores a legacy timeout`() {
        val link = "sandguard://open?url=https%3A%2F%2Fintranet.example%2Fdash%3Fq%3D1" +
            "&profile=hq-seoul&timeout=45s&clear=0&desktop=1"

        val parsed = SandGuardLinkParser.parse(link) as SandGuardLink.OpenSession

        assertEquals("https://intranet.example/dash?q=1", parsed.url)
        assertEquals("hq-seoul", parsed.profileRef)
        assertEquals(false, parsed.clearBrowsingDataOnExit)
        assertTrue(parsed.desktopUserAgent)
    }

    @Test
    fun `defaults come from settings when the link omits them`() {
        val parsed = SandGuardLinkParser.parse("sandguard://open?url=https://example.com") as SandGuardLink.OpenSession

        assertNull(parsed.profileRef)
        assertNull(parsed.clearBrowsingDataOnExit)
        assertEquals(false, parsed.desktopUserAgent)
    }

    @Test
    fun `accepts the action with a trailing slash and mixed case scheme`() {
        val parsed = SandGuardLinkParser.parse("SANDGUARD://open/?url=https://example.com") as SandGuardLink.OpenSession
        assertEquals("https://example.com", parsed.url)
    }

    @Test
    fun `rejects links that are not ours`() {
        val problem = problemOf("https://example.com")
        assertEquals(LinkProblem.UNSUPPORTED_SCHEME, problem)
    }

    @Test
    fun `rejects target schemes that would escape the tunnel`() {
        for (url in listOf("javascript:alert(1)", "file:///etc/hosts", "content://media/1", "intent://evil#Intent;end")) {
            assertEquals(
                "expected $url to be refused",
                LinkProblem.UNSUPPORTED_URL_SCHEME,
                problemOf("sandguard://open?url=${url.replace(":", "%3A")}"),
            )
        }
    }

    @Test
    fun `rejects an open link without a url`() {
        assertEquals(LinkProblem.MISSING_URL, problemOf("sandguard://open?profile=hq"))
        assertEquals(LinkProblem.MISSING_URL, problemOf("sandguard://open?url=https%3A%2F%2F"))
    }

    @Test
    fun `rejects unknown actions and malformed links`() {
        assertEquals(LinkProblem.UNKNOWN_ACTION, problemOf("sandguard://launch?url=https://example.com"))
        assertEquals(LinkProblem.MALFORMED, problemOf("sandguard:open"))
    }

    @Test
    fun `imports a profile carried inline`() {
        val conf = "[Interface]\nPrivateKey = key\n"
        val encoded = java.util.Base64.getEncoder().encodeToString(conf.toByteArray())

        val fromBase64 = SandGuardLinkParser.parse("sandguard://import?name=hq&conf=$encoded") as SandGuardLink.ImportProfile
        assertEquals(conf, fromBase64.configText)
        assertEquals("hq", fromBase64.name)

        val percentEncoded = "%5BInterface%5D%0APrivateKey%20%3D%20key%0A"
        val fromText = SandGuardLinkParser.parse("sandguard://import?conf=$percentEncoded") as SandGuardLink.ImportProfile
        assertEquals(conf, fromText.configText)
        assertNull(fromText.name)
    }

    @Test
    fun `rejects an import without a usable config`() {
        assertEquals(LinkProblem.MISSING_CONFIG, problemOf("sandguard://import?name=hq"))
        assertEquals(LinkProblem.MISSING_CONFIG, problemOf("sandguard://import?conf=not-a-profile"))
    }

    @Test
    fun `keeps plus signs intact so base64 keys survive`() {
        val conf = "[Interface]\nPrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=\n"
        val parsed = SandGuardLinkParser.parse(
            "sandguard://import?conf=" + conf.replace("[", "%5B").replace("]", "%5D").replace("\n", "%0A"),
        ) as SandGuardLink.ImportProfile

        assertTrue(parsed.configText.contains("QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q="))
    }

    @Test
    fun `builder output round-trips through the parser`() {
        val link = SandGuardLinkBuilder.openLink(
            url = "https://intranet.example/a b?x=1&y=2",
            profileRef = "hq seoul",
            clearBrowsingDataOnExit = true,
            desktopUserAgent = true,
        )

        val parsed = SandGuardLinkParser.parse(link) as SandGuardLink.OpenSession

        assertEquals("https://intranet.example/a b?x=1&y=2", parsed.url)
        assertEquals("hq seoul", parsed.profileRef)
        assertEquals(true, parsed.clearBrowsingDataOnExit)
        assertTrue(parsed.desktopUserAgent)
    }

    private fun problemOf(link: String): LinkProblem =
        runCatching { SandGuardLinkParser.parse(link) }
            .fold(
                onSuccess = { error("expected $link to be rejected, got $it") },
                onFailure = { (it as SandGuardLinkException).problem },
            )
}
