package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.Transaction

/**
 * Totals of the transactions that move each reused address to its own new address.
 *
 * @param count The number of transactions.
 * @param totalFee The sum of their fees.
 * @param totalAmount What they spend in total: the amounts sent plus the fees.
 */
data class SeparateTransactionsSummary(
    val count: Int,
    val totalFee: Amount,
    val totalAmount: Amount,
)

/** The amount a consolidation transaction sends to its new address (its only output). */
val Transaction.movedAmount: Amount
    get() = Amount(outputs.sumOf { it.second.value })

fun List<Transaction>.toSeparateTransactionsSummary(): SeparateTransactionsSummary {
    val totalFee = sumOf { it.fee.value }
    return SeparateTransactionsSummary(
        count = size,
        totalFee = Amount(totalFee),
        totalAmount = Amount(sumOf { it.movedAmount.value } + totalFee),
    )
}
