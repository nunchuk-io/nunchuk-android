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

package com.nunchuk.android.main.membership.authentication

import android.app.Application
import android.nfc.NdefRecord
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.auth.domain.SignInViaDigitalSignatureUseCase
import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.domain.GenerateColdCardHealthCheckMessageUseCase
import com.nunchuk.android.core.domain.HealthCheckColdCardUseCase
import com.nunchuk.android.core.domain.ParseWalletDescriptorUseCase
import com.nunchuk.android.core.domain.byzantine.ParsePendingHealthCheckPayloadUseCase
import com.nunchuk.android.core.domain.coldcard.ExportRawPsbtToMk4UseCase
import com.nunchuk.android.core.domain.membership.CheckSignMessageTapsignerSignInUseCase
import com.nunchuk.android.core.domain.membership.CheckSignMessageTapsignerUseCase
import com.nunchuk.android.core.domain.membership.CheckSignMessageUseCase
import com.nunchuk.android.core.domain.membership.GetSignatureFromColdCardPsbt
import com.nunchuk.android.core.domain.membership.TargetAction
import com.nunchuk.android.core.domain.satochip.SignSatochipPsbtUseCase
import com.nunchuk.android.core.domain.utils.GetTrezorSignTransactionDeeplinkUseCase
import com.nunchuk.android.core.domain.utils.ParseTrezorSignTransactionResponseUseCase
import com.nunchuk.android.core.nfc.NfcScanInfo
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.runSatochipAction
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.util.CardIdManager
import com.nunchuk.android.core.util.isAirgapTag
import com.nunchuk.android.core.util.isNoInternetException
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.parseTrezorCallback
import com.nunchuk.android.core.util.TrezorCallbackMethod
import com.nunchuk.android.main.R
import com.nunchuk.android.model.SignatureFlowType
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.VerificationType
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.byzantine.DummyTransactionType
import com.nunchuk.android.model.byzantine.DummyTransactionUpdate
import com.nunchuk.android.model.byzantine.SignInDummyTransactionUpdate
import com.nunchuk.android.share.InitNunchukUseCase
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.TransactionStatus
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.GetSignInDummyTransactionUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.byzantine.CancelFreeGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.DeleteGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.FinalizeDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.GetDummyTxRequestTokenUseCase
import com.nunchuk.android.usecase.byzantine.GetFreeGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.GetGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.SignFreeGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.byzantine.SyncGroupWalletUseCase
import com.nunchuk.android.usecase.byzantine.UpdateDummyTransactionSignInUseCase
import com.nunchuk.android.usecase.byzantine.UpdateGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.membership.GetDummyTransactionSignatureUseCase
import com.nunchuk.android.usecase.membership.GetDummyTxFromPsbt
import com.nunchuk.android.usecase.membership.GetSignInDummyTxFromPsbt
import com.nunchuk.android.usecase.membership.GetTxToSignMessage
import com.nunchuk.android.usecase.network.NetworkStatusFlowUseCase
import com.nunchuk.android.usecase.signer.ClearSignerPassphraseUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject


@HiltViewModel
class WalletAuthenticationViewModel @Inject constructor(
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val checkSignMessageUseCase: CheckSignMessageUseCase,
    private val checkSignMessageTapsignerUseCase: CheckSignMessageTapsignerUseCase,
    private val checkSignMessageTapsignerSignInUseCase: CheckSignMessageTapsignerSignInUseCase,
    private val parsePendingHealthCheckPayloadUseCase: ParsePendingHealthCheckPayloadUseCase,
    private val healthCheckColdCardUseCase: HealthCheckColdCardUseCase,
    private val generateColdCardHealthCheckMessageUseCase: GenerateColdCardHealthCheckMessageUseCase,
    private val cardIdManager: CardIdManager,
    private val getDummyTxFromPsbt: GetDummyTxFromPsbt,
    private val getSignInDummyTxFromPsbt: GetSignInDummyTxFromPsbt,
    private val getTxToSignMessage: GetTxToSignMessage,
    private val exportRawPsbtToMk4UseCase: ExportRawPsbtToMk4UseCase,
    private val getSignatureFromColdCardPsbt: GetSignatureFromColdCardPsbt,
    private val getDummyTransactionSignatureUseCase: GetDummyTransactionSignatureUseCase,
    private val getTrezorSignTransactionDeeplinkUseCase: GetTrezorSignTransactionDeeplinkUseCase,
    private val parseTrezorSignTransactionResponseUseCase: ParseTrezorSignTransactionResponseUseCase,
    private val parseWalletDescriptorUseCase: ParseWalletDescriptorUseCase,
    private val getGroupDummyTransactionUseCase: GetGroupDummyTransactionUseCase,
    private val getSignInDummyTransactionUseCase: GetSignInDummyTransactionUseCase,
    private val updateGroupDummyTransactionUseCase: UpdateGroupDummyTransactionUseCase,
    private val updateDummyTransactionSignInUseCase: UpdateDummyTransactionSignInUseCase,
    private val finalizeDummyTransactionUseCase: FinalizeDummyTransactionUseCase,
    private val savedStateHandle: SavedStateHandle,
    private val deleteGroupDummyTransactionUseCase: DeleteGroupDummyTransactionUseCase,
    private val getDummyTxRequestTokenUseCase: GetDummyTxRequestTokenUseCase,
    private val getFreeGroupDummyTransactionUseCase: GetFreeGroupDummyTransactionUseCase,
    private val signFreeGroupDummyTransactionUseCase: SignFreeGroupDummyTransactionUseCase,
    private val cancelFreeGroupDummyTransactionUseCase: CancelFreeGroupDummyTransactionUseCase,
    private val networkStatusFlowUseCase: NetworkStatusFlowUseCase,
    private val application: Application,
    private val syncGroupWalletUseCase: SyncGroupWalletUseCase,
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val sendSignerPassphraseUseCase: SendSignerPassphraseUseCase,
    private val clearSignerPassphraseUseCase: ClearSignerPassphraseUseCase,
    private val signInViaDigitalSignatureUseCase: SignInViaDigitalSignatureUseCase,
    private val initNunchukUseCase: InitNunchukUseCase,
    private val accountManager: AccountManager,
    private val signSatochipPsbtUseCase: SignSatochipPsbtUseCase,
) : ViewModel() {

    private val args = WalletAuthenticationActivityArgs.fromSavedStateHandle(savedStateHandle)
    private val isSignInSignatureFlow: Boolean = args.signatureFlowType == SignatureFlowType.SIGN_IN
    private val isFreeGroupWalletFlow: Boolean =
        args.signatureFlowType == SignatureFlowType.FREE_GROUP_WALLET

    private val _event = MutableSharedFlow<WalletAuthenticationEvent>()
    val event = _event.asSharedFlow()

    /**
     * In-app hardware key + dummy tx PSBT the user tapped "Sign" for on the check-sign-message
     * screen; non-null shows that key type's sheet. Kept here, not on the fragment (which has no
     * ViewModel of its own), so the sheet and its sign survive a configuration change.
     */
    private val _checkSignMessageHardwareSignRequest =
        MutableStateFlow<WalletAuthenticationEvent.RequestSignHardwareKey?>(null)
    val checkSignMessageHardwareSignRequest = _checkSignMessageHardwareSignRequest.asStateFlow()

    fun setCheckSignMessageHardwareSignRequest(request: WalletAuthenticationEvent.RequestSignHardwareKey?) =
        _checkSignMessageHardwareSignRequest.update { request }

    private val _state =
        MutableStateFlow(WalletAuthenticationState(pendingSignature = args.requiredSignatures))
    val state = _state.asStateFlow()

    private val dataToSign = MutableStateFlow("")
    private var currentWallet: Wallet? = null
    private var walletLocalId: String = ""
    private var walletDescriptor: String = ""
    private var lastHandledTrezorCallback: String = ""

    init {
        savedStateHandle.get<SingleSigner>(EXTRA_CURRENT_INTERACT_SIGNER)?.let { signer ->
            _state.update { it.copy(interactSingleSigner = signer) }
        }
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.Loading(true))
            when {
                isSignInSignatureFlow -> loadSignInDummyTransaction()
                isFreeGroupWalletFlow -> loadFreeGroupDummyTransaction()
                else -> loadAssistedDummyTransaction()
            }
            _event.emit(WalletAuthenticationEvent.Loading(false))
        }
        observeNetworkForPendingSignatures()
    }

    private suspend fun loadSignInDummyTransaction() {
        if (args.dummyTransactionId.isNullOrEmpty()) return
        getSignInDummyTransactionUseCase(
            GetSignInDummyTransactionUseCase.Param(args.userData)
        ).onSuccess { signInDummyTransaction ->
            dataToSign.value = signInDummyTransaction.psbt
            loadWallet(
                walletLocalId = signInDummyTransaction.walletLocalId,
                descriptor = signInDummyTransaction.walletDescriptor,
            )
            val signerModels =
                signInDummyTransaction.signerServers.map { it.toModel(0) }
                    .distinctBy { it.fingerPrint }
            _state.update {
                it.copy(
                    pendingSignature = signInDummyTransaction.pendingSignature,
                    walletSigner = signerModels,
                    singleSigners = signerModels.map { it.toSingleSigner() },
                    signatures = signInDummyTransaction.signatures.associate { it.xfp to it.signature },
                )
            }
            loadPsbtForSignIn(signInDummyTransaction.psbt)
        }.onFailure {
            _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
        }
    }

    private suspend fun loadFreeGroupDummyTransaction() {
        if (args.dummyTransactionId.isNullOrEmpty()) return
        getFreeGroupDummyTransactionUseCase(
            GetFreeGroupDummyTransactionUseCase.Param(
                walletId = args.walletId,
                dummyTransactionId = args.dummyTransactionId
            )
        ).onSuccess { dummyTransaction ->
            dataToSign.value = dummyTransaction.psbt
            _state.update {
                it.copy(
                    pendingSignature = dummyTransaction.pendingSignature,
                    dummyTransactionType = dummyTransaction.dummyTransactionType,
                    isDraft = dummyTransaction.isDraft
                )
            }
            loadPsbt()
        }.onFailure {
            _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
        }
    }

    private suspend fun loadAssistedDummyTransaction() {
        if (!args.dummyTransactionId.isNullOrEmpty()) {
            getGroupDummyTransactionUseCase(
                GetGroupDummyTransactionUseCase.Param(
                    groupId = args.groupId.orEmpty(),
                    walletId = args.walletId,
                    transactionId = args.dummyTransactionId
                )
            ).onSuccess { dummyTransaction ->
                dataToSign.value = dummyTransaction.psbt
                _state.update {
                    it.copy(
                        pendingSignature = dummyTransaction.pendingSignature,
                        dummyTransactionType = dummyTransaction.dummyTransactionType,
                        isDraft = dummyTransaction.isDraft
                    )
                }
                if (dummyTransaction.dummyTransactionType == DummyTransactionType.HEALTH_CHECK_PENDING
                    || dummyTransaction.dummyTransactionType == DummyTransactionType.HEALTH_CHECK_REQUEST
                ) {
                    parsePendingHealthCheckPayloadUseCase(dummyTransaction)
                        .onSuccess { payload ->
                            _state.update {
                                it.copy(enabledSigners = setOf(payload.keyXfp.orEmpty()))
                            }
                        }
                }
                loadPsbt()
            }.onFailure {
                _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
            }
        } else if (args.type == VerificationType.SIGN_DUMMY_TX) {
            getTxToSignMessage(GetTxToSignMessage.Param(args.walletId, args.userData))
                .onSuccess { psbt ->
                    dataToSign.value = psbt
                    loadPsbt()
                }.onFailure {
                    _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
                }
        }
    }

    private fun observeNetworkForPendingSignatures() {
        if (args.dummyTransactionId.isNullOrEmpty() || isSignInSignatureFlow) return
        viewModelScope.launch {
            networkStatusFlowUseCase(Unit).map { it.getOrThrow() }.collect { isConnected ->
                if (isConnected) {
                    uploadSignaturesFromLocalIfNeeded()
                }
            }
        }
    }

    fun uploadSignaturesFromLocalIfNeeded(isShowMessage: Boolean = false) {
        if (args.dummyTransactionId.isNullOrEmpty()) return
        viewModelScope.launch {
            getDummyTxRequestTokenUseCase(
                GetDummyTxRequestTokenUseCase.Param(
                    walletId = args.walletId,
                    transactionId = args.dummyTransactionId
                )
            ).onSuccess { tokens ->
                val signatures = _state.value.signatures.toMutableMap()
                tokens.filter { it.value }.forEach {
                    val (xfp, token) = it.key.split(".")
                    signatures[xfp] = token
                }
                tokens.filter { it.value.not() }.forEach {
                    val (xfp, token) = it.key.split(".")
                    retrySyncSignature(xfp, token, signatures, isShowMessage)
                }
                if (isShowMessage) {
                    _event.emit(WalletAuthenticationEvent.ForceSyncSuccess(signatures.size == tokens.size))
                }
                _state.update { it.copy(signatures = signatures) }
            }
        }
    }

    private suspend fun retrySyncSignature(
        xfp: String,
        token: String,
        signatures: MutableMap<String, String>,
        isShowMessage: Boolean,
    ) {
        val uploadResult = if (isFreeGroupWalletFlow) {
            uploadSignatureFreeGroup(xfp, token, signatures)
        } else {
            uploadSignature(xfp, token, signatures)
        }
        uploadResult.onSuccess {
            signatures[xfp] = token
        }.onFailure { e ->
            if (isShowMessage) {
                if (!isFreeGroupWalletFlow && e.isNoInternetException) {
                    _event.emit(WalletAuthenticationEvent.NoInternetConnectionForceSync)
                } else {
                    _event.emit(WalletAuthenticationEvent.ShowError(e.message.orUnknownError()))
                }
            }
        }
    }

    private suspend fun loadPsbt() {
        val result = getDummyTxFromPsbt(
            GetDummyTxFromPsbt.Param(
                walletId = args.walletId,
                psbt = dataToSign.value
            )
        )
        if (result.isSuccess) {
            // hard code isReceive false I have no idea why first time it become true from libnunchuk
            _state.update {
                it.copy(transaction = result.getOrThrow().copy(isReceive = false))
            }
            getWalletDetails()
        } else {
            _event.emit(WalletAuthenticationEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    private suspend fun loadPsbtForSignIn(psbt: String) {
        val result = getSignInDummyTxFromPsbt(
            GetSignInDummyTxFromPsbt.Param(psbt = psbt)
        )
        if (result.isSuccess) {
            _state.update {
                it.copy(
                    transaction = result.getOrThrow()
                        .copy(isReceive = false, status = TransactionStatus.PENDING_SIGNATURES)
                )
            }
        } else {
            _event.emit(WalletAuthenticationEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    private suspend fun loadWallet(walletLocalId: String, descriptor: String) {
        this.walletLocalId = walletLocalId
        this.walletDescriptor = descriptor
        currentWallet = resolveWallet()
    }

    /**
     * Resolves the wallet the desktop-style signers need: Trezor to build its signing deeplink,
     * Ledger and BitBox to register the wallet policy on the device.
     *
     * In the sign-in via digital signature flow the wallet is not guaranteed to exist in the
     * local database yet (and the server does not return a wallet id/descriptor before sign-in is
     * complete), so loading it by local id can fail. We fall back to parsing the wallet directly
     * from a BSMS descriptor: first whatever the server returned, then the BSMS the user pasted on
     * the Enter XPUB screen. Both describe the multisig config those devices need.
     */
    private suspend fun resolveWallet(): Wallet? {
        currentWallet?.let { return it }
        val candidateIds = listOf(walletLocalId, args.walletId).filter { it.isNotBlank() }.distinct()
        candidateIds.forEach { id ->
            getWalletDetail2UseCase(id)
                .onFailure { Timber.tag(TAG).e(it, "Load wallet by id failed: $id") }
                .getOrNull()?.let { return it }
        }
        val descriptors = listOf(walletDescriptor, args.userData).filter { it.isNotBlank() }.distinct()
        descriptors.forEach { descriptor ->
            parseWalletDescriptorUseCase(descriptor)
                .onFailure { Timber.tag(TAG).e(it, "Parse wallet descriptor failed") }
                .getOrNull()?.let { return it }
        }
        Timber.tag(TAG).e(
            "No wallet for desktop key signing (localId=$walletLocalId, walletId=${args.walletId}, hasServerDescriptor=${walletDescriptor.isNotBlank()}, hasUserData=${args.userData.isNotBlank()})"
        )
        return null
    }

    fun onSignerSelect(signerModel: SignerModel) = viewModelScope.launch {
        _state.update { it.copy(interactSingleSigner = null) }
        val singleSigner =
            _state.value.singleSigners.firstOrNull { it.masterFingerprint == signerModel.fingerPrint && it.derivationPath == signerModel.derivationPath }
                ?: return@launch
        savedStateHandle[EXTRA_CURRENT_INTERACT_SIGNER] = singleSigner
        _state.update { it.copy(interactSingleSigner = singleSigner) }
        when {
            signerModel.type == SignerType.NFC -> _event.emit(WalletAuthenticationEvent.ScanTapSigner)
            isTrezorSigner(signerModel) -> requestSignTransactionByTrezor(signerModel)
            isLedgerSigner(signerModel) ->
                requestSignTransactionInApp(signerModel, SignerTag.LEDGER)

            isBitBoxSigner(signerModel) ->
                requestSignTransactionInApp(signerModel, SignerTag.BITBOX)

            // An air-gapped device added from the desktop app is HARDWARE + its tag (e.g. JADE);
            // it signs over QR/file like AIRGAP + the same tag. Ahead of COLDCARD, which old
            // inheritance-key uploads added next to a HARDWARE key's own tag.
            signerModel.type == SignerType.HARDWARE && signerModel.tags.any { it.isAirgapTag } ->
                _event.emit(WalletAuthenticationEvent.ShowAirgapOption)

            signerModel.type == SignerType.COLDCARD_NFC
                    || (signerModel.type == SignerType.HARDWARE
                    && signerModel.tags.contains(SignerTag.COLDCARD)) -> {
                _event.emit(WalletAuthenticationEvent.ScanColdCard)
            }

            signerModel.type == SignerType.SOFTWARE -> checkSoftwarePassPhrase(singleSigner)

            signerModel.type == SignerType.HARDWARE -> _event.emit(WalletAuthenticationEvent.CanNotSignHardwareKey)
            signerModel.type == SignerType.AIRGAP -> _event.emit(WalletAuthenticationEvent.ShowAirgapOption)
            signerModel.type == SignerType.SATOCHIP_NFC -> requestSignSatochip()

            signerModel.type == SignerType.PORTAL_NFC -> _event.emit(
                WalletAuthenticationEvent.RequestSignPortal(
                    fingerprint = signerModel.fingerPrint,
                    psbt = dataToSign.value
                )
            )

            else -> {}
        }
    }

    fun handleTrezorCallback(callbackUri: String?): Boolean {
        val callback = parseTrezorCallback(callbackUri) ?: return false
        if (callback.method != TrezorCallbackMethod.SIGN_TRANSACTION) return false
        if (lastHandledTrezorCallback == callback.rawUri) return true
        if (callback.response.isBlank()) return true

        val signer = getInteractSingleSigner() ?: return true
        if (!isTrezorSigner(signer)) return true

        lastHandledTrezorCallback = callback.rawUri

        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.Loading(true))
            val wallet = resolveWallet()
            if (wallet == null) {
                _event.emit(WalletAuthenticationEvent.CanNotSignDummyTx)
                _event.emit(WalletAuthenticationEvent.Loading(false))
                return@launch
            }
            parseTrezorSignTransactionResponseUseCase(
                ParseTrezorSignTransactionResponseUseCase.Param(
                    wallet = wallet,
                    psbt = dataToSign.value,
                    xfp = callback.xfp.ifBlank { signer.masterFingerprint },
                    response = callback.response
                )
            ).onSuccess { signedPsbt ->
                handleSignatureResult(
                    result = getDummyTransactionSignatureUseCase(
                        GetDummyTransactionSignatureUseCase.Param(
                            signer,
                            signedPsbt
                        )
                    ),
                    singleSigner = signer
                )
            }.onFailure {
                _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
            }
            _event.emit(WalletAuthenticationEvent.Loading(false))
        }

        return true
    }

    private suspend fun requestSignTransactionByTrezor(signerModel: SignerModel) {
        val wallet = resolveWallet()?.also { currentWallet = it }
            ?: run {
                _event.emit(WalletAuthenticationEvent.ShowError(messageRes = R.string.nc_membership_cannot_load_wallet_trezor))
                return
            }

        if (dataToSign.value.isBlank()) {
            _event.emit(WalletAuthenticationEvent.ShowError(messageRes = R.string.nc_membership_can_not_sign_transaction))
            return
        }

        getTrezorSignTransactionDeeplinkUseCase(
            GetTrezorSignTransactionDeeplinkUseCase.Param(
                wallet = wallet,
                psbt = dataToSign.value,
                xfp = signerModel.fingerPrint
            )
        ).onSuccess { deeplink ->
            _event.emit(WalletAuthenticationEvent.ShowOpenTrezorSuiteConfirmation(deeplink))
        }.onFailure {
            _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
        }
    }

    /**
     * Unlike Trezor (a deeplink out to Trezor Suite), Ledger and BitBox sign in-app over BLE/USB:
     * the screen shows that key type's sheet, which hands the signed PSBT back to
     * [handleHardwareSignedPsbt]. Both take the same PSBT and produce the same signed PSBT, so
     * [tag] only decides which sheet the host puts up.
     */
    private suspend fun requestSignTransactionInApp(signerModel: SignerModel, tag: SignerTag) {
        // Signing registers the wallet policy on the device. The sheet normally loads that wallet
        // by the flow's local wallet id; signing in via digital signature has no local wallet (and
        // no id), so there it is resolved from the BSMS and handed to the sheet directly. The other
        // wallet-less flows (change email, key recovery, invite members) describe no wallet at all,
        // so they keep going through the desktop app.
        val bsmsWallet = if (args.walletId.isBlank()) {
            val wallet = if (isSignInSignatureFlow) resolveWallet()?.also { currentWallet = it } else null
            wallet ?: run {
                _event.emit(WalletAuthenticationEvent.CanNotSignHardwareKey)
                return
            }
        } else {
            null
        }
        if (dataToSign.value.isBlank()) {
            _event.emit(WalletAuthenticationEvent.CanNotSignDummyTx)
            return
        }
        _event.emit(
            WalletAuthenticationEvent.RequestSignHardwareKey(
                tag = tag,
                fingerprint = signerModel.fingerPrint,
                psbt = dataToSign.value,
                wallet = bsmsWallet,
            )
        )
    }

    /** Both in-app hardware sheets hand back a signed PSBT; the signature is extracted from it. */
    fun handleHardwareSignedPsbt(signedPsbt: String) {
        viewModelScope.launch {
            val signer = getInteractSingleSigner() ?: return@launch
            handleSignatureResult(
                result = getDummyTransactionSignatureUseCase(
                    GetDummyTransactionSignatureUseCase.Param(signer, signedPsbt)
                ),
                singleSigner = signer
            )
        }
    }

    /**
     * Satochip signs the dummy transaction PSBT on the card against the wallet's policy: the
     * loaded wallet, or at sign-in the one parsed from the BSMS (as Trezor does). The other
     * wallet-less flows describe no wallet, so like Ledger they go through the desktop app.
     * Checked before the PIN is asked, so the user never scans for nothing.
     */
    private suspend fun requestSignSatochip() {
        if (resolveSatochipWallet() == null) {
            _event.emit(WalletAuthenticationEvent.CanNotSignHardwareKey)
            return
        }
        if (dataToSign.value.isBlank()) {
            _event.emit(WalletAuthenticationEvent.CanNotSignDummyTx)
            return
        }
        _event.emit(WalletAuthenticationEvent.ScanSatochip)
    }

    private suspend fun resolveSatochipWallet(): Wallet? =
        if (args.walletId.isBlank() && !isSignInSignatureFlow) null
        else resolveWallet()?.also { currentWallet = it }

    /**
     * The Satochip scan found a card; the PIN is in [controller]. The card signs the dummy PSBT
     * (refusing a card that does not hold the selected key), the signature is extracted from the
     * signed PSBT and uploaded like any other signer's.
     */
    fun handleSignSatochip(isoDep: IsoDep, controller: SatochipNfcController) {
        viewModelScope.launch {
            val signer = getInteractSingleSigner()
            val wallet = resolveSatochipWallet()
            val psbt = dataToSign.value
            if (signer == null || wallet == null || psbt.isBlank()) {
                controller.cancelPin()
                _event.emit(WalletAuthenticationEvent.CanNotSignDummyTx)
                return@launch
            }
            val result = controller.runSatochipAction { pin ->
                signSatochipPsbtUseCase(
                    SignSatochipPsbtUseCase.Data(
                        isoDep = isoDep,
                        pin = pin,
                        wallet = wallet,
                        psbt = psbt,
                        expectedXfp = signer.masterFingerprint,
                        onProgress = controller::onProgress,
                    )
                )
            }
            when (result) {
                is SatochipActionResult.Success -> handleSignatureResult(
                    result = getDummyTransactionSignatureUseCase(
                        GetDummyTransactionSignatureUseCase.Param(signer, result.value)
                    ),
                    singleSigner = signer
                )

                is SatochipActionResult.Failed -> _event.emit(
                    WalletAuthenticationEvent.ShowError(
                        message = result.error.message.orUnknownError(),
                        messageRes = result.messageRes,
                    )
                )

                SatochipActionResult.Handled -> Unit
            }
        }
    }

    private fun isTrezorSigner(signerModel: SignerModel): Boolean {
        return signerModel.type == SignerType.HARDWARE && signerModel.tags.contains(SignerTag.TREZOR)
    }

    private fun isLedgerSigner(signerModel: SignerModel): Boolean {
        return signerModel.type == SignerType.HARDWARE && signerModel.tags.contains(SignerTag.LEDGER)
    }

    private fun isBitBoxSigner(signerModel: SignerModel): Boolean {
        return signerModel.type == SignerType.HARDWARE && signerModel.tags.contains(SignerTag.BITBOX)
    }

    private fun isTrezorSigner(singleSigner: SingleSigner): Boolean {
        return singleSigner.type == SignerType.HARDWARE && singleSigner.tags.contains(SignerTag.TREZOR)
    }

    fun handleExportTransactionToMk4(ndef: Ndef) {
        viewModelScope.launch {
            val transaction = _state.value.transaction ?: return@launch
            _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = true, isColdCard = true))
            val result =
                exportRawPsbtToMk4UseCase(ExportRawPsbtToMk4UseCase.Data(transaction.psbt, ndef))
            _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = false, isColdCard = true))
            if (result.isSuccess) {
                _event.emit(WalletAuthenticationEvent.ExportTransactionToColdcardSuccess)
            } else {
                _event.emit(WalletAuthenticationEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun generateColdcardHealthMessages(ndef: Ndef?, derivationPath: String) {
        ndef ?: return
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = true, isColdCard = true))
            val result = generateColdCardHealthCheckMessageUseCase(
                GenerateColdCardHealthCheckMessageUseCase.Data(
                    derivationPath = derivationPath,
                    ndef = ndef
                )
            )
            _event.emit(WalletAuthenticationEvent.NfcLoading(false))
            if (result.isSuccess) {
                _event.emit(WalletAuthenticationEvent.GenerateColdcardHealthMessagesSuccess)
            } else {
                _event.emit(WalletAuthenticationEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun healthCheckColdCard(signer: SingleSigner, records: List<NdefRecord>) {
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = true, isColdCard = true))
            val result =
                healthCheckColdCardUseCase(HealthCheckColdCardUseCase.Param(signer, records))
            _event.emit(WalletAuthenticationEvent.NfcLoading(false))
            handleSignatureResult(result = result.map { it.signature }, singleSigner = signer)
        }
    }

    fun generateSignatureFromColdCardPsbt(signer: SingleSigner, records: List<NdefRecord>) {
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = true, isColdCard = true))
            val result =
                getSignatureFromColdCardPsbt(GetSignatureFromColdCardPsbt.Data(signer, records))
            _event.emit(WalletAuthenticationEvent.NfcLoading(false))
            handleSignatureResult(result = result, singleSigner = signer)
        }
    }

    fun handleTapSignerSignCheckMessage(
        singleSigner: SingleSigner,
        ncfScanInfo: NfcScanInfo?,
        cvc: String,
    ) = viewModelScope.launch {
        _event.emit(WalletAuthenticationEvent.NfcLoading(isLoading = true, isColdCard = false))
        val result = if (isSignInSignatureFlow) {
            checkSignMessageTapsignerSignInUseCase(
                CheckSignMessageTapsignerSignInUseCase.Param(
                    isoDep = IsoDep.get(ncfScanInfo?.tag),
                    cvc = cvc,
                    messageToSign = dataToSign.value,
                    signer = singleSigner
                )
            )
        } else {
            checkSignMessageTapsignerUseCase(
                CheckSignMessageTapsignerUseCase.Param(
                    signer = singleSigner,
                    isoDep = IsoDep.get(ncfScanInfo?.tag),
                    cvc = cvc,
                    messageToSign = dataToSign.value
                )
            )
        }
        _event.emit(WalletAuthenticationEvent.Loading(false))
        handleSignatureResult(result, singleSigner)
    }

    /**
     * "Import signature" from the more menu signs without picking a key first, so remember whoever
     * the imported PSBT turned out to be signed by: the health check success message names it.
     */
    private fun rememberInteractSignerIfNeeded(singleSigner: SingleSigner) {
        if (_state.value.interactSingleSigner != null) return
        savedStateHandle[EXTRA_CURRENT_INTERACT_SIGNER] = singleSigner
        _state.update { it.copy(interactSingleSigner = singleSigner) }
    }

    fun handleImportAirgapTransaction(transaction: Transaction) {
        viewModelScope.launch {
            val signatures = _state.value.signatures
            if (isSignInSignatureFlow) {
                val validSignatures = _state.value.walletSigner.filter {
                    transaction.signers[it.id] == true
                            && signatures.contains(it.id).not()
                }
                if (validSignatures.isEmpty()) {
                    getInteractSingleSigner()?.let {
                        _event.emit(WalletAuthenticationEvent.SignFailed(it))
                    }
                    return@launch
                }
                validSignatures.forEach {
                    handleSignatureResult(
                        getDummyTransactionSignatureUseCase(
                            GetDummyTransactionSignatureUseCase.Param(
                                it.toSingleSigner(),
                                transaction.psbt
                            )
                        ),
                        it.toSingleSigner()
                    )
                }
            } else {
                val validSignatures = _state.value.singleSigners.filter {
                    transaction.signers[it.masterFingerprint] == true
                            && signatures.contains(it.masterFingerprint).not()
                }
                if (validSignatures.isEmpty()) {
                    _event.emit(WalletAuthenticationEvent.NoSignatureDetected)
                    return@launch
                }
                validSignatures.forEach {
                    rememberInteractSignerIfNeeded(it)
                    handleSignatureResult(
                        getDummyTransactionSignatureUseCase(
                            GetDummyTransactionSignatureUseCase.Param(
                                it,
                                transaction.psbt
                            )
                        ),
                        it
                    )
                }
            }
        }
    }

    fun handleSignPortalKey(psbt: String) {
        viewModelScope.launch {
            val signer = getInteractSingleSigner() ?: return@launch
            val result = getDummyTransactionSignatureUseCase(
                GetDummyTransactionSignatureUseCase.Param(
                    signer,
                    psbt
                )
            )
            if (result.isSuccess) {
                val signature = result.getOrThrow()
                if (signature.isEmpty()) {
                    _event.emit(WalletAuthenticationEvent.ShowError(messageRes = R.string.nc_membership_wallet_not_registered_portal))
                } else {
                    handleSignatureResult(result, signer)
                }
            }
            handleSignatureResult(
                getDummyTransactionSignatureUseCase(
                    GetDummyTransactionSignatureUseCase.Param(
                        signer,
                        psbt
                    )
                ),
                signer
            )
        }
    }

    private fun checkSoftwarePassPhrase(singleSigner: SingleSigner) {
        viewModelScope.launch {
            if (singleSigner.hasMasterSigner) {
                getMasterSignerUseCase(singleSigner.masterSignerId).onSuccess {
                    if (it.device.needPassPhraseSent) {
                        _event.emit(WalletAuthenticationEvent.PromptPassphrase)
                    } else {
                        handleSignSoftware(singleSigner)
                    }
                }
            }
        }
    }

    private suspend fun handleSignSoftware(
        singleSigner: SingleSigner,
        isRequiredPassphrase: Boolean = false
    ) {
        val result = checkSignMessageUseCase(
            CheckSignMessageUseCase.Param(
                signer = singleSigner,
                messageToSign = dataToSign.value,
            )
        )
        if (isRequiredPassphrase) {
            clearSignerPassphraseUseCase(singleSigner.masterSignerId)
        }
        handleSignatureResult(result, singleSigner)
    }

    private suspend fun handleSignatureResult(
        result: Result<String>,
        singleSigner: SingleSigner,
    ) {
        if (result.isSuccess) {
            val signatures = _state.value.signatures.toMutableMap()
            val signature = result.getOrThrow()
            if (signature.isEmpty()) {
                _event.emit(WalletAuthenticationEvent.CanNotSignDummyTx)
                return
            }
            signatures[singleSigner.masterFingerprint] = signature
            when {
                isSignInSignatureFlow -> {
                    uploadSignatureForSignIn(singleSigner.masterFingerprint, signature, signatures)
                }

                !args.dummyTransactionId.isNullOrEmpty() -> {
                    uploadAndHandleSignatureResult(
                        singleSigner.masterFingerprint,
                        signature,
                        signatures
                    )
                }

                else -> {
                    if (signatures.size == args.requiredSignatures) {
                        _event.emit(WalletAuthenticationEvent.SignDummyTxSuccess(signatures))
                    } else {
                        _state.update { it.copy(signatures = signatures) }
                    }
                }
            }
        } else {
            _event.emit(
                WalletAuthenticationEvent.SignFailed(
                    singleSigner,
                    result.exceptionOrNull()
                )
            )
            _event.emit(WalletAuthenticationEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    private suspend fun uploadAndHandleSignatureResult(
        masterFingerprint: String,
        signature: String,
        signatures: MutableMap<String, String>,
    ) {
        val uploadResult = if (isFreeGroupWalletFlow) {
            uploadSignatureFreeGroup(masterFingerprint, signature, signatures)
        } else {
            uploadSignature(masterFingerprint, signature, signatures)
        }
        uploadResult.onSuccess {
            val status = _state.value.transactionStatus
            if (status != TransactionStatus.CONFIRMED) {
                _event.emit(WalletAuthenticationEvent.UploadSignatureSuccess(status))
            }
        }.onFailure {
            if (!isFreeGroupWalletFlow && it.isNoInternetException) {
                _event.emit(WalletAuthenticationEvent.NoInternetConnectionToSign)
            } else {
                _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
            }
        }
    }

    private suspend fun uploadSignature(
        masterFingerprint: String,
        signature: String,
        signatures: MutableMap<String, String>,
    ): Result<DummyTransactionUpdate> {
        return updateGroupDummyTransactionUseCase(
            UpdateGroupDummyTransactionUseCase.Param(
                signatures = mapOf(masterFingerprint to signature),
                walletId = args.walletId,
                groupId = args.groupId.orEmpty(),
                transactionId = args.dummyTransactionId.orEmpty()
            )
        ).onSuccess { updateInfo ->
            _state.update {
                it.copy(
                    signatures = signatures,
                    pendingSignature = updateInfo.pendingSignatures,
                    transactionStatus = updateInfo.status
                )
            }
            if (updateInfo.status == TransactionStatus.CONFIRMED) {
                if (args.action == TargetAction.CLAIM_KEY.name) {
                    runCatching {
                        syncGroupWalletUseCase(args.groupId.orEmpty())
                    }
                }
                _event.emit(WalletAuthenticationEvent.SignDummyTxSuccess())
            }
        }
    }

    private suspend fun uploadSignatureFreeGroup(
        masterFingerprint: String,
        signature: String,
        signatures: MutableMap<String, String>,
    ): Result<DummyTransactionUpdate> {
        return signFreeGroupDummyTransactionUseCase(
            SignFreeGroupDummyTransactionUseCase.Param(
                walletId = args.walletId,
                dummyTransactionId = args.dummyTransactionId.orEmpty(),
                signatures = mapOf(masterFingerprint to signature)
            )
        ).onSuccess { updateInfo ->
            _state.update {
                it.copy(
                    signatures = signatures,
                    pendingSignature = updateInfo.pendingSignatures,
                    transactionStatus = updateInfo.status
                )
            }
            if (updateInfo.status == TransactionStatus.CONFIRMED) {
                _event.emit(WalletAuthenticationEvent.SignDummyTxSuccess())
            }
        }
    }

    private suspend fun uploadSignatureForSignIn(
        masterFingerprint: String,
        signature: String,
        signatures: MutableMap<String, String>,
    ): Boolean {
        return updateDummyTransactionSignInUseCase(
            UpdateDummyTransactionSignInUseCase.Param(
                signatures = mapOf(masterFingerprint to signature),
                transactionId = args.dummyTransactionId.orEmpty()
            )
        ).onFailure {
            _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
        }.onSuccess { updateInfo ->
            _state.update {
                it.copy(
                    signatures = signatures,
                    pendingSignature = updateInfo.pendingSignatures,
                    transactionStatus = updateInfo.status
                )
            }
            if (signatures.size == args.requiredSignatures) {
                signIn(updateInfo)
            }
        }.isSuccess
    }

    private fun signIn(dummyTransactionUpdate: SignInDummyTransactionUpdate) {
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.Loading(true))
            val result = signInViaDigitalSignatureUseCase(
                SignInViaDigitalSignatureUseCase.Param(
                    staySignedIn = true,
                    tokenId = dummyTransactionUpdate.tokenId,
                    deviceId = dummyTransactionUpdate.deviceId
                )
            )
            val resultInit = kotlin.runCatching {
                initNunchuk()
            }
            _event.emit(WalletAuthenticationEvent.Loading(false))
            if (result.isSuccess && resultInit.isSuccess) {
                _event.emit(
                    WalletAuthenticationEvent.SignInSuccess(
                        token = dummyTransactionUpdate.tokenId,
                        deviceId = dummyTransactionUpdate.deviceId
                    )
                )
            } else {
                _event.emit(
                    WalletAuthenticationEvent.ShowError(
                        result.exceptionOrNull()?.message
                            ?: resultInit.exceptionOrNull()?.message.orUnknownError()
                    )
                )
            }
        }
    }

    private suspend fun initNunchuk() {
        val account = accountManager.getAccount()
        initNunchukUseCase(InitNunchukUseCase.Param(accountId = account.email)).getOrThrow()
    }

    fun getInteractSingleSigner() = _state.value.interactSingleSigner

    fun getDataToSign() = dataToSign.value

    fun getWalletId() = args.walletId

    private fun getWalletDetails() {
        if (isSignInSignatureFlow) {
            return
        }
        viewModelScope.launch {
            _event.emit(WalletAuthenticationEvent.Loading(true))
            getWalletDetail2UseCase(args.walletId).onSuccess { wallet ->
                currentWallet = wallet
                val signerModels =
                    wallet.signers.filter {
                        isValidSigner(it.type, args.type)
                    }.map {
                        if (it.type == SignerType.NFC) it.toModel()
                            .copy(cardId = cardIdManager.getCardId(it.masterSignerId)) else it.toModel()
                    }
                _state.update {
                    it.copy(
                        walletSigner = signerModels,
                        singleSigners = wallet.signers,
                    )
                }
            }.onFailure {
                _event.emit(WalletAuthenticationEvent.ProcessFailure(it.message.orUnknownError()))
            }
        }
    }

    fun getDummyTransactionExtra(): Bundle = bundleOf(
        GlobalResultKey.EXTRA_DUMMY_TX_TYPE to _state.value.dummyTransactionType,
        GlobalResultKey.EXTRA_HEALTH_CHECK_XFP to _state.value.enabledSigners.firstOrNull()
    )

    fun finalizeDummyTransaction(isGoBack: Boolean) {
        val isDraft = state.value.isDraft
        viewModelScope.launch {
            if (isDraft.not() || isFreeGroupWalletFlow) {
                _event.emit(WalletAuthenticationEvent.FinalizeDummyTxSuccess(isGoBack))
                return@launch
            }
            _event.emit(WalletAuthenticationEvent.Loading(true))
            finalizeDummyTransactionUseCase(
                FinalizeDummyTransactionUseCase.Params(
                    groupId = args.groupId.orEmpty(),
                    walletId = args.walletId,
                    dummyTransactionId = args.dummyTransactionId.orEmpty()
                )
            ).onSuccess {
                _event.emit(WalletAuthenticationEvent.Loading(false))
                _event.emit(WalletAuthenticationEvent.FinalizeDummyTxSuccess(isGoBack))
            }.onFailure {
                _event.emit(WalletAuthenticationEvent.Loading(false))
                _event.emit(WalletAuthenticationEvent.ShowError(it.message.orUnknownError()))
            }
        }
    }

    fun deleteDummyTransaction() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                val isDraft = state.value.isDraft
                if (!args.dummyTransactionId.isNullOrEmpty() && isDraft) {
                    if (isFreeGroupWalletFlow) {
                        cancelFreeGroupDummyTransactionUseCase(
                            CancelFreeGroupDummyTransactionUseCase.Param(
                                walletId = args.walletId,
                                dummyTransactionId = args.dummyTransactionId.orEmpty()
                            )
                        )
                    } else {
                        deleteGroupDummyTransactionUseCase(
                            DeleteGroupDummyTransactionUseCase.Param(
                                groupId = args.groupId.orEmpty(),
                                walletId = args.walletId,
                                transactionId = args.dummyTransactionId
                            )
                        )
                    }
                }
            }
        }
    }

    private fun isValidSigner(type: SignerType, authenticationType: String): Boolean {
        if (authenticationType == VerificationType.SIGN_DUMMY_TX && type == SignerType.AIRGAP) return true
        return type == SignerType.SOFTWARE
                || type == SignerType.HARDWARE
                || type == SignerType.NFC
                || type == SignerType.COLDCARD_NFC
                || type == SignerType.FOREIGN_SOFTWARE
                || type == SignerType.PORTAL_NFC
                || type == SignerType.SATOCHIP_NFC
    }

    fun getDummyTransactionType() = _state.value.dummyTransactionType
    fun handlePassphrase(passphrase: String) {
        val currentSigner = getInteractSingleSigner() ?: return
        viewModelScope.launch {
            sendSignerPassphraseUseCase(
                SendSignerPassphraseUseCase.Param(
                    signerId = currentSigner.masterSignerId,
                    passphrase = passphrase
                )
            ).onSuccess {
                handleSignSoftware(currentSigner, true)
            }.onFailure { exception ->
                _event.emit(WalletAuthenticationEvent.ShowError(exception.message.orUnknownError()))
            }
        }
    }

    val signedSuccessMessage: String
        get() = if (state.value.transactionStatus != TransactionStatus.CONFIRMED) {
            application.getString(R.string.nc_transaction_updated)
        } else when (state.value.dummyTransactionType) {
            DummyTransactionType.REQUEST_INHERITANCE_PLANNING -> application.getString(R.string.nc_inheritance_planning_request_approved)
            DummyTransactionType.UPDATE_SERVER_KEY -> application.getString(R.string.nc_policy_updated)
            DummyTransactionType.HEALTH_CHECK_PENDING,
            DummyTransactionType.HEALTH_CHECK_REQUEST,
                -> application.getString(
                R.string.nc_txt_run_health_check_success_event,
                getInteractSingleSigner()?.name.orEmpty()
            )

            DummyTransactionType.CREATE_RECURRING_PAYMENT -> application.getString(R.string.nc_the_recurring_payment_has_been_approved)
            DummyTransactionType.CANCEL_RECURRING_PAYMENT -> application.getString(R.string.nc_pending_cancellation_has_been_cancelled)
            DummyTransactionType.UPDATE_SECURITY_QUESTIONS -> application.getString(R.string.nc_security_questions_updated)
            else -> ""
        }

    companion object {
        private const val TAG = "WalletAuthenticationViewModel"
        private const val EXTRA_CURRENT_INTERACT_SIGNER = "EXTRA_CURRENT_INTERACT_SIGNER"
    }
}
