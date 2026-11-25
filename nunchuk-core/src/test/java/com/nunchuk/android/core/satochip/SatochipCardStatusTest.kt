package com.nunchuk.android.core.satochip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.satochip.client.ApplicationStatus
import org.satochip.io.APDUResponse

class SatochipCardStatusTest {

    @Test
    fun `maps setup, seed, 2FA and the PIN counter`() {
        val status = applicationStatus(version(0, 12, 0, 4), pin0 = 5, needs2FA = true, seeded = true, setupDone = true)
            .toSatochipCardStatus()

        assertTrue(status.setupDone)
        assertTrue(status.seeded)
        assertTrue(status.needs2FA)
        assertEquals(5, status.pinRemaining)
        assertEquals("0.12-0.4", status.version)
    }

    @Test
    fun `remaining counter is unsigned`() {
        val status = applicationStatus(version(0, 12, 0, 4), pin0 = 0xFF).toSatochipCardStatus()

        assertEquals(255, status.pinRemaining)
    }

    @Test
    fun `factory reset needs firmware 0_12-0_4`() {
        assertTrue(applicationStatus(version(0, 12, 0, 4)).toSatochipCardStatus().supportsFactoryReset)
        assertTrue(applicationStatus(version(0, 13, 0, 1)).toSatochipCardStatus().supportsFactoryReset)
        assertTrue(applicationStatus(version(1, 0, 0, 0)).toSatochipCardStatus().supportsFactoryReset)
        assertFalse(applicationStatus(version(0, 12, 0, 3)).toSatochipCardStatus().supportsFactoryReset)
        assertFalse(applicationStatus(version(0, 11, 0, 9)).toSatochipCardStatus().supportsFactoryReset)
    }

    @Test
    fun `taproot capabilities come from the card policy`() {
        val legacy = applicationStatus(version(0, 12, 0, 4)).toSatochipCardStatus()
        assertFalse(legacy.supportsTaproot)
        assertFalse(legacy.supportsTaprootMultisig)

        // Taproot tweaking needs applet protocol 0.16, whatever the policy bytes say.
        val v015 = applicationStatus(version(0, 15, 0, 1), extra = ByteArray(5)).toSatochipCardStatus()
        assertFalse(v015.supportsTaproot)
        assertFalse(v015.supportsTaprootMultisig)

        val musig = applicationStatus(version(0, 16, 0, 1), extra = ByteArray(5)).toSatochipCardStatus()
        assertTrue(musig.supportsTaproot)
        assertTrue(musig.supportsTaprootMultisig)
        assertEquals(musig.supportsTaproot, musig.capabilities.supportsTaproot)
        assertEquals(musig.supportsTaprootMultisig, musig.capabilities.supportsTaprootMultisig)

        // MuSig2 policy byte set: single-sig Taproot only.
        val singleSig = applicationStatus(version(0, 16, 0, 1), extra = byteArrayOf(0, 0, 0, 0, 1))
            .toSatochipCardStatus()
        assertTrue(singleSig.supportsTaproot)
        assertFalse(singleSig.supportsTaprootMultisig)
    }

    @Test
    fun `blank card answer means setup not done`() {
        val status = ApplicationStatus(APDUResponse(byteArrayOf(0x9C.toByte(), 0x04))).toSatochipCardStatus()

        assertFalse(status.setupDone)
        assertFalse(status.seeded)
        assertEquals(0, status.pinRemaining)
    }
}

internal fun version(protocolMajor: Int, protocolMinor: Int, appletMajor: Int, appletMinor: Int) =
    intArrayOf(protocolMajor, protocolMinor, appletMajor, appletMinor)

/** GET STATUS data (layout from Satochip-Java's [ApplicationStatus]) with SW 9000. */
internal fun statusResponse(
    version: IntArray,
    pin0: Int = 5,
    needs2FA: Boolean = false,
    seeded: Boolean = false,
    setupDone: Boolean = true,
    extra: ByteArray = ByteArray(0),
): ByteArray {
    val data = byteArrayOf(
        version[0].toByte(), version[1].toByte(), version[2].toByte(), version[3].toByte(),
        pin0.toByte(), 10, 0, 0,
        if (needs2FA) 1 else 0,
        if (seeded) 1 else 0,
        if (setupDone) 1 else 0,
        0, // no secure channel
    ) + extra
    return data + byteArrayOf(0x90.toByte(), 0x00)
}

internal fun applicationStatus(
    version: IntArray,
    pin0: Int = 5,
    needs2FA: Boolean = false,
    seeded: Boolean = false,
    setupDone: Boolean = true,
    extra: ByteArray = ByteArray(0),
) = ApplicationStatus(APDUResponse(statusResponse(version, pin0, needs2FA, seeded, setupDone, extra)))
