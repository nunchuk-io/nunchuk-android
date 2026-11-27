package com.nunchuk.android.main.membership.replacekey

import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplacementKeyRouteTest {
    @Test
    fun `the inheritance picker's Satochip and TAPSIGNER are derived, the rest replace as they are`() {
        assertEquals(ReplacementKeyRoute.DERIVE_SATOCHIP, inheritancePickerRoute(SignerType.SATOCHIP_NFC))
        assertEquals(ReplacementKeyRoute.DERIVE_TAPSIGNER, inheritancePickerRoute(SignerType.NFC))
        listOf(SignerType.HARDWARE, SignerType.AIRGAP, SignerType.COLDCARD_NFC, SignerType.SOFTWARE).forEach {
            assertEquals(ReplacementKeyRoute.AS_IS, inheritancePickerRoute(it))
        }
    }

    @Test
    fun `a reused Satochip in an assisted wallet is derived, never sent to the account picker`() {
        assertEquals(ReplacementKeyRoute.DERIVE_SATOCHIP, existingKeyRoute(SignerType.SATOCHIP_NFC, isAssistedWallet = true))
    }

    @Test
    fun `a free wallet keeps the account choice, for a Satochip too`() {
        assertEquals(ReplacementKeyRoute.CHOOSE_ACCOUNT, existingKeyRoute(SignerType.SATOCHIP_NFC, isAssistedWallet = false))
        assertEquals(ReplacementKeyRoute.CHOOSE_ACCOUNT, existingKeyRoute(SignerType.PORTAL_NFC, isAssistedWallet = true))
        assertEquals(ReplacementKeyRoute.CHOOSE_ACCOUNT, existingKeyRoute(SignerType.HARDWARE, isAssistedWallet = true))
    }
}
