package com.nunchuk.android.core.satochip.ui

import android.nfc.tech.IsoDep
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.R
import com.nunchuk.android.core.domain.satochip.FactoryResetSatochipStepUseCase
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_FACTORY_RESET
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.satochipKeyErrorMessageRes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Factory reset of a Satochip card, from a key's menu or from the "PIN blocked" dialog.
 *
 * Confirm → scan (no PIN) → one reset command per scan ([FactoryResetSatochipStepUseCase]).
 * Protocol 0.16+ cards finish in that one scan; older cards count down over several:
 * - [SatochipFactoryResetStep.Remaining] (legacy only) → "Remove your card", then Continue scans again
 * - [SatochipFactoryResetStep.Done] → "Card reset" (Set up card)
 * - [SatochipFactoryResetStep.Interrupted] → toast; the user starts over
 * - an unsupported firmware → "Factory reset is unavailable"
 *
 * Only reset commands are sent: no PIN and no PUK, so no counter is touched. The local key is
 * left as is.
 */
@HiltViewModel
class SatochipFactoryResetViewModel @Inject constructor(
    private val factoryResetSatochipStepUseCase: FactoryResetSatochipStepUseCase,
) : ViewModel() {

    sealed interface Dialog {
        data object Hidden : Dialog
        data object Confirm : Dialog
        data class RemoveCard(val remaining: Int) : Dialog
        data object Done : Dialog
        data object Unavailable : Dialog
    }

    private val _dialog = MutableStateFlow<Dialog>(Dialog.Hidden)
    val dialog: StateFlow<Dialog> = _dialog.asStateFlow()

    /** Asks the user to confirm a factory reset. */
    fun request() {
        _dialog.value = Dialog.Confirm
    }

    /** Confirmed, or Continue after "Remove your card": scans the card for the next reset command. */
    fun scan(controller: SatochipNfcController) {
        if (controller.start(REQUEST_SATOCHIP_FACTORY_RESET, requirePin = false)) {
            _dialog.value = Dialog.Hidden
        }
    }

    /** Cancel / Close of any of the dialogs. */
    fun dismiss() {
        _dialog.value = Dialog.Hidden
    }

    /** The reset scan found a card: sends one reset command and shows what comes next. */
    fun onScanned(isoDep: IsoDep, controller: SatochipNfcController) {
        viewModelScope.launch {
            factoryResetSatochipStepUseCase(FactoryResetSatochipStepUseCase.Data(isoDep))
                .onSuccess { step ->
                    controller.onSuccess()
                    onStep(step, controller)
                }
                .onFailure { e ->
                    if (!controller.onFailure(e)) {
                        showMessage(controller, e.satochipKeyErrorMessageRes() ?: R.string.nc_satochip_factory_reset_failed)
                    }
                }
        }
    }

    private fun onStep(step: SatochipFactoryResetStep, controller: SatochipNfcController) {
        when (step) {
            SatochipFactoryResetStep.Done -> _dialog.value = Dialog.Done
            is SatochipFactoryResetStep.Remaining -> _dialog.value = Dialog.RemoveCard(step.remaining)
            SatochipFactoryResetStep.Interrupted -> showMessage(controller, R.string.nc_satochip_reset_stopped)
            is SatochipFactoryResetStep.Error -> if (step.unsupported) {
                _dialog.value = Dialog.Unavailable
            } else {
                showMessage(controller, R.string.nc_satochip_factory_reset_failed)
            }
        }
    }

    private fun showMessage(controller: SatochipNfcController, @StringRes messageRes: Int) {
        _dialog.value = Dialog.Hidden
        controller.showMessage(messageRes)
    }
}
