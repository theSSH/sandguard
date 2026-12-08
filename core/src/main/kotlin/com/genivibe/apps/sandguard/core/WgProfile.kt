package com.genivibe.apps.sandguard.core

/** Facts about a wg-quick profile that are safe to show in the UI. */
data class WgProfileFacts(
    val addresses: List<String>,
    val dnsServers: List<String>,
    val endpoints: List<String>,
    val allowedIps: List<String>,
    val peerCount: Int,
    val hasPresharedKey: Boolean,
    val mtu: Int?,
) {
    /** Everything routes through the tunnel, so the whole page load is proxied. */
    val routesEverything: Boolean
        get() = allowedIps.any { it == "0.0.0.0/0" || it == "::/0" }

    fun summary(): String = buildString {
        append(addresses.joinToString(", "))
        if (endpoints.isNotEmpty()) {
            append(" → ")
            append(endpoints.joinToString(", "))
        }
    }
}

/** What is wrong with a profile the user tried to import. */
enum class ProfileProblem {
    NOT_A_CONFIG,
    MISSING_PRIVATE_KEY,
    MISSING_ADDRESS,
    MISSING_PEER,
    MISSING_PUBLIC_KEY,
    MISSING_ENDPOINT,
    MISSING_ALLOWED_IPS,
    INVALID_KEY,
}

class ProfileException(val problem: ProfileProblem, detail: String) :
    IllegalArgumentException("$problem: $detail")

/**
 * Reads wg-quick profiles well enough to validate an import, name it, and show
 * what it does — before the native tunnel is asked to run it.
 *
 * The Go side parses the same format for real; this exists so the import screen
 * can reject a mistyped file instantly and without loading the native library.
 */
object WgProfileInspector {

    private val keyPattern = Regex("^[A-Za-z0-9+/]{42}[A-Za-z0-9+/=]{2}$")
    private val secretKeys = setOf("privatekey", "presharedkey")

    fun inspect(configText: String): WgProfileFacts {
        var section = ""
        var privateKey: String? = null
        val addresses = mutableListOf<String>()
        val dnsServers = mutableListOf<String>()
        val endpoints = mutableListOf<String>()
        val allowedIps = mutableListOf<String>()
        var mtu: Int? = null
        var peerCount = 0
        var publicKeys = 0
        var presharedKey = false
        var peersWithAllowedIps = 0

        for (line in configText.lineSequence()) {
            val stripped = line.substringBefore('#').substringBefore(';').trim()
            if (stripped.isEmpty()) continue

            if (stripped.startsWith("[") && stripped.endsWith("]")) {
                section = stripped.substring(1, stripped.length - 1).trim().lowercase()
                if (section == "peer") peerCount++
                continue
            }

            val separator = stripped.indexOf('=')
            if (separator < 0) continue
            val key = stripped.substring(0, separator).trim().lowercase()
            val value = stripped.substring(separator + 1).trim()

            when {
                section == "interface" && key == "privatekey" -> privateKey = value
                section == "interface" && key == "address" -> addresses += splitList(value)
                section == "interface" && key == "dns" -> dnsServers += splitList(value)
                section == "interface" && key == "mtu" -> mtu = value.toIntOrNull()
                section == "peer" && key == "publickey" -> publicKeys++
                section == "peer" && key == "presharedkey" -> presharedKey = true
                section == "peer" && key == "endpoint" -> endpoints += value
                section == "peer" && key == "allowedips" -> {
                    allowedIps += splitList(value)
                    peersWithAllowedIps++
                }
            }

            if (key in secretKeys && value.isNotEmpty() && !keyPattern.matches(value)) {
                throw ProfileException(ProfileProblem.INVALID_KEY, key)
            }
        }

        if (peerCount == 0 && addresses.isEmpty() && privateKey == null) {
            throw ProfileException(ProfileProblem.NOT_A_CONFIG, "no [Interface] section found")
        }
        if (privateKey.isNullOrEmpty()) throw ProfileException(ProfileProblem.MISSING_PRIVATE_KEY, "[Interface]")
        if (addresses.isEmpty()) throw ProfileException(ProfileProblem.MISSING_ADDRESS, "[Interface]")
        if (peerCount == 0) throw ProfileException(ProfileProblem.MISSING_PEER, "no [Peer] section")
        if (publicKeys < peerCount) throw ProfileException(ProfileProblem.MISSING_PUBLIC_KEY, "[Peer]")
        if (endpoints.size < peerCount) throw ProfileException(ProfileProblem.MISSING_ENDPOINT, "[Peer]")
        if (peersWithAllowedIps < peerCount) throw ProfileException(ProfileProblem.MISSING_ALLOWED_IPS, "[Peer]")

        return WgProfileFacts(
            addresses = addresses,
            dnsServers = dnsServers,
            endpoints = endpoints,
            allowedIps = allowedIps,
            peerCount = peerCount,
            hasPresharedKey = presharedKey,
            mtu = mtu,
        )
    }

    fun isValid(configText: String): Boolean = runCatching { inspect(configText) }.isSuccess

    /**
     * Names an imported profile after its file (`hq-seoul.conf` → `hq-seoul`),
     * falling back to the peer endpoint host.
     */
    fun suggestName(fileName: String?, configText: String, taken: Set<String> = emptySet()): String {
        val fromFile = fileName
            ?.substringAfterLast('/')
            ?.removeSuffix(".conf")
            ?.removeSuffix(".txt")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val fromEndpoint = runCatching { inspect(configText) }.getOrNull()
            ?.endpoints
            ?.firstOrNull()
            ?.substringBeforeLast(':')
            ?.trim('[', ']')
        val base = (fromFile ?: fromEndpoint ?: "wireguard").take(40)

        if (base !in taken) return base
        var suffix = 2
        while ("$base $suffix" in taken) suffix++
        return "$base $suffix"
    }

    /** Replaces key material with a placeholder so a profile can be logged or shared. */
    fun redact(configText: String): String = configText.lineSequence().joinToString("\n") { line ->
        val separator = line.indexOf('=')
        if (separator < 0) return@joinToString line
        val key = line.substring(0, separator).trim().lowercase()
        if (key in secretKeys || key == "publickey") {
            "${line.substring(0, separator)}= <redacted>"
        } else {
            line
        }
    }

    private fun splitList(value: String): List<String> =
        value.split(',', ' ', '\t').map(String::trim).filter(String::isNotEmpty)
}
