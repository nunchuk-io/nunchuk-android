package com.nunchuk.android.wallet.components.coin.search

import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.UnspentOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoinSearchViewModelReusedScopeTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val a1 = coin("a1", "addra", 500_000, time = 3)
    private val b1 = coin("b1", "addrb", 200_000, time = 2)
    private val c1 = coin("c1", "addrc", 450_000, time = 1)
    private val other = coin("x1", "addrx", 1_000_000, time = 4)
    private val scope = ReusedCoinScope(coins = listOf(a1, b1, c1), spentFromAddresses = listOf("addra"))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `reused scope lists only the reused coins`() = runTest(dispatcher) {
        val viewModel = viewModel(scope, inputs = arrayOf(a1, b1, c1))
        viewModel.update(listOf(other, a1, b1, c1), emptyMap(), emptyMap())
        assertEquals(setOf(a1, b1, c1), viewModel.state.value.coins.toSet())
    }

    @Test
    fun `search works inside the restricted set`() = runTest(dispatcher) {
        val viewModel = viewModel(scope, inputs = arrayOf(a1))
        viewModel.update(listOf(other, a1, b1, c1), emptyMap(), emptyMap())
        viewModel.queryState.value = "addr"
        viewModel.handleSearch("addr")
        assertEquals(setOf(a1, b1, c1), viewModel.state.value.coins.toSet())
        viewModel.handleSearch("addrx")
        assertEquals(emptyList<UnspentOutput>(), viewModel.state.value.coins)
        viewModel.handleSearch("addrb")
        assertEquals(listOf(b1), viewModel.state.value.coins)
    }

    @Test
    fun `preselected coins are matched to the listed coins by outpoint`() = runTest(dispatcher) {
        val staleA1 = a1.copy(memo = "from another source")
        val viewModel = viewModel(scope, inputs = arrayOf(staleA1))
        viewModel.update(listOf(a1, b1, c1), emptyMap(), emptyMap())
        assertEquals(setOf(a1), viewModel.state.value.selectedCoins)
    }

    @Test
    fun `a selected coin spent elsewhere is dropped once the coins load`() = runTest(dispatcher) {
        val viewModel = viewModel(scope, inputs = arrayOf(a1, b1))
        viewModel.update(emptyList(), emptyMap(), emptyMap()) // not loaded yet: keep the selection
        assertEquals(setOf(a1, b1), viewModel.state.value.selectedCoins)
        viewModel.update(listOf(other, a1, c1), emptyMap(), emptyMap()) // b1 is gone
        assertEquals(setOf(a1), viewModel.state.value.selectedCoins)
    }

    @Test
    fun `toggling an address and a coin`() = runTest(dispatcher) {
        val viewModel = viewModel(scope, inputs = arrayOf(a1, b1, c1))
        viewModel.update(listOf(a1, b1, c1), emptyMap(), emptyMap())
        val groupA = groupReusedCoins(viewModel.state.value.coins, scope).first { it.address == "addra" }

        viewModel.onToggleAddress(groupA)
        assertEquals(setOf(b1, c1), viewModel.state.value.selectedCoins)
        assertEquals(ToggleableState.Off, groupA.checkState(viewModel.state.value.selectedCoins))

        viewModel.onCoinSelect(a1, true)
        assertEquals(ToggleableState.On, groupA.checkState(viewModel.state.value.selectedCoins))
        assertEquals(setOf(a1, b1, c1), viewModel.getSelectedCoins().toSet())
    }

    @Test
    fun `normal customize flow lists every coin`() = runTest(dispatcher) {
        val viewModel = viewModel(scope = null, inputs = arrayOf(a1))
        assertNull(viewModel.reusedCoinScope)
        viewModel.update(listOf(other, a1, b1, c1), emptyMap(), emptyMap())
        viewModel.handleSearch("")
        assertEquals(setOf(other, a1, b1, c1), viewModel.state.value.coins.toSet())
    }

    /** Like the fragment: the args' inputs become the initial selection. */
    private fun viewModel(scope: ReusedCoinScope?, inputs: Array<UnspentOutput>) = CoinSearchViewModel(
        ioDispatcher = dispatcher,
        savedStateHandle = SavedStateHandle(
            mapOf(
                "wallet_id" to "wallet",
                "inputs" to inputs,
                "amount" to Amount(0),
                "reused_coin_scope" to scope,
            )
        ),
    ).apply { setSelectedCoin(inputs) }

    private fun coin(txid: String, address: String, amount: Long, time: Long) =
        UnspentOutput(txid = txid, vout = 0, address = address, amount = Amount(amount), time = time)
}
