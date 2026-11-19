package com.nunchuk.android.wallet.personal.components.taproot.configure

import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.signer.SupportedSigner
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaprootSupportedSignerTest {

    private fun signer(type: SignerType) = SignerModel(
        id = "id-$type",
        name = "key",
        derivationPath = "",
        fingerPrint = "73c5da0a",
        type = type,
        isMasterSigner = true,
    )

    private val softwareOnly = listOf(
        SupportedSigner(type = SignerType.SOFTWARE, tag = null, walletType = null, addressType = null),
    )

    @Test
    fun `a Satochip is selectable even when the supported list omits it`() {
        WalletType.entries.forEach { walletType ->
            assertTrue(isSupportedSigner(softwareOnly, signer(SignerType.SATOCHIP_NFC), walletType))
        }
    }

    @Test
    fun `other keys still follow the supported list`() {
        assertTrue(isSupportedSigner(softwareOnly, signer(SignerType.SOFTWARE), WalletType.MULTI_SIG))
        assertFalse(isSupportedSigner(softwareOnly, signer(SignerType.NFC), WalletType.MULTI_SIG))
    }

    @Test
    fun `an empty supported list allows every key`() {
        assertTrue(isSupportedSigner(emptyList(), signer(SignerType.NFC), WalletType.SINGLE_SIG))
    }
}
