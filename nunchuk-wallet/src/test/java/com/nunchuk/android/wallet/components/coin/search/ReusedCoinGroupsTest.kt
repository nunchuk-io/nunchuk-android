package com.nunchuk.android.wallet.components.coin.search

import androidx.compose.ui.state.ToggleableState
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.UnspentOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReusedCoinGroupsTest {
    private val a1 = coin("a1", "addrA", 500_000)
    private val b1 = coin("b1", "addrB", 200_000)
    private val c1 = coin("c1", "addrC", 450_000)
    private val c2 = coin("c2", "addrC", 300_000)
    private val other = coin("x1", "addrX", 1_000_000)
    private val scope = ReusedCoinScope(coins = listOf(a1, b1, c1, c2), spentFromAddresses = listOf("addrA", "addrB"))
    private val groupC get() = groupReusedCoins(listOf(c1, c2), scope).single()

    @Test
    fun `restricted set keeps only the scope coins, matched by outpoint`() {
        val reloadedC1 = c1.copy(memo = "reloaded")
        assertEquals(listOf(a1, reloadedC1), listOf(other, a1, reloadedC1).restrictTo(scope))
    }

    @Test
    fun `no scope keeps every coin`() {
        assertEquals(listOf(other, a1), listOf(other, a1).restrictTo(null))
    }

    @Test
    fun `groups follow the scope address order and carry spent-from`() {
        val groups = groupReusedCoins(listOf(c2, b1, c1, a1), scope)
        assertEquals(listOf("addrA", "addrB", "addrC"), groups.map { it.address })
        assertEquals(listOf(true, true, false), groups.map { it.isSpentFrom })
        assertEquals(listOf(c2, c1), groups[2].coins)
    }

    @Test
    fun `an address without a listed coin is left out (search or filter)`() {
        val groups = groupReusedCoins(listOf(c1), scope)
        assertEquals(listOf("addrC"), groups.map { it.address })
    }

    @Test
    fun `selection is matched to the listed coins and drops missing ones`() {
        val reloadedA1 = a1.copy(memo = "reloaded")
        assertEquals(setOf(reloadedA1), setOf(a1, b1).matchedTo(listOf(reloadedA1, c1)))
    }

    @Test
    fun `header tri-state all partial none`() {
        assertEquals(ToggleableState.On, groupC.checkState(setOf(c1, c2, a1)))
        assertEquals(ToggleableState.Indeterminate, groupC.checkState(setOf(c2)))
        assertEquals(ToggleableState.Off, groupC.checkState(setOf(a1)))
        assertEquals(ToggleableState.Off, groupC.checkState(emptySet()))
    }

    @Test
    fun `header state matches coins by outpoint`() {
        assertEquals(ToggleableState.On, groupC.checkState(setOf(c1.copy(memo = "x"), c2)))
    }

    @Test
    fun `ticking a partial or empty header selects all its coins`() {
        assertEquals(setOf(a1, c1, c2), setOf(a1, c2).toggleGroup(groupC))
        assertEquals(setOf(a1, c1, c2), setOf(a1).toggleGroup(groupC))
    }

    @Test
    fun `ticking a full header clears only its coins`() {
        assertEquals(setOf(a1), setOf(a1, c1, c2).toggleGroup(groupC))
    }

    @Test
    fun `toggling a coin updates the header`() {
        val selected = setOf(c1, c2).toggleCoin(c2, isSelected = false)
        assertEquals(setOf(c1), selected)
        assertEquals(ToggleableState.Indeterminate, groupC.checkState(selected))
        val reselected = selected.toggleCoin(c2, isSelected = true)
        assertEquals(ToggleableState.On, groupC.checkState(reselected))
    }

    @Test
    fun `toggling a coin does not duplicate a reloaded copy`() {
        val selected = setOf(c1.copy(memo = "old")).toggleCoin(c1, isSelected = true)
        assertEquals(setOf(c1), selected)
    }

    @Test
    fun `reused scope skips the minimum amount, any one coin is enough`() {
        assertTrue(canUseSelectedCoins(setOf(b1), Amount(1_000_000), skipMinimumAmount = true))
        assertFalse(canUseSelectedCoins(emptySet(), Amount(0), skipMinimumAmount = true))
    }

    @Test
    fun `normal mode keeps the minimum amount check`() {
        assertFalse(canUseSelectedCoins(setOf(b1), Amount(1_000_000), skipMinimumAmount = false))
        assertTrue(canUseSelectedCoins(setOf(b1, a1, c1), Amount(1_000_000), skipMinimumAmount = false))
        assertTrue(canUseSelectedCoins(emptySet(), Amount(0), skipMinimumAmount = false))
    }

    private fun coin(txid: String, address: String, amount: Long) =
        UnspentOutput(txid = txid, vout = 0, address = address, amount = Amount(amount))
}
