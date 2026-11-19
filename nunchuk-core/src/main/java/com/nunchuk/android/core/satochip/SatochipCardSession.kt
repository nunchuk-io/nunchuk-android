package com.nunchuk.android.core.satochip

import com.nunchuk.android.satochip.SatochipCard

/**
 * One open Satochip session, valid only inside the block given to
 * [SatochipCardConnector.withSession]: the native [SatochipCard] callbacks plus the raw card
 * commands the use cases need. PIN arguments are UTF-8 bytes; the caller wipes them.
 *
 * Failures are [SatochipException] for the typed cases (wrong PIN, blocked PIN, lost card, …).
 */
interface SatochipCardSession : SatochipCard {
    /** Sets the PIN of a blank card with [retries] attempts, then unlocks it for the rest of the session. */
    fun setupPin(pin: ByteArray, retries: Int)

    fun changePin(oldPin: ByteArray, newPin: ByteArray)

    /**
     * The label as the card returns it: [SatochipPinValidator.LABEL_NONE] when none is set,
     * [SatochipPinValidator.LABEL_UNKNOWN] or null when it cannot be read.
     */
    fun readLabel(): String?

    /** True when the card stored [label]. */
    fun writeLabel(label: String): Boolean

    /** Removes the seed; the card checks [pin] again. */
    fun resetSeed(pin: ByteArray)
}
