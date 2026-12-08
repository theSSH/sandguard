package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpTest {

    /** The RFC 6238 appendix B secret: ASCII "12345678901234567890" in base32. */
    private val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun `matches the RFC 6238 vectors for SHA1`() {
        val vectors = mapOf(
            59L to "94287082",
            1111111109L to "07081804",
            1111111111L to "14050471",
            1234567890L to "89005924",
            2000000000L to "69279037",
            20000000000L to "65353130",
        )
        for ((seconds, expected) in vectors) {
            assertEquals(
                "T=$seconds",
                expected,
                Totp.code(rfcSecret, seconds * 1000, digits = 8),
            )
        }
    }

    @Test
    fun `six digits is the last six of the vector`() {
        assertEquals("287082", Totp.code(rfcSecret, 59_000))
        assertEquals("050471", Totp.code(rfcSecret, 1111111111L * 1000))
    }

    @Test
    fun `the code holds for a whole period and then changes`() {
        val start = 1_700_000_010L * 1000
        val atStart = Totp.code(rfcSecret, start)

        assertEquals(atStart, Totp.code(rfcSecret, start + 19_000))
        assertTrue(atStart != Totp.code(rfcSecret, start + 31_000))
    }

    @Test
    fun `seconds remaining counts down inside the period`() {
        assertEquals(30, Totp.secondsRemaining(1_700_000_010L * 1000))
        assertEquals(20, Totp.secondsRemaining(1_700_000_020L * 1000))
        assertEquals(1, Totp.secondsRemaining(1_700_000_039L * 1000))
    }

    @Test
    fun `accepts secrets the way sites print them`() {
        val spaced = "gezd gnbv gy3t qojq gezd gnbv gy3t qojq"
        assertEquals(Totp.code(rfcSecret, 59_000), Totp.code(spaced, 59_000))

        val padded = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ===="
        assertEquals(Totp.code(rfcSecret, 59_000), Totp.code(padded, 59_000))
    }

    @Test
    fun `rejects secrets that are not base32`() {
        assertFalse(Totp.isValidSecret("not base32 !!"))
        assertFalse(Totp.isValidSecret(""))
        assertTrue(Totp.isValidSecret(rfcSecret))
    }

    @Test
    fun `reads a secret out of an otpauth uri`() {
        val uri = "otpauth://totp/Example:alice@example.com?secret=$rfcSecret&issuer=Example&digits=6"
        assertEquals(rfcSecret, Totp.secretFromUri(uri))
        assertNull(Totp.secretFromUri("https://example.com"))
    }
}
