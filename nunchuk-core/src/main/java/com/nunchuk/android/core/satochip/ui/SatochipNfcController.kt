package com.nunchuk.android.core.satochip.ui

import androidx.annotation.StringRes
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.satochipErrorMessageRes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/**
 * UI state of one Satochip NFC action: the PIN dialogs, the scan progress and the mapping of
 * [SatochipException]s to dialogs or toasts. Held by `NfcViewModel.satochip`; the NFC base
 * activities collect [event] (scan requests, toasts) and drive the scan dialog from
 * [State.scan], and screens render the PIN dialogs with `SatochipNfcDialogs`.
 *
 * Flow: [start] → PIN dialog → [confirmPin] → [Event.StartScan] → tag → [onTagDiscovered] →
 * use case with [pin] and `onProgress = ::onProgress` → [onSuccess] or [onFailure].
 *
 * The PIN is kept in memory only, and is dropped when the action ends.
 */
class SatochipNfcController {
    data class State(
        val pinDialog: PinDialog = PinDialog.Hidden,
        val scan: Scan = Scan.Idle,
    )

    sealed interface PinDialog {
        data object Hidden : PinDialog

        /** [remainingAttempts] is set after a wrong PIN. */
        data class Enter(val remainingAttempts: Int? = null) : PinDialog

        data class Blocked(val resetSupported: Boolean) : PinDialog
    }

    sealed interface Scan {
        data object Idle : Scan

        /** The scan dialog is up, waiting for the card. */
        data object Waiting : Scan

        /** The card is being read; [percent] is 0–100. */
        data class InProgress(val percent: Int) : Scan
    }

    sealed interface Event {
        data class StartScan(val requestCode: Int) : Event
        data class Message(@StringRes val messageRes: Int) : Event
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _event = Channel<Event>(Channel.BUFFERED)
    val event: Flow<Event> = _event.receiveAsFlow()

    /** The PIN confirmed for the pending action, or null. */
    @Volatile
    var pin: String? = null
        private set

    /** Request code of the pending action, 0 when idle. */
    @Volatile
    var requestCode: Int = 0
        private set

    /**
     * Starts an action: asks for the PIN first when [requirePin], otherwise scans right away.
     * Returns false (and does nothing) while a card command is still running.
     */
    fun start(requestCode: Int, requirePin: Boolean = true): Boolean {
        if (_state.value.scan is Scan.InProgress) return false
        this.requestCode = requestCode
        pin = null
        if (requirePin) {
            _state.value = State(pinDialog = PinDialog.Enter())
        } else {
            _state.value = State(scan = Scan.Waiting)
            _event.trySend(Event.StartScan(requestCode))
        }
        return true
    }

    /**
     * Starts an action whose PIN the screen collected itself (a form with a PIN field): scans
     * right away with [pin], without the PIN dialog. A wrong PIN still asks for it again in the
     * dialog. Returns false (and does nothing) while a command runs or when [pin] is invalid.
     */
    fun start(requestCode: Int, pin: String): Boolean {
        if (_state.value.scan is Scan.InProgress || !SatochipPinValidator.isValidPin(pin)) return false
        this.requestCode = requestCode
        this.pin = pin
        _state.value = State(scan = Scan.Waiting)
        _event.trySend(Event.StartScan(requestCode))
        return true
    }

    /** False (and nothing happens) when [pin] is not a valid Satochip PIN. */
    fun confirmPin(pin: String): Boolean {
        if (requestCode == 0 || !SatochipPinValidator.isValidPin(pin)) return false
        this.pin = pin
        _state.value = State(scan = Scan.Waiting)
        _event.trySend(Event.StartScan(requestCode))
        return true
    }

    fun cancelPin() = reset()

    fun dismissBlockedDialog() = reset()

    /** The scan dialog was dismissed. Ignored while a command runs: that ends through [onSuccess] / [onFailure]. */
    fun onScanCancelled() {
        if (_state.value.scan == Scan.Waiting) reset()
    }

    fun onTagDiscovered() {
        _state.update { it.copy(scan = Scan.InProgress(0)) }
    }

    /** Safe to call from any thread. Ignored unless a command is running. */
    fun onProgress(percent: Int) {
        _state.update {
            if (it.scan is Scan.InProgress) it.copy(scan = Scan.InProgress(percent.coerceIn(0, 100))) else it
        }
    }

    fun onSuccess() = reset()

    /**
     * Ends the running command with [error]. Returns true when it was handled here: a wrong PIN
     * asks for it again, a blocked PIN shows the blocked dialog, and card lost / 2FA / not a
     * Satochip are posted as [Event.Message]. Otherwise false, and the caller shows its own error.
     */
    fun onFailure(error: Throwable): Boolean {
        pin = null
        return when (error) {
            is SatochipException.IncorrectPin -> {
                _state.value = State(pinDialog = PinDialog.Enter(remainingAttempts = error.remaining))
                true
            }

            is SatochipException.PinBlocked -> {
                requestCode = 0
                _state.value = State(pinDialog = PinDialog.Blocked(error.resetSupported))
                true
            }

            else -> {
                reset()
                val messageRes = error.satochipErrorMessageRes() ?: return false
                _event.trySend(Event.Message(messageRes))
                true
            }
        }
    }

    /** Posts an error toast for this action (shown by the NFC base activity). */
    fun showMessage(@StringRes messageRes: Int) {
        _event.trySend(Event.Message(messageRes))
    }

    private fun reset() {
        pin = null
        requestCode = 0
        _state.value = State()
    }
}
