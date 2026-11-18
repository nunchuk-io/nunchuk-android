package com.nunchuk.android.core.satochip

import org.satochip.client.SatochipCommandSet
import org.satochip.io.APDUResponse
import java.util.logging.Level

/**
 * Result of one factory-reset command. A reset takes several scans: the card counts the commands
 * down and must leave the field between two of them.
 */
sealed interface SatochipFactoryResetStep {
    /** SW FF00: the card is back to factory state. */
    data object Done : SatochipFactoryResetStep

    /** SW FFxx: [remaining] more scans are needed. */
    data class Remaining(val remaining: Int) : SatochipFactoryResetStep

    /** SW FFFF: the sequence was broken (another command, or the card stayed in the field); start over. */
    data object Interrupted : SatochipFactoryResetStep

    /**
     * Any other status word. [unsupported]: the firmware does not know the command
     * (factory reset needs 0.12-0.4 or later).
     */
    data class Error(val sw: Int) : SatochipFactoryResetStep {
        val unsupported: Boolean get() = sw == SW_INS_NOT_SUPPORTED
    }

    companion object {
        internal const val SW_INS_NOT_SUPPORTED = 0x6D00
    }
}

/** Maps the status word of a factory-reset command. */
fun factoryResetStepFor(sw: Int): SatochipFactoryResetStep = when {
    sw == SW_RESET_DONE -> SatochipFactoryResetStep.Done
    sw == SW_RESET_INTERRUPTED -> SatochipFactoryResetStep.Interrupted
    sw and 0xFF00 == SW_RESET_DONE -> SatochipFactoryResetStep.Remaining(sw and 0xFF)
    else -> SatochipFactoryResetStep.Error(sw)
}

private const val SW_RESET_DONE = 0xFF00
private const val SW_RESET_INTERRUPTED = 0xFFFF

/**
 * Selects the applet and sends one factory-reset command, both in clear and with nothing else in
 * between: no status read, no secure channel and no PIN, so neither the PIN nor the PUK counters
 * are touched.
 */
internal fun sendSatochipFactoryReset(channel: SatochipCardChannel): SatochipFactoryResetStep {
    SatochipCrypto.ensureProvider()
    val commandSet = SatochipCommandSet(channel)
    commandSet.setLoggerLevel(Level.OFF)
    try {
        val select = commandSet.cardSelect(SATOCHIP_APPLET)
        channel.transportError?.let { throw SatochipException.CardLost(it) }
        if (select.sw != APDUResponse.SW_OK) throw SatochipException.NotSatochip()
        val response = commandSet.cardSendResetCommand()
        return factoryResetStepFor(response.sw)
    } catch (e: Throwable) {
        throw channel.transportError?.let { SatochipException.CardLost(it) }
            ?: (e as? java.io.IOException)?.let { SatochipException.CardLost(it) }
            ?: e
    }
}
