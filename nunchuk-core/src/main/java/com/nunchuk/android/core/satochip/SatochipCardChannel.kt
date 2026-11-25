package com.nunchuk.android.core.satochip

import android.nfc.tech.IsoDep
import org.satochip.io.APDUCommand
import org.satochip.io.APDUResponse
import org.satochip.io.CardChannel
import java.io.IOException

/**
 * [CardChannel] that remembers a transport failure. Satochip-Java's `cardTransmit` swallows the
 * IOException of a lost tag and returns an empty response (SW 0x0000), so the session checks
 * [transportError] to tell a lost card from a card error.
 */
internal abstract class SatochipCardChannel : CardChannel {
    @Volatile
    var transportError: IOException? = null
        private set

    protected abstract fun transceive(apdu: ByteArray): ByteArray

    final override fun send(cmd: APDUCommand): APDUResponse = try {
        APDUResponse(transceive(cmd.serialize()))
    } catch (e: IOException) {
        if (transportError == null) transportError = e
        throw e
    }
}

/**
 * Plain IsoDep transport, the same as Satochip-Java's `NFCCardChannel` without its APDU logging
 * (APDUs can carry the PIN and the seed).
 */
internal class IsoDepSatochipChannel(private val isoDep: IsoDep) : SatochipCardChannel() {
    override fun transceive(apdu: ByteArray): ByteArray = isoDep.transceive(apdu)

    override fun isConnected(): Boolean = isoDep.isConnected
}
