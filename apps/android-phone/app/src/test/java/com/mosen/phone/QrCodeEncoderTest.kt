package com.mosen.phone

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeEncoderTest {
    @Test
    fun encodesPairingUrlIntoExpectedVersionAndFinderPatterns() {
        val url = "https://app.hermespet.cc/api/phone-terminal/pair?code=482910"
        val matrix = QrCodeEncoder.encode(url)
        // 60 UTF-8 bytes fits cleanly into QR Version 4 (ECC M capacity = 62 bytes, 33x33 modules).
        assertEquals(4, matrix.version)
        assertEquals(33, matrix.size)

        // Exact module-for-module parity with the production ISO/IEC 18004 reference encoder (qr-svg.ts).
        val bits = buildString(matrix.modules.size) {
            for (dark in matrix.modules) append(if (dark) '1' else '0')
        }
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(bits.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals("99e779a90c1a5bc0942158ec0291f19437577d32029d00c16c31b65b2fbb532e", sha)

        // Verify all 3 finder pattern centers & borders + dark module.
        fun assertFinder(top: Int, left: Int) {
            assertTrue(matrix.isDark(top, left))
            assertTrue(matrix.isDark(top + 3, left + 3))
            assertFalse(matrix.isDark(top + 1, left + 1))
            assertTrue(matrix.isDark(top + 6, left + 6))
        }
        assertFinder(0, 0)
        assertFinder(0, matrix.size - 7)
        assertFinder(matrix.size - 7, 0)
        assertTrue(matrix.isDark(matrix.size - 8, 8))
    }

    @Test
    fun supportsLongSelfHostedUrlsUpToVersion10() {
        val longUrl = "https://self-hosted-mosen.internal.company.example/api/phone-terminal/pair?code=991042"
        val matrix = QrCodeEncoder.encode(longUrl)
        assertTrue(matrix.version in 5..10)
        assertEquals(matrix.version * 4 + 17, matrix.size)
    }

    @Test
    fun normalizesServerUrlsCleanly() {
        assertEquals("https://app.hermespet.cc", TerminalPrefs.normalizeServerUrl("app.hermespet.cc/"))
        assertEquals("https://mosen.example", TerminalPrefs.normalizeServerUrl("  https://mosen.example/// "))
        assertEquals("", TerminalPrefs.normalizeServerUrl("   "))
    }
}
