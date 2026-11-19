package com.nunchuk.android.core.satochip

import com.nunchuk.android.satochip.SatochipCard
import org.satochip.client.SatochipCommandSet

/**
 * One open, PIN-verified Satochip session, valid only inside [withSatochip]. Implements the native
 * [SatochipCard] callbacks; every 2FA challenge response is `null` (2FA cards are rejected).
 *
 * A callback that fails records its typed error, because the native call that invoked it rethrows
 * it as an `NCNativeException`; [withSatochip] then surfaces the recorded error instead.
 */
class SatochipCardSession internal constructor(
    private val commandSet: SatochipCommandSet,
    private val channel: SatochipCardChannel,
    private val resetSupported: () -> Boolean,
) : SatochipCard {

    @Volatile
    internal var failure: SatochipException? = null
        private set

    /**
     * Runs a raw command (setup, label, change PIN, reset seed, …) with the same error mapping as
     * the callbacks. Throws [SatochipException] for the typed cases, the original error otherwise.
     */
    fun <T> command(block: (SatochipCommandSet) -> T): T {
        val result = try {
            block(commandSet)
        } catch (e: Throwable) {
            throw mapError(e)
        }
        // Satochip-Java returns an empty response instead of throwing when the tag is lost.
        channel.transportError?.let { throw mapError(it) }
        return result
    }

    internal fun mapError(e: Throwable): Throwable {
        val typed = channel.transportError?.let { SatochipException.CardLost(it) }
            ?: e.toSatochipExceptionOrNull(resetSupported())
            ?: return e
        if (failure == null) failure = typed
        return typed
    }

    override fun getExtendedKey(path: String): Array<ByteArray> = command {
        it.cardBip32GetExtendedKey(path, EXTENDED_KEY_FLAGS, null)
    }

    override fun signTransactionHash(keyNumber: Int, hash: ByteArray): ByteArray = command {
        it.cardSignTransactionHash(keyNumber.toByte(), hash, null).checkOK().data
    }

    override fun taprootTweakPrivateKey(keyNumber: Int, tweak: ByteArray, bypass: Boolean): ByteArray = command {
        it.cardTaprootTweakPrivateKey(keyNumber, tweak, bypass)
    }

    override fun signSchnorrHash(hash: ByteArray): ByteArray = command {
        it.cardSignSchnorrHash(hash, null)
    }

    override fun musig2GenerateNonce(
        keyNumber: Int,
        aggPk: ByteArray,
        msg: ByteArray,
        extra: ByteArray,
    ): Array<ByteArray> = command {
        it.cardMusig2GenerateNonce(keyNumber, aggPk, msg, extra)
    }

    override fun musig2Sign(
        keyNumber: Int,
        secNonce: ByteArray,
        b: ByteArray,
        ea: ByteArray,
        rHasEvenY: Boolean,
        ggaccIs1: Boolean,
    ): ByteArray = command {
        it.cardMusig2Sign(keyNumber, secNonce, b, ea, rHasEvenY, ggaccIs1)
    }

    override fun importSeed(seed: ByteArray) {
        command { it.cardBip32ImportSeed(seed).checkOK() }
    }

    private companion object {
        /** BIP32 public key derivation, no BIP85 / private key / legacy optimisation flags. */
        const val EXTENDED_KEY_FLAGS: Byte = 0x40
    }
}
