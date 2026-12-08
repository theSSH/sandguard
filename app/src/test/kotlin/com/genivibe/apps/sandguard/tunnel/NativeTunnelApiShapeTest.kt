package com.genivibe.apps.sandguard.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Checks the bridge's assumptions against the AAR that `native/build-aar.sh`
 * generates. The classes are loaded without initialising them, because their
 * static initialiser would try to load `libgojni.so`, which only exists for
 * Android ABIs.
 *
 * Skipped (not failed) when the AAR has not been built.
 */
class NativeTunnelApiShapeTest {

    /**
     * The same lookup the bridge performs: gomobile lower-cases the leading
     * letters of a Go name, and how many of them it takes is not worth
     * guessing (MTUForOuterPath becomes mtuForOuterPath, ProxyURL becomes
     * proxyURL).
     */
    private fun Class<*>.methodNamed(name: String, arity: Int): java.lang.reflect.Method =
        methods.firstOrNull { it.name.equals(name, ignoreCase = true) && it.parameterCount == arity }
            ?: error("$name/$arity is missing from ${this.name}")

    private fun load(name: String): Class<*>? =
        runCatching { Class.forName(name, false, javaClass.classLoader) }.getOrNull()

    @Test
    fun `the generated entry point exposes what the bridge calls`() {
        val entry = load(NativeTunnelBridge.ENTRY_CLASS)
        assumeTrue("sandguard-proxy.aar has not been built", entry != null)
        requireNotNull(entry)

        val tunnel = requireNotNull(load("sandguardproxy.Tunnel"))
        val options = requireNotNull(load("sandguardproxy.Options"))
        val logger = requireNotNull(load(NativeTunnelBridge.LOGGER_CLASS))

        assertEquals(tunnel, entry.getMethod("start", String::class.java, options).returnType)
        assertEquals(options, entry.getMethod("newOptions").returnType)
        entry.getMethod("setLogger", logger)
        // Every call the bridge makes belongs here: a stale AAR is a runtime
        // failure on a phone, and this is the only place that can see it first.
        assertEquals(java.lang.Long.TYPE, entry.methodNamed("MTUForOuterPath", arity = 1).returnType)
        entry.getMethod("validateConfig", String::class.java)
        entry.getMethod("configSummary", String::class.java)

        assertEquals(String::class.java, tunnel.getMethod("proxyURL").returnType)
        assertEquals(java.lang.Long.TYPE, tunnel.getMethod("proxyPort").returnType)
        assertEquals(java.lang.Long.TYPE, tunnel.getMethod("socksPort").returnType)
        assertEquals(java.lang.Boolean.TYPE, tunnel.getMethod("running").returnType)
        assertEquals(String::class.java, tunnel.getMethod("stats").returnType)
        tunnel.getMethod("stop")
        tunnel.getMethod("waitForHandshake", java.lang.Long.TYPE)
        tunnel.getMethod("probe", String::class.java, java.lang.Long.TYPE)

        options.getMethod("setVerbose", java.lang.Boolean.TYPE)
        options.getMethod("setMTU", java.lang.Long.TYPE)
        options.getMethod("setDialTimeoutMillis", java.lang.Long.TYPE)
        options.getMethod("setProxyPort", java.lang.Long.TYPE)
        options.getMethod("setSocksPort", java.lang.Long.TYPE)

        assertTrue(logger.isInterface)
        logger.getMethod("log", String::class.java)
    }
}
