package com.nunchuk.android.main.addressreuse

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.TxOutput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.repository.TransactionRepository
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.type.TransactionStatus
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

    private fun coin(txid: String, amount: Long, isLocked: Boolean = false, status: CoinStatus = CoinStatus.CONFIRMED) =
        UnspentOutput(txid = txid, vout = 0, amount = Amount(amount), isLocked = isLocked, status = status, time = 1L)

    /**
     * Address "a" (spent from): a1 plus a locked a2. Address "b": b1. Address "c": only a spent coin,
     * so nothing to move. The wallet has issued receive addresses up to index 4 ("issued", unused but
     * maybe shared), so the destinations are derived from index 5 on.
     */
    private val reused = listOf(
        ReusedAddress("a", listOf(coin("a1", 750_000), coin("a2", 10_000, isLocked = true)), hasSpent = true),
        ReusedAddress("b", listOf(coin("b1", 500_000)), hasSpent = false),
        ReusedAddress("c", listOf(coin("c1", 80_000, status = CoinStatus.SPENT)), hasSpent = false),
    )

    private val byDestination = mapOf("fresh1" to transactions[0], "fresh2" to transactions[1])

    private fun stubWallet() {
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID)
        every { nativeSdk.getTransactionHistory(WALLET_ID, any(), 0) } returns emptyList()
        every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns reused
        every { nativeSdk.getAddresses(WALLET_ID, true, false) } returns listOf("a", "b", "c")
        every { nativeSdk.getAddresses(WALLET_ID, false, false) } returns listOf("issued")
        every { nativeSdk.getAddressIndex(WALLET_ID, "c") } returns 3
        every { nativeSdk.getAddressIndex(WALLET_ID, "issued") } returns 4
        every { nativeSdk.getAddressByIndex(any(), any(), any()) } answers {
            (secondArg<Int>()..thirdArg<Int>()).map { derivedAt(it) }
        }
    }

    /** The receive address at [index]: fresh1, fresh2, fresh3 right after the issued ones. */
    private var derivedAt: (Int) -> String = { index ->
        when (index) {
            5 -> "fresh1"
            6 -> "fresh2"
            7 -> "fresh3"
            else -> "derived$index"
        }
    }

    private fun stubCreate(result: List<Transaction> = transactions) {
        stubWallet()
        if (result.isEmpty()) {
            every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns emptyList()
        }
        every {
            nativeSdk.createTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers { byDestination.getValue(secondArg<Map<String, Amount>>().keys.single()) }
        every {
            nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any())
        } answers { byDestination.getValue(secondArg<Map<String, Amount>>().keys.single()) }
        coEvery { repository.batchTransactions(any(), any(), any(), any()) } just Runs
        coEvery { repository.randomizeBroadcastBatchTransactions(any(), any(), any(), any()) } just Runs
    }

    private fun verifyCreated(address: String, amount: Long, txid: String, useScriptPath: Boolean = false, path: SigningPath? = null) =
        verify {
            nativeSdk.createTransaction(
                WALLET_ID, mapOf(address to Amount(amount)), "", listOf(TxInput(txid, 0)), Amount(2_000),
                true, "", false, useScriptPath, path,
            )
        }

    @Test
    fun `a free wallet creates the transactions without any server call`() = runTest {
        stubCreate()

        val result = create(params(isAssisted = false, randomize = true)).getOrThrow()

        assertEquals(transactions, result)
        verifyCreated("fresh1", 750_000, "a1")
        verifyCreated("fresh2", 500_000, "b1")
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

        verify(exactly = 2) { nativeSdk.createTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { repository.batchTransactions(any(), any(), any(), any()) }
        coVerify(exactly = 2) { repository.randomizeBroadcastBatchTransactions(WALLET_ID, GROUP_ID, listOf("tx1", "tx2"), 5) }
    }

    @Test
    fun `a signing path spends through the script path`() = runTest {
        val path = SigningPath(listOf(listOf(1)))
        stubCreate()

        create(params(isAssisted = false, signingPath = path)).getOrThrow()
        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true, signingPath = path)).getOrThrow()
        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verifyCreated("fresh1", 750_000, "a1", useScriptPath = true, path = path)
        verify {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), listOf(TxInput("a1", 0)), Amount(-1), true, "", true, path)
        }
        verify {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), listOf(TxInput("a1", 0)), Amount(-1), true, "", false, null)
        }
    }

    @Test
    fun `locked and spent coins stay put, and no reused address is a destination`() = runTest {
        stubCreate()

        val drafts = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        assertEquals(transactions, drafts)
        // a2 (locked) and c1 (spent) are never moved; address c has nothing left to move.
        verify(exactly = 2) { nativeSdk.draftTransaction(any(), any(), any(), any(), any(), any(), any(), any()) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), listOf(TxInput("a1", 0)), any(), true, "", false, null) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
    }

    @Test
    fun `the draft and the create that follows use the same destinations`() = runTest {
        stubCreate()

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()
        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()
        create(params(isAssisted = false)).getOrThrow()

        // Nothing is derived into the wallet, so reviewing again doesn't use up receive addresses.
        verify(exactly = 0) { nativeSdk.newAddress(any(), any()) }
        verify(exactly = 2) { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
        verifyCreated("fresh1", 750_000, "a1")
        verifyCreated("fresh2", 500_000, "b1")
    }

    @Test
    fun `with every reused coin locked or spent nothing is drafted`() = runTest {
        stubCreate()
        every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns listOf(
            ReusedAddress("a", listOf(coin("a2", 10_000, isLocked = true)), hasSpent = true),
            ReusedAddress("c", listOf(coin("c1", 80_000, status = CoinStatus.SPENT)), hasSpent = false),
        )

        val drafts = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        assertTrue(drafts.isEmpty())
        verify(exactly = 0) { nativeSdk.draftTransaction(any(), any(), any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { nativeSdk.newAddress(any(), any()) }
    }

    @Test
    fun `coins in a pending transaction are moved too, as in Rollover`() = runTest {
        stubCreate()
        every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns listOf(
            ReusedAddress("a", listOf(coin("a1", 750_000, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)), hasSpent = true),
            ReusedAddress("b", listOf(coin("b1", 500_000, status = CoinStatus.OUTGOING_PENDING_CONFIRMATION)), hasSpent = false),
            ReusedAddress("c", listOf(coin("c1", 80_000, status = CoinStatus.OUTGOING_PENDING_BROADCAST)), hasSpent = false),
        )
        every {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh3" to Amount(80_000)), any(), any(), any(), any(), any(), any())
        } returns transactions[1]

        val drafts = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        // One transaction per address, as the Required transactions count shows.
        assertEquals(3, drafts.size)
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), listOf(TxInput("a1", 0)), any(), true, "", false, null) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh3" to Amount(80_000)), listOf(TxInput("c1", 0)), any(), true, "", false, null) }
    }

    @Test
    fun `consolidating into 1 address moves every movable coin in one transaction`() = runTest {
        stubCreate()
        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any()) } returns transactions[0]

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = false)).getOrThrow()

        verify(exactly = 1) {
            nativeSdk.draftTransaction(
                WALLET_ID, mapOf("fresh1" to Amount(1_250_000)), listOf(TxInput("a1", 0), TxInput("b1", 0)), any(), true, "", false, null,
            )
        }
        verify(exactly = 0) { nativeSdk.newAddress(any(), any()) }
    }

    @Test
    fun `an address that can't cover its fee is left out`() = runTest {
        stubCreate()
        every {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any())
        } throws NCNativeException("-1002:Amount too small")

        val drafts = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        assertEquals(listOf(transactions[0]), drafts)
    }

    @Test
    fun `every unaffordable code leaves the address out of the draft and the create`() = runTest {
        for (code in listOf(-1002, -1008, -1011)) {
            stubCreate()
            every {
                nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any())
            } throws NCNativeException("$code:Cannot pay the fee")
            every {
                nativeSdk.createTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any(), any(), any())
            } throws NCNativeException("$code:Cannot pay the fee")

            val drafts = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()
            val created = create(params(isAssisted = false)).getOrThrow()

            assertEquals("code $code", listOf(transactions[0]), drafts)
            assertEquals("code $code", listOf(transactions[0]), created)
        }
    }

    @Test
    fun `an unaffordable address and another create error still return what was created`() = runTest {
        stubCreate()
        every {
            nativeSdk.createTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), any(), any(), any(), any(), any(), any(), any(), any())
        } throws NCNativeException("-1011:Insufficient funds")
        every {
            nativeSdk.createTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any(), any(), any())
        } throws RuntimeException("boom")

        val error = create(params(isAssisted = true)).exceptionOrNull()

        // Nothing was created, and the error that is not about the fee is the one reported.
        assertEquals("boom", error?.message)
        coVerify(exactly = 0) { repository.batchTransactions(any(), any(), any(), any()) }
    }

    @Test
    fun `signing path fees are summed over the app-side batches`() = runTest {
        stubCreate()
        val keyPath = SigningPath(listOf(listOf(0)))
        val scriptPath = SigningPath(listOf(listOf(1)))
        every { nativeSdk.estimateConsolidateFeeForSigningPaths(WALLET_ID, any(), true) } returns
            listOf(keyPath to Amount(9_999), scriptPath to Amount(8_888))
        every {
            nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), true, "", true, scriptPath)
        } throws NCNativeException("-1009:Cannot draft")

        val fees = EstimateConsolidateFeeForSigningPathsUseCase(dispatcher, nativeSdk)(
            EstimateConsolidateFeeForSigningPathsUseCase.Params(WALLET_ID, separateAddress = true, feeRate = Amount(2_000))
        ).getOrThrow()

        // a1 and b1 only (fees 1_500 + 1_100), never the library's fees; a path the app can't draft
        // is left out rather than shown at 0.
        assertEquals(listOf(keyPath to Amount(2_600)), fees)
        verify(exactly = 0) {
            nativeSdk.draftTransaction(WALLET_ID, any(), match { inputs -> inputs.any { it.first == "a2" || it.first == "c1" } }, any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `an unaffordable batch adds nothing to a path, and a path failing for another reason alone throws`() = runTest {
        stubCreate()
        val path = SigningPath(listOf(listOf(0)))
        every { nativeSdk.estimateConsolidateFeeForSigningPaths(WALLET_ID, any(), true) } returns listOf(path to Amount(9_999))
        every {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), true, "", true, path)
        } throws NCNativeException("-1002:Amount too small")
        val estimate = EstimateConsolidateFeeForSigningPathsUseCase(dispatcher, nativeSdk)
        val params = EstimateConsolidateFeeForSigningPathsUseCase.Params(WALLET_ID, separateAddress = true, feeRate = Amount(2_000))

        assertEquals(listOf(path to Amount(1_500)), estimate(params).getOrThrow())

        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), true, "", true, path) } throws
            NCNativeException("-1009:Timelock not reached")
        assertEquals("-1009:Timelock not reached", estimate(params).exceptionOrNull()?.message)
    }

    @Test
    fun `an address a pending transaction pays to is not a destination`() = runTest {
        stubCreate()
        every { nativeSdk.getTransactionHistory(WALLET_ID, any(), 0) } returns listOf(
            Transaction(txId = "earlier-move", outputs = listOf(TxOutput("fresh1", Amount(1_000))), status = TransactionStatus.PENDING_SIGNATURES),
            Transaction(txId = "old", outputs = listOf(TxOutput("fresh2", Amount(1_000))), status = TransactionStatus.CONFIRMED),
        )
        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any()) } returns transactions[0]

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(750_000)), listOf(TxInput("a1", 0)), any(), true, "", false, null) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh3" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
        verify(exactly = 0) { nativeSdk.draftTransaction(WALLET_ID, match { "fresh1" in it }, any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `each address keeps its destination when the display order changes`() = runTest {
        stubCreate()
        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any()) } returns transactions[0]
        // b's coin is unconfirmed, so b is shown first; once it confirms, a comes first.
        val unconfirmed = listOf(
            ReusedAddress("a", listOf(coin("a1", 750_000)), hasSpent = false),
            ReusedAddress("b", listOf(coin("b1", 500_000).copy(time = 0L)), hasSpent = false),
        )
        val confirmed = listOf(unconfirmed[0], ReusedAddress("b", listOf(coin("b1", 500_000)), hasSpent = false))

        for (state in listOf(unconfirmed, confirmed)) {
            every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns state
            draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()
        }

        verify(exactly = 2) { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), listOf(TxInput("a1", 0)), any(), true, "", false, null) }
        verify(exactly = 2) { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
    }

    @Test
    fun `an escrow wallet is refused before any address is derived`() = runTest {
        stubCreate()
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID, escrow = true)

        val error = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).exceptionOrNull()

        assertEquals("Escrow wallet has a single address", error?.message)
        verify(exactly = 0) { nativeSdk.getAddressByIndex(any(), any(), any()) }
    }

    @Test
    fun `the destinations come right after the highest issued index, never an issued address`() = runTest {
        stubCreate()

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verify { nativeSdk.getAddressByIndex(any(), 5, any()) }
        verify(exactly = 0) { nativeSdk.getAddressByIndex(any(), less(5), any()) }
        verify(exactly = 0) { nativeSdk.draftTransaction(WALLET_ID, match { "issued" in it }, any(), any(), any(), any(), any(), any()) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a wallet that has issued no receive address starts at index 0`() = runTest {
        stubCreate()
        every { nativeSdk.getAddresses(WALLET_ID, any(), false) } returns emptyList()
        derivedAt = { index -> if (index == 0) "fresh1" else if (index == 1) "fresh2" else "derived$index" }

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verify { nativeSdk.getAddressByIndex(any(), 0, any()) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh1" to Amount(750_000)), any(), any(), any(), any(), any(), any()) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a derived address that is reused is skipped`() = runTest {
        stubCreate()
        // An emptied reused address past the issued ones (e.g. a coin received at a derived address).
        every { nativeSdk.getReusedAddresses(WALLET_ID, any()) } returns reused + ReusedAddress("fresh1", emptyList(), hasSpent = true)
        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any()) } returns transactions[0]

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(750_000)), listOf(TxInput("a1", 0)), any(), true, "", false, null) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh3" to Amount(500_000)), listOf(TxInput("b1", 0)), any(), true, "", false, null) }
    }

    @Test
    fun `deriving goes on past one chunk when many addresses are taken`() = runTest {
        stubCreate()
        val paidByPending = listOf("fresh1", "fresh2") + (8..30).map { "derived$it" }
        every { nativeSdk.getTransactionHistory(WALLET_ID, any(), 0) } returns listOf(
            Transaction(txId = "pending", outputs = paidByPending.map { TxOutput(it, Amount(1_000)) }, status = TransactionStatus.READY_TO_BROADCAST),
        )
        every { nativeSdk.draftTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any()) } returns transactions[0]

        draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).getOrThrow()

        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh3" to Amount(750_000)), any(), any(), any(), any(), any(), any()) }
        verify { nativeSdk.draftTransaction(WALLET_ID, mapOf("derived31" to Amount(500_000)), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `consolidate goes to the first unused address, not a fresh one`() = runTest {
        stubCreate()
        every { nativeSdk.getAddresses(WALLET_ID, false, false) } returns listOf("unused1", "unused2")

        assertEquals("unused1", getConsolidateAddress(WALLET_ID).getOrThrow())
        verify(exactly = 0) { nativeSdk.newAddress(any(), any()) }
        verify(exactly = 0) { nativeSdk.getAddressByIndex(any(), any(), any()) }
    }

    @Test
    fun `consolidate generates an address when the wallet has no unused one`() = runTest {
        stubCreate()
        every { nativeSdk.getAddresses(WALLET_ID, false, false) } returns emptyList()
        every { nativeSdk.newAddress(WALLET_ID, false) } returns "generated"

        assertEquals("generated", getConsolidateAddress(WALLET_ID).getOrThrow())
    }

    @Test
    fun `consolidate refuses an escrow wallet`() = runTest {
        stubCreate()
        every { nativeSdk.getWallet(WALLET_ID) } returns Wallet(id = WALLET_ID, escrow = true)

        val error = getConsolidateAddress(WALLET_ID).exceptionOrNull()

        assertEquals("Escrow wallet has a single address", error?.message)
    }

    @Test
    fun `deriving gives up when no address can be derived`() = runTest {
        stubCreate()
        every { nativeSdk.getAddressByIndex(any(), any(), any()) } returns emptyList()

        val error = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).exceptionOrNull()

        assertEquals("No new address to move the coins to", error?.message)
        verify(exactly = 0) { nativeSdk.draftTransaction(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `any other draft error fails the draft`() = runTest {
        stubCreate()
        every {
            nativeSdk.draftTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any())
        } throws NCNativeException("-1005:Invalid fee rate")

        val error = draft(DraftConsolidateTransactionsUseCase.Params(WALLET_ID, separateAddress = true)).exceptionOrNull()

        assertEquals("-1005:Invalid fee rate", error?.message)
    }

    @Test
    fun `a create error after a created transaction still returns and uploads it`() = runTest {
        stubCreate()
        every {
            nativeSdk.createTransaction(WALLET_ID, mapOf("fresh2" to Amount(500_000)), any(), any(), any(), any(), any(), any(), any(), any())
        } throws NCNativeException("-1013:Server request error")

        val created = create(params(isAssisted = true)).getOrThrow()

        assertEquals(listOf(transactions[0]), created)
        coVerify { repository.batchTransactions(WALLET_ID, GROUP_ID, emptyList(), listOf("psbt1")) }
    }

    @Test
    fun `a create error with nothing created fails the creation`() = runTest {
        stubCreate()
        every {
            nativeSdk.createTransaction(WALLET_ID, any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws NCNativeException("-1005:Invalid fee rate")

        val error = create(params(isAssisted = true)).exceptionOrNull()

        assertEquals("-1005:Invalid fee rate", error?.message)
        coVerify(exactly = 0) { repository.batchTransactions(any(), any(), any(), any()) }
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
