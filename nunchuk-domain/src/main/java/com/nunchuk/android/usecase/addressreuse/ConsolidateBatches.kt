package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.TransactionStatus
import kotlinx.coroutines.CancellationException

/** One move transaction: [inputs] go to [address], the fee taken from the amount. */
data class ConsolidateBatch(
    val address: String,
    val inputs: List<UnspentOutput>,
) {
    val amount: Amount get() = Amount(inputs.sumOf { it.amount.value })
    val txInputs: List<TxInput> get() = inputs.map { TxInput(it.txid, it.vout) }
}

/**
 * The batches that move the movable coins on the wallet's reused addresses: one per address when
 * [separateAddress], otherwise one for all of them. Locked coins and coins already in a pending
 * transaction stay where they are (design: "Locked coins are listed but not moved").
 *
 * The library's consolidate APIs can't exclude coins, so the app builds the batches itself. Each one
 * goes to an unused receive address of the wallet that is not a reused address; when the wallet
 * has too few, new ones are derived. The same wallet state gives the same batches, so a draft and
 * the create that follows it move the same coins to the same addresses.
 */
internal fun NunchukNativeSdk.prepareConsolidateBatches(
    walletId: String,
    separateAddress: Boolean,
): List<ConsolidateBatch> {
    // An escrow wallet has a single address, so there is nowhere to move to (as in the library).
    check(!getWallet(walletId).escrow) { "Escrow wallet has a single address" }
    val allReused = getReusedAddresses(walletId, includeEmpty = true)
    val reused = allReused.sortedForDisplay().withMovableCoins()
    if (reused.isEmpty()) return emptyList()
    // Each group keeps its addresses so destinations can be handed out in a stable order (by
    // address), whatever the display order, which moves when a coin confirms.
    val groups = if (separateAddress) {
        reused.map { listOf(it.address) to it.unspentOutputs }
    } else {
        listOf(reused.map { it.address } to reused.flatMap { it.unspentOutputs })
    }
    // Not a destination: a reused address (emptied ones included), or an address a pending
    // transaction of the wallet pays to; the library counts it as unused until it is on chain.
    val taken = allReused.map { it.address }.toSet() + pendingOutputAddresses(walletId)
    val destinations = getAddresses(walletId = walletId, used = false, internal = false)
        .filterNot { it in taken }
        .distinct()
        .toMutableList()
    var attempts = 0
    while (destinations.size < groups.size) {
        check(attempts++ < groups.size + MAX_SKIPPED_NEW_ADDRESSES) { "No new address to move the coins to" }
        val address = newAddress(walletId = walletId, internal = false)
        if (address in taken || address in destinations) continue
        destinations += address
    }
    val destinationOf = groups.map { it.first.min() }.sorted().zip(destinations).toMap()
    return groups.map { (addresses, coins) -> ConsolidateBatch(destinationOf.getValue(addresses.min()), coins) }
}

/** Addresses paid by the wallet's transactions that are not confirmed yet (or replaced / rejected). */
private fun NunchukNativeSdk.pendingOutputAddresses(walletId: String): Set<String> =
    getTransactionHistory(walletId = walletId, count = Int.MAX_VALUE, skip = 0)
        .filter { it.status in PENDING_TX_STATUSES }
        .flatMap { tx -> tx.outputs.map { it.first } }
        .toSet()

private val PENDING_TX_STATUSES = setOf(
    TransactionStatus.PENDING_SIGNATURES,
    TransactionStatus.READY_TO_BROADCAST,
    TransactionStatus.PENDING_CONFIRMATION,
    TransactionStatus.PENDING_NONCE,
)

/**
 * Runs [block] for each batch. A batch whose coins can't cover its own fee is left out (design: "An
 * address whose coins can't cover its own fee is left out"); any other error is thrown.
 */
internal inline fun <T> List<ConsolidateBatch>.mapSkippingUnaffordable(block: (ConsolidateBatch) -> T): List<T> =
    mapNotNull { batch ->
        try {
            block(batch)
        } catch (e: NCNativeException) {
            if (e.isUnaffordableBatch()) null else throw e
        }
    }

/**
 * Like [mapSkippingUnaffordable], for creating: a batch that fails for another reason doesn't stop the
 * others, because the transactions created before it exist already and must still be returned (an
 * assisted wallet uploads them). The error is thrown only when nothing was created.
 */
internal inline fun <T> List<ConsolidateBatch>.createEach(block: (ConsolidateBatch) -> T): List<T> {
    var error: Exception? = null
    val created = mapNotNull { batch ->
        try {
            block(batch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is NCNativeException || !e.isUnaffordableBatch()) error = error ?: e
            null
        }
    }
    error?.let { if (created.isEmpty()) throw it }
    return created
}

/** New addresses that may turn out reused or already taken before deriving gives up. */
private const val MAX_SKIPPED_NEW_ADDRESSES = 20

private const val INVALID_AMOUNT = -1002
private const val AMOUNT_OUT_OF_RANGE = -1008
private const val COIN_SELECTION_ERROR = -1011

/** The amount left after the fee is not spendable (dust or negative). */
@PublishedApi
internal fun NCNativeException.isUnaffordableBatch(): Boolean =
    message.substringBefore(':').trim().toIntOrNull() in setOf(INVALID_AMOUNT, AMOUNT_OUT_OF_RANGE, COIN_SELECTION_ERROR)
