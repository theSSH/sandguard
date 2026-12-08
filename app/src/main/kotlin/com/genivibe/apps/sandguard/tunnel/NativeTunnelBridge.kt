package com.genivibe.apps.sandguard.tunnel

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** The native tunnel (`app/libs/sandguard-proxy.aar`) has not been built. */
class NativeTunnelMissingException : IllegalStateException("sandguard-proxy.aar is not on the classpath")

/** The native tunnel refused to start or failed while running. */
class TunnelFailureException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Talks to the gomobile-generated tunnel.
 *
 * The AAR is a build artefact of `native/build-aar.sh`, so it is reached by name
 * rather than by a compile-time dependency: a fresh checkout still builds, and a
 * missing tunnel surfaces as a clear error instead of traffic quietly escaping
 * the tunnel.
 */
object NativeTunnelBridge {

    const val ENTRY_CLASS = "sandguardproxy.Sandguardproxy"
    const val LOGGER_CLASS = "sandguardproxy.Logger"

    /** Swapped in tests for stand-ins carrying the generated API's signatures. */
    internal var entryClassName: String = ENTRY_CLASS
    internal var loggerClassName: String = LOGGER_CLASS

    private var cachedEntry: Pair<String, Class<*>?>? = null

    private val entry: Class<*>?
        get() {
            cachedEntry?.let { (name, loaded) -> if (name == entryClassName) return loaded }
            val loaded = runCatching { Class.forName(entryClassName) }.getOrNull()
            cachedEntry = entryClassName to loaded
            return loaded
        }

    val isAvailable: Boolean get() = entry != null

    /** Mirrors wireguard-go's own output into logcat and the session log. */
    fun installLogger(sink: (String) -> Unit) {
        val loggerClass = runCatching { Class.forName(loggerClassName) }.getOrNull() ?: return
        val logger = Proxy.newProxyInstance(loggerClass.classLoader, arrayOf(loggerClass)) { _, method, args ->
            if (method.name.equals("log", ignoreCase = true)) {
                sink(args?.firstOrNull()?.toString().orEmpty())
            }
            null
        }
        runCatching { callStatic("setLogger", logger) }
    }

    /**
     * The largest tunnel MTU whose packets still fit inside a path of
     * [outerMtu] bytes. Returns 0 when the native tunnel is not present.
     */
    fun mtuForOuterPath(outerMtu: Int): Int {
        if (!isAvailable) return 0
        // An older AAR simply does not have this function. Losing the clamp is a
        // slower tunnel; throwing here would take the session down with it.
        return runCatching { callStatic("MTUForOuterPath", outerMtu) }
            .getOrNull()
            .let { (it as? Number)?.toInt() ?: 0 }
    }

    /** Validates a profile with the same parser the tunnel uses. */
    fun validate(configText: String) {
        if (!isAvailable) return
        callStatic("validateConfig", configText)
    }

    fun start(
        configText: String,
        verbose: Boolean,
        dialTimeoutMillis: Int = 20_000,
        mtu: Int = 0,
    ): NativeTunnel {
        val entryClass = entry ?: throw NativeTunnelMissingException()

        val options = callStatic("newOptions") ?: throw TunnelFailureException("newOptions returned nothing")
        invoke(options, listOf("setVerbose"), verbose)
        invoke(options, listOf("setDialTimeoutMillis"), dialTimeoutMillis)
        if (mtu > 0) invoke(options, listOf("setMTU"), mtu)

        val tunnel = try {
            entryClass.method(listOf("start"), arity = 2).invoke(null, configText, options)
        } catch (failure: InvocationTargetException) {
            throw TunnelFailureException(failure.cause?.message ?: "tunnel failed to start", failure.cause)
        } ?: throw TunnelFailureException("start returned nothing")

        return NativeTunnel(tunnel)
    }

    private fun callStatic(name: String, vararg args: Any?): Any? {
        val entryClass = entry ?: throw NativeTunnelMissingException()
        val method = entryClass.method(listOf(name), args.size)
        return try {
            method.invoke(null, *coerceAll(method, args))
        } catch (failure: InvocationTargetException) {
            throw TunnelFailureException(failure.cause?.message ?: name, failure.cause)
        }
    }

    internal fun invoke(target: Any, names: List<String>, vararg args: Any?): Any? {
        val method = target.javaClass.method(names, args.size)
        return try {
            method.invoke(target, *coerceAll(method, args))
        } catch (failure: InvocationTargetException) {
            throw TunnelFailureException(failure.cause?.message ?: names.first(), failure.cause)
        }
    }

    /**
     * gomobile lowercases the first letter of a Go method and widens Go's `int`
     * to a Java `long`, so both the name and the argument types are matched
     * loosely instead of assumed.
     */
    private fun Class<*>.method(names: List<String>, arity: Int): Method =
        methods.firstOrNull { candidate ->
            candidate.parameterCount == arity && names.any { it.equals(candidate.name, ignoreCase = true) }
        } ?: throw TunnelFailureException("${names.first()}/$arity is missing from ${this.name}")

    private fun coerceAll(method: Method, args: Array<out Any?>): Array<Any?> =
        Array(args.size) { index -> coerce(args[index], method.parameterTypes[index]) }

    private fun coerce(value: Any?, type: Class<*>): Any? = when {
        value !is Number -> value
        type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> value.toLong()
        type == Integer.TYPE || type == Integer::class.java -> value.toInt()
        else -> value
    }
}

/** A running tunnel: two loopback proxies and the WireGuard device behind them. */
class NativeTunnel internal constructor(private val delegate: Any) {

    /** `http://127.0.0.1:<port>`, ready for `ProxyConfig.addProxyRule`. */
    val proxyUrl: String get() = call("proxyURL").toString()

    val proxyPort: Int get() = (call("proxyPort") as Number).toInt()

    val socksPort: Int get() = (call("socksPort") as Number).toInt()

    val isRunning: Boolean get() = call("running") as? Boolean ?: false

    /** Blocks until the peer answers, so a dead endpoint fails loudly. */
    fun waitForHandshake(timeoutMillis: Int) {
        NativeTunnelBridge.invoke(delegate, listOf("waitForHandshake"), timeoutMillis)
    }

    /** Handshake age and byte counters, for the session sheet. */
    fun stats(): String = call("stats").toString()

    /** Bytes received through the tunnel, sampled to notice a receive stall. */
    val rxBytes: Long get() = (call("rxBytes") as? Number)?.toLong() ?: 0

    val txBytes: Long get() = (call("txBytes") as? Number)?.toLong() ?: 0

    /** Fetches a URL through the tunnel; used to show the exit address. */
    fun probe(url: String, timeoutMillis: Int): String =
        NativeTunnelBridge.invoke(delegate, listOf("probe"), url, timeoutMillis).toString()

    /** Idempotent: the timer, the notification and the user all race to call it. */
    fun stop() {
        runCatching { call("stop") }
    }

    private fun call(name: String): Any? = NativeTunnelBridge.invoke(delegate, listOf(name))
}
