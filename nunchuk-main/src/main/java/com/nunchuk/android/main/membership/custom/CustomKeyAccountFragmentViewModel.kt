package com.nunchuk.android.main.membership.custom

import android.nfc.tech.IsoDep
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CustomKeyAccountFragmentViewModel @Inject constructor(
    private val getCurrentIndexFromMasterSignerUseCase: GetCurrentIndexFromMasterSignerUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val getChainSettingFlowUseCase: GetChainSettingFlowUseCase,
    private val satochipKeyResolver: SatochipKeyResolver,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val args: CustomKeyAccountFragmentArgs =
        CustomKeyAccountFragmentArgs.fromSavedStateHandle(savedStateHandle)
    private val walletType = if (args.isMultisigWallet) WalletType.MULTI_SIG else WalletType.SINGLE_SIG
    private val _event = MutableSharedFlow<CustomKeyAccountFragmentEvent>()
    val event = _event.asSharedFlow()

    private val _state = MutableStateFlow(CustomKeyAccountUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            if (args.onChainAddSignerParam != null) {
                getCurrentSignerIndexUseCase(
                    GetCurrentSignerIndexUseCase.Param(
                        masterSignerId = args.signer.fingerPrint,
                        walletType = walletType,
                        addressType = AddressType.NATIVE_SEGWIT
                    )
                ).onSuccess {
                    _state.update { state -> state.copy(currentIndex = it) }
                }
            } else {
                getCurrentIndexFromMasterSignerUseCase(
                    GetCurrentIndexFromMasterSignerUseCase.Param(
                        xfp = args.signer.fingerPrint,
                        walletType = walletType,
                        addressType = AddressType.NATIVE_SEGWIT
                    )
                ).onSuccess {
                    _state.update { state -> state.copy(currentIndex = it) }
                }
            }
        }
        viewModelScope.launch {
            getChainSettingFlowUseCase(Unit)
                .map { it.getOrDefault(Chain.MAIN) }
                .collect {
                    _state.update { state -> state.copy(isTestNet = it == Chain.TESTNET) }
                }
        }
    }

    fun checkSignerIndex(index: Int) {
        viewModelScope.launch {
            if (args.signer.type == SignerType.NFC && !args.isFreeWallet) {
                _event.emit(CustomKeyAccountFragmentEvent.OpenScanTapSigner(index))
                return@launch
            }
            // The on-chain key list reads a Satochip's account itself (cached, or off the card),
            // so it only needs the index, as for a TAPSIGNER.
            if (args.signer.type == SignerType.SATOCHIP_NFC && args.onChainAddSignerParam != null) {
                _event.emit(CustomKeyAccountFragmentEvent.OpenScanTapSigner(index))
                return@launch
            }
            _state.update { state -> state.copy(newIndex = index) }
            // A Satochip is a master key: the account is derived (cached) or read off the card.
            if (args.signer.type == SignerType.SATOCHIP_NFC) {
                handleSatochipOutcome(
                    satochipKeyResolver.resolve(
                        masterSignerId = args.signer.fingerPrint,
                        walletType = walletType,
                        addressType = AddressType.NATIVE_SEGWIT,
                        index = index,
                    )
                )
                return@launch
            }
            getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Param(
                    xfp = args.signer.fingerPrint,
                    walletType = walletType,
                    addressType = AddressType.NATIVE_SEGWIT,
                    index = index
                )
            ).onSuccess { signer ->
                _event.emit(CustomKeyAccountFragmentEvent.CheckSigner(signer))
            }.onFailure {
                _event.emit(CustomKeyAccountFragmentEvent.CheckSigner(null))
            }
        }
    }

    fun getNewIndex(): Int = state.value.newIndex

    /** The "New XPUB needed" scan of the Satochip found a card; the PIN is in [controller]. */
    fun onSatochipCardScanned(isoDep: IsoDep, controller: SatochipNfcController) {
        viewModelScope.launch {
            handleSatochipOutcome(satochipKeyResolver.resolveAfterScan(isoDep, controller))
        }
    }

    /** The owner cancelled the "New XPUB needed" prompt; the screen stays as it was. */
    fun cancelSatochipXpub() = satochipKeyResolver.cancel()

    private suspend fun handleSatochipOutcome(outcome: SatochipKeyResolver.Outcome) {
        when (outcome) {
            is SatochipKeyResolver.Outcome.Resolved ->
                _event.emit(CustomKeyAccountFragmentEvent.CheckSigner(outcome.signer))

            SatochipKeyResolver.Outcome.NeedsCardScan ->
                _event.emit(CustomKeyAccountFragmentEvent.RequestSatochipXpub)

            SatochipKeyResolver.Outcome.Handled -> Unit
            is SatochipKeyResolver.Outcome.Failed ->
                _event.emit(CustomKeyAccountFragmentEvent.ShowError(outcome.message, outcome.messageRes))
        }
    }
}

sealed class CustomKeyAccountFragmentEvent {
    data class CheckSigner(val signer: SingleSigner?) : CustomKeyAccountFragmentEvent()
    data class OpenScanTapSigner(val index: Int) : CustomKeyAccountFragmentEvent()

    /** A Satochip account that is not cached: "New XPUB needed" → PIN → scan. */
    data object RequestSatochipXpub : CustomKeyAccountFragmentEvent()

    /** Show [messageRes] when set, else [message]. */
    data class ShowError(val message: String?, @param:StringRes val messageRes: Int? = null) :
        CustomKeyAccountFragmentEvent()
}

data class CustomKeyAccountUiState(
    val currentIndex: Int = 0,
    val isTestNet: Boolean = false,
    val newIndex: Int = -1,
)

