package com.nunchuk.android.main.addressreuse

import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.addressreuse.GetReusedCoinAddressesUseCase
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which wallets' coins get the "Reused" badge: the same ones as the banner and View coins. */
class GetReusedCoinAddressesUseCaseTest {
    private val nativeSdk = mockk<NunchukNativeSdk> {
        every { getReusedAddresses(any()) } returns
            listOf(ReusedAddress(address = "bc1qreused", unspentOutputs = emptyList(), hasSpent = true))
    }

    private fun badgeAddresses(
        id: String = "wallet",
        addressType: AddressType = AddressType.NATIVE_SEGWIT,
        walletType: WalletType = WalletType.MULTI_SIG,
        isEscrow: Boolean = false,
    ): Set<String> {
        val wallet = mockk<Wallet>()
        every { wallet.addressType } returns addressType
        every { wallet.walletType } returns walletType
        every { wallet.escrow } returns isEscrow
        every { nativeSdk.getWallet("wallet") } returns wallet
        var result = emptySet<String>()
        runTest { result = GetReusedCoinAddressesUseCase(UnconfinedTestDispatcher(testScheduler), nativeSdk)(id).getOrThrow() }
        return result
    }

    @Test
    fun `a regular wallet returns its reused addresses`() = assertEquals(setOf("bc1qreused"), badgeAddresses())

    @Test
    fun `escrow and Liquid wallets have no badge`() {
        assertEquals(emptySet<String>(), badgeAddresses(isEscrow = true))
        assertEquals(emptySet<String>(), badgeAddresses(walletType = WalletType.LIQUID))
    }

    @Test
    fun `a Taproot wallet gets what the lib reports`() =
        assertEquals(setOf("bc1qreused"), badgeAddresses(addressType = AddressType.TAPROOT))

    @Test
    fun `a claim without a local wallet has no badge`() = assertEquals(emptySet<String>(), badgeAddresses(id = ""))
}
