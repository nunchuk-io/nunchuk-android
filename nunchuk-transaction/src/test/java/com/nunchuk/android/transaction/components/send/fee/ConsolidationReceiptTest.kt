package com.nunchuk.android.transaction.components.send.fee

import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.util.toAmount
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.UnspentOutput
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ConsolidationReceiptTest {
    @Test
    fun `receipt amount follows the selected coins`() {
        val receipts = listOf(TxReceipt(address = "fresh", amount = 0.0095))
        val inputs = listOf(coin("a", 500_000), coin("b", 200_000))
        val receipt = receipts.withAmountOf(inputs).single()
        assertEquals("fresh", receipt.address)
        assertEquals(Amount(700_000), receipt.amount.toAmount())
    }

    @Test
    fun `no receipt stays empty`() {
        assertEquals(emptyList<TxReceipt>(), emptyList<TxReceipt>().withAmountOf(listOf(coin("a", 1))))
    }

    private fun coin(txid: String, amount: Long) = UnspentOutput(txid = txid, vout = 0, amount = Amount(amount))
}

@OptIn(ExperimentalCoroutinesApi::class)
class EstimatedFeeViewModelReusedScopeTest {
    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher()) // launched work never runs

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val a = UnspentOutput(txid = "a", vout = 0, address = "reusedA", amount = Amount(500_000))
    private val b = UnspentOutput(txid = "b", vout = 0, address = "reusedB", amount = Amount(450_000))

    @Test
    fun `customize on reused coins resets the receipt and available amount to the selection`() {
        val viewModel = viewModel()
        viewModel.init(args(reusedCoinScope = ReusedCoinScope(coins = listOf(a, b))))

        viewModel.updateNewInputs(listOf(b))

        val receipt = viewModel.getTxReceipts().single()
        assertEquals("fresh", receipt.address)
        assertEquals(Amount(450_000), receipt.amount.toAmount())
        assertEquals(Amount(450_000), viewModel.getAvailableAmount().toAmount())
        assertEquals(Amount(450_000), viewModel.getOutputAmount().toAmount())
    }

    @Test
    fun `a recreated fragment does not reset the customized coins`() {
        val viewModel = viewModel()
        val args = args(reusedCoinScope = ReusedCoinScope(coins = listOf(a, b)))
        viewModel.init(args)
        viewModel.updateNewInputs(listOf(b))

        viewModel.init(args) // onViewCreated again after a configuration change

        assertEquals(listOf(b), viewModel.getSelectedCoins())
        assertEquals(Amount(450_000), viewModel.getOutputAmount().toAmount())
    }

    @Test
    fun `normal customize keeps the receipts`() {
        val viewModel = viewModel()
        viewModel.init(args(reusedCoinScope = null))

        viewModel.updateNewInputs(listOf(b))

        assertEquals(listOf(TxReceipt(address = "fresh", amount = 0.0095)), viewModel.getTxReceipts())
        assertEquals(0.0095, viewModel.getAvailableAmount(), 0.0)
    }

    private fun args(reusedCoinScope: ReusedCoinScope?) = EstimatedFeeArgs(
        walletId = "wallet",
        availableAmount = 0.0095,
        txReceipts = listOf(TxReceipt(address = "fresh", amount = 0.0095)),
        privateNote = "",
        subtractFeeFromAmount = true,
        inputs = listOf(a, b),
        reusedCoinScope = reusedCoinScope,
    )

    private fun viewModel() = EstimatedFeeViewModel(
        estimateFeeUseCase = mockk(relaxed = true),
        draftTransactionUseCase = mockk(relaxed = true),
        draftSatsCardTransactionUseCase = mockk(relaxed = true),
        getAllTagsUseCase = mockk(relaxed = true),
        getAllCoinUseCase = mockk(relaxed = true),
        inheritanceClaimCreateTransactionUseCase = mockk(relaxed = true),
        estimateRollOverAmountUseCase = mockk(relaxed = true),
        getWalletDetail2UseCase = mockk(relaxed = true),
        getDefaultAntiFeeSnipingUseCase = mockk(relaxed = true),
        getScriptNodeFromMiniscriptTemplateUseCase = mockk(relaxed = true),
        draftConsolidateTransactionsUseCase = mockk(relaxed = true),
        getReusedCoinAddressesUseCase = mockk(relaxed = true),
    )
}
