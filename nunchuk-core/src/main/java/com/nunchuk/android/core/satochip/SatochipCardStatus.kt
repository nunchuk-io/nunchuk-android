package com.nunchuk.android.core.satochip

import com.nunchuk.android.satochip.SatochipCapabilities
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType
import org.satochip.client.ApplicationStatus

/**
 * What the card reports in GET STATUS, read at the start of every [withSatochip] session.
 *
 * @property setupDone a PIN has been set (`false` on a blank card)
 * @property seeded a BIP32 seed is on the card
 * @property needs2FA 2FA is enabled; such cards are rejected with [SatochipException.TwoFactorUnsupported]
 * @property pinRemaining PIN attempts left, read as an unsigned byte
 * @property supportsFactoryReset firmware 0.12-0.4 or later, which accepts the factory-reset command
 */
data class SatochipCardStatus(
    val setupDone: Boolean,
    val seeded: Boolean,
    val needs2FA: Boolean,
    val pinRemaining: Int,
    val supportsTaproot: Boolean,
    val supportsTaprootMultisig: Boolean,
    val supportsFactoryReset: Boolean,
    val version: String = "",
) {
    val capabilities: SatochipCapabilities
        get() = SatochipCapabilities(
            supportsTaproot = supportsTaproot,
            supportsTaprootMultisig = supportsTaprootMultisig,
        )

    companion object {
        /** Protocol 0.12, applet 0.4, packed as in [ApplicationStatus.getCardVersionInt]. */
        internal const val FACTORY_RESET_MIN_VERSION = 0x000C0004
    }
}

internal fun ApplicationStatus.toSatochipCardStatus() = SatochipCardStatus(
    setupDone = isSetupDone,
    seeded = isSeeded,
    needs2FA = needs2FA(),
    pinRemaining = pin0RemainingCounter.toInt() and 0xFF,
    supportsTaproot = supportsTaproot(),
    supportsTaprootMultisig = supportsTaprootMultisig(),
    supportsFactoryReset = cardVersionInt >= SatochipCardStatus.FACTORY_RESET_MIN_VERSION,
    version = cardVersionString,
)

/**
 * Whether the card can hold a key of a [walletType] / [addressType] wallet. Only Taproot depends
 * on the card: single-sig needs [SatochipCardStatus.supportsTaproot], multisig and miniscript
 * (MuSig2) need [SatochipCardStatus.supportsTaprootMultisig].
 */
fun SatochipCardStatus.supportsWallet(walletType: WalletType, addressType: AddressType): Boolean = when {
    addressType != AddressType.TAPROOT -> true
    walletType == WalletType.SINGLE_SIG -> supportsTaproot
    else -> supportsTaprootMultisig
}

/** Throws [SatochipException.TaprootNotSupported] unless [supportsWallet]. */
fun SatochipCardStatus.requireWalletSupport(walletType: WalletType, addressType: AddressType) {
    if (!supportsWallet(walletType, addressType)) {
        throw SatochipException.TaprootNotSupported(multisig = walletType != WalletType.SINGLE_SIG)
    }
}
