package com.nunchuk.android.main.addressreuse

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.TxOutput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.repository.TransactionRepository
import com.nunchuk.android.usecase.addressreuse.ConsolidateServerException
import com.nunchuk.android.usecase.addressreuse.CreateConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.DraftConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.EstimateConsolidateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.addressreuse.GetConsolidateAddressUseCase
import com.nunchuk.android.usecase.addressreuse.SeparateTransactionsSummary
import com.nunchuk.android.usecase.addressreuse.toSeparateTransactionsSummary
import com.nunchuk.android.usecase.wallet.GetUnusedWalletAddressUseCase
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeparateAddressesUseCasesTest {
    private val nativeSdk = mockk<NunchukNativeSdk>()
    private val repository = mockk<TransactionRepository>()
    private val dispatcher = UnconfinedTestDispatcher()
    private val create = CreateConsolidateTransactionsUseCase(dispatcher, nativeSdk, repository)
    private val draft = DraftConsolidateTransactionsUseCase(dispatcher, nativeSdk)
    private val getConsolidateAddress =
        GetConsolidateAddressUseCase(dispatcher, nativeSdk, GetUnusedWalletAddressUseCase(nativeSdk, dispatcher))

    private val transactions = listOf(
        Transaction(txId = "tx1", psbt = "psbt1", outputs = listOf(TxOutput("addr1", Amount(748_500))), fee = Amount(1_500)),
        Transaction(txId = "tx2", psbt = "psbt2", outputs = listOf(TxOutput("addr2", Amount(498_900))), fee = Amount(1_100)),
    )

    private fun params(
        isAssisted: Boolean,
        randomize: Boolean = false,
        signingPath: SigningPath? = null,
    ) = CreateConsolidateTransactionsUseCase.Params(
        walletId = WALLET_ID,
        groupId = if (isAssisted) GROUP_ID else null,
        isAssisted = isAssisted,
        feeRate = Amount(2_000),
        signingPath = signingPath,
        randomizeBroadcast = randomize,
        days = 5,
    )

    private fun stubCreate(result: List<Transaction> = transactions) {
        every { nativeSdk.createConsolidateTransactions(WALLET_ID, any(), any(), any(), any()) } returns result
        every { nativeSdk.draftConsolidateTransactions(WALLET_ID, any(), any(), any(), any()) } returns result
        coEvery { repository.batchTransactions(any(), any(), any(), any()) } just Runs
        coEvery { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) } just Runs
    }

    @Test
    fun `a free wallet creates the transactions without any server call`() = runTest {
        stubCreate()

        val result = create(params(isAssisted = false, randomize = true)).getOrThrow()

        assertEquals(transactions, result)
        coVerify(exactly = 0) { repository.batchTransactions(any(), any(), any(), any()) }
        coVerify(exactly = 0) { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) }
    }

    @Test
    fun `an assisted wallet sends the batch and randomizes the broadcast when asked`() = runTest {
        stubCreate()

        create(params(isAssisted = true, randomize = true)).getOrThrow()

        coVerify { repository.batchTransactions(WALLET_ID, GROUP_ID, emptyList(), listOf("psbt1", "psbt2")) }
        coVerify { repository.randomizeBroadcastBatchTransactions(WALLET_ID, GROUP_ID, listOf("tx1", "tx2"), 5) }
    }

    @Test
    fun `an assisted wallet without randomize only sends the batch`() = runTest {
        stubCreate()

        create(params(isAssisted = true, randomize = false)).getOrThrow()

        coVerify { repository.batchTransactions(WALLET_ID, GROUP_ID, emptyList(), listOf("psbt1", "psbt2")) }
        coVerify(exactly = 0) { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) }
    }

    @Test
    fun `nothing created means no server call`() = runTest {
        stubCreate(emptyList())

        val result = create(params(isAssisted = true, randomize = true)).getOrThrow()

        assertTrue(result.isEmpty())
        coVerify(exactly = 0) { repository.batchTransactions(any(), any(), any(), any()) }
    }

    @Test
    fun `a server batch error fails the creation`() = runTest {
        stubCreate()
        coEvery { repository.batchTransactions(any(), any(), any(), any()) } throws IllegalStateException("server")

        val error = create(params(isAssisted = true)).exceptionOrNull()

        assertEquals("server", error?.message)
        assertTrue(error is ConsolidateServerException && !error.batched)
    }

    @Test
    fun `a server error keeps the created transactions, and a retry only uploads them`() = runTest {
        stubCreate()
        coEvery { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) } throws
            IllegalStateException("randomize")

        val error = create(params(isAssisted = true, randomize = true)).exceptionOrNull()

        assertTrue(error is ConsolidateServerException)
        error as ConsolidateServerException
        assertEquals(transactions, error.transactions)
        assertTrue(error.batched)
        assertEquals("randomize", error.message)

        coEvery { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) } just Runs
        every { nativeSdk.getTransaction(WALLET_ID, "tx1") } returns transactions[0]
        every { nativeSdk.getTransaction(WALLET_ID, "tx2") } returns transactions[1]
        val retry = params(isAssisted = true, randomize = true)
            .copy(createdTxIds = error.transactions.map { it.txId }, alreadyBatched = error.batched)
        assertEquals(transactions, create(retry).getOrThrow())

        verify(exactly = 1) { nativeSdk.createConsolidateTransactions(any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { repository.batchTransactions(any(), any(), any(), any()) }
        coVerify(exactly = 2) { repository.randomizeBroadcastBatchTransactions(WALLET_ID, GROUP_ID, listOf("tx1", "tx2"), 5) }
    }

    @Test
    fun `the library drafts and creates the transactions, with the script path when one is chosen`() = runTest {
        val path = SigningPath(listOf(listOf(1)))
        stubCreate()

        create(params(isAssisted = false)).getOrThrow()
        create(params(isAssisted = false, signingPath = path)).getOrThrow()
        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()
        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true, signingPath = path)).getOrThrow()

        verify(exactly = 1) { nativeSdk.createConsolidateTransactions(WALLET_ID, Amount(2_000), true, false, null) }
        verify(exactly = 1) { nativeSdk.createConsolidateTransactions(WALLET_ID, Amount(2_000), true, true, path) }
        verify(exactly = 1) { nativeSdk.draftConsolidateTransactions(WALLET_ID, Amount(-1), true, false, null) }
        verify(exactly = 1) { nativeSdk.draftConsolidateTransactions(WALLET_ID, Amount(-1), true, true, path) }
    }

    @Test
    fun `a library error fails the draft and the creation`() = runTest {
        stubCreate()
        val error = NCNativeException("-1:Escrow wallet has a single address")
        every { nativeSdk.createConsolidateTransactions(WALLET_ID, any(), any(), any(), any()) } throws error
        every { nativeSdk.draftConsolidateTransactions(WALLET_ID, any(), any(), any(), any()) } throws error

        assertEquals(error.message, create(params(isAssisted = true)).exceptionOrNull()?.message)
        assertEquals(
            error.message,
            draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).exceptionOrNull()?.message,
        )
        coVerify(exactly = 0) { repository.batchTransactions(any(), any(), any(), any()) }
    }

    @Test
    fun `a signing path that can't build any transaction is left out unless it is the only kind`() = runTest {
        val ready = SigningPath(listOf(listOf(0)))
        val timelocked = SigningPath(listOf(listOf(1)))
        val estimate = EstimateConsolidateFeeForSigningPathsUseCase(dispatcher, nativeSdk)
        val params = EstimateConsolidateFeeForSigningPathsUseCase.Params(WALLET_ID, separateAddress = true, feeRate = Amount(2_000))

        every { nativeSdk.estimateConsolidateFeeForSigningPaths(WALLET_ID, Amount(2_000), true) } returns
            listOf(ready to Amount(2_600), timelocked to Amount(0))
        assertEquals(listOf(ready to Amount(2_600)), estimate(params).getOrThrow())

        every { nativeSdk.estimateConsolidateFeeForSigningPaths(WALLET_ID, Amount(2_000), true) } returns
            listOf(timelocked to Amount(0))
        assertEquals(listOf(timelocked to Amount(0)), estimate(params).getOrThrow())
    }

    @Test
    fun `consolidate goes to the first unused address, not a fresh one`() = runTest {
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID)
        every { nativeSdk.getAddresses(WALLET_ID, false, false) } returns listOf("unused1", "unused2")

        assertEquals("unused1", getConsolidateAddress(WALLET_ID).getOrThrow())
        verify(exactly = 0) { nativeSdk.newAddress(any(), any()) }
    }

    @Test
    fun `consolidate generates an address when the wallet has no unused one`() = runTest {
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID)
        every { nativeSdk.getAddresses(WALLET_ID, false, false) } returns emptyList()
        every { nativeSdk.newAddress(WALLET_ID, false) } returns "generated"

        assertEquals("generated", getConsolidateAddress(WALLET_ID).getOrThrow())
    }

    @Test
    fun `consolidate refuses an escrow wallet`() = runTest {
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID, escrow = true)

        val error = getConsolidateAddress(WALLET_ID).exceptionOrNull()

        assertEquals("Escrow wallet has a single address", error?.message)
    }

    @Test
    fun `the summary counts the transactions and sums fees and amounts`() {
        assertEquals(
            SeparateTransactionsSummary(count = 2, totalFee = Amount(2_600), totalAmount = Amount(1_250_000)),
            transactions.toSeparateTransactionsSummary(),
        )
        assertEquals(
            SeparateTransactionsSummary(count = 0, totalFee = Amount(0), totalAmount = Amount(0)),
            emptyList<Transaction>().toSeparateTransactionsSummary(),
        )
    }

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val GROUP_ID = "group-1"
    }
}
