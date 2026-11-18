package com.nunchuk.android.core.satochip

import android.nfc.tech.IsoDep
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.satochip.client.SatochipCommandSet
import org.satochip.globalplatform.Crypto
import org.satochip.io.APDUResponse
import org.satochip.io.WrongPINLegacyException
import java.io.IOException
import java.security.Security
import java.util.logging.Level

internal const val SATOCHIP_APPLET = "satochip"

/** GET STATUS answer of a card whose PIN has not been set up yet. */
private const val SW_SETUP_NOT_DONE = 0x9C04

/**
 * Opens one Satochip session on a connected [isoDep] and runs [block] on it:
 * 1. selects the Satochip applet ([SatochipException.NotSatochip] otherwise)
 * 2. reads the card status
 * 3. rejects 2FA cards ([SatochipException.TwoFactorUnsupported])
 * 4. verifies [pin] when the card is set up and a PIN is given
 *    ([SatochipException.IncorrectPin] / [SatochipException.PinBlocked])
 * 5. runs [block]
 * 6. always closes the session (secure channel and cached PIN are dropped)
 *
 * Blocking: call it from [BaseSatochipUseCase], which connects the tag, sets the timeout,
 * serialises access and runs on the IO dispatcher. A lost tag becomes
 * [SatochipException.CardLost], also when it happens inside a native call made from [block].
 */
fun <T> withSatochip(
    isoDep: IsoDep,
    pin: String?,
    block: (SatochipCardStatus, SatochipCardSession) -> T,
): T = withSatochip(IsoDepSatochipChannel(isoDep), pin, block)

internal fun <T> withSatochip(
    channel: SatochipCardChannel,
    pin: String?,
    block: (SatochipCardStatus, SatochipCardSession) -> T,
): T {
    SatochipCrypto.ensureProvider()
    val commandSet = SatochipCommandSet(channel)
    // Its log lines carry APDUs: derivation paths, public keys and chain codes.
    commandSet.setLoggerLevel(Level.OFF)
    var status: SatochipCardStatus? = null
    val session = SatochipCardSession(commandSet, channel) { status?.supportsFactoryReset == true }
    val pinBytes = pin?.toByteArray(Charsets.UTF_8)
    try {
        val select = commandSet.cardSelect(SATOCHIP_APPLET)
        channel.transportError?.let { throw SatochipException.CardLost(it) }
        if (select.sw != APDUResponse.SW_OK) throw SatochipException.NotSatochip()

        val currentStatus = readStatus(commandSet, channel)
        status = currentStatus
        if (currentStatus.needs2FA) throw SatochipException.TwoFactorUnsupported()
        if (currentStatus.setupDone && pinBytes != null) {
            verifyPin(commandSet, channel, currentStatus, pinBytes)
        }
        return block(currentStatus, session)
    } catch (e: Throwable) {
        // A failed callback is rethrown by the native layer as a generic error: report the cause.
        throw session.failure ?: session.mapError(e)
    } finally {
        commandSet.cardDisconnect()
        pinBytes?.fill(0)
    }
}

private fun readStatus(commandSet: SatochipCommandSet, channel: SatochipCardChannel): SatochipCardStatus {
    val response = commandSet.cardGetStatus()
    channel.transportError?.let { throw SatochipException.CardLost(it) }
    if (response.sw != APDUResponse.SW_OK && response.sw != SW_SETUP_NOT_DONE) {
        throw IOException("Unexpected Satochip status response 0x%04X".format(response.sw))
    }
    return commandSet.applicationStatus.toSatochipCardStatus()
}

private fun verifyPin(
    commandSet: SatochipCommandSet,
    channel: SatochipCardChannel,
    status: SatochipCardStatus,
    pin: ByteArray,
) {
    if (status.pinRemaining == 0) throw SatochipException.PinBlocked(status.supportsFactoryReset)
    try {
        commandSet.cardVerifyPIN(pin)
    } catch (e: WrongPINLegacyException) {
        // Old firmware does not return the counter with the error; read it back.
        val remaining = readStatus(commandSet, channel).pinRemaining
        throw pinErrorFor(remaining, status.supportsFactoryReset)
    }
}

internal object SatochipCrypto {
    /**
     * Satochip-Java asks for the "BC" JCE provider (secure channel ECDH, AES). Android's built-in
     * "BC" is a stripped copy without these, so swap in the full BouncyCastle provider, as
     * Satochip-Java's own `NFCCardManager` does.
     */
    @Synchronized
    fun ensureProvider() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) !is BouncyCastleProvider) {
            Crypto.addBouncyCastleProvider()
        }
    }
}
