package com.nunchuk.android.core.satochip

import io.mockk.mockk
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Optional

class SatochipCardModuleTest {
    private val nfc = NfcSatochipCardConnector()

    @Test
    fun `without an override the NFC connector is used`() {
        assertSame(nfc, SatochipCardModule.connector(Optional.empty(), nfc))
    }

    @Test
    fun `an override bound by the build type replaces the NFC connector`() {
        val override = mockk<SatochipCardConnector>()
        assertSame(override, SatochipCardModule.connector(Optional.of(override), nfc))
    }
}
