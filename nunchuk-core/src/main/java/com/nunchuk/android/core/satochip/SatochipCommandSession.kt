package com.nunchuk.android.core.satochip

import org.satochip.client.SatochipCommandSet

/**
 * The [SatochipCardSession] of a real card, valid only inside [withSatochip]: Satochip-Java
 * commands over the card channel. Every 2FA challenge response is `null` (2FA cards are rejected).
 *
 * A callback that fails records its typed error, because the native call that invoked it rethrows
 * it as an `NCNativeException`; [withSatochip] then surfaces the recorded error instead.
 */
internal class SatochipCommandSession(
    private val commandSet: SatochipCommandSet,
    private val channel: SatochipCardChannel,
    private val resetSupported: () -> Boolean,
) : SatochipCardSession {

    @Volatile
    internal var failure: SatochipException? = null
        private set

    /**
     * Runs a raw Satochip-Java command with the same error mapping as the callbacks. Throws [SatochipException] for the typed cases, the original error otherwise.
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

    override fun setupPin(pin: ByteArray, retries: Int) {
        command {
            it.cardSetup(retries.toByte(), pin).checkOK()
            // Unlock the new PIN for the rest of the session (seed import, key reads). The no-arg
            // overload uses the copy cardSetup cached: Satochip-Java keeps the array it verified
            // to re-verify on 9C06, so it must not be the one the caller wipes.
            it.cardVerifyPIN().checkAuthOK()
        }
    }

    override fun changePin(oldPin: ByteArray, newPin: ByteArray) {
        command { it.cardChangePin(oldPin, newPin) }
    }

    override fun readLabel(): String? = command { it.cardLabel }

    override fun writeLabel(label: String): Boolean = command { it.setCardLabel(label) } == true

    override fun resetSeed(pin: ByteArray) {
        command { it.cardResetSeed(pin, null).checkAuthOK() }
    }

    private companion object {
        /** BIP32 public key derivation, no BIP85 / private key / legacy optimisation flags. */
        const val EXTENDED_KEY_FLAGS: Byte = 0x40
    }
}
