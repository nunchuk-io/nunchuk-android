package com.nunchuk.android.core.satochip

import com.nunchuk.android.core.constants.NativeErrorCode
import com.nunchuk.android.core.util.nativeErrorCode
import com.nunchuk.android.type.WalletType

/** PIN attempts set on a blank card when the user does not pick another limit. */
const val SATOCHIP_DEFAULT_PIN_RETRIES = 5

/**
 * Reads the card's fingerprint and matches it against the app's keys, creating the master signer
 * when that is what the user asked for:
 * - [SatochipLocalMatch.New]: created when [name] is set, otherwise returned as is
 * - [SatochipLocalMatch.AlreadySatochip]: returned as is
 * - [SatochipLocalMatch.DifferentType]: returned as is unless [replaceExisting] (the user confirmed
 *   the type change); then an existing master signer is deleted first, as the other key types do,
 *   and a remote key is converted in place with its xpubs.
 */
internal fun SatochipRepository.matchOrCreate(
    session: SatochipCardSession,
    status: SatochipCardStatus,
    name: String?,
    replaceExisting: Boolean,
    onProgress: (Int) -> Unit,
): SatochipLocalMatch {
    val xfp = getMasterFingerprint(session)
    val match = getLocalMatch(xfp)
    if (name == null) return match
    return when (match) {
        is SatochipLocalMatch.AlreadySatochip -> match
        is SatochipLocalMatch.New ->
            SatochipLocalMatch.New(xfp, createMasterSigner(session, name, status.capabilities, onProgress))

        is SatochipLocalMatch.DifferentType -> {
            if (!replaceExisting) return match
            if (match.isMasterSigner) deleteMasterSigner(match.xfp)
            SatochipLocalMatch.New(xfp, createMasterSigner(session, name, status.capabilities, onProgress))
        }
    }
}

/** Throws [SatochipException.WrongCard] unless the card holds the seed of [masterId]. */
internal fun SatochipRepository.requireCardFor(session: SatochipCardSession, masterId: String) {
    if (!getMasterFingerprint(session).equals(masterId, ignoreCase = true)) {
        throw SatochipException.WrongCard()
    }
}

/**
 * The native "version not supported" error raised for a Taproot path the card cannot derive, as
 * [SatochipException.TaprootNotSupported]; null for any other error. A multisig or miniscript
 * wallet uses the MuSig2 path (BIP87), a single-sig wallet the BIP86 one.
 */
fun Throwable.toTaprootNotSupportedOrNull(walletType: WalletType): SatochipException.TaprootNotSupported? =
    if (nativeErrorCode() == NativeErrorCode.VERSION_NOT_SUPPORTED) {
        SatochipException.TaprootNotSupported(multisig = walletType != WalletType.SINGLE_SIG)
    } else {
        null
    }
