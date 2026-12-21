package com.nunchuk.android.main.addressreuse

import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.lockedMovableCoins
import com.nunchuk.android.usecase.addressreuse.shouldShowAddressReuseBanner
import com.nunchuk.android.usecase.addressreuse.sortedForDisplay
import com.nunchuk.android.usecase.addressreuse.supportsAddressReuseCheck
import com.nunchuk.android.usecase.addressreuse.withMovableCoins
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressReuseLogicTest {

    private fun coin(
        txid: String,
        time: Long = 100L,
        isLocked: Boolean = false,
        status: CoinStatus = CoinStatus.CONFIRMED,
    ) = UnspentOutput(txid = txid, time = time, isLocked = isLocked, status = status)

    private fun address(name: String, hasSpent: Boolean, vararg coins: UnspentOutput) =
        ReusedAddress(address = name, unspentOutputs = coins.toList(), hasSpent = hasSpent)

    @Test
    fun `spent-from addresses come first, then newest coin first`() {
        val sorted = listOf(
            address("a-never-old", false, coin("1", time = 10)),
            address("b-spent-old", true, coin("2", time = 20)),
            address("c-never-new", false, coin("3", time = 300)),
            address("d-spent-new", true, coin("4", time = 50), coin("5", time = 400)),
        ).sortedForDisplay()

        assertEquals(listOf("d-spent-new", "b-spent-old", "c-never-new", "a-never-old"), sorted.map { it.address })
    }

    @Test
    fun `coins inside an address are newest first and unconfirmed counts as newest`() {
        val sorted = listOf(
            address("a", false, coin("old", time = 10), coin("unconfirmed", time = 0), coin("new", time = 50)),
        ).sortedForDisplay()

        assertEquals(listOf("unconfirmed", "new", "old"), sorted.single().unspentOutputs.map { it.txid })
    }

    @Test
    fun `an address with an unconfirmed coin sorts before an older one`() {
        val sorted = listOf(
            address("confirmed", false, coin("1", time = 500)),
            address("pending", false, coin("2", time = 0)),
        ).sortedForDisplay()

        assertEquals(listOf("pending", "confirmed"), sorted.map { it.address })
    }

    @Test
    fun `use case drops empty addresses and sorts the lib result`() = runTest {
        val sdk = mockk<NunchukNativeSdk>()
        every { sdk.getReusedAddresses("w", false) } returns listOf(
            address("never", false, coin("1", time = 900)),
            address("empty", true),
            address("spent", true, coin("2", time = 10)),
        )

        val result = GetReusedAddressesUseCase(Dispatchers.Unconfined, sdk)("w").getOrThrow()

        assertEquals(listOf("spent", "never"), result.map { it.address })
    }

    private val reused = listOf(address("a", true, coin("1"), coin("2")))

    private fun show(
        dismissed: Boolean = false,
        addressType: AddressType = AddressType.NATIVE_SEGWIT,
        walletType: WalletType = WalletType.MULTI_SIG,
        isEscrow: Boolean = false,
        addresses: List<ReusedAddress> = reused,
    ) = shouldShowAddressReuseBanner(dismissed, addressType, walletType, isEscrow, addresses)

    @Test
    fun `banner shows for movable coins on reused addresses`() {
        assertTrue(show())
    }

    @Test
    fun `banner hidden once dismissed`() {
        assertFalse(show(dismissed = true))
    }

    @Test
    fun `banner hidden for taproot and liquid wallets`() {
        assertFalse(show(addressType = AddressType.TAPROOT))
        assertFalse(show(walletType = WalletType.LIQUID))
        assertFalse(supportsAddressReuseCheck(AddressType.TAPROOT, WalletType.SINGLE_SIG, isEscrow = false))
        assertTrue(supportsAddressReuseCheck(AddressType.NESTED_SEGWIT, WalletType.SINGLE_SIG, isEscrow = false))
    }

    @Test
    fun `banner and check hidden for escrow wallets`() {
        assertFalse(show(isEscrow = true))
        assertFalse(supportsAddressReuseCheck(AddressType.NATIVE_SEGWIT, WalletType.ESCROW, isEscrow = true))
    }

    @Test
    fun `banner hidden when there are no reused addresses`() {
        assertFalse(show(addresses = emptyList()))
    }

    @Test
    fun `banner shows when every coin is locked`() {
        assertTrue(show(addresses = listOf(address("a", true, coin("1", isLocked = true), coin("2", isLocked = true)))))
    }

    @Test
    fun `banner shows when every coin is in a pending transaction, as Rollover moves them too`() {
        val pending = listOf(
            address(
                "a", true,
                coin("1", status = CoinStatus.OUTGOING_PENDING_SIGNATURES),
                coin("2", status = CoinStatus.OUTGOING_PENDING_BROADCAST),
            ),
            address("b", false, coin("3", status = CoinStatus.OUTGOING_PENDING_CONFIRMATION)),
        )
        assertTrue(show(addresses = pending))
    }

    @Test
    fun `banner hidden when every coin is spent`() {
        assertFalse(show(addresses = listOf(address("a", true, coin("1", status = CoinStatus.SPENT)))))
    }

    @Test
    fun `banner shows when one coin is still movable among locked and pending ones`() {
        val mixed = listOf(
            address("a", true, coin("1", isLocked = true), coin("2", status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
            address("b", false, coin("3", status = CoinStatus.INCOMING_PENDING_CONFIRMATION)),
        )
        assertTrue(show(addresses = mixed))
    }

    @Test
    fun `banner shows when the only locked coin is in a pending transaction`() {
        val pendingLocked = listOf(
            address("a", true, coin("1", isLocked = true, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
        )
        assertTrue(show(addresses = pendingLocked))
    }

    @Test
    fun `movable coins keep locked and pending coins, drop spent ones and the addresses left empty`() {
        val addresses = listOf(
            address("a", true, coin("1", isLocked = true), coin("2")),
            address("b", false, coin("3", status = CoinStatus.OUTGOING_PENDING_BROADCAST)),
            address("c", false, coin("5", status = CoinStatus.INCOMING_PENDING_CONFIRMATION)),
            address("d", false, coin("6", isLocked = true)),
            address("e", false, coin("7", status = CoinStatus.SPENT)),
        )

        val movable = addresses.withMovableCoins()

        assertEquals(listOf("a", "b", "c", "d"), movable.map { it.address })
        assertEquals(listOf("1", "2", "3", "5", "6"), movable.flatMap { it.unspentOutputs }.map { it.txid })
    }

    @Test
    fun `locked movable coins are the locked ones not spent, pending ones included`() {
        val addresses = listOf(
            address("a", true, coin("1", isLocked = true), coin("2")),
            address("b", false, coin("3", isLocked = true, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
            address("c", false, coin("4", isLocked = true, status = CoinStatus.INCOMING_PENDING_CONFIRMATION)),
            address("d", false, coin("5", isLocked = true, status = CoinStatus.SPENT)),
        )

        assertEquals(listOf("1", "3", "4"), addresses.lockedMovableCoins().map { it.txid })
    }
}
