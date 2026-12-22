package com.nunchuk.android.transaction.components.send

import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.transaction.components.send.receipt.TimelockNoticeViewModel
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.usecase.addressreuse.GetReusedCoinAddressesUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The timelock notice marks the wallet's coins on reused addresses, and still lists coins if that check fails. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelockNoticeViewModelTest {
    private val getAllTags = mockk<GetAllTagsUseCase>()
    private val getReusedAddresses = mockk<GetReusedCoinAddressesUseCase>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { getAllTags(WALLET_ID) } returns Result.success(listOf(TAG))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `coins on a reused address get the badge until they are spent`() {
        coEvery { getReusedAddresses(WALLET_ID) } returns
            Result.success(setOf(REUSED))

        val state = viewModel().uiState.value

        assertEquals(setOf(REUSED), state.reusedAddresses)
        assertTrue(coin(REUSED).isOnReusedAddress(state.reusedAddresses))
        assertTrue(coin(REUSED, CoinStatus.OUTGOING_PENDING_SIGNATURES).isOnReusedAddress(state.reusedAddresses))
        assertFalse(coin(REUSED, CoinStatus.SPENT).isOnReusedAddress(state.reusedAddresses))
        assertFalse(coin("fresh").isOnReusedAddress(state.reusedAddresses))
    }

    @Test
    fun `a failed check leaves the coins without badges and keeps the tags`() {
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.failure(IllegalStateException("no wallet"))

        val state = viewModel().uiState.value

        assertTrue(state.reusedAddresses.isEmpty())
        assertEquals(mapOf(TAG.id to TAG), state.tags)
    }

    private fun viewModel() = TimelockNoticeViewModel(getAllTags, getReusedAddresses).apply { init(WALLET_ID) }

    private fun coin(address: String, status: CoinStatus = CoinStatus.CONFIRMED) =
        UnspentOutput(txid = "tx", address = address, status = status)

    private companion object {
        const val WALLET_ID = "wallet"
        const val REUSED = "bc1qreused"
        val TAG = CoinTag(id = 1, name = "#kyc", color = "#FDD95C")
    }
}
