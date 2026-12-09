package com.nunchuk.android.wallet.components.coin.search

import androidx.compose.ui.state.ToggleableState
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.outpoint
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.UnspentOutput

/** The coins of one reused address shown in the coin selection, under its header. */
data class ReusedCoinGroup(
    val address: String,
    val isSpentFrom: Boolean,
    val coins: List<UnspentOutput>,
)

/** Keeps only the coins of [scope], matched by outpoint so reloaded coin objects still count. */
fun List<UnspentOutput>.restrictTo(scope: ReusedCoinScope?): List<UnspentOutput> =
    if (scope == null) this else filter(scope::contains)

/**
 * Groups [coins] (already searched, filtered and sorted) by address. Addresses keep the order of
 * [scope]; the coins inside keep the order of [coins]. Addresses without a coin are left out.
 */
fun groupReusedCoins(coins: List<UnspentOutput>, scope: ReusedCoinScope): List<ReusedCoinGroup> {
    val byAddress = coins.groupBy { it.address }
    val spentFrom = scope.spentFromAddresses.toSet()
    val addressOrder = (scope.coins.map { it.address } + coins.map { it.address }).distinct()
    return addressOrder.mapNotNull { address ->
        byAddress[address]?.let { ReusedCoinGroup(address, address in spentFrom, it) }
    }
}

/** All, some or none of the group's coins are selected. */
fun ReusedCoinGroup.checkState(selected: Set<UnspentOutput>): ToggleableState {
    val selectedOutpoints = selected.mapTo(HashSet()) { it.outpoint }
    val count = coins.count { it.outpoint in selectedOutpoints }
    return when {
        count == 0 -> ToggleableState.Off
        count == coins.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

/** Ticking a fully selected address clears its coins; otherwise it selects all of them. */
fun Set<UnspentOutput>.toggleGroup(group: ReusedCoinGroup): Set<UnspentOutput> {
    val groupOutpoints = group.coins.mapTo(HashSet()) { it.outpoint }
    val others = filterNot { it.outpoint in groupOutpoints }.toSet()
    return if (group.checkState(this) == ToggleableState.On) others else others + group.coins
}

/** The selected coins that are in [listed], replaced by the listed objects (matched by outpoint). */
fun Set<UnspentOutput>.matchedTo(listed: List<UnspentOutput>): Set<UnspentOutput> {
    val byOutpoint = listed.associateBy { it.outpoint }
    return mapNotNullTo(LinkedHashSet()) { byOutpoint[it.outpoint] }
}

/** Ticks or unticks a single coin, matched by outpoint. */
fun Set<UnspentOutput>.toggleCoin(coin: UnspentOutput, isSelected: Boolean): Set<UnspentOutput> {
    val others = filterNot { it.outpoint == coin.outpoint }.toSet()
    return if (isSelected) others + coin else others
}

/**
 * Whether "Use selected coins" is enabled. Normally the selection must cover [requiredAmount]; on
 * reused coins any selection of 1 or more coins is enough (the amount follows the selection).
 */
fun canUseSelectedCoins(
    selected: Set<UnspentOutput>,
    requiredAmount: Amount,
    skipMinimumAmount: Boolean,
): Boolean = if (skipMinimumAmount) {
    selected.isNotEmpty()
} else {
    selected.sumOf { it.amount.value } >= requiredAmount.value
}
