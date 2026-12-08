package com.genivibe.apps.sandguard.core

/**
 * Parses `sandguard://` links.
 *
 * This is deliberately free of Android types: the deep link rules are the part
 * of the app most worth unit testing, and they are the part an attacker-supplied
 * link reaches first.
 */
object SandGuardLinkParser {

    const val SCHEME: String = "sandguard"

    private const val ACTION_OPEN = "open"
    private const val ACTION_IMPORT = "import"

    private val allowedTargetSchemes = setOf("http", "https")

    fun parse(link: String): SandGuardLink {
        val trimmed = link.trim()
        val schemeSeparator = trimmed.indexOf("://")
        if (schemeSeparator <= 0) {
            throw SandGuardLinkException(LinkProblem.MALFORMED, "expected $SCHEME://<action>?...")
        }
        val scheme = trimmed.substring(0, schemeSeparator)
        if (!scheme.equals(SCHEME, ignoreCase = true)) {
            throw SandGuardLinkException(LinkProblem.UNSUPPORTED_SCHEME, scheme)
        }

        val rest = trimmed.substring(schemeSeparator + 3)
        val queryStart = rest.indexOf('?')
        val action = (if (queryStart < 0) rest else rest.substring(0, queryStart))
            .trim('/')
            .lowercase()
        val query = if (queryStart < 0) "" else rest.substring(queryStart + 1)
        val params = parseQuery(query)

        return when (action) {
            ACTION_OPEN -> parseOpen(params)
            ACTION_IMPORT -> parseImport(params)
            "" -> throw SandGuardLinkException(LinkProblem.UNKNOWN_ACTION, "no action in the link")
            else -> throw SandGuardLinkException(LinkProblem.UNKNOWN_ACTION, action)
        }
    }

    private fun parseOpen(params: Map<String, String>): SandGuardLink.OpenSession {
        val url = params["url"]?.trim().orEmpty()
        if (url.isEmpty()) {
            throw SandGuardLinkException(LinkProblem.MISSING_URL, "url is required")
        }
        val targetScheme = url.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (targetScheme !in allowedTargetSchemes) {
            // javascript:, intent:, file: and content: would run against the app
            // itself rather than through the tunnel.
            throw SandGuardLinkException(
                LinkProblem.UNSUPPORTED_URL_SCHEME,
                if (targetScheme.isEmpty()) url else targetScheme,
            )
        }
        if (url.substringAfter("://").isEmpty()) {
            throw SandGuardLinkException(LinkProblem.MISSING_URL, "url has no host")
        }

        return SandGuardLink.OpenSession(
            url = url,
            profileRef = params["profile"]?.trim()?.ifEmpty { null },
            clearBrowsingDataOnExit = params["clear"]?.let(::parseBoolean),
            desktopUserAgent = params["desktop"]?.let(::parseBoolean) ?: false,
        )
    }

    private fun parseImport(params: Map<String, String>): SandGuardLink.ImportProfile {
        val configText = params["conf"]?.takeIf { it.isNotBlank() }
            ?: throw SandGuardLinkException(LinkProblem.MISSING_CONFIG, "conf is required")
        return SandGuardLink.ImportProfile(
            name = params["name"]?.trim()?.ifEmpty { null },
            configText = decodeConfig(configText),
        )
    }

    // A `timeout` in a link written before sessions stopped having one is
    // read and ignored rather than refused: the link still says what it is
    // for, and refusing it would break something somebody wrote down.

    private fun parseBoolean(raw: String): Boolean =
        raw.trim().lowercase() in setOf("1", "true", "yes", "on")

    /** A profile pushed through a link may be percent-encoded or base64. */
    private fun decodeConfig(value: String): String {
        if (value.contains("[Interface]", ignoreCase = true)) return value
        val decoded = runCatching {
            String(java.util.Base64.getDecoder().decode(value.trim()), Charsets.UTF_8)
        }.getOrElse {
            throw SandGuardLinkException(LinkProblem.MISSING_CONFIG, "conf is neither a wg-quick file nor base64")
        }
        if (!decoded.contains("[Interface]", ignoreCase = true)) {
            throw SandGuardLinkException(LinkProblem.MISSING_CONFIG, "conf does not look like a wg-quick file")
        }
        return decoded
    }

    /**
     * Percent-decodes a query string. `+` is left alone on purpose: it is a
     * literal character in base64 profiles and in WireGuard keys, and turning it
     * into a space corrupts them.
     */
    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val params = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val separator = pair.indexOf('=')
            val (rawKey, rawValue) = if (separator < 0) {
                pair to ""
            } else {
                pair.substring(0, separator) to pair.substring(separator + 1)
            }
            val key = percentDecode(rawKey).lowercase()
            if (key.isEmpty()) continue
            params.putIfAbsent(key, percentDecode(rawValue))
        }
        return params
    }

    private fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val input = value.toByteArray(Charsets.UTF_8)
        val decoded = java.io.ByteArrayOutputStream(input.size)
        var index = 0
        while (index < input.size) {
            val byte = input[index]
            if (byte == PERCENT && index + 2 < input.size) {
                val hex = String(input, index + 1, 2, Charsets.US_ASCII).toIntOrNull(16)
                if (hex != null) {
                    decoded.write(hex)
                    index += 3
                    continue
                }
            }
            decoded.write(byte.toInt())
            index++
        }
        return decoded.toString(Charsets.UTF_8.name())
    }

    private val PERCENT = '%'.code.toByte()
}
