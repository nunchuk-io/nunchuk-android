package com.nunchuk.android.core.satochip.virtual

import android.content.Context
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.pinErrorFor
import timber.log.Timber

/** What the virtual card holds. Debug builds only: the PIN and the seed are stored in clear. */
internal data class VirtualSatochipState(
    val setupDone: Boolean = false,
    val pin: String = "",
    val maxTries: Int = 0,
    val remaining: Int = 0,
    val seed: ByteArray? = null,
    val label: String = "",
    /** Factory-reset scans still needed; 0 when no reset is in progress. */
    val resetScansLeft: Int = 0,
    /** A reset in progress was broken by another command: the next reset command reports it. */
    val resetInterrupted: Boolean = false,
) {
    val seeded: Boolean get() = seed != null
}

internal interface VirtualSatochipStore {
    fun load(): VirtualSatochipState
    fun save(state: VirtualSatochipState)
}

internal class InMemoryVirtualSatochipStore(
    private var state: VirtualSatochipState = VirtualSatochipState(),
) : VirtualSatochipStore {
    override fun load() = state
    override fun save(state: VirtualSatochipState) {
        this.state = state
    }
}

/** Keeps the card across app restarts, in the app's private storage. */
internal class PrefsVirtualSatochipStore(
    context: Context,
    prefsName: String,
) : VirtualSatochipStore {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun load() = VirtualSatochipState(
        setupDone = prefs.getBoolean(KEY_SETUP, false),
        pin = prefs.getString(KEY_PIN, null).orEmpty(),
        maxTries = prefs.getInt(KEY_MAX_TRIES, 0),
        remaining = prefs.getInt(KEY_REMAINING, 0),
        seed = prefs.getString(KEY_SEED, null)?.hexToBytes(),
        label = prefs.getString(KEY_LABEL, null).orEmpty(),
        resetScansLeft = prefs.getInt(KEY_RESET, 0),
        resetInterrupted = prefs.getBoolean(KEY_RESET_INTERRUPTED, false),
    )

    /** A write that did not reach the disk fails the command, as a card write that did not complete. */
    override fun save(state: VirtualSatochipState) {
        val saved = prefs.edit()
            .putBoolean(KEY_SETUP, state.setupDone)
            .putString(KEY_PIN, state.pin)
            .putInt(KEY_MAX_TRIES, state.maxTries)
            .putInt(KEY_REMAINING, state.remaining)
            .putString(KEY_SEED, state.seed?.toHex())
            .putString(KEY_LABEL, state.label)
            .putInt(KEY_RESET, state.resetScansLeft)
            .putBoolean(KEY_RESET_INTERRUPTED, state.resetInterrupted)
            .commit()
        if (!saved) throw SatochipException.CommandFailed("save the virtual card state")
    }

    private companion object {
        const val KEY_SETUP = "setup_done"
        const val KEY_PIN = "pin"
        const val KEY_MAX_TRIES = "max_tries"
        const val KEY_REMAINING = "remaining"
        const val KEY_SEED = "seed"
        const val KEY_LABEL = "label"
        const val KEY_RESET = "reset_scans_left"
        const val KEY_RESET_INTERRUPTED = "reset_interrupted"
    }
}

/**
 * A software Satochip for debug runs: the card state and the commands of a real card at the
 * session level (no APDUs, no secure channel). No Taproot / MuSig2, and factory reset takes
 * [FACTORY_RESET_SCANS] scans. Thread-safe.
 */
internal class VirtualSatochipCard(
    private val store: VirtualSatochipStore,
    /** The mnemonic [resetToSeeded] puts on the card. */
    private val testMnemonic: String = TEST_MNEMONIC,
) {
    private val lock = Any()

    val state: VirtualSatochipState get() = synchronized(lock) { store.load() }

    fun status(): SatochipCardStatus = synchronized(lock) {
        val state = store.load()
        SatochipCardStatus(
            setupDone = state.setupDone,
            seeded = state.seeded,
            needs2FA = false,
            pinRemaining = state.remaining,
            supportsTaproot = false,
            supportsTaprootMultisig = false,
            supportsFactoryReset = true,
            version = VERSION,
        )
    }

    /**
     * Any other command breaks a factory-reset sequence, as on the card: the next reset command
     * answers [SatochipFactoryResetStep.Interrupted] and the sequence starts over after it.
     */
    fun interruptFactoryReset() = update {
        if (it.resetScansLeft != 0) it.copy(resetScansLeft = 0, resetInterrupted = true) else it
    }

    /** Wrong PIN → one attempt less; none left → blocked. A correct PIN restores the attempts. */
    fun verifyPin(pin: ByteArray) = synchronized(lock) {
        val state = store.load()
        Timber.d("Virtual Satochip: verify PIN")
        if (!state.setupDone) throw SatochipException.CommandFailed("verify PIN")
        if (state.remaining <= 0) throw SatochipException.PinBlocked(resetSupported = true)
        if (!pin.contentEquals(state.pin.toByteArray(Charsets.UTF_8))) {
            val remaining = state.remaining - 1
            store.save(state.copy(remaining = remaining))
            throw pinErrorFor(remaining, resetSupported = true)
        }
        if (state.remaining != state.maxTries) store.save(state.copy(remaining = state.maxTries))
    }

    fun setup(pin: ByteArray, retries: Int) = update {
        Timber.d("Virtual Satochip: setup, %d PIN attempts", retries)
        if (it.setupDone) throw SatochipException.CommandFailed("setup")
        val pinText = pin.toString(Charsets.UTF_8)
        require(SatochipPinValidator.isValidPin(pinText)) { "Invalid PIN" }
        require(retries in 1..255) { "Invalid PIN attempt limit" }
        it.copy(setupDone = true, pin = pinText, maxTries = retries, remaining = retries)
    }

    fun changePin(oldPin: ByteArray, newPin: ByteArray) {
        Timber.d("Virtual Satochip: change PIN")
        verifyPin(oldPin)
        val pinText = newPin.toString(Charsets.UTF_8)
        require(SatochipPinValidator.isValidPin(pinText)) { "Invalid PIN" }
        update { it.copy(pin = pinText) }
    }

    fun resetSeed(pin: ByteArray) {
        Timber.d("Virtual Satochip: reset seed")
        verifyPin(pin)
        update { it.copy(seed = null) }
    }

    fun importSeed(seed: ByteArray) = update {
        Timber.d("Virtual Satochip: import seed")
        if (it.seeded) throw SatochipException.CommandFailed("import seed")
        require(seed.size in 16..64) { "Invalid seed length" }
        it.copy(seed = seed.copyOf())
    }

    fun label(): String = state.label.ifEmpty { SatochipPinValidator.LABEL_NONE }

    fun setLabel(label: String) = update {
        Timber.d("Virtual Satochip: set label")
        it.copy(label = label)
    }

    fun extendedKey(path: String): VirtualBip32.ExtendedKey {
        Timber.d("Virtual Satochip: get extended key %s", path)
        val seed = state.seed ?: throw SatochipException.NotSeeded()
        return VirtualBip32.derive(seed, path)
    }

    /** One factory-reset scan: [FACTORY_RESET_SCANS] in a row wipe the card. */
    fun factoryResetStep(): SatochipFactoryResetStep = synchronized(lock) {
        val state = store.load()
        if (state.resetInterrupted) {
            Timber.d("Virtual Satochip: factory reset was interrupted")
            store.save(state.copy(resetInterrupted = false))
            return@synchronized SatochipFactoryResetStep.Interrupted
        }
        val left = (if (state.resetScansLeft == 0) FACTORY_RESET_SCANS else state.resetScansLeft) - 1
        Timber.d("Virtual Satochip: factory reset, %d scans left", left)
        if (left == 0) {
            store.save(VirtualSatochipState())
            SatochipFactoryResetStep.Done
        } else {
            store.save(state.copy(resetScansLeft = left))
            SatochipFactoryResetStep.Remaining(left)
        }
    }

    /** A blank card: no PIN, no seed. */
    fun resetToBlank() = synchronized(lock) {
        Timber.d("Virtual Satochip: reset to a blank card")
        store.save(VirtualSatochipState())
    }

    /** A set-up card with [TEST_PIN] and the seed of [testMnemonic]. */
    fun resetToSeeded() = synchronized(lock) {
        Timber.d("Virtual Satochip: reset to a seeded test card")
        store.save(
            VirtualSatochipState(
                setupDone = true,
                pin = TEST_PIN,
                maxTries = DEFAULT_TRIES,
                remaining = DEFAULT_TRIES,
                seed = VirtualBip32.seedFromMnemonic(testMnemonic),
            )
        )
    }

    private inline fun update(block: (VirtualSatochipState) -> VirtualSatochipState) = synchronized(lock) {
        val state = store.load()
        val next = block(state)
        if (next != state) store.save(next)
    }

    companion object {
        const val VERSION = "virtual"
        const val FACTORY_RESET_SCANS = 2
        const val DEFAULT_TRIES = 5
        const val TEST_PIN = "123456"

        /** BIP39 test vector (master fingerprint 73c5da0a). */
        const val TEST_MNEMONIC =
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

        /** BIP39 test vector of the second card: another fingerprint than [TEST_MNEMONIC]. */
        const val SECOND_TEST_MNEMONIC = "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong"
    }
}

internal fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

internal fun String.hexToBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
