package com.nunchuk.android.core.satochip

import com.nunchuk.android.core.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.satochip.client.Constants
import org.satochip.io.APDUException
import org.satochip.io.APDUResponse
import org.satochip.io.BlockedPINException
import org.satochip.io.ResetToFactoryException
import org.satochip.io.WrongPINException
import java.io.IOException

class SatochipErrorMappingTest {

    @Test
    fun `wrong PIN status word carries the remaining attempts`() {
        val error = swToSatochipException(APDUResponse.SW_WRONG_PIN_MASK or 3, resetSupported = true)

        assertEquals(3, (error as SatochipException.IncorrectPin).remaining)
        assertEquals(1, (swToSatochipException(0x63C1, true) as SatochipException.IncorrectPin).remaining)
        assertEquals(15, (swToSatochipException(0x63CF, true) as SatochipException.IncorrectPin).remaining)
    }

    @Test
    fun `wrong PIN with no attempts left is blocked`() {
        val error = swToSatochipException(APDUResponse.SW_WRONG_PIN_MASK, resetSupported = true)

        assertTrue((error as SatochipException.PinBlocked).resetSupported)
    }

    @Test
    fun `blocked PIN status word keeps the reset capability`() {
        val supported = swToSatochipException(APDUResponse.SW_BLOCKED_PIN, resetSupported = true)
        val unsupported = swToSatochipException(Constants.SW_IDENTITY_BLOCKED.toInt() and 0xFFFF, resetSupported = false)

        assertTrue((supported as SatochipException.PinBlocked).resetSupported)
        assertEquals(false, (unsupported as SatochipException.PinBlocked).resetSupported)
    }

    @Test
    fun `factory reset status word`() {
        assertTrue(swToSatochipException(APDUResponse.SW_FACTORY_RESET, true) is SatochipException.CardReset)
    }

    @Test
    fun `other status words are not typed`() {
        assertNull(swToSatochipException(APDUResponse.SW_OK, true))
        assertNull(swToSatochipException(0x6A82, true))
        assertNull(swToSatochipException(Constants.SW_BIP32_UNINITIALIZED_SEED.toInt() and 0xFFFF, true))
        // 0x63 with another low nibble pattern is not a PIN counter.
        assertNull(swToSatochipException(0x6300, true))
    }

    @Test
    fun `Satochip-Java exceptions map to typed errors`() {
        assertEquals(2, (WrongPINException(2).toSatochipExceptionOrNull(true) as SatochipException.IncorrectPin).remaining)
        assertTrue(WrongPINException(0).toSatochipExceptionOrNull(true) is SatochipException.PinBlocked)
        assertTrue(BlockedPINException().toSatochipExceptionOrNull(false) is SatochipException.PinBlocked)
        assertTrue(ResetToFactoryException().toSatochipExceptionOrNull(true) is SatochipException.CardReset)
        assertTrue(APDUException(0x63C4, "x").toSatochipExceptionOrNull(true) is SatochipException.IncorrectPin)
        assertTrue(IOException("Tag was lost.").toSatochipExceptionOrNull(true) is SatochipException.CardLost)
        assertNull(APDUException(0x6A80, "x").toSatochipExceptionOrNull(true))
        assertNull(IllegalStateException().toSatochipExceptionOrNull(true))
    }

    @Test
    fun `typed errors pass through`() {
        val error = SatochipException.NotSatochip()

        assertSame(error, error.toSatochipExceptionOrNull(true))
    }

    @Test
    fun `card lost, 2FA and not-a-Satochip get a toast message, PIN errors do not`() {
        assertEquals(R.string.nc_satochip_read_failed, SatochipException.CardLost().satochipErrorMessageRes())
        assertEquals(R.string.nc_satochip_2fa_unsupported, SatochipException.TwoFactorUnsupported().satochipErrorMessageRes())
        assertEquals(R.string.nc_satochip_not_satochip, SatochipException.NotSatochip().satochipErrorMessageRes())
        assertNull(SatochipException.PinBlocked(true).satochipErrorMessageRes())
        assertNull(SatochipException.IncorrectPin(2).satochipErrorMessageRes())
        assertNull(IllegalStateException().satochipErrorMessageRes())
    }

    @Test
    fun `label errors map to their messages`() {
        assertEquals(R.string.nc_satochip_label_unreadable, SatochipException.LabelUnreadable().satochipKeyErrorMessageRes())
        assertEquals(
            R.string.nc_satochip_label_too_long,
            SatochipException.InvalidLabel(SatochipPinValidator.LabelError.TOO_LONG).satochipKeyErrorMessageRes(),
        )
        assertEquals(
            R.string.nc_satochip_label_reserved,
            SatochipException.InvalidLabel(SatochipPinValidator.LabelError.RESERVED).satochipKeyErrorMessageRes(),
        )
    }
}
