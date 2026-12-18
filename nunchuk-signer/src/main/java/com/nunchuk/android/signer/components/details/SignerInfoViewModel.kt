/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.signer.components.details

import com.nunchuk.android.core.domain.satochip.SatochipHealthCheckUseCase
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.runSatochipAction
import android.nfc.NdefRecord
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.domain.GenerateColdCardHealthCheckMessageUseCase
import com.nunchuk.android.core.domain.GetTapSignerBackupUseCase
import com.nunchuk.android.core.domain.HealthCheckColdCardUseCase
import com.nunchuk.android.core.domain.HealthCheckMasterSignerUseCase
import com.nunchuk.android.core.domain.HealthCheckTapSignerUseCase
import com.nunchuk.android.core.domain.TopUpXpubTapSignerUseCase
import com.nunchuk.android.core.domain.membership.UpdateExistingKeyUseCase
import com.nunchuk.android.core.domain.membership.WalletsExistingKey
import com.nunchuk.android.core.domain.utils.GetTrezorSignMessageDeeplinkUseCase
import com.nunchuk.android.core.domain.utils.HealthCheckSingleSignerUseCase
import com.nunchuk.android.core.domain.utils.ParseTrezorSignMessageResponseUseCase
import com.nunchuk.android.core.guestmode.SignInMode
import com.nunchuk.android.core.helper.CheckAssistedSignerExistenceHelper
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.CardIdManager
import com.nunchuk.android.core.util.TrezorCallbackMethod
import com.nunchuk.android.core.util.isInAppHardwareTag
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.parseTrezorCallback
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.signer.components.details.SignerInfoEvent.GenerateColdcardHealthMessagesSuccess
import com.nunchuk.android.signer.components.details.SignerInfoEvent.GetTapSignerBackupKeyEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.HealthCheckErrorEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.HealthCheckSuccessEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.NfcError
import com.nunchuk.android.signer.components.details.SignerInfoEvent.NfcLoading
import com.nunchuk.android.signer.components.details.SignerInfoEvent.RemoveSignerCompletedEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.RemoveSignerErrorEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.TopUpXpubFailed
import com.nunchuk.android.signer.components.details.SignerInfoEvent.TopUpXpubSuccess
import com.nunchuk.android.signer.components.details.SignerInfoEvent.UpdateNameErrorEvent
import com.nunchuk.android.signer.components.details.SignerInfoEvent.UpdateNameSuccessEvent
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.DeleteMasterSignerUseCase
import com.nunchuk.android.usecase.DeleteRemoteSignerUseCase
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.GetRemoteSignerUseCase
import com.nunchuk.android.usecase.HealthCheckHistoryUseCase
import com.nunchuk.android.usecase.SaveLocalFileUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.UpdateMasterSignerUseCase
import com.nunchuk.android.usecase.UpdateRemoteSignerUseCase
import com.nunchuk.android.usecase.byzantine.KeyHealthCheckUseCase
import com.nunchuk.android.usecase.membership.GetAssistedKeysUseCase
import com.nunchuk.android.usecase.membership.UpdateServerKeyNameUseCase
import com.nunchuk.android.model.DEFAULT_SEED_PHRASE_DELAY_HOURS
import com.nunchuk.android.usecase.signer.ClearSignerPassphraseUseCase
import com.nunchuk.android.usecase.signer.GetEffectiveSeedPhraseDelayUseCase
import com.nunchuk.android.usecase.signer.GetSeedPhraseViewTimestampUseCase
import com.nunchuk.android.usecase.signer.HasSignerMasterXprvUseCase
import com.nunchuk.android.usecase.signer.HasSignerMnemonicUseCase
import com.nunchuk.android.usecase.signer.SaveSeedPhraseViewTimestampUseCase
import com.nunchuk.android.utils.onException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.hours
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
internal class SignerInfoViewModel @Inject constructor(
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val getRemoteSignerUseCase: GetRemoteSignerUseCase,
    private val deleteMasterSignerUseCase: DeleteMasterSignerUseCase,
    private val deleteRemoteSignerUseCase: DeleteRemoteSignerUseCase,
    private val updateMasterSignerUseCase: UpdateMasterSignerUseCase,
    private val updateRemoteSignerUseCase: UpdateRemoteSignerUseCase,
    private val healthCheckMasterSignerUseCase: HealthCheckMasterSignerUseCase,
    private val getTrezorSignMessageDeeplinkUseCase: GetTrezorSignMessageDeeplinkUseCase,
    private val parseTrezorSignMessageResponseUseCase: ParseTrezorSignMessageResponseUseCase,
    private val healthCheckSingleSignerUseCase: HealthCheckSingleSignerUseCase,
    private val sendSignerPassphraseUseCase: SendSignerPassphraseUseCase,
    private val getTapSignerBackupUseCase: GetTapSignerBackupUseCase,
    private val healthCheckTapSignerUseCase: HealthCheckTapSignerUseCase,
    private val satochipHealthCheckUseCase: SatochipHealthCheckUseCase,
    private val topUpXpubTapSignerUseCase: TopUpXpubTapSignerUseCase,
    private val cardIdManager: CardIdManager,
    private val generateColdCardHealthCheckMessageUseCase: GenerateColdCardHealthCheckMessageUseCase,
    private val healthCheckColdCardUseCase: HealthCheckColdCardUseCase,
    private val updateServerKeyNameUseCase: UpdateServerKeyNameUseCase,
    private val updateExistingKeyUseCase: UpdateExistingKeyUseCase,
    private val healthCheckHistoryUseCase: HealthCheckHistoryUseCase,
    private val accountManager: AccountManager,
    private val checkAssistedSignerExistenceHelper: CheckAssistedSignerExistenceHelper,
    private val assistedWalletManager: AssistedWalletManager,
    private val keyHealthCheckUseCase: KeyHealthCheckUseCase,
    private val saveLocalFileUseCase: SaveLocalFileUseCase,
    private val saveSeedPhraseViewTimestampUseCase: SaveSeedPhraseViewTimestampUseCase,
    private val getSeedPhraseViewTimestampUseCase: GetSeedPhraseViewTimestampUseCase,
    private val hasSignerMnemonicUseCase: HasSignerMnemonicUseCase,
    private val hasSignerMasterXprvUseCase: HasSignerMasterXprvUseCase,
    private val clearSignerPassphraseUseCase: ClearSignerPassphraseUseCase,
    private val getEffectiveSeedPhraseDelayUseCase: GetEffectiveSeedPhraseDelayUseCase,
    private val savedStateHandle: SavedStateHandle,
    getAssistedKeysUseCase: GetAssistedKeysUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(SignerInfoState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<SignerInfoEvent>()
    val event = _event.asSharedFlow()

    /*
     * Sheets and prompts the screen shows over its content. Kept in the SavedStateHandle, not on
     * the activity, so an open sheet comes back after a configuration change and process death.
     * A non-null signer shows that key type's health-check sheet; only one can be up at a time.
     * The sheet's signer is this screen's remote signer: only which sheet is open is saved, and
     * the signer is re-derived once it has loaded.
     */
    val openTrezorSuiteDeeplink = savedStateHandle.getStateFlow<String?>(KEY_TREZOR_DEEPLINK, null)
    private val hardwareHealthCheckTag = savedStateHandle.getStateFlow<String?>(KEY_HARDWARE_HEALTH_CHECK_TAG, null)
    val ledgerHealthCheckSigner = healthCheckSignerFor(SignerTag.LEDGER)
    val bitBoxHealthCheckSigner = healthCheckSignerFor(SignerTag.BITBOX)
    val showWallets = savedStateHandle.getStateFlow(KEY_SHOW_WALLETS, false)

    private fun healthCheckSignerFor(tag: SignerTag): StateFlow<SingleSigner?> =
        combine(hardwareHealthCheckTag, _state) { openTag, state ->
            state.remoteSigner.takeIf { openTag == tag.name }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setOpenTrezorSuiteDeeplink(deeplink: String?) {
        savedStateHandle[KEY_TREZOR_DEEPLINK] = deeplink
    }

    /** [signer] is the screen's remote signer; null closes the sheet. */
    fun setLedgerHealthCheckSigner(signer: SingleSigner?) {
        savedStateHandle[KEY_HARDWARE_HEALTH_CHECK_TAG] = signer?.let { SignerTag.LEDGER.name }
    }

    /** [signer] is the screen's remote signer; null closes the sheet. */
    fun setBitBoxHealthCheckSigner(signer: SingleSigner?) {
        savedStateHandle[KEY_HARDWARE_HEALTH_CHECK_TAG] = signer?.let { SignerTag.BITBOX.name }
    }

    fun setShowWallets(show: Boolean) {
        savedStateHandle[KEY_SHOW_WALLETS] = show
    }

    // Saved so a Trezor callback already handled is not handled again after process death.
    private var lastHandledTrezorCallback: String
        get() = savedStateHandle.get<String>(KEY_LAST_TREZOR_CALLBACK).orEmpty()
        set(value) {
            savedStateHandle[KEY_LAST_TREZOR_CALLBACK] = value
        }

    private fun getState() = _state.value

    private val assistedKeys = getAssistedKeysUseCase(Unit)
        .map { it.getOrDefault(emptySet()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val args: SignerInfoArgs =
        SignerInfoArgs.fromSavedStateHandle(savedStateHandle)

    init {
        _state.update { it.copy(signerName = args.name) }
        checkAssistedSignerExistenceHelper.init(viewModelScope)
        viewModelScope.launch {
            if (args.isMasterSigner) {
                val result = getMasterSignerUseCase(args.id)
                if (result.isSuccess) {
                    _state.update { state ->
                        state.copy(
                            masterSigner = result.getOrThrow(),
                            signerName = result.getOrThrow().name
                        )
                    }
                } else {
                    Timber.e("Get software signer error")
                }
            } else {
                val result = getRemoteSignerUseCase(
                    GetRemoteSignerUseCase.Data(
                        args.masterFingerprint,
                        args.derivationPath
                    )
                )
                if (result.isSuccess) {
                    _state.update { state ->
                        state.copy(
                            remoteSigner = result.getOrThrow(),
                            signerName = result.getOrThrow().name
                        )
                    }
                }
            }
        }
        if (args.signerType == SignerType.NFC) {
            viewModelScope.launch {
                val cardId = cardIdManager.getCardId(args.id)
                _state.update { state -> state.copy(nfcCardId = cardId) }
            }
        }
        viewModelScope.launch {
            val xfp = args.masterFingerprint
            val result = healthCheckHistoryUseCase(HealthCheckHistoryUseCase.Params(xfp))
            if (result.isSuccess) {
                val histories = result.getOrThrow()
                _state.update { state ->
                    state.copy(healthCheckHistories = histories,
                        lastHealthCheckTimeMillis = if (histories.isEmpty()) 0 else histories.maxOf { it.createdTimeMillis })
                }
            }
        }
        viewModelScope.launch {
            delay(500)
            val assistedWalletIds = checkAssistedSignerExistenceHelper.getAssistedWallets(signer)
            _state.update { state -> state.copy(assistedWalletIds = assistedWalletIds) }
        }
        
        viewModelScope.launch {
            if (args.isMasterSigner && args.signerType == SignerType.SOFTWARE) {
                val timestamp = getSeedPhraseViewTimestampUseCase(args.id).getOrNull()?.takeIf { it > 0L }
                val hasMnemonic = hasSignerMnemonicUseCase(args.id).getOrDefault(false)
                val hasXprv = hasSignerMasterXprvUseCase(args.id).getOrDefault(false)
                _state.update { state ->
                    state.copy(
                        seedPhraseViewTimestamp = timestamp,
                        hasMnemonic = hasMnemonic,
                        hasXprv = hasXprv
                    )
                }
            }
        }
        viewModelScope.launch {
            val effectiveDelay = getEffectiveSeedPhraseDelayUseCase(Unit)
                .getOrDefault(DEFAULT_SEED_PHRASE_DELAY_HOURS)
            _state.update { it.copy(activeDelayHours = effectiveDelay) }
        }
    }

    fun handleEditCompletedEvent(updateSignerName: String) {
        viewModelScope.launch {
            val state = getState()
            if (args.isMasterSigner) {
                state.masterSigner?.let { signer ->
                    updateMasterSignerUseCase(parameters = signer.copy(name = updateSignerName))
                        .onSuccess {
                            _state.update { it.copy(signerName = updateSignerName) }
                            updateServerKeyName(xfp = signer.id, name = updateSignerName, path = "")
                        }
                        .onFailure { e ->
                            _event.emit(UpdateNameErrorEvent(e.message.orUnknownError()))
                        }
                }
            } else {
                state.remoteSigner?.let { signer ->
                    updateRemoteSignerUseCase(signer.copy(name = updateSignerName))
                        .onSuccess {
                            _state.update { it.copy(signerName = updateSignerName) }
                            _event.emit(UpdateNameSuccessEvent(updateSignerName))
                            updateServerKeyName(
                                xfp = signer.masterFingerprint,
                                name = updateSignerName,
                                path = signer.derivationPath
                            )
                        }.onFailure {
                            _event.emit(UpdateNameErrorEvent(it.message.orUnknownError()))
                        }
                }
            }
        }
    }

    private fun updateServerKeyName(xfp: String, name: String, path: String) {
        viewModelScope.launch {
            if (assistedKeys.value.contains(xfp)) {
                updateServerKeyNameUseCase(UpdateServerKeyNameUseCase.Param(xfp, name, path))
            }
        }
    }

    fun handleRemoveSigner() {
        viewModelScope.launch {
            val state = getState()
            if (args.isMasterSigner) {
                state.masterSigner?.let {
                    deleteMasterSignerUseCase(it.id)
                        .onSuccess {
                            _event.emit(RemoveSignerCompletedEvent)
                        }.onFailure { exception ->
                            _event.emit(RemoveSignerErrorEvent(exception.message.orUnknownError()))
                        }
                }
            } else {
                state.remoteSigner?.let {
                    deleteRemoteSignerUseCase(
                        DeleteRemoteSignerUseCase.Params(
                            masterFingerprint = it.masterFingerprint,
                            derivationPath = it.derivationPath
                        )
                    ).onSuccess {
                        _event.emit(RemoveSignerCompletedEvent)
                    }.onFailure { exception ->
                        _event.emit(RemoveSignerErrorEvent(exception.message.orUnknownError()))
                    }
                }
            }
        }
    }

    fun handleHealthCheck(masterSigner: MasterSigner, passPhrase: String? = null) {
        if (passPhrase != null) {
            viewModelScope.launch {
                sendSignerPassphraseUseCase(
                    SendSignerPassphraseUseCase.Param(
                        signerId = masterSigner.id,
                        passphrase = passPhrase
                    )
                ).onSuccess {
                    healthCheck(masterSigner)
                }.onFailure { exception ->
                    _event.emit(HealthCheckErrorEvent(exception.message.orEmpty()))
                }
            }
        } else {
            healthCheck(masterSigner)
        }
    }

    private fun healthCheck(masterSigner: MasterSigner) {
        viewModelScope.launch {
            healthCheckMasterSignerUseCase.execute(
                fingerprint = masterSigner.device.masterFingerprint,
                message = "",
                signature = "",
                path = masterSigner.device.path,
                masterSignerId = if (masterSigner.device.needPassPhraseSent) masterSigner.id else null
            )
                .flowOn(Dispatchers.IO)
                .onException { _event.emit(HealthCheckErrorEvent(it.message)) }
                .flowOn(Dispatchers.Main)
                .collect {
                    if (it == HealthStatus.SUCCESS) {
                        _event.emit(HealthCheckSuccessEvent)
                    } else {
                        _event.emit(HealthCheckErrorEvent())
                    }
                }
        }
    }

    fun isTrezorSigner(): Boolean {
        val remoteSigner = getState().remoteSigner ?: return false
        return args.signerType == SignerType.HARDWARE
                && remoteSigner.tags.contains(SignerTag.TREZOR)
    }

    fun isLedgerSigner(): Boolean {
        val remoteSigner = getState().remoteSigner ?: return false
        return args.signerType == SignerType.HARDWARE
                && remoteSigner.tags.contains(SignerTag.LEDGER)
    }

    fun isBitBoxSigner(): Boolean {
        val remoteSigner = getState().remoteSigner ?: return false
        return args.signerType == SignerType.HARDWARE
                && remoteSigner.tags.contains(SignerTag.BITBOX)
    }

    /**
     * Hardware key with an in-app flow (Trezor via Trezor Suite, Ledger and BitBox over
     * BLE/USB) rather than a desktop-only one, so it can sign a message from the app.
     */
    fun isInAppHardwareSigner(): Boolean {
        val remoteSigner = getState().remoteSigner ?: return false
        return args.signerType == SignerType.HARDWARE
                && remoteSigner.tags.any { it.isInAppHardwareTag }
    }

    /**
     * Jade is the only device that can be unlocked by relaying its PIN-server QR, so the option is
     * offered for an air-gapped key tagged JADE.
     */
    fun isJadeSigner(): Boolean {
        val remoteSigner = getState().remoteSigner ?: return false
        return args.signerType == SignerType.AIRGAP
                && remoteSigner.tags.contains(SignerTag.JADE)
    }

    fun requestTrezorHealthCheck() {
        val signer = getState().remoteSigner ?: return
        viewModelScope.launch {
            _event.emit(SignerInfoEvent.Loading(true))
            getTrezorSignMessageDeeplinkUseCase(
                GetTrezorSignMessageDeeplinkUseCase.Param(
                    signer = signer,
                    message = HEALTH_CHECK_MESSAGE
                )
            ).onSuccess { deeplink ->
                _event.emit(SignerInfoEvent.OpenTrezorSuite(deeplink))
            }.onFailure {
                _event.emit(HealthCheckErrorEvent(e = it))
            }
            _event.emit(SignerInfoEvent.Loading(false))
        }
    }

    fun handleTrezorHealthCheckCallback(callbackUri: String?): Boolean {
        val callback = parseTrezorCallback(callbackUri) ?: return false
        if (callback.method != TrezorCallbackMethod.SIGN_MESSAGE) return false
        if (lastHandledTrezorCallback == callback.rawUri) return true
        lastHandledTrezorCallback = callback.rawUri
        if (callback.response.isBlank()) return true
        val signer = getState().remoteSigner ?: return true

        viewModelScope.launch {
            _event.emit(SignerInfoEvent.Loading(true))
            parseTrezorSignMessageResponseUseCase(
                ParseTrezorSignMessageResponseUseCase.Param(
                    response = callback.response,
                    message = HEALTH_CHECK_MESSAGE
                )
            ).onSuccess { signedMessage ->
                if (signedMessage.signature.isBlank()) {
                    _event.emit(HealthCheckErrorEvent())
                } else {
                    healthCheckSingleSignerUseCase(
                        HealthCheckSingleSignerUseCase.Param(
                            signer = signer,
                            message = HEALTH_CHECK_MESSAGE,
                            signature = signedMessage.signature
                        )
                    ).onSuccess { status ->
                        if (status == HealthStatus.SUCCESS) {
                            _event.emit(HealthCheckSuccessEvent)
                        } else {
                            _event.emit(HealthCheckErrorEvent())
                        }
                    }.onFailure {
                        _event.emit(HealthCheckErrorEvent(e = it))
                    }
                }
            }.onFailure {
                _event.emit(HealthCheckErrorEvent(e = it))
            }
            _event.emit(SignerInfoEvent.Loading(false))
        }
        return true
    }

    /**
     * The Ledger and BitBox sheets sign + verify the health check themselves and delegate the
     * outcome here so the result shows on this screen (like [handleTrezorHealthCheckCallback]).
     */
    fun onHardwareHealthCheckResult(isSuccess: Boolean, errorMessage: String?) {
        viewModelScope.launch {
            if (isSuccess) {
                _event.emit(HealthCheckSuccessEvent)
            } else {
                _event.emit(HealthCheckErrorEvent(e = errorMessage?.takeIf { it.isNotBlank() }?.let(::Throwable)))
            }
        }
    }

    fun healthCheckTapSigner(isoDep: IsoDep, cvc: String, masterSigner: MasterSigner) {
        viewModelScope.launch {
            _event.emit(NfcLoading)
            val result = healthCheckTapSignerUseCase(
                HealthCheckTapSignerUseCase.Data(
                    isoDep = isoDep,
                    cvc = cvc,
                    fingerprint = masterSigner.device.masterFingerprint,
                    message = "",
                    signature = "",
                    path = masterSigner.device.path
                )
            )
            if (result.isSuccess && result.getOrThrow() == HealthStatus.SUCCESS) {
                _event.emit(HealthCheckSuccessEvent)
            } else {
                _event.emit(HealthCheckErrorEvent(e = result.exceptionOrNull()))
            }
        }
    }

    /**
     * The Satochip health-check scan found a card; the PIN is in [controller]. The card signs a
     * fresh message at the health-check path and the signature is verified, as for TAPSIGNER.
     */
    fun healthCheckSatochip(isoDep: IsoDep, controller: SatochipNfcController, masterSigner: MasterSigner) {
        viewModelScope.launch {
            val result = controller.runSatochipAction { pin ->
                satochipHealthCheckUseCase(
                    SatochipHealthCheckUseCase.Data(isoDep = isoDep, pin = pin, masterId = masterSigner.id)
                )
            }
            when (result) {
                is SatochipActionResult.Success -> _event.emit(
                    if (result.value.status == HealthStatus.SUCCESS) HealthCheckSuccessEvent else HealthCheckErrorEvent()
                )

                is SatochipActionResult.Failed -> _event.emit(
                    HealthCheckErrorEvent(
                        messageRes = result.messageRes,
                        e = result.error.takeIf { result.messageRes == null },
                    )
                )

                SatochipActionResult.Handled -> Unit
            }
        }
    }

    fun getTapSignerBackup(isoDep: IsoDep, cvc: String) {
        val masterSignerId = state.value.masterSigner?.id ?: return
        viewModelScope.launch {
            _event.emit(NfcLoading)
            val result = getTapSignerBackupUseCase(
                GetTapSignerBackupUseCase.Data(
                    isoDep,
                    cvc,
                    masterSignerId
                )
            )
            if (result.isSuccess) {
                _state.update { state -> state.copy(backupKeyPath = result.getOrThrow()) }
                _event.emit(GetTapSignerBackupKeyEvent(result.getOrThrow()))
            } else {
                _event.emit(NfcError(result.exceptionOrNull()))
            }
        }
    }

    fun saveLocalFile(filePath: String) {
        viewModelScope.launch {
            val result = saveLocalFileUseCase(SaveLocalFileUseCase.Params(filePath = filePath))
            _event.emit(SignerInfoEvent.SaveLocalFile(result.isSuccess))
        }
    }

    fun topUpXpubTapSigner(isoDep: IsoDep, cvc: String, masterSignerId: String) {
        viewModelScope.launch {
            _event.emit(NfcLoading)
            val result = topUpXpubTapSignerUseCase(
                TopUpXpubTapSignerUseCase.Data(
                    isoDep,
                    cvc,
                    masterSignerId
                )
            )
            if (result.isSuccess) {
                _event.emit(TopUpXpubSuccess)
            } else {
                _event.emit(TopUpXpubFailed(result.exceptionOrNull()))
            }
        }
    }

    fun generateColdcardHealthMessages(ndef: Ndef?, derivationPath: String) {
        ndef ?: return
        viewModelScope.launch {
            _event.emit(NfcLoading)
            val result = generateColdCardHealthCheckMessageUseCase(
                GenerateColdCardHealthCheckMessageUseCase.Data(
                    derivationPath = derivationPath,
                    ndef = ndef
                )
            )
            if (result.isSuccess) {
                _event.emit(GenerateColdcardHealthMessagesSuccess)
            } else {
                _event.emit(NfcError(result.exceptionOrNull()))
            }
        }
    }

    fun healthCheckColdCard(signer: SingleSigner, records: List<NdefRecord>) {
        viewModelScope.launch {
            _event.emit(NfcLoading)
            val result =
                healthCheckColdCardUseCase(HealthCheckColdCardUseCase.Param(signer, records))
            if (result.isSuccess) {
                _event.emit(HealthCheckSuccessEvent)
            } else {
                _event.emit(NfcError(result.exceptionOrNull()))
            }
        }
    }

    fun updateExistingKey(existingKey: WalletsExistingKey, replace: Boolean) {
        viewModelScope.launch {
            _event.emit(NfcLoading)
            updateExistingKeyUseCase(
                UpdateExistingKeyUseCase.Params(
                    serverSigner = existingKey.signerServer,
                    existingKey.localSigner,
                    replace
                )
            )
                .onSuccess {
                    _event.emit(SignerInfoEvent.DeleteExistingSignerSuccess(existingKey.localSigner.name))
                }.onFailure {
                    _event.emit(SignerInfoEvent.Error(it))
                }
        }
    }

    fun onHealthCheck(walletId: String) {
        viewModelScope.launch {
            val groupId = assistedWalletManager.getGroupId(walletId)
            _event.emit(SignerInfoEvent.Loading(true))
            keyHealthCheckUseCase(
                KeyHealthCheckUseCase.Params(
                    groupId = groupId.orEmpty(),
                    walletId = walletId,
                    xfp = args.masterFingerprint,
                    draft = true
                )
            ).onSuccess {
                _event.emit(SignerInfoEvent.GetHealthCheckPayload(payload = it, walletId = walletId, groupId = groupId.orEmpty()))
            }.onFailure {
                _event.emit(SignerInfoEvent.Error(it))
            }
            _event.emit(SignerInfoEvent.Loading(false))
        }
    }

    fun isPrimaryKey(xfp: String): Boolean {
        val accountInfo = accountManager.getAccount()
        return accountInfo.loginType == SignInMode.PRIMARY_KEY.value && accountInfo.primaryKeyInfo?.xfp == xfp
    }

    fun getSignerName(): String {
        return getState().signerName
    }

    fun getAssistedWalletIds(): List<String> {
        return getState().assistedWalletIds
    }

    fun isInWallet(): Boolean {
        return checkAssistedSignerExistenceHelper.isInWallet(signer)
    }

    fun isInAssistedWallet(): Boolean {
        return checkAssistedSignerExistenceHelper.isInAssistedWallet(signer)
    }

    fun isInHotWallet(): Boolean {
        return checkAssistedSignerExistenceHelper.isInHotWallet(signer)
    }

    private val signer: SignerModel
        get() = SignerModel(
            id = args.id,
            name = args.name,
            derivationPath = args.derivationPath,
            fingerPrint = args.masterFingerprint,
            isMasterSigner = args.isMasterSigner,
            type = args.signerType
        )

    fun saveSeedPhraseViewTimestamp(masterFingerprint: String) {
        viewModelScope.launch {
            val timeStamp = SystemClock.elapsedRealtime()
            saveSeedPhraseViewTimestampUseCase(
                SaveSeedPhraseViewTimestampUseCase.Param(
                    masterFingerprint = masterFingerprint,
                    timestamp = timeStamp,
                )
            )
            _state.update { state ->
                state.copy(seedPhraseViewTimestamp = timeStamp)
            }
        }
    }

    fun removeSeedPhraseViewTimestamp(masterFingerprint: String) {
        viewModelScope.launch {
            saveSeedPhraseViewTimestampUseCase(SaveSeedPhraseViewTimestampUseCase.Param(masterFingerprint, -1))
            _state.update { state -> state.copy(seedPhraseViewTimestamp = null) }
        }
    }

    /**
     * Called when the user asks to view the seed phrase. Re-reads the signer first:
     * [MasterSigner.device].needPassPhraseSent tracks whether the passphrase still has to be
     * sent to the SDK, so the snapshot taken in [init] can be stale by the time the waiting
     * period is over. Both updates are applied together so the UI never sees the bumped
     * counter alongside a stale signer.
     */
    fun onViewSeedPhraseRequested() {
        viewModelScope.launch {
            val signer = getMasterSignerUseCase(args.id).getOrNull()
            _state.update {
                it.copy(
                    masterSigner = signer ?: it.masterSigner,
                    seedPhraseRequest = it.seedPhraseRequest + 1,
                )
            }
        }
    }

    fun checkPassphrase(
        masterSignerId: String,
        passphrase: String,
    ) {
        viewModelScope.launch {
            sendSignerPassphraseUseCase(
                SendSignerPassphraseUseCase.Param(
                    signerId = masterSignerId,
                    passphrase = passphrase
                )
            ).onSuccess {
                clearSignerPassphraseUseCase(masterSignerId)
                _state.update {
                    it.copy(
                        passphrase = passphrase
                    )
                }
            }.onFailure { exception ->
                _event.emit(SignerInfoEvent.Error(exception))
            }
        }
    }

    fun onPassphraseConsumed() {
        _state.update { it.copy(passphrase = null) }
    }

    /**
     * Clears the pending "view seed phrase" request. The request lives in the view model, so
     * without this a composition recreated later (coming back from Sign message, a rotation)
     * would replay the last tap and open the seed phrase - or the passphrase prompt - on its own.
     */
    fun onSeedPhraseRequestHandled() {
        _state.update { it.copy(seedPhraseRequest = 0) }
    }

    /**
     * True once the waiting period started at [SignerInfoState.seedPhraseViewTimestamp] is over.
     * The button's enabled state is only refreshed on a 30s tick, so the reveal itself re-checks
     * the clock instead of trusting "a waiting period exists" as permission to show the seed.
     */
    fun isSeedPhraseWaitElapsed(): Boolean {
        val state = getState()
        val timestamp = state.seedPhraseViewTimestamp ?: return false
        if (timestamp <= 0L) return false
        val elapsed = SystemClock.elapsedRealtime() - timestamp
        return elapsed >= state.activeDelayHours.hours.inWholeMilliseconds
    }

    companion object {
        private const val HEALTH_CHECK_MESSAGE = "Run health check"
        private const val KEY_TREZOR_DEEPLINK = "SignerInfoViewModel.trezorDeeplink"
        private const val KEY_HARDWARE_HEALTH_CHECK_TAG = "SignerInfoViewModel.hardwareHealthCheckTag"
        private const val KEY_SHOW_WALLETS = "SignerInfoViewModel.showWallets"
        private const val KEY_LAST_TREZOR_CALLBACK = "SignerInfoViewModel.lastTrezorCallback"
    }
}