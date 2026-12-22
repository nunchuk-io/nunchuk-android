package com.nunchuk.android.wallet.components.coin.list

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.coin.GetAllCoinUseCase
import com.nunchuk.android.usecase.coin.GetAllCollectionsUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import com.nunchuk.android.usecase.coin.LockCoinUseCase
import com.nunchuk.android.usecase.coin.RemoveCoinFromCollectionUseCase
import com.nunchuk.android.usecase.coin.RemoveCoinFromTagUseCase
import com.nunchuk.android.usecase.coin.UnLockCoinUseCase
import com.nunchuk.android.usecase.miniscript.GetSpendableNowAmountUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The "Reused" coin badge: which coins get it, and for which wallets. No runTest: the view model's
 * sample() ticker would keep the shared scheduler busy; the unconfined Main runs the loads eagerly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CoinListViewModelReusedBadgeTest {
    private val dispatcher = UnconfinedTestDispatcher()

    private val reusedCoin1 = coin("a1", ADDR_REUSED, 500_000, isLocked = true)
    private val reusedCoin2 = coin("a2", ADDR_REUSED, 300_000)
    private val freshCoin = coin("b1", ADDR_FRESH, 100_000)

    private val getAllCoin = mockk<GetAllCoinUseCase>()
    private val getWallet = mockk<GetWalletDetail2UseCase>()
    private val getReusedAddresses = mockk<GetReusedAddressesUseCase>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { getAllCoin(WALLET_ID) } returns Result.success(listOf(reusedCoin1, reusedCoin2, freshCoin))
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(
            listOf(ReusedAddress(ADDR_REUSED, listOf(reusedCoin1, reusedCoin2), hasSpent = false))
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `coins on a reused address get the badge, others don't`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT))
        val state = viewModel().state.value

        assertEquals(setOf(ADDR_REUSED), state.reusedAddresses)
        assertTrue(reusedCoin1.isOnReusedAddress(state.reusedAddresses))
        assertTrue(reusedCoin2.isOnReusedAddress(state.reusedAddresses))
        assertFalse(freshCoin.isOnReusedAddress(state.reusedAddresses))
    }

    @Test
    fun `a locked coin on a reused address still gets the badge`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT))
        val state = viewModel().state.value
        assertTrue(reusedCoin1.isLocked)
        assertTrue(reusedCoin1.isOnReusedAddress(state.reusedAddresses))
    }

    @Test
    fun `a refresh reloads the reused addresses and keeps the badge`() {
        // The badge ignores the banner's Dismiss: the view model has no dismiss input at all.
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT))
        val viewModel = viewModel()
        viewModel.refresh()
        assertEquals(setOf(ADDR_REUSED), viewModel.state.value.reusedAddresses)
        coVerify(atLeast = 2) { getReusedAddresses(WALLET_ID) }
    }

    @Test
    fun `Taproot wallets show what the lib reports`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.TAPROOT))
        assertEquals(setOf(ADDR_REUSED), viewModel().state.value.reusedAddresses)
    }

    @Test
    fun `no badge on Liquid wallets`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT, walletType = WalletType.LIQUID))
        assertNoCheck()
    }

    @Test
    fun `no badge on escrow wallets`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT, escrow = true))
        assertNoCheck()
    }

    @Test
    fun `a failed lookup leaves no badge`() {
        givenWallet(Wallet(id = WALLET_ID, addressType = AddressType.NATIVE_SEGWIT))
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.failure(IllegalStateException("lib"))
        assertEquals(emptySet<String>(), viewModel().state.value.reusedAddresses)
    }

    @Test
    fun `a coin in a pending transaction keeps the badge, a spent one has none`() {
        val reused = setOf(ADDR_REUSED)
        listOf(
            CoinStatus.INCOMING_PENDING_CONFIRMATION,
            CoinStatus.OUTGOING_PENDING_SIGNATURES,
            CoinStatus.OUTGOING_PENDING_BROADCAST,
            CoinStatus.OUTGOING_PENDING_CONFIRMATION,
        ).forEach { status ->
            assertTrue(status.name, coin("p", ADDR_REUSED, 1, status = status).isOnReusedAddress(reused))
        }
        assertFalse(coin("s", ADDR_REUSED, 1, status = CoinStatus.SPENT).isOnReusedAddress(reused))
    }

    @Test
    fun `a coin without an address never matches`() {
        assertFalse(coin("x", "", 1).isOnReusedAddress(setOf("")))
    }

    private fun assertNoCheck() {
        assertEquals(emptySet<String>(), viewModel().state.value.reusedAddresses)
        coVerify(exactly = 0) { getReusedAddresses(any()) }
    }

    private fun givenWallet(wallet: Wallet) {
        coEvery { getWallet(WALLET_ID) } returns Result.success(wallet)
    }

    private fun viewModel(): CoinListViewModel {
        val pushEventManager = mockk<PushEventManager>()
        every { pushEventManager.event } returns MutableSharedFlow()
        val getAllTags = mockk<GetAllTagsUseCase>()
        coEvery { getAllTags(WALLET_ID) } returns Result.success(emptyList())
        val getAllCollections = mockk<GetAllCollectionsUseCase>()
        coEvery { getAllCollections(WALLET_ID) } returns Result.success(emptyList())
        val getSpendable = mockk<GetSpendableNowAmountUseCase>()
        coEvery { getSpendable(WALLET_ID) } returns Result.success(Amount(0L))
        return CoinListViewModel(
            savedStateHandle = SavedStateHandle(mapOf("wallet_id" to WALLET_ID)),
            getAllCoinUseCase = getAllCoin,
            lockCoinUseCase = mockk<LockCoinUseCase>(),
            unLockCoinUseCase = mockk<UnLockCoinUseCase>(),
            getAllTagsUseCase = getAllTags,
            removeCoinFromTagUseCase = mockk<RemoveCoinFromTagUseCase>(),
            removeCoinFromCollectionUseCase = mockk<RemoveCoinFromCollectionUseCase>(),
            getAllCollectionsUseCase = getAllCollections,
            assistedWalletManager = mockk<AssistedWalletManager>(),
            pushEventManager = pushEventManager,
            getWalletDetail2UseCase = getWallet,
            getSpendableNowAmountUseCase = getSpendable,
            getScriptNodeFromMiniscriptTemplateUseCase = mockk<GetScriptNodeFromMiniscriptTemplateUseCase>(),
            getReusedAddressesUseCase = getReusedAddresses,
        )
    }

    private fun coin(
        txid: String,
        address: String,
        amount: Long,
        isLocked: Boolean = false,
        status: CoinStatus = CoinStatus.CONFIRMED,
    ) = UnspentOutput(
        txid = txid,
        vout = 0,
        address = address,
        amount = Amount(amount),
        isLocked = isLocked,
        status = status,
    )

    private companion object {
        const val WALLET_ID = "wallet"
        const val ADDR_REUSED = "tb1qreused0000000000000000000000000000009m2d"
        const val ADDR_FRESH = "tb1qfresh00000000000000000000000000000007h3p"
    }
}
