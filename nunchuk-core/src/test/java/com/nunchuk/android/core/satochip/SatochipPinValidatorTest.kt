package com.nunchuk.android.core.satochip

import com.nunchuk.android.core.satochip.SatochipPinValidator.PinError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipPinValidatorTest {

    @Test
    fun `length bounds are 4 to 16`() {
        assertEquals(PinError.TOO_SHORT, SatochipPinValidator.validate("abc"))
        assertNull(SatochipPinValidator.validate("abcd"))
        assertNull(SatochipPinValidator.validate("a".repeat(16)))
        assertEquals(PinError.TOO_LONG, SatochipPinValidator.validate("a".repeat(17)))
        assertEquals(PinError.TOO_SHORT, SatochipPinValidator.validate(""))
    }

    @Test
    fun `accepts every printable ASCII character`() {
        assertNull(SatochipPinValidator.validate("Ab1 ~!@"))
        assertNull(SatochipPinValidator.validate(" !\"#$%&'()*+,-./"))
        assertTrue(SatochipPinValidator.isValidPin("0000"))
    }

    @Test
    fun `rejects non ASCII and control characters`() {
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("piné1"))
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("１２３４"))
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("12\n34"))
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("12\t34"))
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("1234\u007F"))
        assertEquals(PinError.INVALID_CHARACTERS, SatochipPinValidator.validate("🔑🔑"))
        assertFalse(SatochipPinValidator.isValidPin("pinñ"))
    }

    @Test
    fun `confirm field must match`() {
        assertNull(SatochipPinValidator.validate("abcd1234", "abcd1234"))
        assertEquals(PinError.MISMATCH, SatochipPinValidator.validate("abcd1234", "abcd1235"))
        assertEquals(PinError.MISMATCH, SatochipPinValidator.validate("abcd", "ABCD"))
        // The PIN's own error wins over a mismatch.
        assertEquals(PinError.TOO_SHORT, SatochipPinValidator.validate("abc", "abcd"))
    }

    @Test
    fun `label is limited to 64 UTF-8 bytes`() {
        assertTrue(SatochipPinValidator.isValidLabel(""))
        assertTrue(SatochipPinValidator.isValidLabel("a".repeat(64)))
        assertFalse(SatochipPinValidator.isValidLabel("a".repeat(65)))
        // "é" is 2 bytes: 32 fit, 33 do not.
        assertTrue(SatochipPinValidator.isValidLabel("é".repeat(32)))
        assertFalse(SatochipPinValidator.isValidLabel("é".repeat(33)))
    }

    @Test
    fun `passphrase may use any Basic Multilingual Plane character but no emoji or NUL`() {
        assertTrue(SatochipPinValidator.isSupportedPassphrase(""))
        assertTrue(SatochipPinValidator.isSupportedPassphrase("correct horse battery staple"))
        assertTrue(SatochipPinValidator.isSupportedPassphrase("ñandú Größe 日本語 ☃"))
        assertFalse(SatochipPinValidator.isSupportedPassphrase("pass\uD83D\uDE00"))
        assertFalse(SatochipPinValidator.isSupportedPassphrase("\uD800"))
        assertFalse(SatochipPinValidator.isSupportedPassphrase("a\u0000b"))
    }
}
