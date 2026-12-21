package com.nunchuk.android.main.addressreuse

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.TxOutput
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.EstimateFeeRates
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.usecase.EstimateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.addressreuse.GetConsolidateAddressUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.usecase.addressreuse.ConsolidateServerException
import com.nunchuk.android.usecase.addressreuse.CreateConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.DraftConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.EstimateConsolidateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.addressreuse.GetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.SeparateTransactionsSummary
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.SetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import com.nunchuk.android.usecase.coin.UnLockCoinUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddressReuseViewModelTest {
    private val getReusedAddresses = mockk<GetReusedAddressesUseCase>()
    private val getAllTags = mockk<GetAllTagsUseCase>()
    private val getDismissed = mockk<GetAddressReuseDismissedUseCase>()
    private val setDismissed = mockk<SetAddressReuseDismissedUseCase>()
    private val getConsolidateAddress = mockk<GetConsolidateAddressUseCase>()
    private val getWallet = mockk<GetWalletDetail2UseCase>()
    private val estimateFee = mockk<EstimateFeeUseCase>()
    private val estimateSigningPaths = mockk<EstimateFeeForSigningPathsUseCase>()
    private val draftConsolidate = mockk<DraftConsolidateTransactionsUseCase>()
    private val estimateConsolidatePaths = mockk<EstimateConsolidateFeeForSigningPathsUseCase>()
    private val createConsolidate = mockk<CreateConsolidateTransactionsUseCase>()
    private val assistedWalletManager = mockk<AssistedWalletManager>()
    private val unLockCoin = mockk<UnLockCoinUseCase>()
    private val dismissed = MutableStateFlow(false)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { getDismissed(WALLET_ID) } returns dismissed.map { Result.success(it) }
        coEvery { getAllTags(WALLET_ID) } returns Result.success(listOf(CoinTag(id = 1, name = "#kyc")))
        coEvery { getConsolidateAddress(WALLET_ID) } returns Result.success(FRESH_ADDRESS)
        coEvery { getWallet(WALLET_ID) } returns Result.success(Wallet(id = WALLET_ID))
        coEvery { estimateFee(Unit) } returns Result.success(EstimateFeeRates(priorityRate = 2000, standardRate = 2000, economicRate = 2000, minimumFee = 2000))
        every { assistedWalletManager.getWalletPlan(WALLET_ID) } returns MembershipPlan.NONE
        every { assistedWalletManager.getGroupId(WALLET_ID) } returns null
        every { assistedWalletManager.isActiveAssistedWallet(WALLET_ID) } returns false
        coEvery { unLockCoin(any()) } returns Result.success(true)
        coEvery { draftConsolidate(any()) } returns Result.success(separateDrafts)
        coEvery { setDismissed(WALLET_ID) } coAnswers {
            dismissed.value = true
            Result.success(Unit)
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(addresses: List<ReusedAddress>): AddressReuseViewModel {
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(addresses)
        return create(SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID)))
    }

    private fun create(handle: SavedStateHandle) = AddressReuseViewModel(
        savedStateHandle = handle,
        getReusedAddressesUseCase = getReusedAddresses,
        getAllTagsUseCase = getAllTags,
        getAddressReuseDismissedUseCase = getDismissed,
        setAddressReuseDismissedUseCase = setDismissed,
        getConsolidateAddressUseCase = getConsolidateAddress,
        getWalletDetail2UseCase = getWallet,
        estimateFeeUseCase = estimateFee,
        estimateFeeForSigningPathsUseCase = estimateSigningPaths,
        draftConsolidateTransactionsUseCase = draftConsolidate,
        estimateConsolidateFeeForSigningPathsUseCase = estimateConsolidatePaths,
        createConsolidateTransactionsUseCase = createConsolidate,
        assistedWalletManager = assistedWalletManager,
        unLockCoinUseCase = unLockCoin,
    )

    private fun address(name: String, hasSpent: Boolean, coins: Int) = ReusedAddress(
        address = name,
        unspentOutputs = List(coins) { UnspentOutput(txid = "$name-$it") },
        hasSpent = hasSpent,
    )

    @Test
    fun `multiple addresses use the plural intro and show both CTAs`() {
        val state = viewModel(listOf(address("a", true, 1), address("b", false, 2))).state.value

        assertEquals(ReusedAddressesIntro.MULTIPLE_ADDRESSES, state.intro)
        assertEquals(3, state.coinCount)
        assertEquals(mapOf(1 to CoinTag(id = 1, name = "#kyc")), state.tags)
        assertTrue(state.showMove)
        assertTrue(state.showDismiss)
        assertFalse(state.isEmpty)
    }

    @Test
    fun `one address with several coins uses the single-address intro`() {
        val state = viewModel(listOf(address("a", false, 2))).state.value

        assertEquals(ReusedAddressesIntro.SINGLE_ADDRESS, state.intro)
        assertTrue(state.showMove)
    }

    @Test
    fun `one coin on a spent-from address uses the single-coin intro`() {
        val state = viewModel(listOf(address("a", true, 1))).state.value

        assertEquals(ReusedAddressesIntro.SINGLE_COIN, state.intro)
    }

    @Test
    fun `no reused addresses shows the empty state without CTAs`() {
        val state = viewModel(emptyList()).state.value

        assertTrue(state.isEmpty)
        assertNull(state.intro)
        assertFalse(state.showMove)
        assertFalse(state.showDismiss)
    }

    @Test
    fun `dismiss is hidden once the warning was dismissed`() {
        dismissed.value = true
        val state = viewModel(listOf(address("a", true, 2))).state.value

        assertTrue(state.isDismissed)
        assertTrue(state.showMove)
        assertFalse(state.showDismiss)
    }

    @Test
    fun `dismiss stores the flag and emits Dismissed`() = runTest {
        val vm = viewModel(listOf(address("a", true, 2)))
        val events = mutableListOf<AddressReuseEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.toList(events) }

        vm.onDismissClicked()

        assertEquals(listOf(AddressReuseEvent.Dismissed), events)
        coVerify(exactly = 1) { setDismissed(WALLET_ID) }
        assertFalse(vm.state.value.showDismiss)
    }

    @Test
    fun `a load error is not shown as the empty state and a retry recovers`() = runTest {
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.failure(IllegalStateException("boom"))
        val vm = create(SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID)))
        val events = mutableListOf<AddressReuseEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.toList(events) }

        vm.loadReusedAddresses()

        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.Error("boom")), events)
        assertTrue(vm.state.value.isLoaded)
        assertEquals("boom", vm.state.value.loadError)
        // A failed check is not "no reused addresses", and offers no CTAs.
        assertFalse(vm.state.value.isEmpty)
        assertFalse(vm.state.value.showMove)

        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(listOf(address("a", true, 1)))
        vm.loadReusedAddresses()

        assertNull(vm.state.value.loadError)
        assertEquals(1, vm.state.value.addresses.size)
    }


    private fun coin(id: String, amount: Long, isLocked: Boolean = false, status: CoinStatus = CoinStatus.CONFIRMED) =
        UnspentOutput(txid = id, vout = 1, amount = Amount(amount), isLocked = isLocked, status = status)

    private fun TestScope.collectEvents(vm: AddressReuseViewModel): MutableList<AddressReuseEvent> {
        val events = mutableListOf<AddressReuseEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.toList(events) }
        return events
    }

    @Test
    fun `move with coins on 2+ addresses shows the option sheet`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100)), hasSpent = true),
                ReusedAddress("b", listOf(coin("b1", 200)), hasSpent = false),
            )
        )
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertTrue(vm.state.value.showMoveOptions)
        assertTrue(events.isEmpty())
        coVerify(exactly = 0) { getConsolidateAddress(any()) }
    }

    @Test
    fun `move with one movable address skips the sheet and consolidates`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50)), hasSpent = true),
                // Only spent coins: this address does not count.
                ReusedAddress(
                    "b",
                    listOf(coin("b1", 200, status = CoinStatus.SPENT), coin("b2", 300, status = CoinStatus.SPENT)),
                    hasSpent = false,
                ),
            )
        )
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertFalse(vm.state.value.showMoveOptions)
        val consolidate = events.filterIsInstance<AddressReuseEvent.Consolidate>().single()
        assertEquals(listOf("a1", "a2"), consolidate.params.inputs.map { it.txid })
    }

    @Test
    fun `move with only spent coins reports nothing to move`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100, isLocked = true, status = CoinStatus.SPENT)), hasSpent = true),
                ReusedAddress("b", listOf(coin("b1", 200, status = CoinStatus.SPENT)), hasSpent = false),
            )
        )
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.NoMovableCoins), events)
        assertFalse(vm.state.value.showMoveOptions)
    }

    private val withLockedCoin = listOf(
        ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50, isLocked = true)), hasSpent = true),
        ReusedAddress(
            "b",
            listOf(coin("b1", 200), coin("b2", 400, isLocked = true, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
            hasSpent = false,
        ),
    )

    private val afterUnlock = listOf(
        ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50)), hasSpent = true),
        ReusedAddress(
            "b",
            listOf(coin("b1", 200), coin("b2", 400, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
            hasSpent = false,
        ),
    )

    @Test
    fun `move with a locked coin asks to unlock it first`() = runTest {
        val vm = viewModel(withLockedCoin)
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.ConfirmUnlockCoins), events)
        assertFalse(vm.state.value.showMoveOptions)
        coVerify(exactly = 0) { unLockCoin(any()) }
        coVerify(exactly = 0) { getConsolidateAddress(any()) }
    }

    @Test
    fun `move without a locked coin shows no unlock prompt`() = runTest {
        val vm = viewModel(afterUnlock)
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertFalse(AddressReuseEvent.ConfirmUnlockCoins in events)
        assertTrue(vm.state.value.showMoveOptions)
    }

    @Test
    fun `yes unlocks the locked coins, then continues the move`() = runTest {
        every { assistedWalletManager.getGroupId(WALLET_ID) } returns "group"
        every { assistedWalletManager.isActiveAssistedWallet(WALLET_ID) } returns true
        val vm = viewModel(withLockedCoin)
        val events = collectEvents(vm)
        vm.onMoveClicked()
        val params = mutableListOf<UnLockCoinUseCase.Params>()
        coEvery { unLockCoin(capture(params)) } coAnswers {
            coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(afterUnlock)
            Result.success(true)
        }

        vm.onUnlockCoinsConfirmed()

        // a2 and b2: a locked coin in a pending transaction is moved too, as in Rollover.
        assertEquals(
            listOf("a2", "b2").map { txId ->
                UnLockCoinUseCase.Params(groupId = "group", walletId = WALLET_ID, txId = txId, vout = 1, isAssistedWallet = true)
            },
            params,
        )
        assertEquals(afterUnlock, vm.state.value.addresses)
        // a (a1 + a2) and b (b1 + b2) are on 2 addresses: the option sheet.
        assertTrue(vm.state.value.showMoveOptions)
        assertFalse(events.any { it is AddressReuseEvent.Error })
    }

    @Test
    fun `yes on one address consolidates the formerly locked coins too`() = runTest {
        val locked = listOf(ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50, isLocked = true)), hasSpent = true))
        val unlocked = listOf(ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50)), hasSpent = true))
        val vm = viewModel(locked)
        val events = collectEvents(vm)
        coEvery { unLockCoin(any()) } coAnswers {
            coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(unlocked)
            Result.success(true)
        }

        vm.onMoveClicked()
        vm.onUnlockCoinsConfirmed()

        val consolidate = events.filterIsInstance<AddressReuseEvent.Consolidate>().single()
        assertEquals(listOf("a1", "a2"), consolidate.params.inputs.map { it.txid })
        assertFalse(consolidate.params.inputs.any { it.isLocked })
    }

    @Test
    fun `no on the unlock prompt does nothing`() = runTest {
        val vm = viewModel(withLockedCoin)
        val events = collectEvents(vm)

        vm.onMoveClicked()

        // "No" only closes the dialog: the view model is not called again.
        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.ConfirmUnlockCoins), events)
        coVerify(exactly = 0) { unLockCoin(any()) }
        assertFalse(vm.state.value.showMoveOptions)
        coVerify(exactly = 0) { getConsolidateAddress(any()) }
        coVerify(exactly = 0) { draftConsolidate(any()) }
    }

    @Test
    fun `a failing unlock shows the error and stays on the list`() = runTest {
        val vm = viewModel(withLockedCoin)
        val events = collectEvents(vm)
        coEvery { unLockCoin(any()) } returns Result.failure(IllegalStateException("unlock failed"))

        vm.onMoveClicked()
        vm.onUnlockCoinsConfirmed()

        assertEquals(
            listOf(
                AddressReuseEvent.ConfirmUnlockCoins,
                AddressReuseEvent.Loading(true),
                AddressReuseEvent.Loading(false),
                AddressReuseEvent.Error("unlock failed"),
            ),
            events,
        )
        assertFalse(vm.state.value.showMoveOptions)
        coVerify(exactly = 0) { getConsolidateAddress(any()) }
    }

    @Test
    fun `a coin still locked after the unlock asks again instead of moving`() = runTest {
        val vm = viewModel(withLockedCoin)
        val events = collectEvents(vm)

        vm.onMoveClicked()
        // The list read after the unlock still shows a2 locked.
        vm.onUnlockCoinsConfirmed()

        assertEquals(2, events.count { it == AddressReuseEvent.ConfirmUnlockCoins })
        assertFalse(vm.state.value.showMoveOptions)
    }

    @Test
    fun `consolidate moves every unspent coin, pending ones included, to the first unused address`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100)), hasSpent = true),
                ReusedAddress(
                    "b",
                    listOf(coin("b1", 200), coin("b2", 400, status = CoinStatus.OUTGOING_PENDING_CONFIRMATION)),
                    hasSpent = false,
                ),
            )
        )
        val events = collectEvents(vm)
        vm.onMoveClicked()

        vm.onConsolidateSelected()

        assertFalse(vm.state.value.showMoveOptions)
        val params = events.filterIsInstance<AddressReuseEvent.Consolidate>().single().params
        assertEquals(FRESH_ADDRESS, params.address)
        assertEquals(listOf("a1", "b1", "b2"), params.inputs.map { it.txid })
        assertEquals(Amount(700), params.amount)
        assertEquals(listOf(TxInput("a1", 1), TxInput("b1", 1), TxInput("b2", 1)), params.txInputs)
        // Customize groups these coins; only "a" was spent from.
        assertEquals(listOf("a"), params.spentFromAddresses)
        assertFalse(params.isMiniscript)
        assertEquals(params, vm.pendingConsolidate)
        assertEquals(
            listOf(AddressReuseEvent.Loading(true), AddressReuseEvent.Loading(false)),
            events.filterIsInstance<AddressReuseEvent.Loading>(),
        )
    }

    @Test
    fun `consolidate marks a miniscript wallet`() = runTest {
        coEvery { getWallet(WALLET_ID) } returns Result.success(Wallet(id = WALLET_ID, miniscript = "and(pk(A),older(10))"))
        val vm = viewModel(listOf(ReusedAddress("a", listOf(coin("a1", 100)), hasSpent = true)))
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertTrue(events.filterIsInstance<AddressReuseEvent.Consolidate>().single().params.isMiniscript)
    }

    @Test
    fun `a fresh address that fails to load shows an error and stays on the list`() = runTest {
        coEvery { getConsolidateAddress(WALLET_ID) } returns Result.failure(IllegalStateException("no address"))
        val vm = viewModel(listOf(ReusedAddress("a", listOf(coin("a1", 100)), hasSpent = true)))
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertEquals(
            listOf(
                AddressReuseEvent.Loading(true),
                AddressReuseEvent.Loading(false),
                AddressReuseEvent.Error("no address"),
            ),
            events,
        )
        assertNull(vm.pendingConsolidate)
    }

    private val twoAddresses = listOf(
        ReusedAddress("a", listOf(coin("a1", 750_000).copy(tags = setOf(1))), hasSpent = true),
        ReusedAddress("b", listOf(coin("b1", 500_000)), hasSpent = false),
    )

    private val separateDrafts = listOf(
        Transaction(
            txId = "tx1",
            psbt = "psbt1",
            inputs = listOf(TxInput("a1", 1)),
            outputs = listOf(TxOutput("tb1qnew1", Amount(748_500))),
            fee = Amount(1_500),
        ),
        Transaction(
            txId = "tx2",
            psbt = "psbt2",
            inputs = listOf(TxInput("b1", 1)),
            outputs = listOf(TxOutput("tb1qnew2", Amount(498_900))),
            fee = Amount(1_100),
        ),
    )

    @Test
    fun `separate drafts one transaction per address and opens the summary`() = runTest {
        val captured = slot<DraftConsolidateTransactionsUseCase.Params>()
        coEvery { draftConsolidate(capture(captured)) } returns Result.success(separateDrafts)
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)
        vm.onMoveClicked()

        vm.onSeparateSelected()

        assertFalse(vm.state.value.showMoveOptions)
        assertEquals(
            listOf(
                AddressReuseEvent.Loading(true),
                AddressReuseEvent.Loading(false),
                AddressReuseEvent.OpenSeparateSummary,
            ),
            events,
        )
        with(captured.captured) {
            assertEquals(WALLET_ID, walletId)
            assertTrue(separateAddress)
            // The fee screen's default rate, not the library's own estimate.
            assertEquals(Amount(2000), feeRate)
            assertNull(signingPath)
        }
        val separate = vm.state.value.separate
        assertEquals(SeparateTransactionsSummary(2, Amount(2_600), Amount(1_250_000)), separate.summary)
        assertEquals(listOf("tb1qnew1", "tb1qnew2"), separate.transactions.map { it.address })
        assertEquals(mapOf(1 to CoinTag(id = 1, name = "#kyc")), separate.transactions[0].tags)
        assertEquals(Amount(748_500), separate.transactions[0].amount)
        assertEquals(Amount(1_100), separate.transactions[1].fee)
        coVerify(exactly = 0) { getConsolidateAddress(any()) }
    }

    @Test
    fun `separate falls back to the library rate when the fee rates can't load`() = runTest {
        coEvery { estimateFee(Unit) } returns Result.failure(IllegalStateException("offline"))
        val captured = slot<DraftConsolidateTransactionsUseCase.Params>()
        coEvery { draftConsolidate(capture(captured)) } returns Result.success(separateDrafts)
        val vm = viewModel(twoAddresses)

        vm.onSeparateSelected()

        assertEquals(Amount(-1), captured.captured.feeRate)
        assertNotNull(vm.state.value.separate.summary)
    }

    @Test
    fun `an empty separate draft shows an error and stays on the list`() = runTest {
        coEvery { draftConsolidate(any()) } returns Result.success(emptyList())
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)

        vm.onSeparateSelected()

        assertEquals(
            listOf(
                AddressReuseEvent.Loading(true),
                AddressReuseEvent.NoSeparateTransactions,
                AddressReuseEvent.Loading(false),
            ),
            events,
        )
        assertNull(vm.state.value.separate.summary)
    }

    @Test
    fun `a failing separate draft shows its message`() = runTest {
        coEvery { draftConsolidate(any()) } returns Result.failure(IllegalStateException("native error"))
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)

        vm.onSeparateSelected()

        assertTrue(AddressReuseEvent.Error("native error") in events)
        assertFalse(AddressReuseEvent.OpenSeparateSummary in events)
    }

    @Test
    fun `separate walks summary, fee, review and broadcast, then reports the created count`() = runTest {
        val path = SigningPath(listOf(listOf(1)))
        coEvery { getWallet(WALLET_ID) } returns Result.success(Wallet(id = WALLET_ID, miniscript = "tr(...)"))
        coEvery { estimateConsolidatePaths(any()) } returns Result.success(listOf(path to Amount(2_600)))
        val createParams = slot<CreateConsolidateTransactionsUseCase.Params>()
        coEvery { createConsolidate(capture(createParams)) } returns Result.success(separateDrafts)
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)

        vm.onSeparateSelected()
        assertTrue(vm.separateParams.isMiniscript)
        val countParams = slot<EstimateConsolidateFeeForSigningPathsUseCase.Params>()
        coEvery { estimateConsolidatePaths(capture(countParams)) } returns Result.success(listOf(path to Amount(2_600)))
        assertEquals(1, vm.countSeparateSigningPaths().getOrThrow())
        assertEquals(Amount(2000), countParams.captured.feeRate)
        assertEquals(path, vm.separateSingleSigningPath)
        vm.onSeparateSigningPathSelected(path)

        val reviewDraft = slot<DraftConsolidateTransactionsUseCase.Params>()
        coEvery { draftConsolidate(capture(reviewDraft)) } returns Result.success(separateDrafts)
        vm.onSeparateFeeSelected(Amount(5_000))
        assertEquals(Amount(5_000), reviewDraft.captured.feeRate)
        assertEquals(path, reviewDraft.captured.signingPath)

        vm.createSeparateTransactions()

        assertEquals(
            listOf(
                AddressReuseEvent.OpenSeparateSummary,
                AddressReuseEvent.OpenSeparateReview,
                AddressReuseEvent.SeparateTransactionsCreated(2),
            ),
            events.filter { it !is AddressReuseEvent.Loading },
        )
        with(createParams.captured) {
            assertEquals(WALLET_ID, walletId)
            assertTrue(separateAddress)
            assertEquals(Amount(5_000), feeRate)
            assertEquals(path, signingPath)
            assertFalse(isAssisted)
            assertFalse(randomizeBroadcast)
        }
    }

    @Test
    fun `a free wallet gets the reminder only and never randomizes`() = runTest {
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()

        assertFalse(vm.state.value.separate.isAssisted)
        assertFalse(vm.separateParams.isAssisted)
    }

    @Test
    fun `an assisted wallet randomizes within the chosen days by default`() = runTest {
        every { assistedWalletManager.getWalletPlan(WALLET_ID) } returns MembershipPlan.IRON_HAND
        every { assistedWalletManager.getGroupId(WALLET_ID) } returns "group-1"
        val createParams = slot<CreateConsolidateTransactionsUseCase.Params>()
        coEvery { createConsolidate(capture(createParams)) } returns Result.success(separateDrafts)
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()

        val separate = vm.state.value.separate
        assertTrue(separate.isAssisted)
        assertTrue(separate.randomizeBroadcast)
        assertEquals(4, separate.days)

        vm.onBroadcastDaysChanged(6)
        vm.createSeparateTransactions()
        with(createParams.captured) {
            assertTrue(isAssisted)
            assertEquals("group-1", groupId)
            assertTrue(randomizeBroadcast)
            assertEquals(6, days)
        }

        vm.onRandomizeBroadcastChanged(false)
        vm.createSeparateTransactions()
        assertFalse(createParams.captured.randomizeBroadcast)
    }

    @Test
    fun `a failing or empty create stays on the broadcast screen with an error`() = runTest {
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()
        val events = collectEvents(vm)

        coEvery { createConsolidate(any()) } returns Result.failure(IllegalStateException("batch failed"))
        vm.createSeparateTransactions()
        coEvery { createConsolidate(any()) } returns Result.success(emptyList())
        vm.createSeparateTransactions()

        assertEquals(
            listOf(AddressReuseEvent.Error("batch failed"), AddressReuseEvent.NoSeparateTransactions),
            events.filter { it !is AddressReuseEvent.Loading },
        )
    }

    @Test
    fun `a failing signing-path count is reported`() = runTest {
        coEvery { estimateConsolidatePaths(any()) } returns Result.failure(IllegalStateException("no paths"))
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)

        assertTrue(vm.countSeparateSigningPaths().isFailure)
        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.Error("no paths")), events)
    }

    @Test
    fun `a server error after creation retries only the upload`() = runTest {
        every { assistedWalletManager.getWalletPlan(WALLET_ID) } returns MembershipPlan.IRON_HAND
        val calls = mutableListOf<CreateConsolidateTransactionsUseCase.Params>()
        coEvery { createConsolidate(capture(calls)) } returns
            Result.failure(ConsolidateServerException(separateDrafts, batched = true, IllegalStateException("offline"))) andThen
            Result.success(separateDrafts)
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()
        val events = collectEvents(vm)

        vm.createSeparateTransactions()
        vm.createSeparateTransactions()

        assertEquals(
            listOf(AddressReuseEvent.Error("offline"), AddressReuseEvent.SeparateTransactionsCreated(2)),
            events.filter { it !is AddressReuseEvent.Loading },
        )
        assertNull(calls[0].createdTxIds)
        assertEquals(listOf("tx1", "tx2"), calls[1].createdTxIds)
        assertTrue(calls[1].alreadyBatched)
    }

    @Test
    fun `starting again while an upload is owed goes back to its retry, also after process death`() = runTest {
        every { assistedWalletManager.getWalletPlan(WALLET_ID) } returns MembershipPlan.IRON_HAND
        coEvery { createConsolidate(any()) } returns
            Result.failure(ConsolidateServerException(separateDrafts, batched = false, IllegalStateException("offline")))
        val handle = SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID))
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(twoAddresses)
        val vm = create(handle)
        vm.onSeparateSelected()
        vm.createSeparateTransactions()

        // Back on the list, the user taps Move or picks "Move to separate addresses" again.
        val events = collectEvents(vm)
        assertTrue(vm.hasPendingUpload)
        vm.onMoveClicked()
        vm.onSeparateSelected()
        assertEquals(
            listOf<AddressReuseEvent>(AddressReuseEvent.OpenSeparateBroadcast, AddressReuseEvent.OpenSeparateBroadcast),
            events,
        )

        // The process dies; the restored view model still only uploads.
        val calls = mutableListOf<CreateConsolidateTransactionsUseCase.Params>()
        coEvery { createConsolidate(capture(calls)) } returns Result.success(separateDrafts)
        val restored = create(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        restored.createSeparateTransactions()

        assertEquals(listOf("tx1", "tx2"), calls.single().createdTxIds)
        assertFalse(calls.single().alreadyBatched)
        // The summary draft and the check before the first create; the retry drafts nothing.
        coVerify(exactly = 2) { draftConsolidate(any()) }
    }

    @Test
    fun `a restored screen drafts only after the addresses loaded`() = runTest {
        val withLocked = listOf(
            ReusedAddress("a", listOf(coin("a1", 750_000), coin("a2", 10_000, isLocked = true)), hasSpent = true),
            ReusedAddress("b", listOf(coin("b1", 500_000)), hasSpent = false),
        )
        val addressesLoaded = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { getReusedAddresses(WALLET_ID) } coAnswers {
            addressesLoaded.await()
            Result.success(withLocked)
        }
        val vm = create(
            SavedStateHandle(
                mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID, "separate_params" to SeparateParams())
            )
        )

        vm.ensureSeparateDrafts()
        coVerify(exactly = 0) { draftConsolidate(any()) }
        addressesLoaded.complete(Unit)

        coVerify(exactly = 1) { draftConsolidate(any()) }
        assertEquals(2, vm.state.value.separate.summary?.count)
    }

    @Test
    fun `a wallet that fails to load stops before drafting`() = runTest {
        coEvery { getWallet(WALLET_ID) } returns Result.failure(IllegalStateException("no wallet"))
        val vm = viewModel(twoAddresses)
        val events = collectEvents(vm)

        vm.onSeparateSelected()

        assertTrue(AddressReuseEvent.Error("no wallet") in events)
        coVerify(exactly = 0) { draftConsolidate(any()) }
    }

    @Test
    fun `nothing is created without a reviewed draft`() = runTest {
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(twoAddresses)
        val vm = create(
            SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID, "separate_params" to SeparateParams()))
        )

        vm.createSeparateTransactions()

        coVerify(exactly = 0) { createConsolidate(any()) }
    }

    @Test
    fun `transactions that changed since the review go back to the review`() = runTest {
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()
        val events = collectEvents(vm)
        // A coin arrived on a reused address after the review: the draft now has more to move.
        val changed = listOf(separateDrafts[0], separateDrafts[1].copy(outputs = listOf(TxOutput("tb1qnew2", Amount(598_900)))))
        coEvery { draftConsolidate(any()) } returns Result.success(changed)

        vm.createSeparateTransactions()

        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.SeparateReviewChanged), events.filter { it !is AddressReuseEvent.Loading })
        assertEquals(Amount(598_900), vm.state.value.separate.transactions[1].amount)
        coVerify(exactly = 0) { createConsolidate(any()) }
    }

    @Test
    fun `a new destination with the same totals goes back to the review`() = runTest {
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()
        val events = collectEvents(vm)
        // The reviewed destination was paid meanwhile, so the redraft picks the next unused address.
        val moved = listOf(separateDrafts[0].copy(outputs = listOf(TxOutput("tb1qnew3", Amount(748_500)))), separateDrafts[1])
        coEvery { draftConsolidate(any()) } returns Result.success(moved)

        vm.createSeparateTransactions()

        assertTrue(AddressReuseEvent.SeparateReviewChanged in events)
        assertEquals("tb1qnew3", vm.state.value.separate.transactions[0].address)
        coVerify(exactly = 0) { createConsolidate(any()) }
    }

    @Test
    fun `a coin locked after the review goes back to the review`() = runTest {
        val vm = viewModel(twoAddresses)
        vm.onSeparateSelected()
        val events = collectEvents(vm)
        val nowLocked = listOf(
            ReusedAddress("a", listOf(coin("a1", 750_000, isLocked = true)), hasSpent = true),
            ReusedAddress("b", listOf(coin("b1", 500_000)), hasSpent = false),
        )
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(nowLocked)
        vm.loadReusedAddresses()
        // The locked coin stays put, so only address b is left to move.
        coEvery { draftConsolidate(any()) } returns Result.success(listOf(separateDrafts[1]))

        vm.createSeparateTransactions()

        assertTrue(AddressReuseEvent.SeparateReviewChanged in events)
        assertEquals(1, vm.state.value.separate.transactions.size)
        coVerify(exactly = 0) { createConsolidate(any()) }
    }

    @Test
    fun `broadcast choices survive process death`() {
        val handle = SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID))
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(twoAddresses)
        val vm = create(handle)
        vm.onSeparateSelected()
        vm.onRandomizeBroadcastChanged(false)
        vm.onBroadcastDaysChanged(7)

        val restored = create(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))

        assertFalse(restored.state.value.separate.randomizeBroadcast)
        assertEquals(7, restored.state.value.separate.days)
    }

    @Test
    fun `a restored view model shows the broadcast variant of the saved wallet`() {
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(twoAddresses)
        val vm = create(
            SavedStateHandle(
                mapOf(
                    AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID,
                    "separate_params" to SeparateParams(isAssisted = true),
                )
            )
        )

        assertTrue(vm.state.value.separate.isAssisted)
    }

    @Test
    fun `a restored separate screen drafts again with the saved choices`() = runTest {
        val path = SigningPath(listOf(listOf(0)))
        val saved = SeparateParams(isMiniscript = true, isAssisted = true, signingPath = path, feeRate = Amount(3_000))
        val captured = slot<DraftConsolidateTransactionsUseCase.Params>()
        coEvery { draftConsolidate(capture(captured)) } returns Result.success(separateDrafts)
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(twoAddresses)
        val vm = create(
            SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID, "separate_params" to saved))
        )

        vm.ensureSeparateDrafts()

        assertEquals(Amount(3_000), captured.captured.feeRate)
        assertEquals(path, captured.captured.signingPath)
        assertEquals(2, vm.state.value.separate.summary?.count)
        assertTrue(vm.state.value.separate.isAssisted)
    }

    @Test
    fun `signing paths are counted for the consolidation inputs with the fee subtracted`() = runTest {
        val path = SigningPath(listOf(listOf(0)))
        val captured = slot<EstimateFeeForSigningPathsUseCase.Params>()
        coEvery { estimateSigningPaths(capture(captured)) } returns Result.success(listOf(path to Amount(150)))
        val vm = viewModel(listOf(ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 200)), hasSpent = true)))
        val params = ConsolidateParams(FRESH_ADDRESS, listOf(coin("a1", 100), coin("a2", 200)), isMiniscript = true)

        assertEquals(1, vm.countConsolidateSigningPaths(params))

        assertEquals(path, vm.signingPath)
        with(captured.captured) {
            assertEquals(WALLET_ID, walletId)
            assertEquals(mapOf(FRESH_ADDRESS to Amount(300)), outputs)
            assertEquals(listOf(TxInput("a1", 1), TxInput("a2", 1)), inputs)
            assertTrue(subtractFeeFromAmount)
            assertEquals(Amount(2000), feeRate)
        }

        coEvery { estimateSigningPaths(any()) } returns Result.success(listOf(path to Amount(1), path to Amount(2)))
        assertEquals(2, vm.countConsolidateSigningPaths(params))
        assertNull(vm.signingPath)
    }

    @Test
    fun `a restored view model still has the pending consolidation`() {
        val params = ConsolidateParams(FRESH_ADDRESS, listOf(coin("a1", 100)), isMiniscript = true)
        val handle = SavedStateHandle(
            mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID, "pending_consolidate" to params)
        )
        coEvery { getReusedAddresses(WALLET_ID) } returns Result.success(emptyList())
        val vm = create(handle)

        assertEquals(params, vm.pendingConsolidate)
    }

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val FRESH_ADDRESS = "tb1qfresh"
    }
}
