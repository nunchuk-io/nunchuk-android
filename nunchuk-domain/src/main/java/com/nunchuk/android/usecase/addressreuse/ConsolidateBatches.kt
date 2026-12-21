package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.Wallet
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
 * [separateAddress], otherwise one for all of them. As in Rollover, coins already in a pending
 * transaction are moved too. Move asks to unlock locked coins before it drafts, so a coin still
 * locked here was locked again meanwhile and stays.
 *
 * The library's consolidate APIs can't exclude coins, so the app builds the batches itself. Each one
 * goes to a fresh receive address past the ones the wallet has issued ([freshReceiveAddresses]).
 * Nothing is derived into the wallet, so the same wallet state gives the same batches, and a draft
 * and the create that follows it move the same coins to the same addresses.
 */
internal fun NunchukNativeSdk.prepareConsolidateBatches(
    walletId: String,
    separateAddress: Boolean,
): List<ConsolidateBatch> {
    // An escrow wallet has a single address, so there is nowhere to move to (as in the library).
    val wallet = getWallet(walletId)
    check(!wallet.escrow) { "Escrow wallet has a single address" }
    val allReused = getReusedAddresses(walletId, includeEmpty = true)
    // Move unlocks the locked coins first (with the user's consent); one locked again since stays.
    val reused = allReused.sortedForDisplay().withMovableCoins().mapNotNull { address ->
        address.copy(unspentOutputs = address.unspentOutputs.filterNot { it.isLocked })
            .takeIf { it.unspentOutputs.isNotEmpty() }
    }
    if (reused.isEmpty()) return emptyList()
    // Each group keeps its addresses so destinations can be handed out in a stable order (by
    // address), whatever the display order, which moves when a coin confirms.
    val groups = if (separateAddress) {
        reused.map { listOf(it.address) to it.unspentOutputs }
    } else {
        listOf(reused.map { it.address } to reused.flatMap { it.unspentOutputs })
    }
    val destinations = freshReceiveAddresses(wallet, groups.size, allReused.map { it.address }.toSet())
    val destinationOf = groups.map { it.first.min() }.sorted().zip(destinations).toMap()
    return groups.map { (addresses, coins) -> ConsolidateBatch(destinationOf.getValue(addresses.min()), coins) }
}

/**
 * The first [count] receive addresses past the highest index the wallet has issued, as the library's
 * `PrepareConsolidate` picks them. Addresses already issued are left alone because the Receive
 * screen lists them and the user may have shared one. Skipped: [reusedAddresses] (emptied ones
 * included) and addresses a pending transaction of the wallet pays to.
 *
 * Nothing is stored: the wallet's address index does not move, so asking again with the same wallet
 * state gives the same addresses.
 */
internal fun NunchukNativeSdk.freshReceiveAddresses(
    wallet: Wallet,
    count: Int,
    reusedAddresses: Set<String>,
): List<String> {
    if (count <= 0) return emptyList()
    val taken = reusedAddresses + pendingOutputAddresses(wallet.id)
    var index = currentReceiveAddressIndex(wallet.id) + 1
    // At most every taken address is skipped, so this many indexes always give enough.
    val lastIndex = index + count + taken.size - 1
    val fresh = mutableListOf<String>()
    while (fresh.size < count && index <= lastIndex) {
        val to = minOf(index + DERIVE_CHUNK_SIZE - 1, lastIndex)
        val derived = getAddressByIndex(wallet, index, to)
        check(derived.size == to - index + 1) { "No new address to move the coins to" }
        fresh += derived.filterNot { it in taken || it in fresh }.take(count - fresh.size)
        index = to + 1
    }
    check(fresh.size == count) { "No new address to move the coins to" }
    return fresh
}

/**
 * The highest receive address index the wallet has issued, or -1 when it has none (the library's
 * `GetCurrentAddressIndex`). The library returns each address list sorted by index.
 */
private fun NunchukNativeSdk.currentReceiveAddressIndex(walletId: String): Int =
    listOf(true, false)
        .mapNotNull { used -> getAddresses(walletId = walletId, used = used, internal = false).lastOrNull() }
        .maxOfOrNull { getAddressIndex(walletId, it) }
        ?: -1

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

/** Addresses derived per native call when looking for fresh ones. */
private const val DERIVE_CHUNK_SIZE = 20

private const val INVALID_AMOUNT = -1002
private const val AMOUNT_OUT_OF_RANGE = -1008
private const val COIN_SELECTION_ERROR = -1011

/** The amount left after the fee is not spendable (dust or negative). */
@PublishedApi
internal fun NCNativeException.isUnaffordableBatch(): Boolean =
    message.substringBefore(':').trim().toIntOrNull() in setOf(INVALID_AMOUNT, AMOUNT_OUT_OF_RANGE, COIN_SELECTION_ERROR)
