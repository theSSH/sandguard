package com.genivibe.apps.sandguard.core

/**
 * Builds `sandguard://open` links. The app uses it for the "copy link" action so
 * that a link shared into a chat, a bookmark, or a QR code round-trips through
 * [SandGuardLinkParser] unchanged.
 */
object SandGuardLinkBuilder {

    fun openLink(
        url: String,
        profileRef: String? = null,
        clearBrowsingDataOnExit: Boolean? = null,
        desktopUserAgent: Boolean = false,
    ): String {
        val params = buildList {
            add("url" to url)
            profileRef?.let { add("profile" to it) }
            clearBrowsingDataOnExit?.let { add("clear" to if (it) "1" else "0") }
            if (desktopUserAgent) add("desktop" to "1")
        }
        return params.joinToString(
            prefix = "${SandGuardLinkParser.SCHEME}://open?",
            separator = "&",
        ) { (key, value) -> "$key=${encode(value)}" }
    }

    /** Percent-encodes everything outside the unreserved set, `+` included. */
    private fun encode(value: String): String {
        val encoded = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val char = byte.toInt().toChar()
            if (char.isLetterOrDigit() && char.code < 128 || char in "-._~") {
                encoded.append(char)
            } else {
                encoded.append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
        }
        return encoded.toString()
    }
}
