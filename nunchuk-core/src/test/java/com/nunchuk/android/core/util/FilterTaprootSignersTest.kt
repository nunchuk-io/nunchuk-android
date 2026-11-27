package com.nunchuk.android.core.util

import com.nunchuk.android.model.signer.SupportedSigner
import com.nunchuk.android.model.signer.matches
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterTaprootSignersTest {
    private val server = listOf(
        SupportedSigner(SignerType.SOFTWARE, null, WalletType.MULTI_SIG, AddressType.TAPROOT),
        SupportedSigner(SignerType.HARDWARE, SignerTag.LEDGER, WalletType.SINGLE_SIG, AddressType.TAPROOT),
    )

    @Test
    fun `a Satochip stays selectable in a Taproot picker the server list leaves it out of`() {
        for (walletType in listOf(WalletType.MULTI_SIG, WalletType.MINISCRIPT)) {
            val supported = server.filterTaprootSigners(AddressType.TAPROOT, walletType)
            assertTrue(supported.any { it.matches(SignerType.SATOCHIP_NFC, emptyList(), walletType) })
        }
    }

    @Test
    fun `the server's own Satochip entry is kept as it is`() {
        val withSatochip = server + SupportedSigner(SignerType.SATOCHIP_NFC, null, WalletType.MULTI_SIG, AddressType.TAPROOT)

        assertEquals(
            listOf(server[0], withSatochip[2]),
            withSatochip.filterTaprootSigners(AddressType.TAPROOT, WalletType.MULTI_SIG),
        )
    }

    @Test
    fun `non-Taproot and unrestricted pickers stay unrestricted`() {
        assertEquals(emptyList<SupportedSigner>(), server.filterTaprootSigners(AddressType.NATIVE_SEGWIT, WalletType.MULTI_SIG))
        assertEquals(emptyList<SupportedSigner>(), emptyList<SupportedSigner>().filterTaprootSigners(AddressType.TAPROOT, WalletType.MULTI_SIG))
    }
}
