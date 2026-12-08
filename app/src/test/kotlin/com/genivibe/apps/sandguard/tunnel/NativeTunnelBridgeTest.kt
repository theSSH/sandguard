package com.genivibe.apps.sandguard.tunnel

import com.genivibe.apps.sandguard.tunnel.fake.FakeEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The bridge reaches the tunnel by name, so these tests pin it to the shape
 * gomobile actually generates: `long` ports, `throws Exception`, and the
 * lower-cased first letter of every Go method.
 *
 * [NativeTunnelApiShapeTest] checks that shape against the real AAR when one has
 * been built.
 */
class NativeTunnelBridgeTest {

    @Before
    fun useTheStandIn() {
        FakeEntry.reset()
        NativeTunnelBridge.entryClassName = FAKE_ENTRY
        NativeTunnelBridge.loggerClassName = FAKE_LOGGER
    }

    @After
    fun restore() {
        NativeTunnelBridge.entryClassName = NativeTunnelBridge.ENTRY_CLASS
        NativeTunnelBridge.loggerClassName = NativeTunnelBridge.LOGGER_CLASS
    }

    @Test
    fun `start passes the configuration and the options through`() {
        val tunnel = NativeTunnelBridge.start(CONFIG, verbose = true, dialTimeoutMillis = 9_000)

        assertEquals(CONFIG, FakeEntry.lastConfig)
        assertTrue(FakeEntry.lastOptions.verbose)
        // Go's int arrives as a Java long: the bridge must widen, not fail.
        assertEquals(9_000L, FakeEntry.lastOptions.dialTimeoutMillis)
        assertEquals("http://127.0.0.1:42001", tunnel.proxyUrl)
        assertEquals(42001, tunnel.proxyPort)
        assertEquals(42002, tunnel.socksPort)
        assertTrue(tunnel.isRunning)
        assertTrue(tunnel.stats().startsWith("handshake"))
    }

    @Test
    fun `waitForHandshake widens its timeout`() {
        val tunnel = NativeTunnelBridge.start(CONFIG, verbose = false)

        tunnel.waitForHandshake(12_000)

        assertEquals(12_000L, FakeEntry.lastTunnel.handshakeWaitMillis)
    }

    @Test
    fun `a failing handshake surfaces the tunnel's own message`() {
        val tunnel = NativeTunnelBridge.start(CONFIG, verbose = false)
        FakeEntry.lastTunnel.handshakeError = "no WireGuard handshake within 12000ms"

        val failure = runCatching { tunnel.waitForHandshake(12_000) }.exceptionOrNull()

        assertTrue(failure is TunnelFailureException)
        assertEquals("no WireGuard handshake within 12000ms", failure?.message)
    }

    @Test
    fun `a refused configuration surfaces as a tunnel failure`() {
        FakeEntry.startError = "[Interface] Address is missing"

        val failure = runCatching { NativeTunnelBridge.start(CONFIG, verbose = false) }.exceptionOrNull()

        assertTrue(failure is TunnelFailureException)
        assertEquals("[Interface] Address is missing", failure?.message)
    }

    @Test
    fun `stop is idempotent because the timer and the user both call it`() {
        val tunnel = NativeTunnelBridge.start(CONFIG, verbose = false)

        tunnel.stop()
        tunnel.stop()

        assertTrue(FakeEntry.lastTunnel.stopped)
        assertFalse(tunnel.isRunning)
    }

    @Test
    fun `probe reaches the tunnel`() {
        val tunnel = NativeTunnelBridge.start(CONFIG, verbose = false)

        val address = tunnel.probe("https://api.ipify.org", 8_000)

        assertEquals("203.0.113.9", address)
        assertEquals("https://api.ipify.org", FakeEntry.lastTunnel.probedUrl)
    }

    @Test
    fun `the logger sink receives what the tunnel logs`() {
        val logged = mutableListOf<String>()

        NativeTunnelBridge.installLogger { logged += it }
        FakeEntry.logger.log("tunnel up")

        assertEquals(listOf("tunnel up"), logged)
    }

    @Test
    fun `validation refuses a profile the tunnel would reject`() {
        NativeTunnelBridge.validate(CONFIG)

        val failure = runCatching { NativeTunnelBridge.validate("nonsense") }.exceptionOrNull()

        assertTrue(failure is TunnelFailureException)
    }

    @Test
    fun `a missing tunnel is reported, not guessed at`() {
        NativeTunnelBridge.entryClassName = "sandguardproxy.NotBuiltYet"

        assertFalse(NativeTunnelBridge.isAvailable)
        assertTrue(
            runCatching { NativeTunnelBridge.start(CONFIG, verbose = false) }.exceptionOrNull()
                is NativeTunnelMissingException,
        )
    }

    private companion object {
        const val FAKE_ENTRY = "com.genivibe.apps.sandguard.tunnel.fake.FakeEntry"
        const val FAKE_LOGGER = "com.genivibe.apps.sandguard.tunnel.fake.FakeLogger"
        const val CONFIG = "[Interface]\nPrivateKey = key\n"
    }
}
