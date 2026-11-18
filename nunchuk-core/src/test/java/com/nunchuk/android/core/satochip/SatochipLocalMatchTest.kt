package com.nunchuk.android.core.satochip

import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipLocalMatchTest {

    @Test
    fun `no key with the fingerprint is new, lowercased`() {
        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), resolveSatochipLocalMatch("A1B2C3D4", emptyList(), emptyList()))
    }

    @Test
    fun `Satochip master signer is already added`() {
        val master = MasterSigner(id = "a1b2c3d4", type = SignerType.SATOCHIP_NFC)

        val match = resolveSatochipLocalMatch("A1B2C3D4", listOf(master), emptyList())

        assertEquals(SatochipLocalMatch.AlreadySatochip(master), match)
        assertEquals("a1b2c3d4", match.xfp)
    }

    @Test
    fun `master signer of another type is a different type`() {
        val tap = MasterSigner(id = "a1b2c3d4", name = "Tap", type = SignerType.NFC)
        val hot = MasterSigner(id = "a1b2c3d4", name = "Hot", type = SignerType.SOFTWARE, software = true)

        val tapMatch = resolveSatochipLocalMatch("a1b2c3d4", listOf(tap), emptyList()) as SatochipLocalMatch.DifferentType
        val hotMatch = resolveSatochipLocalMatch("a1b2c3d4", listOf(hot), emptyList()) as SatochipLocalMatch.DifferentType

        assertFalse(tapMatch.isSoftware)
        assertTrue(tapMatch.isMasterSigner)
        assertEquals(SignerType.NFC, tapMatch.existingType)
        assertTrue(hotMatch.isSoftware)
    }

    @Test
    fun `remote key of another type is a different type, a remote Satochip is not`() {
        val airgap = SingleSigner(name = "Air", masterFingerprint = "A1B2C3D4", type = SignerType.AIRGAP)
        val synced = SingleSigner(name = "Sync", masterFingerprint = "a1b2c3d4", type = SignerType.SATOCHIP_NFC)

        val match = resolveSatochipLocalMatch("a1b2c3d4", emptyList(), listOf(airgap)) as SatochipLocalMatch.DifferentType

        assertFalse(match.isMasterSigner)
        assertEquals("Air", match.existingName)
        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), resolveSatochipLocalMatch("a1b2c3d4", emptyList(), listOf(synced)))
    }

    @Test
    fun `other fingerprints are ignored`() {
        val other = MasterSigner(id = "ffffffff", type = SignerType.SOFTWARE)
        val remote = SingleSigner(masterFingerprint = "eeeeeeee", type = SignerType.AIRGAP)

        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), resolveSatochipLocalMatch("a1b2c3d4", listOf(other), listOf(remote)))
    }
}
