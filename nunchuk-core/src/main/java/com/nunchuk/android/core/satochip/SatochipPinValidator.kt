package com.nunchuk.android.core.satochip

/** Satochip PIN and label rules. The card takes the PIN as raw bytes, so it is kept to printable ASCII. */
object SatochipPinValidator {
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 16
    const val MAX_LABEL_BYTES = 64

    enum class PinError { TOO_SHORT, TOO_LONG, INVALID_CHARACTERS, MISMATCH }

    /** Null when [pin] is a valid Satochip PIN. */
    fun validate(pin: String): PinError? = when {
        pin.any { it !in PRINTABLE_ASCII } -> PinError.INVALID_CHARACTERS
        pin.length < MIN_PIN_LENGTH -> PinError.TOO_SHORT
        pin.length > MAX_PIN_LENGTH -> PinError.TOO_LONG
        else -> null
    }

    /** New PIN plus its confirmation field. Null when both are valid and equal. */
    fun validate(pin: String, confirm: String): PinError? =
        validate(pin) ?: if (pin != confirm) PinError.MISMATCH else null

    fun isValidPin(pin: String) = validate(pin) == null

    fun isValidLabel(label: String) = label.toByteArray(Charsets.UTF_8).size <= MAX_LABEL_BYTES

    private val PRINTABLE_ASCII = ' '..'~'
}
