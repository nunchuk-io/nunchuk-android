package com.nunchuk.android.core.data.model

import android.os.Parcelable
import com.nunchuk.android.model.UnspentOutput
import kotlinx.parcelize.Parcelize

/**
 * Limits a coin selection to the coins on reused addresses, grouped by address.
 *
 * @param coins every coin the selection may offer (selected or not), in display order.
 * @param spentFromAddresses the addresses among [coins] that were already spent from.
 */
@Parcelize
data class ReusedCoinScope(
    val coins: List<UnspentOutput>,
    val spentFromAddresses: List<String> = emptyList(),
) : Parcelable {
    fun contains(coin: UnspentOutput): Boolean = coins.any { it.outpoint == coin.outpoint }
}

/** `txid:vout`, the identity of a coin across reloads. */
val UnspentOutput.outpoint: String
    get() = "$txid:$vout"
