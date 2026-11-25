package com.nunchuk.android.signer.components.details.satochip

import android.nfc.tech.IsoDep
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.ChangeSatochipPinUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipLabelUseCase
import com.nunchuk.android.core.domain.satochip.ResetSatochipSeedUseCase
import com.nunchuk.android.core.domain.satochip.SetSatochipLabelUseCase
import com.nunchuk.android.core.domain.satochip.TopUpSatochipXpubUseCase
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_CHANGE_PIN
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_LABEL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_RESET_SEED
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.runSatochipAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Key management of a Satochip key on Key Info: top up XPUBs, change PIN, change label and reset
 * seed (factory reset is the shared `SatochipFactoryResetViewModel`). Each
 * card action is one scan through the activity's [SatochipNfcController].
 *
 * The PINs are kept in memory only (never in saved state) and dropped when the screen closes.
 * After process death the activity starts again on Key Info.
 */
@HiltViewModel
internal class SatochipKeyViewModel @Inject constructor(
    private val topUpSatochipXpubUseCase: TopUpSatochipXpubUseCase,
    private val changeSatochipPinUseCase: ChangeSatochipPinUseCase,
    private val getSatochipLabelUseCase: GetSatochipLabelUseCase,
    private val setSatochipLabelUseCase: SetSatochipLabelUseCase,
    private val resetSatochipSeedUseCase: ResetSatochipSeedUseCase,
) : ViewModel() {

    sealed interface Screen {
        data object None : Screen
        data object ChangePin : Screen
        data class ChangeLabel(val label: String) : Screen
    }

    /** Dialogs of the reset-seed flow. */
    enum class ResetSeedDialog { HIDDEN, CONFIRM, DONE }

    sealed interface Event {
        data class Success(@param:StringRes val messageRes: Int) : Event

        /** Shows [messageRes], or [message] when there is no localized text. */
        data class Error(@param:StringRes val messageRes: Int?, val message: String?) : Event
    }

    private val _screen = MutableStateFlow<Screen>(Screen.None)
    val screen = _screen.asStateFlow()

    private val _resetSeedDialog = MutableStateFlow(ResetSeedDialog.HIDDEN)
    val resetSeedDialog = _resetSeedDialog.asStateFlow()

    private val _event = MutableSharedFlow<Event>()
    val event = _event.asSharedFlow()

    /** New PIN of the pending change, set when the form is confirmed. */
    private var newPin: String? = null

    /** The PIN that read the label; the save scan reuses it, as the design asks for no second PIN. */
    private var labelPin: String? = null

    /** Label to write on the next label scan; null means the scan reads the label. */
    private var pendingLabel: String? = null

    // region Top up XPUBs

    fun topUp(isoDep: IsoDep, controller: SatochipNfcController, masterId: String) {
        viewModelScope.launch {
            val result = controller.runSatochipAction { pin ->
                topUpSatochipXpubUseCase(
                    TopUpSatochipXpubUseCase.Data(
                        isoDep = isoDep,
                        pin = pin,
                        masterId = masterId,
                        onProgress = controller::onProgress,
                    )
                )
            }
            emitResult(result, CoreR.string.nc_satochip_xpubs_topped_up)
        }
    }

    // endregion

    // region Change PIN

    fun openChangePin() {
        wipe()
        _screen.value = Screen.ChangePin
    }

    /**
     * Validates the form; when it passes, starts the scan with [current] as the PIN. Returns the
     * form error, or null when the scan was started.
     */
    fun confirmChangePin(
        controller: SatochipNfcController,
        current: String,
        new: String,
        confirm: String,
    ): ChangePinError? {
        validateChangePin(current, new, confirm)?.let { return it }
        newPin = new
        controller.start(REQUEST_SATOCHIP_CHANGE_PIN, current)
        return null
    }

    fun changePin(isoDep: IsoDep, controller: SatochipNfcController, masterId: String) {
        val newPin = newPin
        if (newPin == null) {
            // Nothing pending (a dropped form): end the action without touching the card.
            controller.onFailure(SatochipException.CardLost())
            return
        }
        viewModelScope.launch {
            val result = controller.runSatochipAction { pin ->
                changeSatochipPinUseCase(
                    ChangeSatochipPinUseCase.Data(isoDep = isoDep, oldPin = pin, newPin = newPin, expectedXfp = masterId)
                )
            }
            if (result is SatochipActionResult.Success) closeScreen()
            emitResult(result, CoreR.string.nc_satochip_pin_changed)
        }
    }

    // endregion

    // region Change label

    /** A label scan finished: reads the label, or writes the one confirmed on the Change label screen. */
    fun onLabelScanned(isoDep: IsoDep, controller: SatochipNfcController, masterId: String) {
        val label = pendingLabel
        if (label == null) readLabel(isoDep, controller, masterId) else writeLabel(isoDep, controller, masterId, label)
    }

    private fun readLabel(isoDep: IsoDep, controller: SatochipNfcController, masterId: String) {
        viewModelScope.launch {
            var usedPin: String? = null
            val result = controller.runSatochipAction { pin ->
                usedPin = pin
                getSatochipLabelUseCase(GetSatochipLabelUseCase.Data(isoDep = isoDep, pin = pin, expectedXfp = masterId))
            }
            if (result is SatochipActionResult.Success) {
                labelPin = usedPin
                _screen.value = Screen.ChangeLabel(result.value)
            } else {
                emitResult(result, successRes = null)
            }
        }
    }

    /** Returns the inline error, or null when the save scan was started. */
    fun confirmLabel(controller: SatochipNfcController, label: String): SatochipPinValidator.LabelError? {
        SatochipPinValidator.validateLabel(label)?.let { return it }
        val pin = labelPin
        pendingLabel = label
        if (pin == null || !controller.start(REQUEST_SATOCHIP_LABEL, pin)) {
            // No PIN kept (should not happen): ask for it in the dialog.
            controller.start(REQUEST_SATOCHIP_LABEL)
        }
        return null
    }

    private fun writeLabel(isoDep: IsoDep, controller: SatochipNfcController, masterId: String, label: String) {
        viewModelScope.launch {
            val result = controller.runSatochipAction { pin ->
                setSatochipLabelUseCase(
                    SetSatochipLabelUseCase.Data(isoDep = isoDep, pin = pin, label = label, expectedXfp = masterId)
                )
            }
            if (result is SatochipActionResult.Success) closeScreen()
            emitResult(result, CoreR.string.nc_satochip_label_changed)
        }
    }

    // endregion

    // region Reset seed

    fun requestResetSeed() {
        _resetSeedDialog.value = ResetSeedDialog.CONFIRM
    }

    /** "Reset seed" confirmed: PIN dialog, then the scan. */
    fun confirmResetSeed(controller: SatochipNfcController) {
        _resetSeedDialog.value = ResetSeedDialog.HIDDEN
        controller.start(REQUEST_SATOCHIP_RESET_SEED)
    }

    /** Erases the seed of the key's card (another card is refused); the local key stays. */
    fun resetSeed(isoDep: IsoDep, controller: SatochipNfcController, masterId: String) {
        viewModelScope.launch {
            val result = controller.runSatochipAction { pin ->
                resetSatochipSeedUseCase(ResetSatochipSeedUseCase.Data(isoDep = isoDep, pin = pin, expectedXfp = masterId))
            }
            if (result is SatochipActionResult.Success) {
                _resetSeedDialog.value = ResetSeedDialog.DONE
            } else {
                emitResult(result, successRes = null)
            }
        }
    }

    fun dismissResetSeed() {
        _resetSeedDialog.value = ResetSeedDialog.HIDDEN
    }

    // endregion

    fun closeScreen() {
        wipe()
        _screen.value = Screen.None
    }

    private suspend fun emitResult(result: SatochipActionResult<*>, @StringRes successRes: Int?) {
        when (result) {
            is SatochipActionResult.Success -> successRes?.let { _event.emit(Event.Success(it)) }
            is SatochipActionResult.Failed -> _event.emit(
                Event.Error(result.messageRes, result.error.message.takeIf { result.messageRes == null })
            )

            SatochipActionResult.Handled -> Unit
        }
    }

    private fun wipe() {
        newPin = null
        labelPin = null
        pendingLabel = null
    }

    override fun onCleared() {
        wipe()
        super.onCleared()
    }

    enum class ChangePinError { CURRENT_INVALID, NEW_INVALID, MISMATCH }

    companion object {
        /** Null when the Change PIN form can be sent to the card. */
        fun validateChangePin(current: String, new: String, confirm: String): ChangePinError? = when {
            !SatochipPinValidator.isValidPin(current) -> ChangePinError.CURRENT_INVALID
            else -> when (SatochipPinValidator.validate(new, confirm)) {
                null -> null
                SatochipPinValidator.PinError.MISMATCH -> ChangePinError.MISMATCH
                else -> ChangePinError.NEW_INVALID
            }
        }
    }
}
