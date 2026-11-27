package com.nunchuk.android.core.mapper

import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerSignerMapperSatochipTest {
    private val sdk = mockk<NunchukNativeSdk>(relaxed = true)
    private val mapper = ServerSignerMapper(sdk)

    private val satochip = SingleSigner(
        name = "Card",
        xpub = "tpub",
        publicKey = "",
        derivationPath = "m/48h/1h/0h/2h",
        masterFingerprint = "a1b2c3d4",
        masterSignerId = "a1b2c3d4",
        type = SignerType.SATOCHIP_NFC,
    )

    @Test
    fun `Satochip upload payload has its own type and no tapsigner payload`() {
        val dto = mapper(satochip, isInheritanceKey = false)

        assertEquals("SATOCHIP_NFC", dto.type)
        assertNull(dto.tapsigner)
        assertEquals(emptyList<String>(), dto.tags)
        assertEquals("a1b2c3d4", dto.xfp)
        assertEquals("tpub", dto.xpub)
        verify(exactly = 0) { sdk.getTapSignerStatusFromMasterSigner(any()) }
    }

    @Test
    fun `Satochip inheritance key is tagged INHERITANCE only`() {
        val dto = mapper(satochip, isInheritanceKey = true)

        assertEquals("SATOCHIP_NFC", dto.type)
        assertNull(dto.tapsigner)
        assertEquals(listOf(SignerTag.INHERITANCE.name), dto.tags)
        verify(exactly = 0) { sdk.getTapSignerStatusFromMasterSigner(any()) }
    }

    @Test
    fun `untagged air-gapped inheritance key still gets the COLDCARD tag`() {
        val dto = mapper(satochip.copy(type = SignerType.AIRGAP), isInheritanceKey = true)

        assertEquals(setOf(SignerTag.INHERITANCE.name, SignerTag.COLDCARD.name), dto.tags.orEmpty().toSet())
    }
}
