package com.nunchuk.android.core.satochip

import org.satochip.client.SatochipCommandSet
import org.satochip.io.APDUException
import org.satochip.io.APDUResponse
import java.util.logging.Level

/**
 * Result of one factory-reset scan.
 *
 * Protocol 0.16+ cards reset in one scan ([SatochipCommandSet.cardResetFactoryV3], over the secure
 * channel). Older cards take several scans: the card counts the legacy commands down and must
 * leave the field between two of them.
 */
sealed interface SatochipFactoryResetStep {
    /** V3 SW 9000 (or the card was already blank), legacy SW FF00: the card is back to factory state. */
    data object Done : SatochipFactoryResetStep

    /** Legacy SW FFxx: [remaining] more scans are needed. */
    data class Remaining(val remaining: Int) : SatochipFactoryResetStep

    /** Legacy SW FFFF: the sequence was broken (another command, or the card stayed in the field); start over. */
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

/** Maps the status word of a legacy factory-reset command. */
fun factoryResetStepFor(sw: Int): SatochipFactoryResetStep = when {
    sw == SW_RESET_DONE -> SatochipFactoryResetStep.Done
    sw == SW_RESET_INTERRUPTED -> SatochipFactoryResetStep.Interrupted
    sw and 0xFF00 == SW_RESET_DONE -> SatochipFactoryResetStep.Remaining(sw and 0xFF)
    else -> SatochipFactoryResetStep.Error(sw)
}

private const val SW_RESET_DONE = 0xFF00
private const val SW_RESET_INTERRUPTED = 0xFFFF

/**
 * Selects the applet and sends one factory-reset command, with no PIN, so neither the PIN nor the
 * PUK counters are touched. The protocol version comes from the SELECT response, so nothing is
 * sent between the select and the reset command:
 * - protocol 0.16+: [resetV3] (`cardResetFactoryV3`: status, secure channel, reset) — one scan.
 *   These cards reject the legacy command outside the secure channel (SW 9C20).
 * - older: the legacy command in clear; any other command would break its countdown (SW FFFF).
 */
internal fun sendSatochipFactoryReset(
    channel: SatochipCardChannel,
    resetV3: (SatochipCommandSet) -> APDUResponse = SatochipCommandSet::cardResetFactoryV3,
): SatochipFactoryResetStep {
    val commandSet = SatochipCommandSet(channel)
    commandSet.setLoggerLevel(Level.OFF)
    try {
        val select = commandSet.cardSelect(SATOCHIP_APPLET)
        channel.transportError?.let { throw SatochipException.CardLost(it) }
        if (select.sw != APDUResponse.SW_OK) throw SatochipException.NotSatochip()
        if (!supportsFactoryResetV3(select.data)) {
            return factoryResetStepFor(commandSet.cardSendResetCommand().sw)
        }
        return try {
            resetV3(commandSet)
            SatochipFactoryResetStep.Done
        } catch (e: APDUException) {
            channel.transportError?.let { throw SatochipException.CardLost(it) }
            // Setup not done: the card is already blank, so it is ready to set up.
            if (e.sw == SW_SETUP_NOT_DONE) SatochipFactoryResetStep.Done else SatochipFactoryResetStep.Error(e.sw)
        } catch (e: UnsupportedOperationException) {
            channel.transportError?.let { throw SatochipException.CardLost(it) }
            SatochipFactoryResetStep.Error(SatochipFactoryResetStep.SW_INS_NOT_SUPPORTED)
        }
    } catch (e: Throwable) {
        throw channel.transportError?.let { SatochipException.CardLost(it) }
            ?: (e as? java.io.IOException)?.let { SatochipException.CardLost(it) }
            ?: e
    }
}

/**
 * Whether the card answers the factory-reset V3 command: protocol 0.16 or later, read from the
 * status that the SELECT response carries (`[protocol major, protocol minor, …]`). Older applets
 * may return no data, which reads as legacy.
 */
internal fun supportsFactoryResetV3(selectData: ByteArray?): Boolean {
    if (selectData == null || selectData.size < 2) return false
    val protocol = ((selectData[0].toInt() and 0xFF) shl 8) or (selectData[1].toInt() and 0xFF)
    return protocol >= FACTORY_RESET_V3_MIN_PROTOCOL
}

/** Protocol 0.16, packed as major << 8 | minor (as `ApplicationStatus.getProtocolVersion`). */
private const val FACTORY_RESET_V3_MIN_PROTOCOL = 0x0010
private const val SW_SETUP_NOT_DONE = 0x9C04
