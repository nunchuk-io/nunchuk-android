package com.nunchuk.android.core.data.model

import android.os.Parcelable
import com.nunchuk.android.model.Amount
import kotlinx.parcelize.Parcelize

/**
 * The fee screen of "Move to separate addresses": one transaction per reused address, all drafted
 * together, the fee taken from each amount. The screen returns a [SeparateAddressesFeeResult].
 *
 * @param totalAmount What the transactions spend in total (amounts plus fees).
 * @param estimatedFee The total fee of the transactions at the default rate.
 */
@Parcelize
data class SeparateAddressesFeeParam(
    val totalAmount: Amount,
    val estimatedFee: Amount,
) : Parcelable

/**
 * The fee rate picked for "Move to separate addresses" (-1: the library's default). The library
 * creates these transactions without an anti-fee-sniping option, so the screen doesn't offer it.
 */
@Parcelize
data class SeparateAddressesFeeResult(
    val feeRate: Amount,
) : Parcelable {
    companion object {
        const val EXTRA = "extra_separate_addresses_fee_result"
    }
}
