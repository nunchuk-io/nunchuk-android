package com.nunchuk.android.core.satochip

import androidx.annotation.StringRes
import com.nunchuk.android.core.R
import org.satochip.io.APDUException
import org.satochip.io.APDUResponse
import org.satochip.io.BlockedPINException
import org.satochip.io.ResetToFactoryException
import org.satochip.io.WrongPINException
import java.io.IOException

/** Typed failures of a Satochip session. Anything else is passed through unchanged. */
sealed class SatochipException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Wrong PIN; [remaining] attempts are left (always > 0). */
    class IncorrectPin(val remaining: Int) : SatochipException("Incorrect PIN, $remaining attempts remaining")

    /** No PIN attempts left. [resetSupported]: the firmware can be factory reset. */
    class PinBlocked(val resetSupported: Boolean) : SatochipException("PIN blocked")

    class TwoFactorUnsupported : SatochipException("Satochip cards with 2FA enabled are not supported")

    /** The tag does not answer to the Satochip applet AID. */
    class NotSatochip : SatochipException("Not a Satochip card")

    /** The card left the field or the link broke mid-command. */
    class CardLost(cause: Throwable? = null) : SatochipException("Satochip connection lost", cause)

    /** The card answered that it has just been reset to factory state. */
    class CardReset : SatochipException("Satochip has been reset to factory state")

    /** The operation needs a seed, but the card has none yet. */
    class NotSeeded : SatochipException("Satochip has no seed")

    /**
     * The card cannot derive the requested Taproot key. [multisig]: the key was for a multisig
     * (MuSig2) wallet, otherwise for a single-sig one.
     */
    class TaprootNotSupported(val multisig: Boolean) : SatochipException(
        if (multisig) "Satochip does not support Taproot multisig" else "Satochip does not support Taproot"
    )

    /** The card could not return its label. */
    class LabelUnreadable : SatochipException("Couldn't read the Satochip label")

    /** The scanned card holds another seed than the key the operation is for. */
    class WrongCard : SatochipException("This Satochip does not hold the selected key")

    /** The label cannot be written to the card. */
    class InvalidLabel(val error: SatochipPinValidator.LabelError) : SatochipException("Invalid Satochip label: $error")

    /** The card refused [command]. */
    class CommandFailed(val command: String) : SatochipException("Satochip refused: $command")
}

/** Message for the generic toast, or null when the caller needs its own UI (PIN dialogs, 2FA, …). */
@StringRes
fun Throwable.satochipErrorMessageRes(): Int? = when (this) {
    is SatochipException.CardLost -> R.string.nc_satochip_read_failed
    is SatochipException.TwoFactorUnsupported -> R.string.nc_satochip_2fa_unsupported
    is SatochipException.NotSatochip -> R.string.nc_satochip_not_satochip
    else -> null
}

/**
 * Message for the errors a screen shows itself after an action on an existing key (sign, health
 * check, …): the generic ones of [satochipErrorMessageRes] plus wrong card, no seed, card reset and
 * Taproot. Null when there is no localized message; show the error's own message then.
 */
@StringRes
fun Throwable.satochipKeyErrorMessageRes(): Int? = satochipErrorMessageRes() ?: when (this) {
    is SatochipException.WrongCard -> R.string.nc_satochip_wrong_card
    is SatochipException.NotSeeded -> R.string.nc_satochip_not_seeded
    is SatochipException.CardReset -> R.string.nc_satochip_card_reset
    is SatochipException.TaprootNotSupported ->
        if (multisig) R.string.nc_satochip_taproot_multisig_not_supported else R.string.nc_satochip_taproot_not_supported
    is SatochipException.LabelUnreadable -> R.string.nc_satochip_label_unreadable
    is SatochipException.InvalidLabel -> error.messageRes()
    else -> null
}

/** Inline error text of a label the card can't take. */
@StringRes
fun SatochipPinValidator.LabelError.messageRes(): Int = when (this) {
    SatochipPinValidator.LabelError.TOO_LONG -> R.string.nc_satochip_label_too_long
    SatochipPinValidator.LabelError.RESERVED -> R.string.nc_satochip_label_reserved
}

/**
 * Maps a Satochip-Java failure to a [SatochipException], or returns null when it is not one of the
 * typed cases. [resetSupported] comes from the card status, when it was read.
 */
internal fun Throwable.toSatochipExceptionOrNull(resetSupported: Boolean): SatochipException? = when (this) {
    is SatochipException -> this
    is WrongPINException -> pinErrorFor(retryAttempts, resetSupported)
    is BlockedPINException -> SatochipException.PinBlocked(resetSupported)
    is ResetToFactoryException -> SatochipException.CardReset()
    is APDUException -> swToSatochipException(sw, resetSupported)
    is IOException -> SatochipException.CardLost(this)
    else -> null
}

/** Status word → typed error, using the constants Satochip-Java defines. */
internal fun swToSatochipException(sw: Int, resetSupported: Boolean): SatochipException? = when {
    sw and 0xFFF0 == APDUResponse.SW_WRONG_PIN_MASK -> pinErrorFor(sw and 0x0F, resetSupported)
    sw == APDUResponse.SW_BLOCKED_PIN -> SatochipException.PinBlocked(resetSupported)
    sw == APDUResponse.SW_FACTORY_RESET -> SatochipException.CardReset()
    else -> null
}

internal fun pinErrorFor(remaining: Int, resetSupported: Boolean): SatochipException =
    if (remaining <= 0) SatochipException.PinBlocked(resetSupported) else SatochipException.IncorrectPin(remaining)
