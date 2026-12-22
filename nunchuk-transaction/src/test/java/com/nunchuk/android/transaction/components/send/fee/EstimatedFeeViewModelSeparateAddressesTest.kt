package com.nunchuk.android.transaction.components.send.fee

import com.nunchuk.android.core.data.model.SeparateAddressesFeeParam
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.EstimateFeeRates
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.TxOutput
import com.nunchuk.android.model.defaultRate
import com.nunchuk.android.usecase.DraftTransactionUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.GetDefaultAntiFeeSnipingUseCase
import com.nunchuk.android.usecase.addressreuse.DraftConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedCoinAddressesUseCase
import com.nunchuk.android.usecase.coin.GetAllCoinUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The fee screen of "Move to separate addresses" drafts through the library, not a normal send. */
@OptIn(ExperimentalCoroutinesApi::class)
class EstimatedFeeViewModelSeparateAddressesTest {
    private val estimateFee = mockk<EstimateFeeUseCase>()
    private val draftTransaction = mockk<DraftTransactionUseCase>(relaxed = true)
    private val draftConsolidate = mockk<DraftConsolidateTransactionsUseCase>()
    private val getAllTags = mockk<GetAllTagsUseCase>()
    private val getAllCoins = mockk<GetAllCoinUseCase>()
    private val getReusedAddresses = mockk<GetReusedCoinAddressesUseCase>()
    private val getWallet = mockk<GetWalletDetail2UseCase>()
    private val antiFeeSniping = mockk<GetDefaultAntiFeeSnipingUseCase>()
    private val path = SigningPath(listOf(listOf(1)))
    private val rates = EstimateFeeRates(priorityRate = 5000, standardRate = 3000, economicRate = 1000, minimumFee = 1000)
    private val drafts = listOf(
        Transaction(outputs = listOf(TxOutput("new1", Amount(748_000))), fee = Amount(2_000)),
        Transaction(outputs = listOf(TxOutput("new2", Amount(498_400))), fee = Amount(1_600)),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { estimateFee(Unit) } returns Result.success(rates)
        coEvery { getAllTags(any()) } returns Result.success(emptyList())
        coEvery { getAllCoins(any()) } returns Result.success(emptyList())
        coEvery { getReusedAddresses(any()) } returns Result.success(emptySet())
        coEvery { getWallet(any()) } returns Result.failure(IllegalStateException())
        every { antiFeeSniping(Unit) } returns flowOf(Result.success(false))
        coEvery { draftConsolidate(any()) } returns Result.success(drafts)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = EstimatedFeeViewModel(
        estimateFeeUseCase = estimateFee,
        draftTransactionUseCase = draftTransaction,
        draftSatsCardTransactionUseCase = mockk(relaxed = true),
        getAllTagsUseCase = getAllTags,
        getAllCoinUseCase = getAllCoins,
        inheritanceClaimCreateTransactionUseCase = mockk(relaxed = true),
        estimateRollOverAmountUseCase = mockk(relaxed = true),
        getWalletDetail2UseCase = getWallet,
        getDefaultAntiFeeSnipingUseCase = antiFeeSniping,
        getScriptNodeFromMiniscriptTemplateUseCase = mockk(relaxed = true),
        draftConsolidateTransactionsUseCase = draftConsolidate,
        getReusedCoinAddressesUseCase = getReusedAddresses,
    )

    private val args = EstimatedFeeArgs.forSeparateAddresses(
        walletId = "wallet",
        param = SeparateAddressesFeeParam(totalAmount = Amount(1_250_000), estimatedFee = Amount(2_600)),
        title = "New transaction",
        signingPath = path,
    )

    @Test
    fun `the args lock subtract fee and carry the total`() {
        assertTrue(args.subtractFeeFromAmount)
        assertEquals(0.0125, args.availableAmount, 0.0)
        assertEquals(path, args.signingPath)
    }

    @Test
    fun `opening drafts the separate transactions at the default rate and shows their totals`() {
        val vm = viewModel()

        vm.init(args)

        assertTrue(vm.isSeparateAddresses())
        coVerify {
            draftConsolidate(DraftConsolidateTransactionsUseCase.Params("wallet", true, Amount(rates.defaultRate.toLong()), path))
        }
        coVerify(exactly = 0) { draftTransaction(any()) }
        assertEquals(Amount(3_600), vm.getState().estimatedFee)
        assertEquals(Amount(1_250_000), vm.getState().separateTotalAmount)
    }

    @Test
    fun `a new fee rate drafts again with it`() {
        val vm = viewModel()
        vm.init(args)

        vm.updateFeeRate(7000)

        coVerify {
            draftConsolidate(DraftConsolidateTransactionsUseCase.Params("wallet", true, Amount(7000), path))
        }
    }

    @Test
    fun `continue returns the rate only after a draft succeeded at it`() = runTest {
        coEvery { draftConsolidate(any()) } returns Result.success(emptyList())
        val vm = viewModel()
        val events = mutableListOf<EstimatedFeeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.toList(events) }
        vm.init(args)

        vm.handleContinueEvent()

        assertTrue(events.none { it is EstimatedFeeEvent.EstimatedFeeCompletedEvent })
        assertEquals(2, events.count { it == EstimatedFeeEvent.NoSeparateTransactions })

        coEvery { draftConsolidate(any()) } returns Result.success(drafts)
        vm.handleContinueEvent() // estimates again, now with transactions
        vm.handleContinueEvent()

        assertEquals(1, events.count { it is EstimatedFeeEvent.EstimatedFeeCompletedEvent })
    }

    @Test
    fun `no drafted transaction is reported`() = runTest {
        coEvery { draftConsolidate(any()) } returns Result.success(emptyList())
        val vm = viewModel()
        val events = mutableListOf<EstimatedFeeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.toList(events) }

        vm.init(args)

        assertTrue(EstimatedFeeEvent.NoSeparateTransactions in events)
        assertEquals(Amount(2_600), vm.getState().estimatedFee)
    }
}
