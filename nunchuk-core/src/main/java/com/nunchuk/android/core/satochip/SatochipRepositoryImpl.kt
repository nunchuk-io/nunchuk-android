package com.nunchuk.android.core.satochip

import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.satochip.SatochipCapabilities
import com.nunchuk.android.satochip.SatochipCard
import com.nunchuk.android.satochip.SatochipProgress
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.WalletType
import javax.inject.Inject

internal class SatochipRepositoryImpl @Inject constructor(
    private val nativeSdk: NunchukNativeSdk,
) : SatochipRepository {

    override fun setupCard(session: SatochipCardSession, pin: String, retries: Int) {
        val pinBytes = pin.toByteArray(Charsets.UTF_8)
        try {
            session.command {
                it.cardSetup(retries.toByte(), pinBytes).checkOK()
                // Unlock the new PIN for the rest of the session (seed import, key reads). The no-arg
                // overload uses the copy cardSetup cached: Satochip-Java keeps the array it verified
                // to re-verify on 9C06, so it must not be the one wiped below.
                it.cardVerifyPIN().checkAuthOK()
            }
        } finally {
            pinBytes.fill(0)
        }
    }

    override fun changePin(session: SatochipCardSession, oldPin: String, newPin: String) {
        val oldBytes = oldPin.toByteArray(Charsets.UTF_8)
        val newBytes = newPin.toByteArray(Charsets.UTF_8)
        try {
            session.command { it.cardChangePin(oldBytes, newBytes) }
        } finally {
            oldBytes.fill(0)
            newBytes.fill(0)
        }
    }

    override fun getLabel(session: SatochipCardSession): String =
        when (val label = session.command { it.cardLabel }) {
            SatochipPinValidator.LABEL_NONE -> ""
            SatochipPinValidator.LABEL_UNKNOWN, null -> throw SatochipException.LabelUnreadable()
            else -> label
        }

    override fun setLabel(session: SatochipCardSession, label: String) {
        if (session.command { it.setCardLabel(label) } != true) {
            throw SatochipException.CommandFailed("set label")
        }
    }

    override fun resetSeed(session: SatochipCardSession, pin: String) {
        val pinBytes = pin.toByteArray(Charsets.UTF_8)
        try {
            session.command { it.cardResetSeed(pinBytes, null).checkAuthOK() }
        } finally {
            pinBytes.fill(0)
        }
    }

    override fun importSeed(card: SatochipCard, mnemonic: String, passphrase: String) =
        nativeSdk.satochipImportSeedFromMnemonic(card, mnemonic, passphrase)

    override fun getMasterFingerprint(card: SatochipCard): String =
        nativeSdk.satochipGetMasterFingerprint(card).lowercase()

    override fun createMasterSigner(
        card: SatochipCard,
        name: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    ): MasterSigner = nativeSdk.createSatochipMasterSigner(card, name, capabilities, onProgress.toSatochipProgress())

    override fun cacheMasterSignerXpub(
        card: SatochipCard,
        masterId: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    ) = nativeSdk.cacheSatochipMasterSignerXPub(card, masterId, capabilities, onProgress.toSatochipProgress())

    override fun getSigner(
        card: SatochipCard,
        masterId: String,
        path: String,
        capabilities: SatochipCapabilities,
    ): SingleSigner = nativeSdk.getSignerFromSatochipMasterSigner(card, masterId, path, capabilities)

    override fun getSigner(
        card: SatochipCard,
        masterId: String,
        walletType: WalletType,
        addressType: AddressType,
        index: Int,
        capabilities: SatochipCapabilities,
    ): SingleSigner = nativeSdk.getSignerFromSatochipMasterSigner(
        card, masterId, walletType, addressType, index, capabilities,
    )

    override fun signMessage(card: SatochipCard, signer: SingleSigner, message: String): String =
        nativeSdk.signSatochipMessage(card, signer, message)

    override fun signTransaction(
        card: SatochipCard,
        walletId: String,
        txId: String,
        onProgress: (Int) -> Unit,
    ): Transaction = nativeSdk.signSatochipTransaction(card, walletId, txId, onProgress.toSatochipProgress())

    override fun signPsbt(card: SatochipCard, wallet: Wallet, psbt: String, onProgress: (Int) -> Unit): String =
        nativeSdk.signSatochipPsbt(card, wallet, psbt, onProgress.toSatochipProgress())

    override fun getLocalMatch(xfp: String): SatochipLocalMatch =
        resolveSatochipLocalMatch(xfp, nativeSdk.getMasterSigners(), nativeSdk.getRemoteSigners())

    override fun deleteMasterSigner(id: String) {
        nativeSdk.deleteMasterSigner(id)
    }

    override fun getSignedMessage(signer: SingleSigner, message: String, signature: String): SignedMessage =
        nativeSdk.getSignedMessage(signer, message, signature)

    override fun getHealthCheckPath(): String =
        checkNotNull(nativeSdk.getHealthCheckPath()) { "No health-check path" }

    override fun generateHealthCheckMessage(): String = nativeSdk.generateHealthCheckMessage()

    override fun healthCheckSingleSigner(signer: SingleSigner, message: String, signature: String): HealthStatus =
        nativeSdk.healthCheckSingleSigner(signer, message, signature)
}

/** libnunchuk ignores the return value (no cancel), so always continue. */
internal fun ((Int) -> Unit).toSatochipProgress(): SatochipProgress {
    val listener = this
    return object : SatochipProgress {
        override fun onProgress(percent: Int): Boolean {
            listener(percent)
            return true
        }
    }
}
