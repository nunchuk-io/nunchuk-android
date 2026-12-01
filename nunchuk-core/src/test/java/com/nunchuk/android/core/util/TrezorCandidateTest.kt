package com.nunchuk.android.core.util

import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrezorCandidateTest {

    @Test
    fun `a hardware key tagged TREZOR is a candidate`() {
        assertTrue(SingleSigner(type = SignerType.HARDWARE, tags = listOf(SignerTag.TREZOR)).isTrezorCandidate)
    }

    @Test
    fun `a key without the TREZOR tag is not a candidate`() {
        assertFalse(SingleSigner(type = SignerType.HARDWARE, tags = listOf(SignerTag.LEDGER)).isTrezorCandidate)
    }

    @Test
    fun `a key of another device carrying a stray TREZOR tag is not a candidate`() {
        listOf(
            SignerType.COLDCARD_NFC,
            SignerType.NFC,
            SignerType.PORTAL_NFC,
            SignerType.SATOCHIP_NFC,
            SignerType.SOFTWARE,
            SignerType.FOREIGN_SOFTWARE,
            SignerType.SERVER,
        ).forEach { type ->
            assertFalse("$type", SingleSigner(type = type, tags = listOf(SignerTag.TREZOR)).isTrezorCandidate)
        }
        assertFalse(
            SingleSigner(type = SignerType.HARDWARE, tags = listOf(SignerTag.TREZOR, SignerTag.COLDCARD)).isTrezorCandidate
        )
    }

    @Test
    fun `the reported wallet keeps only the real Trezor whatever the signer order`() {
        val mistaggedColdcard = SingleSigner(
            name = "COLDCARD (inh.)",
            type = SignerType.COLDCARD_NFC,
            tags = listOf(SignerTag.TREZOR),
            derivationPath = "m/48h/0h/1h/2h",
        )
        val ledger = SingleSigner(name = "Ledger Flex", type = SignerType.HARDWARE, tags = listOf(SignerTag.LEDGER))
        val trezor = SingleSigner(
            name = "Trezor #2",
            type = SignerType.HARDWARE,
            tags = listOf(SignerTag.TREZOR),
            derivationPath = "m/48h/0h/0h/2h",
        )

        assertEquals(listOf(trezor), listOf(mistaggedColdcard, ledger, trezor).filter { it.isTrezorCandidate })
    }
}
