package com.nunchuk.android.core.domain.satochip

import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.resolveSatochipLocalMatch
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.satochip.SatochipCapabilities
import com.nunchuk.android.satochip.SatochipCard
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType

/** In-memory repository: the app's keys are [masterSigners] / [remoteSigners], every call is logged. */
internal class FakeSatochipRepository(
    var cardXfp: String = "a1b2c3d4",
    val masterSigners: MutableList<MasterSigner> = mutableListOf(),
    val remoteSigners: MutableList<SingleSigner> = mutableListOf(),
) : SatochipRepository {
    val calls = mutableListOf<String>()
    var label: String = ""
    var signerError: Throwable? = null
    var createError: Throwable? = null
    var lastCapabilities: SatochipCapabilities? = null

    override fun setupCard(session: SatochipCardSession, pin: String, retries: Int) {
        calls += "setup($pin,$retries)"
    }

    override fun changePin(session: SatochipCardSession, oldPin: String, newPin: String) {
        calls += "changePin($oldPin,$newPin)"
    }

    override fun getLabel(session: SatochipCardSession): String = label.also { calls += "getLabel" }

    override fun setLabel(session: SatochipCardSession, label: String) {
        calls += "setLabel($label)"
        this.label = label
    }

    override fun resetSeed(session: SatochipCardSession, pin: String) {
        calls += "resetSeed($pin)"
    }

    override fun importSeed(card: SatochipCard, mnemonic: String, passphrase: String) {
        calls += "importSeed($mnemonic,$passphrase)"
    }

    override fun getMasterFingerprint(card: SatochipCard): String = cardXfp

    override fun createMasterSigner(
        card: SatochipCard,
        name: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    ): MasterSigner {
        calls += "create($name)"
        createError?.let { throw it }
        lastCapabilities = capabilities
        onProgress(100)
        return MasterSigner(id = cardXfp, name = name, type = SignerType.SATOCHIP_NFC).also { masterSigners += it }
    }

    override fun cacheMasterSignerXpub(
        card: SatochipCard,
        masterId: String,
        capabilities: SatochipCapabilities,
        onProgress: (Int) -> Unit,
    ) {
        calls += "topUp($masterId)"
    }

    override fun getSigner(card: SatochipCard, masterId: String, path: String, capabilities: SatochipCapabilities): SingleSigner {
        calls += "getSigner($path)"
        signerError?.let { throw it }
        return SingleSigner(masterFingerprint = masterId, derivationPath = path, type = SignerType.SATOCHIP_NFC)
    }

    override fun getSigner(
        card: SatochipCard,
        masterId: String,
        walletType: WalletType,
        addressType: AddressType,
        index: Int,
        capabilities: SatochipCapabilities,
    ): SingleSigner {
        calls += "getSigner($walletType,$addressType,$index)"
        signerError?.let { throw it }
        return SingleSigner(masterFingerprint = masterId, type = SignerType.SATOCHIP_NFC, index = index)
    }

    override fun signMessage(card: SatochipCard, signer: SingleSigner, message: String) =
        "sig".also { calls += "signMessage($message)" }

    override fun signTransaction(card: SatochipCard, walletId: String, txId: String, onProgress: (Int) -> Unit) =
        Transaction().also { calls += "signTx($walletId,$txId)" }

    override fun signPsbt(card: SatochipCard, wallet: Wallet, psbt: String, onProgress: (Int) -> Unit) =
        "signed-$psbt".also { calls += "signPsbt" }

    override fun getLocalMatch(xfp: String): SatochipLocalMatch =
        resolveSatochipLocalMatch(xfp, masterSigners, remoteSigners)

    override fun deleteMasterSigner(id: String) {
        calls += "delete($id)"
        masterSigners.removeAll { it.id == id }
    }

    override fun getSignedMessage(signer: SingleSigner, message: String, signature: String) =
        SignedMessage(address = "addr", signature = signature, rfc2440 = "")

    override fun getHealthCheckPath() = "m/45h"

    override fun generateHealthCheckMessage() = "health"

    override fun healthCheckSingleSigner(signer: SingleSigner, message: String, signature: String) =
        HealthStatus.SUCCESS.also { calls += "healthCheck($message,$signature)" }
}
