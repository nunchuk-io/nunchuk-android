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

package com.nunchuk.android.wallet.personal.components

import com.nunchuk.android.core.util.UiText
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.domain.JoinFreeGroupWalletUseCase
import com.nunchuk.android.core.domain.ParseWalletDescriptorUseCase
import com.nunchuk.android.core.domain.membership.GetLocalMembershipPlansFlowUseCase
import com.nunchuk.android.core.domain.membership.SetLocalMembershipPlanFlowUseCase
import com.nunchuk.android.core.constants.NativeErrorCode
import com.nunchuk.android.core.util.getFileFromUri
import com.nunchuk.android.core.util.nativeErrorCode
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.readableMessage
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.Bip138Backup
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.MembershipStepInfo
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.wallet.WalletOption
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.usecase.CheckGroupWalletExistUseCase
import com.nunchuk.android.usecase.DeleteWalletUseCase
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetGlobalGroupWalletConfigUseCase
import com.nunchuk.android.usecase.ImportWalletUseCase
import com.nunchuk.android.usecase.RecoverBip138WalletUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetPendingGroupsSandboxUseCase
import com.nunchuk.android.usecase.membership.GetGroupAssistedWalletConfigUseCase
import com.nunchuk.android.usecase.membership.GetPersonalMembershipStepUseCase
import com.nunchuk.android.utils.onException
import com.nunchuk.android.wallet.personal.components.recover.Bip138RecoveryState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nunchuk.android.wallet.personal.R

class WalletIntermediaryViewModel @AssistedInject constructor(
    @Assisted private val isQuickWallet: Boolean,
    private val getCompoundSignersUseCase: GetCompoundSignersUseCase,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val getLocalMembershipPlansFlowUseCase: GetLocalMembershipPlansFlowUseCase,
    private val application: Application,
    private val getGroupAssistedWalletConfigUseCase: GetGroupAssistedWalletConfigUseCase,
    private val getPersonalMembershipStepUseCase: GetPersonalMembershipStepUseCase,
    private val setLocalMembershipPlanFlowUseCase: SetLocalMembershipPlanFlowUseCase,
    private val joinFreeGroupWalletUseCase: JoinFreeGroupWalletUseCase,
    private val getPendingGroupsSandboxUseCase: GetPendingGroupsSandboxUseCase,
    private val importWalletUseCase: ImportWalletUseCase,
    private val getGlobalGroupWalletConfigUseCase: GetGlobalGroupWalletConfigUseCase,
    private val deleteWalletUseCase: DeleteWalletUseCase,
    private val checkGroupWalletExistUseCase: CheckGroupWalletExistUseCase,
    private val parseWalletDescriptorUseCase: ParseWalletDescriptorUseCase,
    private val recoverBip138WalletUseCase: RecoverBip138WalletUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(WalletIntermediaryState())
    val state = _state.asStateFlow()
    private val _event = MutableSharedFlow<WalletIntermediaryEvent>()
    val event = _event.asSharedFlow()

    private var getWalletConfigJob: Job? = null

    private var bip138RecoveryJob: Job? = null

    /** Set while an encrypted descriptor is being opened or waits for the user to add a key. */
    private var pendingBackup: PendingBackup? = null

    init {
        viewModelScope.launch {
            getCompoundSignersUseCase.execute().collect { signers ->
                val signerSize = signers.first.size + signers.second.size
                val isHasSigner = signerSize > if (isQuickWallet && signers.first.any {
                        it.isVisible && it.name.startsWith("Inherited key")
                    }) 1 else 0
                _state.update { it.copy(isHasSigner = isHasSigner) }
                if (!isHasSigner) {
                    _event.emit(WalletIntermediaryEvent.NoSigner)
                }
            }
        }
        viewModelScope.launch {
            getLocalMembershipPlansFlowUseCase(Unit)
                .map { it.getOrElse { emptyList() } }
                .collect { plans ->
                    _state.update { it.copy(isMembership = plans.isNotEmpty()) }
                    if (plans.isNotEmpty()) {
                        getAssistedWalletConfig()
                    }
                }
        }
        viewModelScope.launch {
            getPersonalMembershipStepUseCase(Unit).map { result ->
                result.getOrElse { emptyList() }
            }.collect { steps ->
                _state.update {
                    it.copy(personalSteps = steps)
                }
            }
        }
        viewModelScope.launch {
            getPendingGroupsSandboxUseCase(Unit).onSuccess { groupSandbox ->
                _state.update {
                    it.copy(numOfFreeGroupWallet = groupSandbox.size)
                }
            }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(isQuickWallet: Boolean): WalletIntermediaryViewModel
    }

    fun getAssistedWalletConfig() {
        if (getWalletConfigJob?.isActive == true) return
        getWalletConfigJob = viewModelScope.launch {
            getGroupAssistedWalletConfigUseCase(Unit).onSuccess { configs ->
                _state.update {
                    it.copy(
                        walletsCount = configs.walletsCount,
                        personalOptions = configs.personalOptions,
                        groupOptions = configs.groupOptions
                    )
                }
            }
        }
    }

    fun extractFilePath(uri: Uri, isGroupWallet: Boolean = false) {
        viewModelScope.launch {
            _event.emit(WalletIntermediaryEvent.Loading(true))
            val result = withContext(ioDispatcher) {
                getFileFromUri(application.contentResolver, uri, application.cacheDir)
            }
            _event.emit(WalletIntermediaryEvent.Loading(false))
            _event.emit(
                WalletIntermediaryEvent.OnLoadFileSuccess(
                    uri = uri,
                    path = result?.absolutePath.orEmpty(),
                    isGroupWallet = isGroupWallet
                )
            )
        }
    }

    /**
     * Opens a wallet file picked in "Recover existing wallet". An encrypted descriptor (BIP-138) is
     * accepted from both the BSMS/descriptors option and its own option ([requireEncrypted]).
     */
    fun openRecoverFile(uri: Uri, requireEncrypted: Boolean) {
        viewModelScope.launch {
            _event.emit(WalletIntermediaryEvent.Loading(true))
            val (file, backup) = withContext(ioDispatcher) {
                val file = getFileFromUri(application.contentResolver, uri, application.cacheDir)
                file to file?.let { runCatching { Bip138Backup.read(it) }.getOrNull() }
            }
            _event.emit(WalletIntermediaryEvent.Loading(false))
            when {
                backup != null -> {
                    val name = withContext(ioDispatcher) { getWalletNameFromUri(uri) }
                    recoverBip138Wallet(PendingBackup(content = backup, walletName = name))
                }

                requireEncrypted -> _event.emit(
                    WalletIntermediaryEvent.ShowError(UiText.resource(R.string.nc_encrypted_descriptor_invalid))
                )

                else -> _event.emit(
                    WalletIntermediaryEvent.OnLoadFileSuccess(
                        uri = uri,
                        path = file?.absolutePath.orEmpty(),
                        isGroupWallet = false,
                    )
                )
            }
        }
    }

    private fun recoverBip138Wallet(backup: PendingBackup) {
        bip138RecoveryJob?.cancel()
        pendingBackup = backup
        _state.update { it.copy(bip138Recovery = Bip138RecoveryState.Opening()) }
        bip138RecoveryJob = viewModelScope.launch {
            val keys = getKeyIds()
            // Not cancellable, so a wallet saved while the user cancels is known and can be removed.
            val result = withContext(NonCancellable) {
                recoverBip138WalletUseCase(
                    RecoverBip138WalletUseCase.Param(
                        backup = backup.content,
                        name = backup.walletName,
                        isCancelled = { !this@launch.isActive },
                        onProgress = { checked, total ->
                            _state.update {
                                // A cancel may land between two keys; don't bring the dialog back.
                                if (it.bip138Recovery is Bip138RecoveryState.Opening) {
                                    it.copy(bip138Recovery = Bip138RecoveryState.Opening(checked, total))
                                } else {
                                    it
                                }
                            }
                        },
                    )
                )
            }
            if (!isActive) {
                // Import refuses a wallet that already exists, so this one was created just now.
                result.onSuccess { wallet ->
                    withContext(NonCancellable) {
                        deleteWalletUseCase(DeleteWalletUseCase.Params(wallet.id))
                    }
                }
                return@launch
            }
            result.onSuccess { wallet ->
                pendingBackup = null
                _state.update { it.copy(bip138Recovery = Bip138RecoveryState.Recovered(wallet.id)) }
            }.onFailure { error ->
                val code = error.nativeErrorCode()
                if (code == NativeErrorCode.DECRYPT_FAIL) {
                    pendingBackup = backup.copy(triedKeys = keys)
                    _state.update { it.copy(bip138Recovery = Bip138RecoveryState.NoMatchingKey) }
                } else {
                    // Not cancelBip138Recovery(): it cancels this coroutine, and the error with it.
                    clearBip138Recovery()
                    _event.emit(
                        WalletIntermediaryEvent.ShowError(
                            when (code) {
                                NativeErrorCode.INVALID_FORMAT ->
                                    UiText.resource(R.string.nc_encrypted_descriptor_invalid)

                                NativeErrorCode.WALLET_EXISTS ->
                                    UiText.resource(R.string.nc_wallet_already_exists)

                                else -> UiText.Dynamic(error.message.orUnknownError())
                            }
                        )
                    )
                }
            }
        }
    }

    /** True from "Add key" until the backup is opened or dropped. */
    val isAwaitingKeyForBip138Recovery: Boolean
        get() = pendingBackup?.triedKeys != null

    /** The user went to add a key: hide the dialog but keep the backup for [retryBip138Recovery]. */
    fun onAddKeyForBip138Recovery() = _state.update { it.copy(bip138Recovery = null) }

    /**
     * The user is back from add key: tries the pending backup again when there is a key that was not
     * tried yet, otherwise asks again.
     */
    fun retryBip138Recovery() {
        val backup = pendingBackup ?: return
        val triedKeys = backup.triedKeys ?: return
        if (state.value.bip138Recovery != null) return
        viewModelScope.launch {
            val hasNewKey = (getKeyIds() - triedKeys).isNotEmpty()
            // Checked again after reading the keys: another resume may have started the retry.
            if (pendingBackup !== backup || state.value.bip138Recovery != null) return@launch
            if (hasNewKey) {
                recoverBip138Wallet(backup)
            } else {
                _state.update { it.copy(bip138Recovery = Bip138RecoveryState.NoMatchingKey) }
            }
        }
    }

    fun cancelBip138Recovery() {
        clearBip138Recovery()
        bip138RecoveryJob?.cancel()
    }

    private fun clearBip138Recovery() {
        pendingBackup = null
        _state.update { it.copy(bip138Recovery = null) }
    }

    fun onBip138RecoveryHandled() = _state.update { it.copy(bip138Recovery = null) }

    private suspend fun getKeyIds(): Set<String> = runCatching {
        val (masters, remotes) = getCompoundSignersUseCase.execute().first()
        masters.map { it.id }.toSet() + remotes.map { "${it.masterFingerprint}/${it.derivationPath}" }
    }.getOrDefault(emptySet())

    /** The backup has no wallet name, so the file name stands in until the user names the wallet. */
    private fun getWalletNameFromUri(uri: Uri): String = runCatching {
        application.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull().orEmpty().substringBeforeLast('.').take(MAX_WALLET_NAME_LENGTH)
        .ifBlank { application.getString(R.string.nc_cd_wallet) }

    fun getGroupStage(): MembershipStage {
        if (state.value.personalSteps.isEmpty()) return MembershipStage.NONE
        return MembershipStage.CONFIG_RECOVER_KEY_AND_CREATE_WALLET_IN_PROGRESS
    }

    fun isPersonalWalletAvailable(): Boolean {
        val walletsCount = state.value.walletsCount
        return state.value.personalOptions.sumOf { walletsCount[it.slug] ?: 0 } > 0
    }

    fun isGroupWalletAvailable(): Boolean {
        val walletsCount = state.value.walletsCount
        return state.value.groupOptions.sumOf { walletsCount[it.slug] ?: 0 } > 0
    }

    fun getPersonalWalletCount(): Int {
        val walletsCount = state.value.walletsCount
        return state.value.personalOptions.sumOf { walletsCount[it.slug] ?: 0 }
    }

    fun getGroupWalletCount(): Int {
        val walletsCount = state.value.walletsCount
        return state.value.groupOptions.sumOf { walletsCount[it.slug] ?: 0 }
    }

    fun setLocalMembershipPlan(plan: MembershipPlan) {
        viewModelScope.launch {
            setLocalMembershipPlanFlowUseCase(plan)
        }
    }

    fun checkRemainingGroupWalletLimit(onAction: (Boolean) -> Unit) = viewModelScope.launch {
        getGlobalGroupWalletConfigUseCase(AddressType.NATIVE_SEGWIT).onSuccess {
            onAction(it.remain <= 0)
        }
    }

    fun handleInputWalletLink(link: String) {
        viewModelScope.launch {
            _event.emit(WalletIntermediaryEvent.Loading(true))
            joinFreeGroupWalletUseCase(link).onSuccess {
                _event.emit(WalletIntermediaryEvent.Loading(false))
                _event.emit(WalletIntermediaryEvent.JoinGroupWalletSuccess(it.id))
            }.onFailure {
                _event.emit(WalletIntermediaryEvent.Loading(false))
                _event.emit(WalletIntermediaryEvent.JoinGroupWalletFailed)
            }
        }
    }

    private fun importWallet(filePath: String, name: String, description: String) {
        viewModelScope.launch {
            importWalletUseCase.execute(filePath, name, description)
                .flowOn(Dispatchers.IO)
                .onException { _event.emit(WalletIntermediaryEvent.ShowError(it.readableMessage())) }
                .flowOn(Dispatchers.Main)
                .collect {
                    checkGroupWallet(wallet = it, filePath = filePath)
                }
        }
    }

    fun parseWalletDescriptor(uri: Uri, filePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            getFileFromUri(application.contentResolver, uri, application.cacheDir)?.let {
                val content = it.readText()
                parseWalletDescriptorUseCase(content).onSuccess {
                    importWallet(filePath, it.name.ifBlank { "Group Wallet" }, it.description)
                }.onFailure {
                    _event.emit(WalletIntermediaryEvent.ShowError(it.message.orUnknownError()))
                }
            }
        }
    }

    private fun checkGroupWallet(wallet: Wallet, filePath: String) {
        viewModelScope.launch {
            checkGroupWalletExistUseCase(wallet.id).onSuccess {
                if (it) {
                    _event.emit(WalletIntermediaryEvent.ImportWalletSuccessEvent(wallet, filePath))
                } else {
                    deleteWalletUseCase(DeleteWalletUseCase.Params(wallet.id))
                    _event.emit(WalletIntermediaryEvent.ShowError(UiText.resource(R.string.nc_wallet_group_wallet_not_found)))
                }
            }
        }
    }

    val hasSigner: Boolean
        get() = _state.value.isHasSigner

    private data class PendingBackup(
        val content: String,
        val walletName: String,
        /** The keys that could not open it; null until every key was tried. */
        val triedKeys: Set<String>? = null,
    )

    private companion object {
        const val MAX_WALLET_NAME_LENGTH = 20
    }
}

sealed class WalletIntermediaryEvent {
    data class Loading(val isLoading: Boolean) : WalletIntermediaryEvent()
    data class OnLoadFileSuccess(val uri: Uri, val path: String, val isGroupWallet: Boolean) :
        WalletIntermediaryEvent()

    data class ShowError(val msg: UiText) : WalletIntermediaryEvent() {
        constructor(msg: String) : this(UiText.Dynamic(msg))
    }
    data object NoSigner : WalletIntermediaryEvent()
    data class JoinGroupWalletSuccess(val groupId: String) : WalletIntermediaryEvent()
    data object JoinGroupWalletFailed : WalletIntermediaryEvent()
    data class ImportWalletSuccessEvent(val wallet: Wallet, val path: String) :
        WalletIntermediaryEvent()
}

data class WalletIntermediaryState(
    val isHasSigner: Boolean = false,
    val isMembership: Boolean = false,
    val walletsCount: Map<String, Int> = emptyMap(),
    val personalOptions: List<WalletOption> = emptyList(),
    val groupOptions: List<WalletOption> = emptyList(),
    val personalSteps: List<MembershipStepInfo> = emptyList(),
    val numOfFreeGroupWallet: Int = 0,
    val bip138Recovery: Bip138RecoveryState? = null,
)

