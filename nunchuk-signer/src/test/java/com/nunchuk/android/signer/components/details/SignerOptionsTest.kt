package com.nunchuk.android.signer.components.details

import com.nunchuk.android.signer.components.details.model.SingerOption
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignerOptionsTest {
    private fun options(type: SignerType?, canSignMessage: Boolean = true, canQrUnlock: Boolean = false, canExportXpub: Boolean = false) =
        signerOptions(type, canSignMessage, canQrUnlock, canExportXpub).map { it.first }

    @Test
    fun `Satochip menu follows the design order`() {
        assertEquals(
            listOf(
                SingerOption.SIGN_MESSAGE,
                SingerOption.TOP_UP,
                SingerOption.CHANGE_CVC,
                SingerOption.CHANGE_LABEL,
                SingerOption.RESET_SEED,
                SingerOption.FACTORY_RESET,
                SingerOption.REMOVE_KEY,
            ),
            options(SignerType.SATOCHIP_NFC),
        )
    }

    @Test
    fun `Satochip menu ignores the options of other key types`() {
        val options = options(SignerType.SATOCHIP_NFC, canSignMessage = false, canQrUnlock = true, canExportXpub = true)

        assertFalse(SingerOption.SIGN_MESSAGE in options)
        assertFalse(SingerOption.QR_UNLOCK in options)
        assertFalse(SingerOption.BACKUP_KEY in options)
    }

    @Test
    fun `Satochip menu offers Export XPUB after Sign message`() {
        assertEquals(
            listOf(SingerOption.SIGN_MESSAGE, SingerOption.EXPORT_XPUB, SingerOption.TOP_UP),
            options(SignerType.SATOCHIP_NFC, canExportXpub = true).take(3),
        )
        assertEquals(
            SingerOption.EXPORT_XPUB,
            options(SignerType.SATOCHIP_NFC, canSignMessage = false, canExportXpub = true).first(),
        )
    }

    @Test
    fun `Satochip labels come from the Satochip strings`() {
        val labels = signerOptions(SignerType.SATOCHIP_NFC, true, false, false).toMap()
        assertEquals(com.nunchuk.android.core.R.string.nc_satochip_change_pin, labels[SingerOption.CHANGE_CVC])
        assertEquals(com.nunchuk.android.core.R.string.nc_satochip_change_label, labels[SingerOption.CHANGE_LABEL])
    }

    @Test
    fun `TAPSIGNER menu is unchanged`() {
        assertEquals(
            listOf(
                SingerOption.SIGN_MESSAGE,
                SingerOption.EXPORT_XPUB,
                SingerOption.TOP_UP,
                SingerOption.CHANGE_CVC,
                SingerOption.BACKUP_KEY,
                SingerOption.REMOVE_KEY,
            ),
            options(SignerType.NFC, canExportXpub = true),
        )
    }

    @Test
    fun `other key types keep their options`() {
        assertEquals(
            listOf(SingerOption.CHECK_FIRMWARE, SingerOption.UPDATE_FIRMWARE, SingerOption.REMOVE_KEY),
            options(SignerType.PORTAL_NFC, canSignMessage = false),
        )
        assertEquals(
            listOf(SingerOption.QR_UNLOCK, SingerOption.REMOVE_KEY),
            options(SignerType.AIRGAP, canSignMessage = false, canQrUnlock = true),
        )
        assertEquals(listOf(SingerOption.REMOVE_KEY), options(null, canSignMessage = false))
    }

    @Test
    fun `reset seed, factory reset and remove key are destructive`() {
        val red = SingerOption.entries.filter { it.isDestructive }.toSet()
        assertEquals(setOf(SingerOption.RESET_SEED, SingerOption.FACTORY_RESET, SingerOption.REMOVE_KEY), red)
        assertTrue(!SingerOption.CHANGE_LABEL.isDestructive)
    }
}
