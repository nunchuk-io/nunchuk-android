package com.nunchuk.android.main.membership.replacekey

import com.nunchuk.android.type.SignerType

/** What Replace key does with a key the owner picked as the replacement. */
internal enum class ReplacementKeyRoute {
    /** A TAPSIGNER master key: derive the wallet's account (may need a card tap). */
    DERIVE_TAPSIGNER,

    /** A Satochip master key: derive the wallet's account (may need a PIN and a card scan). */
    DERIVE_SATOCHIP,

    /** Let the owner choose the account first (custom key account screen). */
    CHOOSE_ACCOUNT,

    /** Already a single key: replace with it as it is. */
    AS_IS,
}

/** A key handed back by the off-chain inheritance key picker. */
internal fun inheritancePickerRoute(type: SignerType): ReplacementKeyRoute = when (type) {
    SignerType.NFC -> ReplacementKeyRoute.DERIVE_TAPSIGNER
    SignerType.SATOCHIP_NFC -> ReplacementKeyRoute.DERIVE_SATOCHIP
    else -> ReplacementKeyRoute.AS_IS
}

/**
 * A non-air-gapped key picked on the reuse sheet. In an assisted wallet a Satochip resolves
 * straight into the next account, like on the assisted key lists; a free wallet keeps the
 * account choice it has for every other key.
 */
internal fun existingKeyRoute(type: SignerType, isAssistedWallet: Boolean): ReplacementKeyRoute =
    if (type == SignerType.SATOCHIP_NFC && isAssistedWallet) {
        ReplacementKeyRoute.DERIVE_SATOCHIP
    } else {
        ReplacementKeyRoute.CHOOSE_ACCOUNT
    }
