package com.nunchuk.android.main.addressreuse

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.EstimateFeeRates
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.usecase.EstimateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.wallet.GetUnusedWalletAddressUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.usecase.addressreuse.GetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.SetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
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
    private val getUnusedAddress = mockk<GetUnusedWalletAddressUseCase>()
    private val getWallet = mockk<GetWalletDetail2UseCase>()
    private val estimateFee = mockk<EstimateFeeUseCase>()
    private val estimateSigningPaths = mockk<EstimateFeeForSigningPathsUseCase>()
    private val dismissed = MutableStateFlow(false)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { getDismissed(WALLET_ID) } returns dismissed.map { Result.success(it) }
        coEvery { getAllTags(WALLET_ID) } returns Result.success(listOf(CoinTag(id = 1, name = "#kyc")))
        coEvery { getUnusedAddress(WALLET_ID) } returns Result.success(listOf(FRESH_ADDRESS, "other"))
        coEvery { getWallet(WALLET_ID) } returns Result.success(Wallet(id = WALLET_ID))
        coEvery { estimateFee(Unit) } returns Result.success(EstimateFeeRates(priorityRate = 2000, standardRate = 2000, economicRate = 2000, minimumFee = 2000))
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
        return AddressReuseViewModel(
            savedStateHandle = SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID)),
            getReusedAddressesUseCase = getReusedAddresses,
            getAllTagsUseCase = getAllTags,
            getAddressReuseDismissedUseCase = getDismissed,
            setAddressReuseDismissedUseCase = setDismissed,
            getUnusedWalletAddressUseCase = getUnusedAddress,
            getWalletDetail2UseCase = getWallet,
            estimateFeeUseCase = estimateFee,
            estimateFeeForSigningPathsUseCase = estimateSigningPaths,
        )
    }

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
        val vm = AddressReuseViewModel(
            savedStateHandle = SavedStateHandle(mapOf(AddressReuseActivity.EXTRA_WALLET_ID to WALLET_ID)),
            getReusedAddressesUseCase = getReusedAddresses,
            getAllTagsUseCase = getAllTags,
            getAddressReuseDismissedUseCase = getDismissed,
            setAddressReuseDismissedUseCase = setDismissed,
            getUnusedWalletAddressUseCase = getUnusedAddress,
            getWalletDetail2UseCase = getWallet,
            estimateFeeUseCase = estimateFee,
            estimateFeeForSigningPathsUseCase = estimateSigningPaths,
        )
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
        coVerify(exactly = 0) { getUnusedAddress(any()) }
    }

    @Test
    fun `move with one movable address skips the sheet and consolidates`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50)), hasSpent = true),
                // Only locked or pending coins: this address does not count.
                ReusedAddress(
                    "b",
                    listOf(coin("b1", 200, isLocked = true), coin("b2", 300, status = CoinStatus.OUTGOING_PENDING_SIGNATURES)),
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
    fun `move with only locked and pending coins reports nothing to move`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100, isLocked = true)), hasSpent = true),
                ReusedAddress("b", listOf(coin("b1", 200, status = CoinStatus.OUTGOING_PENDING_BROADCAST)), hasSpent = false),
            )
        )
        val events = collectEvents(vm)

        vm.onMoveClicked()

        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.NoMovableCoins), events)
        assertFalse(vm.state.value.showMoveOptions)
    }

    @Test
    fun `consolidate moves every movable coin to the first unused address`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100), coin("a2", 50, isLocked = true)), hasSpent = true),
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
        assertEquals(listOf("a1", "b1"), params.inputs.map { it.txid })
        assertEquals(Amount(300), params.amount)
        assertEquals(listOf(TxInput("a1", 1), TxInput("b1", 1)), params.txInputs)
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
        coEvery { getUnusedAddress(WALLET_ID) } returns Result.failure(IllegalStateException("no address"))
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

    @Test
    fun `separate closes the sheet and emits its event`() = runTest {
        val vm = viewModel(
            listOf(
                ReusedAddress("a", listOf(coin("a1", 100)), hasSpent = true),
                ReusedAddress("b", listOf(coin("b1", 200)), hasSpent = false),
            )
        )
        val events = collectEvents(vm)
        vm.onMoveClicked()

        vm.onSeparateSelected()

        assertFalse(vm.state.value.showMoveOptions)
        assertEquals(listOf<AddressReuseEvent>(AddressReuseEvent.MoveToSeparateAddresses), events)
        coVerify(exactly = 0) { getUnusedAddress(any()) }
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
        val vm = AddressReuseViewModel(
            savedStateHandle = handle,
            getReusedAddressesUseCase = getReusedAddresses,
            getAllTagsUseCase = getAllTags,
            getAddressReuseDismissedUseCase = getDismissed,
            setAddressReuseDismissedUseCase = setDismissed,
            getUnusedWalletAddressUseCase = getUnusedAddress,
            getWalletDetail2UseCase = getWallet,
            estimateFeeUseCase = estimateFee,
            estimateFeeForSigningPathsUseCase = estimateSigningPaths,
        )

        assertEquals(params, vm.pendingConsolidate)
    }

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val FRESH_ADDRESS = "tb1qfresh"
    }
}
