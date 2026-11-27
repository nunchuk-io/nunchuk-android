package com.nunchuk.android.core.gateway

import com.nunchuk.android.core.data.model.membership.SignerServerDto
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import io.mockk.every
import io.mockk.Ordering
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SignerGatewaySatochipTest {
    private val sdk = mockk<NunchukNativeSdk>(relaxed = true)
    private val gateway = SignerGateway(sdk)
    private val updated = slot<MasterSigner>()

    private fun satochipDto(
        xfp: String = "A1B2C3D4",
        name: String = "Card",
        tags: List<String>? = listOf(SignerTag.INHERITANCE.name),
        isVisible: Boolean = true,
    ) = SignerServerDto(
        name = name,
        xfp = xfp,
        derivationPath = "m/48h/1h/0h/2h",
        xpub = "tpub",
        type = SignerType.SATOCHIP_NFC.name,
        tags = tags,
        isVisible = isVisible,
    )

    private fun givenMasters(vararg masters: MasterSigner) {
        every { sdk.getMasterSigners() } returns masters.toList()
    }

    private fun givenStored(master: MasterSigner) {
        every { sdk.getMasterSigner("a1b2c3d4") } returns master
        every { sdk.updateMasterSigner(capture(updated)) } returns true
    }

    @Test
    fun `new Satochip is added as a master signer and updated with the server fields`() {
        givenMasters()
        givenStored(MasterSigner(id = "a1b2c3d4", name = "a1b2c3d4", type = SignerType.SATOCHIP_NFC, isVisible = true))

        val existed = gateway.saveServerSignerIfNeed(satochipDto(isVisible = false))

        assertFalse(existed)
        verify(exactly = 1) { sdk.addSatochip("a1b2c3d4", "Card") }
        verify(exactly = 0) { sdk.hasSigner(any()) }
        verify(exactly = 0) { sdk.createSigner(any(), any(), any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { sdk.addTapSigner(any(), any(), any(), any(), any(), any(), any()) }
        assertEquals("Card", updated.captured.name)
        assertEquals(listOf(SignerTag.INHERITANCE), updated.captured.tags)
        assertFalse(updated.captured.isVisible)
        assertEquals(SignerType.SATOCHIP_NFC, updated.captured.type)
    }

    @Test
    fun `existing Satochip is only updated and its visibility is OR'd`() {
        val local = MasterSigner(id = "a1b2c3d4", name = "Old", type = SignerType.SATOCHIP_NFC, isVisible = true)
        givenMasters(local)
        givenStored(local)

        val existed = gateway.saveServerSignerIfNeed(satochipDto(name = "New", isVisible = false))

        assertTrue(existed)
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
        assertEquals("New", updated.captured.name)
        assertTrue(updated.captured.isVisible)
    }

    @Test
    fun `hidden local Satochip becomes visible when the server key is visible`() {
        val local = MasterSigner(id = "a1b2c3d4", name = "Card", type = SignerType.SATOCHIP_NFC, isVisible = false)
        givenMasters(local)
        givenStored(local)

        gateway.saveServerSignerIfNeed(satochipDto(tags = null, isVisible = true))

        assertTrue(updated.captured.isVisible)
    }

    @Test
    fun `unchanged Satochip is not written again`() {
        val local = MasterSigner(
            id = "a1b2c3d4", name = "Card", type = SignerType.SATOCHIP_NFC,
            tags = listOf(SignerTag.INHERITANCE), isVisible = true,
        )
        givenMasters(local)
        givenStored(local)

        assertTrue(gateway.saveServerSignerIfNeed(satochipDto()))

        verify(exactly = 0) { sdk.updateMasterSigner(any()) }
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
    }

    @Test
    fun `master signer of another type is a conflict and nothing is added`() {
        givenMasters(MasterSigner(id = "a1b2c3d4", name = "Tap", type = SignerType.NFC))

        val existed = gateway.saveServerSignerIfNeed(satochipDto())

        assertTrue(existed)
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
        verify(exactly = 0) { sdk.deleteMasterSigner(any()) }
        verify(exactly = 0) { sdk.updateMasterSigner(any()) }
        verify(exactly = 0) { sdk.createSigner(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `replace keeps the cached and server xpubs as remote keys before adding the Satochip`() {
        givenMasters(MasterSigner(id = "a1b2c3d4", name = "Hot", type = SignerType.SOFTWARE, isVisible = true))
        every { sdk.getSignersFromMasterSigner("a1b2c3d4") } returns listOf(
            SingleSigner(derivationPath = "m/84h/1h/0h", xpub = "tpubA", masterFingerprint = "a1b2c3d4"),
            SingleSigner(derivationPath = "m/48h/1h/0h/2h", xpub = "tpubOld", masterFingerprint = "a1b2c3d4"),
        )
        every { sdk.deleteMasterSigner("a1b2c3d4") } returns true
        givenStored(MasterSigner(id = "a1b2c3d4", name = "a1b2c3d4", type = SignerType.SATOCHIP_NFC, isVisible = true))

        gateway.saveSatochipSigner(
            "A1B2C3D4", "Card", emptyList(), isVisible = false, replace = true,
            derivationPath = "m/48h/1h/1h/2h", xpub = "tpubServer", publicKey = "",
        )

        verify(ordering = Ordering.ORDERED) {
            sdk.getSignersFromMasterSigner("a1b2c3d4")
            sdk.deleteMasterSigner("a1b2c3d4")
            sdk.createSigner("Card", "tpubA", "", "m/84h/1h/0h", "a1b2c3d4", SignerType.SATOCHIP_NFC, emptyList(), false)
            sdk.createSigner("Card", "tpubOld", "", "m/48h/1h/0h/2h", "a1b2c3d4", SignerType.SATOCHIP_NFC, emptyList(), false)
            sdk.createSigner("Card", "tpubServer", "", "m/48h/1h/1h/2h", "a1b2c3d4", SignerType.SATOCHIP_NFC, emptyList(), false)
            sdk.addSatochip("a1b2c3d4", "Card")
            sdk.updateMasterSigner(any())
        }
        // The replaced key was visible, so the Satochip stays visible though the server key is hidden.
        assertTrue(updated.captured.isVisible)
    }

    @Test
    fun `replace aborts before deleting when the cached xpubs cannot be read`() {
        givenMasters(MasterSigner(id = "a1b2c3d4", name = "Hot", type = SignerType.SOFTWARE))
        every { sdk.getSignersFromMasterSigner("a1b2c3d4") } throws IllegalStateException("db")

        assertThrows(IllegalStateException::class.java) {
            gateway.saveSatochipSigner("a1b2c3d4", "Card", emptyList(), isVisible = true, replace = true)
        }

        verify(exactly = 0) { sdk.deleteMasterSigner(any()) }
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
    }

    @Test
    fun `replace of a hidden key takes the server visibility`() {
        givenMasters(MasterSigner(id = "a1b2c3d4", name = "Hot", type = SignerType.SOFTWARE, isVisible = false))
        every { sdk.deleteMasterSigner("a1b2c3d4") } returns true
        givenStored(MasterSigner(id = "a1b2c3d4", name = "a1b2c3d4", type = SignerType.SATOCHIP_NFC, isVisible = true))

        gateway.saveSatochipSigner("a1b2c3d4", "Card", emptyList(), isVisible = false, replace = true)

        assertFalse(updated.captured.isVisible)
        verify(exactly = 0) { sdk.createSigner(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `visible remote key is converted and stays visible`() {
        givenMasters()
        every { sdk.getRemoteSigners() } returns listOf(
            SingleSigner(masterFingerprint = "A1B2C3D4", type = SignerType.AIRGAP, isVisible = true, xpub = "tpub", derivationPath = "m/48h"),
        )
        givenStored(MasterSigner(id = "a1b2c3d4", name = "a1b2c3d4", type = SignerType.SATOCHIP_NFC, isVisible = true))

        val existed = gateway.saveServerSignerIfNeed(satochipDto(isVisible = false))

        assertTrue(existed)
        verify(exactly = 1) { sdk.addSatochip("a1b2c3d4", "Card") }
        verify(exactly = 0) { sdk.deleteMasterSigner(any()) }
        assertTrue(updated.captured.isVisible)
    }

    @Test
    fun `invalid fingerprint is skipped`() {
        givenMasters()

        assertFalse(gateway.saveServerSignerIfNeed(satochipDto(xfp = "xyz")))

        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
        verify(exactly = 0) { sdk.updateMasterSigner(any()) }
    }

    @Test
    fun `non-Satochip key keeps the existing path`() {
        every { sdk.hasSigner(any()) } returns false
        every { sdk.signerTypeFromStr("AIRGAP") } returns SignerType.AIRGAP

        val existed = gateway.saveServerSignerIfNeed(
            SignerServerDto(name = "Air", xfp = "a1b2c3d4", xpub = "tpub", derivationPath = "m/48h", type = "AIRGAP")
        )

        assertFalse(existed)
        verify(exactly = 1) {
            sdk.createSigner("Air", "tpub", "", "m/48h", "a1b2c3d4", SignerType.AIRGAP, emptyList(), false)
        }
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
        verify(exactly = 0) { sdk.getMasterSigners() }
    }

    @Test
    fun `non-Satochip key already on the device is not touched`() {
        every { sdk.hasSigner(any()) } returns true

        assertTrue(gateway.saveServerSignerIfNeed(SignerServerDto(xfp = "a1b2c3d4", type = "NFC")))

        verify(exactly = 0) { sdk.addTapSigner(any(), any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
    }
}
