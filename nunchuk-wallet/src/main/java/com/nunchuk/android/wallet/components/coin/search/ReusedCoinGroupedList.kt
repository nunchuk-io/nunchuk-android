package com.nunchuk.android.wallet.components.coin.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.coin.MODE_SELECT
import com.nunchuk.android.compose.coin.PreviewCoinCard
import com.nunchuk.android.compose.coin.ReusedAddressHeader
import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.outpoint
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.UnspentOutput

/**
 * The coin selection of reused coins: one header per address (tri-state checkbox selecting the
 * address) with that address's coins below it.
 */
@Composable
internal fun ReusedCoinGroupedList(
    coins: List<UnspentOutput>,
    scope: ReusedCoinScope,
    selectedCoins: Set<UnspentOutput>,
    tags: Map<Int, CoinTag>,
    modifier: Modifier = Modifier,
    reusedAddresses: Set<String> = emptySet(),
    onToggleAddress: (ReusedCoinGroup) -> Unit = {},
    onSelectCoin: (UnspentOutput, Boolean) -> Unit = { _, _ -> },
    onViewTagDetail: (CoinTag) -> Unit = {},
) {
    val groups = remember(coins, scope) { groupReusedCoins(coins, scope) }
    val selectedOutpoints = remember(selectedCoins) { selectedCoins.mapTo(HashSet()) { it.outpoint } }
    LazyColumn(modifier = modifier) {
        groups.forEach { group ->
            item(key = "address-${group.address}") {
                ReusedAddressHeader(
                    address = group.address,
                    isSpentFrom = group.isSpentFrom,
                    checkState = group.checkState(selectedCoins),
                    onToggle = { onToggleAddress(group) },
                )
            }
            items(items = group.coins, key = { "coin-${it.outpoint}" }) { coin ->
                PreviewCoinCard(
                    output = coin,
                    tags = tags,
                    mode = MODE_SELECT,
                    isSelected = coin.outpoint in selectedOutpoints,
                    onSelectCoin = onSelectCoin,
                    onViewTagDetail = onViewTagDetail,
                    isReused = coin.isOnReusedAddress(reusedAddresses),
                )
            }
        }
    }
}

private fun previewCoin(txid: String, address: String, amount: Long, time: Long, isChange: Boolean = false) =
    UnspentOutput(
        txid = txid,
        vout = 0,
        address = address,
        amount = Amount(amount),
        time = time,
        isChange = isChange,
    )

private val previewCoins = listOf(
    previewCoin("a", "bc1qxyz000000000000000000000000009m2d", 500_000, 1_795_538_400, isChange = true),
    previewCoin("b", "bc1qxyz000000000000000000000000007h3p", 200_000, 1_789_928_100),
    previewCoin("c", "bc1qxyz000000000000000000000000004f7k", 450_000, 1_796_134_440),
    previewCoin("d", "bc1qxyz000000000000000000000000004f7k", 300_000, 1_796_000_000),
)

@PreviewLightDark
@Composable
private fun ReusedCoinGroupedListPreview() {
    NunchukTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column {
                ReusedCoinGroupedList(
                    coins = previewCoins,
                    scope = ReusedCoinScope(
                        coins = previewCoins,
                        spentFromAddresses = listOf(previewCoins[0].address, previewCoins[1].address),
                    ),
                    selectedCoins = setOf(previewCoins[0], previewCoins[2]),
                    tags = emptyMap(),
                    reusedAddresses = previewCoins.mapTo(HashSet()) { it.address },
                )
            }
        }
    }
}
