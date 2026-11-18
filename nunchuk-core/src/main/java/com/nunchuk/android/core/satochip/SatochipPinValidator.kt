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

    fun isValidLabel(label: String) = validateLabel(label) == null

    enum class LabelError { TOO_LONG, RESERVED }

    /**
     * Null when [label] can be written to the card: at most [MAX_LABEL_BYTES] UTF-8 bytes, and not
     * one of the strings Satochip-Java returns in place of a label ("(none)" / "(unknown)"), which
     * would read back as "no label" / "read error".
     */
    fun validateLabel(label: String): LabelError? = when {
        label.toByteArray(Charsets.UTF_8).size > MAX_LABEL_BYTES -> LabelError.TOO_LONG
        label == LABEL_NONE || label == LABEL_UNKNOWN -> LabelError.RESERVED
        else -> null
    }

    /**
     * True when [passphrase] reaches the native seed import unchanged. The JNI string conversion is
     * modified UTF-8, which encodes characters outside the Basic Multilingual Plane (emoji and
     * similar, i.e. surrogate pairs) and U+0000 differently from UTF-8, so the card would derive
     * another seed than any other BIP39 wallet given the same passphrase.
     */
    fun isSupportedPassphrase(passphrase: String): Boolean =
        passphrase.none { Character.isSurrogate(it) || it == '\u0000' }

    /** What Satochip-Java's `getCardLabel` returns when no label is set. */
    internal const val LABEL_NONE = "(none)"

    /** What Satochip-Java's `getCardLabel` returns when the card refused the read. */
    internal const val LABEL_UNKNOWN = "(unknown)"

    private val PRINTABLE_ASCII = ' '..'~'
}
