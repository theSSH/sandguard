package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WgProfileInspectorTest {

    private val conf = """
        # hq exit
        [Interface]
        PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=
        Address = 10.7.0.2/32, fd00:7::2/128
        DNS = 1.1.1.1
        MTU = 1380

        [Peer]
        PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
        PresharedKey = 6O0nS3lqTPTFdEeShmXJmZ5C5xUdlmZ+Xbcvr45yh2c=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = vpn.example.com:51820
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun `reads the facts the import screen shows`() {
        val facts = WgProfileInspector.inspect(conf)

        assertEquals(listOf("10.7.0.2/32", "fd00:7::2/128"), facts.addresses)
        assertEquals(listOf("1.1.1.1"), facts.dnsServers)
        assertEquals(listOf("vpn.example.com:51820"), facts.endpoints)
        assertEquals(1, facts.peerCount)
        assertEquals(1380, facts.mtu)
        assertTrue(facts.hasPresharedKey)
        assertTrue(facts.routesEverything)
        assertEquals("10.7.0.2/32, fd00:7::2/128 → vpn.example.com:51820", facts.summary())
    }

    @Test
    fun `flags a split tunnel profile`() {
        val facts = WgProfileInspector.inspect(conf.replace("AllowedIPs = 0.0.0.0/0, ::/0", "AllowedIPs = 10.7.0.0/24"))
        assertFalse(facts.routesEverything)
    }

    @Test
    fun `rejects incomplete profiles with a reason`() {
        val cases = mapOf(
            ProfileProblem.NOT_A_CONFIG to "just some text\n",
            ProfileProblem.MISSING_PRIVATE_KEY to conf.replace(Regex("PrivateKey.*"), ""),
            ProfileProblem.MISSING_ADDRESS to conf.replace(Regex("Address.*"), ""),
            ProfileProblem.MISSING_PEER to conf.substringBefore("[Peer]"),
            ProfileProblem.MISSING_PUBLIC_KEY to conf.replace(Regex("PublicKey.*"), ""),
            ProfileProblem.MISSING_ENDPOINT to conf.replace(Regex("Endpoint.*"), ""),
            ProfileProblem.MISSING_ALLOWED_IPS to conf.replace(Regex("AllowedIPs.*"), ""),
            ProfileProblem.INVALID_KEY to conf.replace(Regex("PrivateKey.*"), "PrivateKey = tooshort"),
        )

        for ((problem, text) in cases) {
            val thrown = runCatching { WgProfileInspector.inspect(text) }.exceptionOrNull()
            assertTrue("expected $problem, got $thrown", thrown is ProfileException)
            assertEquals(problem, (thrown as ProfileException).problem)
        }
    }

    @Test
    fun `isValid mirrors inspect without throwing`() {
        assertTrue(WgProfileInspector.isValid(conf))
        assertFalse(WgProfileInspector.isValid("nonsense"))
    }

    @Test
    fun `names an import after its file and avoids collisions`() {
        assertEquals("hq-seoul", WgProfileInspector.suggestName("content://downloads/hq-seoul.conf", conf))
        assertEquals("hq-seoul 2", WgProfileInspector.suggestName("hq-seoul.conf", conf, taken = setOf("hq-seoul")))
        assertEquals("hq-seoul 3", WgProfileInspector.suggestName("hq-seoul.conf", conf, taken = setOf("hq-seoul", "hq-seoul 2")))
    }

    @Test
    fun `falls back to the endpoint host when there is no file name`() {
        assertEquals("vpn.example.com", WgProfileInspector.suggestName(null, conf))
    }

    @Test
    fun `redaction keeps the shape but drops the keys`() {
        val redacted = WgProfileInspector.redact(conf)

        assertFalse(redacted.contains("QMuT5Ov"))
        assertFalse(redacted.contains("6O0nS3lq"))
        assertFalse(redacted.contains("xTIBA5rb"))
        assertTrue(redacted.contains("Endpoint = vpn.example.com:51820"))
        assertTrue(redacted.contains("PrivateKey = <redacted>"))
    }
}
