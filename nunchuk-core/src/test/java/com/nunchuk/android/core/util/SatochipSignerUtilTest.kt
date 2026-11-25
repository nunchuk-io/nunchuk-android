package com.nunchuk.android.core.util

import com.nunchuk.android.core.R
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Test

class SatochipSignerUtilTest {

    @Test
    fun `SATOCHIP_NFC parses from its server name`() {
        assertEquals(SignerType.SATOCHIP_NFC, "SATOCHIP_NFC".toSignerType())
    }

    @Test
    fun `existing signer type names still parse to the same type`() {
        SignerType.entries.forEach { type -> assertEquals(type, type.name.toSignerType()) }
        assertEquals(SignerType.UNKNOWN, "SATOCHIP".toSignerType())
        assertEquals(SignerType.UNKNOWN, (null as String?).toSignerType())
    }

    @Test
    fun `a Satochip key shows the NFC badge like the other NFC cards`() {
        listOf(SignerType.NFC, SignerType.COLDCARD_NFC, SignerType.PORTAL_NFC, SignerType.SATOCHIP_NFC)
            .forEach { assertEquals("$it", R.string.nc_nfc, it.toReadableStringRes(isPrimaryKey = false)) }
        assertEquals(
            R.string.nc_signer_type_primary_key,
            SignerType.SATOCHIP_NFC.toReadableStringRes(isPrimaryKey = true),
        )
    }

    @Test
    fun `a Satochip key uses the Satochip icon whatever its tags`() {
        assertEquals(R.drawable.ic_satochip, toReadableDrawableResId(SignerType.SATOCHIP_NFC, emptyList()))
        assertEquals(
            R.drawable.ic_satochip,
            toReadableDrawableResId(SignerType.SATOCHIP_NFC, listOf(SignerTag.INHERITANCE)),
        )
    }

    @Test
    fun `the Satochip default key name is Satochip`() {
        assertEquals("Satochip", SATOCHIP_DEFAULT_KEY_NAME)
    }
}
