package com.nunchuk.android.core.satochip

import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.satochip.SatochipCapabilities
import com.nunchuk.android.satochip.SatochipCard
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.WalletType

/**
 * Satochip operations. Card calls take the open session of a [withSatochip] block and are
 * blocking; [onProgress] gets 0–100 while the native layer works through the card.
 *
 * Lives in `nunchuk-core` next to the TAPSIGNER use cases because it needs the card session
 * (Satochip-Java, IsoDep), which the domain module does not depend on.
 */
interface SatochipRepository {
    // Card setup and raw commands (Satochip-Java).
    fun setupCard(session: SatochipCardSession, pin: String, retries: Int)
    fun changePin(session: SatochipCardSession, oldPin: String, newPin: String)

    /** The card label; empty when none is set. */
    fun getLabel(session: SatochipCardSession): String
    fun setLabel(session: SatochipCardSession, label: String)
    fun resetSeed(session: SatochipCardSession, pin: String)

    // Native SDK, with the session as card callback.
    fun importSeed(card: SatochipCard, mnemonic: String, passphrase: String)
    fun getMasterFingerprint(card: SatochipCard): String
    fun createMasterSigner(
        card: SatochipCard,
        name: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    ): MasterSigner

    fun cacheMasterSignerXpub(
        card: SatochipCard,
        masterId: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    )

    fun getSigner(card: SatochipCard, masterId: String, path: String, capabilities: SatochipCapabilities): SingleSigner
    fun getSigner(
        card: SatochipCard,
        masterId: String,
        walletType: WalletType,
        addressType: AddressType,
        index: Int,
        capabilities: SatochipCapabilities,
    ): SingleSigner

    /** Base64 message signature. */
    fun signMessage(card: SatochipCard, signer: SingleSigner, message: String): String
    fun signTransaction(card: SatochipCard, walletId: String, txId: String, onProgress: (Int) -> Unit): Transaction
    fun signPsbt(card: SatochipCard, wallet: Wallet, psbt: String, onProgress: (Int) -> Unit): String

    // Local data (no card).
    fun getLocalMatch(xfp: String): SatochipLocalMatch
    fun deleteMasterSigner(id: String)
    fun getSignedMessage(signer: SingleSigner, message: String, signature: String): SignedMessage
    fun getHealthCheckPath(): String
    fun generateHealthCheckMessage(): String
    fun healthCheckSingleSigner(signer: SingleSigner, message: String, signature: String): HealthStatus
}
