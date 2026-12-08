package com.genivibe.apps.sandguard.core

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 6238 time-based one-time passwords.
 *
 * The app stores only the shared secret; everything else is fixed to what
 * virtually every site issues: HMAC-SHA1, six digits, a thirty second step.
 */
object Totp {

    const val DIGITS: Int = 6
    const val PERIOD_SECONDS: Int = 30

    private const val ALGORITHM = "HmacSHA1"

    /** The code valid at [timeMillis] (wall clock, as the server sees it). */
    fun code(secret: String, timeMillis: Long, digits: Int = DIGITS, periodSeconds: Int = PERIOD_SECONDS): String {
        require(digits in 6..10) { "unsupported digit count: $digits" }
        require(periodSeconds > 0) { "period must be positive" }

        val counter = Math.floorDiv(timeMillis / 1000, periodSeconds.toLong())
        val message = ByteArray(8)
        for (index in 7 downTo 0) {
            message[index] = (counter ushr ((7 - index) * 8)).toByte()
        }

        val mac = Mac.getInstance(ALGORITHM).apply {
            init(SecretKeySpec(decodeBase32(secret), ALGORITHM))
        }
        val hash = mac.doFinal(message)

        // Dynamic truncation, RFC 4226 section 5.3.
        val offset = (hash[hash.size - 1].toInt() and 0x0F)
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)

        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return (binary % modulus).toString().padStart(digits, '0')
    }

    /** How long the current code stays valid, for the countdown next to it. */
    fun secondsRemaining(timeMillis: Long, periodSeconds: Int = PERIOD_SECONDS): Int =
        (periodSeconds - Math.floorMod(timeMillis / 1000, periodSeconds.toLong())).toInt()

    fun isValidSecret(secret: String): Boolean =
        runCatching { decodeBase32(secret) }.map { it.isNotEmpty() }.getOrDefault(false)

    /**
     * Decodes a base32 secret as issuers write it: spaces and lower case are
     * common in the strings people copy out of a setup page, and the trailing
     * padding is often missing.
     */
    fun decodeBase32(secret: String): ByteArray {
        val cleaned = secret.filterNot { it == ' ' || it == '-' || it == '=' }.uppercase()
        require(cleaned.isNotEmpty()) { "the secret is empty" }

        val bytes = java.io.ByteArrayOutputStream(cleaned.length * 5 / 8)
        var buffer = 0
        var bitsInBuffer = 0
        for (character in cleaned) {
            val value = ALPHABET.indexOf(character)
            require(value >= 0) { "'$character' is not a base32 character" }
            buffer = (buffer shl 5) or value
            bitsInBuffer += 5
            if (bitsInBuffer >= 8) {
                bitsInBuffer -= 8
                bytes.write((buffer ushr bitsInBuffer) and 0xFF)
            }
        }
        val decoded = bytes.toByteArray()
        require(decoded.isNotEmpty()) { "the secret is too short" }
        return decoded
    }

    /** Pulls the secret out of an `otpauth://totp/...` URI, for QR or paste import. */
    fun secretFromUri(uri: String): String? {
        if (!uri.startsWith("otpauth://totp", ignoreCase = true)) return null
        val query = uri.substringAfter('?', "")
        for (pair in query.split('&')) {
            val (key, value) = pair.split('=', limit = 2).let { it.first() to it.getOrNull(1).orEmpty() }
            if (key.equals("secret", ignoreCase = true) && value.isNotBlank()) return value
        }
        return null
    }

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
}
