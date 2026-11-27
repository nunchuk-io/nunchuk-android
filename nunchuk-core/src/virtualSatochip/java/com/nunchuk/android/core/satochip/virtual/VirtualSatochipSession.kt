package com.nunchuk.android.core.satochip.virtual

import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipException
import timber.log.Timber
import java.math.BigInteger

/**
 * One session on the [VirtualSatochipCard], opened by [VirtualSatochipConnector]. As on the card,
 * key commands need the PIN to be verified first, and [signTransactionHash] signs with the key of
 * the last [getExtendedKey] (key slot 0xFF).
 */
internal class VirtualSatochipSession(
    private val card: VirtualSatochipCard,
    private var unlocked: Boolean,
) : SatochipCardSession {

    /** First typed error of a callback: the native call rethrows it as a generic error. */
    @Volatile
    var failure: SatochipException? = null
        private set

    private var lastKey: BigInteger? = null

    private inline fun <T> op(block: () -> T): T = try {
        block()
    } catch (e: SatochipException) {
        if (failure == null) failure = e
        throw e
    }

    private fun requireUnlocked(command: String) {
        if (!unlocked) throw SatochipException.CommandFailed("$command (PIN not verified)")
    }

    override fun getExtendedKey(path: String): Array<ByteArray> = op {
        requireUnlocked("get extended key")
        val key = card.extendedKey(path)
        lastKey = key.privateKey
        arrayOf(key.publicKey, key.chainCode)
    }

    override fun signTransactionHash(keyNumber: Int, hash: ByteArray): ByteArray = op {
        requireUnlocked("sign")
        Timber.d("Virtual Satochip: sign hash with key slot 0x%02X", keyNumber)
        if (keyNumber != LAST_DERIVED_KEY) throw SatochipException.CommandFailed("sign with key slot $keyNumber")
        val key = lastKey ?: throw SatochipException.CommandFailed("sign before deriving a key")
        VirtualBip32.signDer(key, hash)
    }

    override fun taprootTweakPrivateKey(keyNumber: Int, tweak: ByteArray, bypass: Boolean): ByteArray =
        unsupported("Taproot", multisig = false)

    override fun signSchnorrHash(hash: ByteArray): ByteArray = unsupported("Schnorr signing", multisig = false)

    override fun musig2GenerateNonce(
        keyNumber: Int,
        aggPk: ByteArray,
        msg: ByteArray,
        extra: ByteArray,
    ): Array<ByteArray> = unsupported("MuSig2", multisig = true)

    override fun musig2Sign(
        keyNumber: Int,
        secNonce: ByteArray,
        b: ByteArray,
        ea: ByteArray,
        rHasEvenY: Boolean,
        ggaccIs1: Boolean,
    ): ByteArray = unsupported("MuSig2", multisig = true)

    override fun importSeed(seed: ByteArray) = op {
        requireUnlocked("import seed")
        card.importSeed(seed)
    }

    override fun setupPin(pin: ByteArray, retries: Int) = op {
        card.setup(pin, retries)
        unlocked = true
    }

    override fun changePin(oldPin: ByteArray, newPin: ByteArray) = op { card.changePin(oldPin, newPin) }

    override fun readLabel(): String = op {
        requireUnlocked("get label")
        card.label()
    }

    override fun writeLabel(label: String): Boolean = op {
        requireUnlocked("set label")
        card.setLabel(label)
        true
    }

    override fun resetSeed(pin: ByteArray) = op { card.resetSeed(pin) }

    /**
     * The native call sees an [UnsupportedOperationException]; the session records the typed
     * error the app shows for a card without Taproot, which the connector rethrows.
     */
    private fun unsupported(what: String, multisig: Boolean): Nothing {
        Timber.d("Virtual Satochip: %s is not supported", what)
        if (failure == null) failure = SatochipException.TaprootNotSupported(multisig)
        throw UnsupportedOperationException("The virtual Satochip card does not support $what; use a real card")
    }

    private companion object {
        const val LAST_DERIVED_KEY = 0xFF
    }
}
