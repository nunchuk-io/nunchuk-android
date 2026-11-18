package com.nunchuk.android.core.satochip.ui

import androidx.annotation.StringRes
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.satochipKeyErrorMessageRes

/** Outcome of one Satochip card action run through [runSatochipAction]. */
sealed interface SatochipActionResult<out T> {
    data class Success<T>(val value: T) : SatochipActionResult<T>

    /** The controller already showed the error: PIN dialog again, blocked dialog or a toast. */
    data object Handled : SatochipActionResult<Nothing>

    /** The screen shows the error: [messageRes] when there is a localized message, else [error]'s message. */
    data class Failed(val error: Throwable, @param:StringRes val messageRes: Int?) : SatochipActionResult<Nothing>
}

/**
 * Runs the use case of a Satochip scan with the PIN confirmed in this controller, then ends the
 * action: [SatochipNfcController.onSuccess] on success, [SatochipNfcController.onFailure] on error.
 * A scan without a PIN (dropped by a new action or process death) ends as a lost card.
 */
suspend fun <T> SatochipNfcController.runSatochipAction(
    block: suspend (pin: String) -> Result<T>,
): SatochipActionResult<T> {
    val pin = pin ?: run {
        onFailure(SatochipException.CardLost())
        return SatochipActionResult.Handled
    }
    val result = block(pin)
    val value = result.getOrElse { e ->
        return if (onFailure(e)) SatochipActionResult.Handled
        else SatochipActionResult.Failed(e, e.satochipKeyErrorMessageRes())
    }
    onSuccess()
    return SatochipActionResult.Success(value)
}
