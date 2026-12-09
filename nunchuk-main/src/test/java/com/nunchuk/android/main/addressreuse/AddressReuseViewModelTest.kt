package com.nunchuk.android.main.addressreuse

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.model.CoinTag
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
    private val dismissed = MutableStateFlow(false)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { getDismissed(WALLET_ID) } returns dismissed.map { Result.success(it) }
        coEvery { getAllTags(WALLET_ID) } returns Result.success(listOf(CoinTag(id = 1, name = "#kyc")))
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

    private companion object {
        const val WALLET_ID = "wallet-1"
    }
}
