package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.type.WalletType

/** An unconfirmed coin has no block time yet; it is the newest one. */
private val UnspentOutput.sortTime: Long
    get() = if (time > 0L) time else Long.MAX_VALUE

/** Coins already spent by a transaction that is waiting to be signed, broadcast or confirmed. */
val UnspentOutput.isInPendingTransaction: Boolean
    get() = status == CoinStatus.OUTGOING_PENDING_SIGNATURES ||
        status == CoinStatus.OUTGOING_PENDING_BROADCAST ||
        status == CoinStatus.OUTGOING_PENDING_CONFIRMATION

/**
 * A coin the user can still move: not already in a pending transaction. A locked coin counts too;
 * Move asks to unlock it first ([lockedMovableCoins]).
 */
val UnspentOutput.isMovableReusedCoin: Boolean
    get() = !isInPendingTransaction

/**
 * Display order: addresses already spent from come first, then by their newest coin.
 * Coins inside an address are newest first.
 */
fun List<ReusedAddress>.sortedForDisplay(): List<ReusedAddress> =
    map { address -> address.copy(unspentOutputs = address.unspentOutputs.sortedByDescending { it.sortTime }) }
        .sortedWith(
            compareByDescending<ReusedAddress> { it.hasSpent }
                .thenByDescending { address -> address.unspentOutputs.maxOfOrNull { it.sortTime } ?: 0L }
        )

/**
 * The lib skips Taproot wallets; Liquid wallets have no reuse check either. An escrow wallet has a
 * single address, so its coins have nowhere to move.
 */
fun supportsAddressReuseCheck(addressType: AddressType, walletType: WalletType, isEscrow: Boolean): Boolean =
    addressType != AddressType.TAPROOT && walletType != WalletType.LIQUID && !isEscrow

/**
 * The address-reuse banner shows while the warning is not dismissed, the wallet supports the check,
 * and at least one coin on a reused address is not in a pending transaction yet (locked or not).
 */
fun shouldShowAddressReuseBanner(
    isDismissed: Boolean,
    addressType: AddressType,
    walletType: WalletType,
    isEscrow: Boolean,
    reusedAddresses: List<ReusedAddress>,
): Boolean = !isDismissed &&
    supportsAddressReuseCheck(addressType, walletType, isEscrow) &&
    reusedAddresses.any { address -> address.unspentOutputs.any { it.isMovableReusedCoin } }

/** The reused addresses with only their movable coins; addresses left without one are dropped. */
fun List<ReusedAddress>.withMovableCoins(): List<ReusedAddress> = mapNotNull { address ->
    address.copy(unspentOutputs = address.unspentOutputs.filter { it.isMovableReusedCoin })
        .takeIf { it.unspentOutputs.isNotEmpty() }
}

/** Movable coins that are locked: Move unlocks them (after the user agrees) before moving. */
fun List<ReusedAddress>.lockedMovableCoins(): List<UnspentOutput> =
    flatMap { it.unspentOutputs }.filter { it.isLocked && it.isMovableReusedCoin }
