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

package com.nunchuk.android.wallet.components.config

import android.content.Context
import androidx.annotation.Keep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.domain.GetAssistedWalletsFlowUseCase
import com.nunchuk.android.core.domain.GetTapSignerStatusByIdUseCase
import com.nunchuk.android.core.domain.membership.CalculateRequiredSignaturesDeleteAssistedWalletUseCase
import com.nunchuk.android.core.domain.membership.DeleteAssistedWalletUseCase
import com.nunchuk.android.core.domain.utils.ParseSignerStringUseCase
import com.nunchuk.android.core.domain.wallet.GetWalletDescriptorUseCase
import com.nunchuk.android.core.guestmode.SignInMode
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.miniscript.MiniscriptUtil
import com.nunchuk.android.core.miniscript.ScriptNodeType
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.util.isPending
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.wallet.InvoiceInfo
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.messages.usecase.message.LeaveRoomUseCase
import com.nunchuk.android.model.Bip138Backup
import com.nunchuk.android.model.RoomWallet
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.byzantine.toRole
import com.nunchuk.android.model.joinKeys
import com.nunchuk.android.model.wallet.WalletStatus
import com.nunchuk.android.share.GetContactsUseCase
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.ExportFormat
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletTemplate
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.CreateShareFileUseCase
import com.nunchuk.android.usecase.DeleteWalletUseCase
import com.nunchuk.android.usecase.ExportTransactionsHistoryUseCase
import com.nunchuk.android.usecase.ExportBip138WalletUseCase
import com.nunchuk.android.usecase.ExportWalletUseCase
import com.nunchuk.android.usecase.GetLiquidAssetIdsUseCase
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.GetTransactionHistoryUseCase
import com.nunchuk.android.usecase.GetWalletUseCase
import com.nunchuk.android.usecase.SaveLocalFileUseCase
import com.nunchuk.android.usecase.UpdateWalletUseCase
import com.nunchuk.android.usecase.byzantine.GetGroupUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetDeprecatedGroupWalletsUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetFreeGroupWalletsUseCase
import com.nunchuk.android.usecase.membership.ExportCoinControlBIP329UseCase
import com.nunchuk.android.usecase.membership.ExportTxCoinControlUseCase
import com.nunchuk.android.usecase.membership.ForceRefreshWalletUseCase
import com.nunchuk.android.usecase.membership.ImportCoinControlBIP329UseCase
import com.nunchuk.android.usecase.membership.ImportTxCoinControlUseCase
import com.nunchuk.android.utils.ByzantineGroupUtils
import com.nunchuk.android.utils.ExportInvoices
import com.nunchuk.android.utils.onException
import com.nunchuk.android.utils.retrieveInfo
import com.nunchuk.android.wallet.components.config.WalletConfigEvent.UpdateNameErrorEvent
import com.nunchuk.android.wallet.components.config.WalletConfigEvent.UpdateNameSuccessEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
internal class WalletConfigViewModel @Inject constructor(
    private val getWalletUseCase: GetWalletUseCase,
    private val updateWalletUseCase: UpdateWalletUseCase,
    private val deleteWalletUseCase: DeleteWalletUseCase,
    private val leaveRoomUseCase: LeaveRoomUseCase,
    private val accountManager: AccountManager,
    private val assistedWalletManager: AssistedWalletManager,
    private val getTapSignerStatusByIdUseCase: GetTapSignerStatusByIdUseCase,
    private val forceRefreshWalletUseCase: ForceRefreshWalletUseCase,
    private val calculateRequiredSignaturesDeleteAssistedWalletUseCase: CalculateRequiredSignaturesDeleteAssistedWalletUseCase,
    private val deleteAssistedWalletUseCase: DeleteAssistedWalletUseCase,
    private val getTransactionHistoryUseCase: GetTransactionHistoryUseCase,
    private val createShareFileUseCase: CreateShareFileUseCase,
    private val exportWalletUseCase: ExportWalletUseCase,
    private val importTxCoinControlUseCase: ImportTxCoinControlUseCase,
    private val exportTxCoinControlUseCase: ExportTxCoinControlUseCase,
    private val importCoinControlBIP329UseCase: ImportCoinControlBIP329UseCase,
    private val exportCoinControlBIP329UseCase: ExportCoinControlBIP329UseCase,
    private val getGroupUseCase: GetGroupUseCase,
    private val byzantineGroupUtils: ByzantineGroupUtils,
    getContactsUseCase: GetContactsUseCase,
    private val savedStateHandle: SavedStateHandle,
    private val getAssistedWalletsFlowUseCase: GetAssistedWalletsFlowUseCase,
    private val getFreeGroupWalletsUseCase: GetFreeGroupWalletsUseCase,
    private val saveLocalFileUseCase: SaveLocalFileUseCase,
    private val getDeprecatedGroupWalletsUseCase: GetDeprecatedGroupWalletsUseCase,
    private val exportTransactionsHistoryUseCase: ExportTransactionsHistoryUseCase,
    private val getScriptNodeFromMiniscriptTemplateUseCase: GetScriptNodeFromMiniscriptTemplateUseCase,
    private val parseSignerStringUseCase: ParseSignerStringUseCase,
    private val getWalletDescriptorUseCase: GetWalletDescriptorUseCase,
    private val exportBip138WalletUseCase: ExportBip138WalletUseCase,
    private val singleSignerMapper: SingleSignerMapper,
    private val getLiquidAssetIdsUseCase: GetLiquidAssetIdsUseCase,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(WalletConfigState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<WalletConfigEvent>()
    val event = _event.asSharedFlow()

    private val walletId: String
        get() = savedStateHandle.get<String>("EXTRA_WALLET_ID").orEmpty()

    private val contacts = getContactsUseCase.execute()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _progressFlow = MutableStateFlow(0 to 0)
    val progressFlow: StateFlow<Pair<Int, Int>> get() = _progressFlow

    private var exportInvoicesJob: Job? = null

    private val exportInvoices = ExportInvoices(context)

    private val accountInfo by lazy { accountManager.getAccount() }

    private var filePathInteracting = ""

    private fun getState() = _state.value

    init {
        getWalletDetails()
        getUserRole()
        getWalletAlias()

        viewModelScope.launch {
            exportInvoices.progressFlow.collect { progress ->
                _progressFlow.emit(progress)
            }
        }
        viewModelScope.launch {
            getFreeGroupWalletsUseCase(Unit).onSuccess { wallets ->
                _state.update {
                    it.copy(isGroupSandboxWallet = wallets.any { wallet -> wallet.id == walletId })
                }
            }
        }
        viewModelScope.launch {
            getDeprecatedGroupWalletsUseCase(Unit).onSuccess { deprecatedWallets ->
                _state.update { it.copy(isDeprecatedGroupWallet = deprecatedWallets.any { it == walletId }) }
            }
        }
    }

    private fun getWalletAlias() {
        viewModelScope.launch {
            getAssistedWalletsFlowUseCase(Unit).mapNotNull { wallets ->
                wallets.getOrElse { emptyList() }.find { it.localId == walletId }
            }.collect { wallet ->
                _state.update { it.copy(alias = wallet.alias) }
                getWalletDetails()
            }
        }
    }

    private var getWalletDetailJob: Job? = null
    private fun getWalletDetails() {
        if (getWalletDetailJob?.isActive == true) return
        getWalletDetailJob = viewModelScope.launch {
            getWalletUseCase.execute(walletId)
                .onEach {
                    if (it.roomWallet != null) {
                        loadContact()
                    }
                }
                .map {
                    WalletConfigState(
                        walletExtended = it,
                        signers = mapSigners(it.wallet.signers, it.roomWallet),
                        isAssistedWallet = assistedWalletManager.isActiveAssistedWallet(walletId),
                        isInactiveAssistedWallet = assistedWalletManager.isInactiveAssistedWallet(
                            walletId
                        ),
                        assistedWallet = assistedWalletManager.getBriefWallet(walletId)
                    )
                }
                .flowOn(Dispatchers.IO)
                .onException { _event.emit(UpdateNameErrorEvent(it.message.orUnknownError())) }
                .flowOn(Dispatchers.Main)
                .collect { state ->
                    getTransactionHistory()
                    _state.update {
                        it.copy(
                            walletExtended = state.walletExtended,
                            signers = state.signers,
                            isAssistedWallet = state.isAssistedWallet,
                            isInactiveAssistedWallet = state.isInactiveAssistedWallet,
                            assistedWallet = state.assistedWallet
                        )
                    }
                    getMiniscriptInfo()
                    loadLiquidAssetIdsIfNeeded()
                }
        }
    }

    private suspend fun getMiniscriptInfo() {
        val wallet = getState().walletExtended.wallet
        if (wallet.miniscript.isNotEmpty()) {
            getScriptNodeFromMiniscriptTemplateUseCase(wallet.miniscript).onSuccess { result ->
                _state.update { it.copy(scriptNode = result.scriptNode) }
                val signerMap = parseSignersFromScriptNode(result.scriptNode)
                _state.update { it.copy(signerMap = signerMap) }
                if (wallet.addressType == AddressType.TAPROOT && wallet.walletTemplate != WalletTemplate.DISABLE_KEY_PATH) {
                    if (wallet.totalRequireSigns > 1) {
                        val scriptNodeMuSig =
                            MiniscriptUtil.buildMusigNode(wallet.totalRequireSigns)
                        // Create muSigSignerMap by mapping the first n signers to the scriptNodeMuSig keys
                        val muSigSignerMap = scriptNodeMuSig.keys.mapIndexed { index, key ->
                            key to wallet.signers.getOrNull(index)
                                ?.toModel()
                        }.toMap()

                        _state.update {
                            it.copy(
                                scriptNodeMuSig = scriptNodeMuSig,
                                muSigSignerMap = muSigSignerMap,
                            )
                        }
                    }
                }
            }.onFailure {
                _event.emit(WalletConfigEvent.WalletDetailsError(it.message.orUnknownError()))
            }
        } else {
            _state.update { it.copy(scriptNode = null) }
        }
    }

    private suspend fun parseSignersFromScriptNode(node: ScriptNode): Map<String, SignerModel?> {
        val signerMap = mutableMapOf<String, SignerModel?>()
        node.keys.forEach { key ->
            val signer = parseSignerStringUseCase(key).getOrNull()
            signer?.let {
                signerMap[key] = singleSignerMapper(signer)
            }
        }
        node.subs.forEach { subNode ->
            signerMap.putAll(parseSignersFromScriptNode(subNode))
        }
        return signerMap
    }

    private fun getUserRole() {
        viewModelScope.launch {
            val groupId = getGroupId() ?: return@launch
            getGroupUseCase(GetGroupUseCase.Params(groupId = groupId))
                .map { it.getOrElse { null } }
                .distinctUntilChanged()
                .collect { group ->
                    val role = byzantineGroupUtils.getCurrentUserRole(group)
                    _state.update { it.copy(role = role, group = group) }
                }
        }
    }

    private fun loadContact() {
        viewModelScope.launch {
            contacts.collect {
                mapSigners(
                    getState().walletExtended.wallet.signers,
                    getState().walletExtended.roomWallet
                )
            }
        }
    }

    fun calculateRequiredSignaturesForDelete(token: String) = viewModelScope.launch {
        _event.emit(WalletConfigEvent.Loading(true))
        val resultCalculate = calculateRequiredSignaturesDeleteAssistedWalletUseCase(
            CalculateRequiredSignaturesDeleteAssistedWalletUseCase.Param(
                walletId = walletId,
                groupId = assistedWalletManager.getGroupId(walletId)
            )
        )
        _event.emit(WalletConfigEvent.Loading(false))
        if (resultCalculate.isSuccess) {
            _state.update { it.copy(verifyToken = token) }
            _event.emit(
                WalletConfigEvent.CalculateRequiredSignaturesSuccess(
                    walletId = walletId,
                    requiredSignatures = resultCalculate.getOrThrow().requiredSignatures,
                    type = resultCalculate.getOrThrow().type
                )
            )
        } else {
            _event.emit(WalletConfigEvent.WalletDetailsError(resultCalculate.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    fun handleEditCompleteEvent(walletName: String) {
        val newWallet = getState().walletExtended.wallet.copy(name = walletName)
        updateWallet(newWallet, UpdateAction.NAME)
    }

    fun updateGapLimit(gapLimit: Int) {
        val newWallet = getState().walletExtended.wallet.copy(gapLimit = gapLimit)
        updateWallet(newWallet, UpdateAction.GAP_LIMIT)
    }

    fun archiveWallet() {
        val oldWallet = getState().walletExtended.wallet
        val newWallet = oldWallet.copy(
            archived = !oldWallet.archived,
        )
        updateWallet(newWallet, UpdateAction.ARCHIVE)
    }

    private fun updateWallet(newWallet: Wallet, updateAction: UpdateAction) =
        viewModelScope.launch {
            updateWalletUseCase(
                UpdateWalletUseCase.Params(
                    wallet = newWallet,
                    isAssistedWallet = assistedWalletManager.isActiveAssistedWallet(walletId),
                    groupId = assistedWalletManager.getGroupId(walletId)
                )
            ).onSuccess {
                when (updateAction) {
                    UpdateAction.NAME -> {
                        _state.update { it.copy(walletExtended = it.walletExtended.copy(wallet = newWallet)) }
                        _event.emit(UpdateNameSuccessEvent)
                    }

                    UpdateAction.GAP_LIMIT -> {
                        _event.emit(WalletConfigEvent.UpdateGapLimitSuccessEvent)
                    }

                    UpdateAction.ARCHIVE -> {
                        _event.emit(WalletConfigEvent.ArchiveWalletSuccessEvent(newWallet.archived))
                    }
                }
                _state.update {
                    it.copy(walletExtended = it.walletExtended.copy(wallet = newWallet))
                }
            }.onFailure {
                _event.emit(UpdateNameErrorEvent(it.message.orUnknownError()))
            }
        }

    private fun getTransactionHistory() {
        viewModelScope.launch {
            _event.emit(WalletConfigEvent.Loading(true))
            getTransactionHistoryUseCase.execute(walletId).flowOn(Dispatchers.IO)
                .collect { transactions ->
                    _event.emit(WalletConfigEvent.Loading(false))
                    val isPendingTransactionExisting =
                        transactions.any { it.status.isPending() }
                    _state.update {
                        it.copy(
                            isShowDeleteAssistedWallet = isPendingTransactionExisting.not(),
                            transactions = transactions
                        )
                    }
                }
        }
    }

    private suspend fun showError(t: Throwable) {
        _event.emit(WalletConfigEvent.WalletDetailsError(t.message.orUnknownError()))
    }

    private suspend fun leaveRoom(onDone: suspend () -> Unit) {
        val roomId = getState().walletExtended.roomWallet?.roomId
        if (roomId == null) {
            onDone()
            return
        }
        leaveRoomUseCase.execute(roomId)
            .flowOn(Dispatchers.IO)
            .onException { e -> showError(e) }
            .collect {
                onDone()
            }
    }

    fun handleDeleteWallet() {
        viewModelScope.launch {
            leaveRoom {
                deleteWalletUseCase(DeleteWalletUseCase.Params(walletId)).onSuccess {
                    if (isAssistedWallet()) {
                        _event.emit(WalletConfigEvent.DeleteAssistedWalletSuccess)
                    } else {
                        _event.emit(WalletConfigEvent.DeleteWalletSuccess)
                    }
                }.onFailure { e -> showError(e) }
            }
        }
    }

    fun isSharedWallet() = getState().walletExtended.isShared

    private suspend fun mapSigners(
        singleSigners: List<SingleSigner>,
        roomWallet: RoomWallet? = null,
    ): List<SignerModel> {
        val account = accountManager.getAccount()
        val signers =
            singleSigners.map { it.toModel(isPrimaryKey = isPrimaryKey(it.masterSignerId)) }
                .map { signer ->
                    if (signer.type == SignerType.NFC) signer.copy(
                        cardId = getTapSignerStatusByIdUseCase(
                            signer.id
                        ).getOrNull()?.ident.orEmpty()
                    )
                    else signer
                }

        return roomWallet?.joinKeys()?.map { key ->
            key.retrieveInfo(
                key.chatId == account.chatId, signers, contacts.value
            )
        } ?: signers
    }

    fun forceRefreshWallet() = viewModelScope.launch {
        _event.emit(WalletConfigEvent.Loading(true))
        val result = forceRefreshWalletUseCase(walletId)
        delay(3000L)
        _event.emit(WalletConfigEvent.Loading(false))
        if (result.isSuccess) {
            _event.emit(WalletConfigEvent.ForceRefreshWalletSuccess)
        } else {
            _event.emit(WalletConfigEvent.Error(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    fun handleExportBSMS() {
        viewModelScope.launch {
            createShareFileUseCase("${walletId}.bsms").onSuccess { filePath ->
                exportWalletToFile(walletId, filePath, ExportFormat.BSMS)
            }.onFailure { showError(it) }
        }
    }

    private fun exportWalletToFile(walletId: String, filePath: String, format: ExportFormat) {
        viewModelScope.launch {
            exportWalletUseCase(ExportWalletUseCase.Param(walletId, filePath, format)).onSuccess {
                filePathInteracting = filePath
                _event.emit(
                    WalletConfigEvent.UploadWalletConfigEvent(
                        filePath
                    )
                )
            }.onFailure { showError(it) }
        }
    }

    fun saveToLocal() {
        if (filePathInteracting.isEmpty()) return
        viewModelScope.launch {
            val result =
                saveLocalFileUseCase(SaveLocalFileUseCase.Params(filePath = filePathInteracting))
            filePathInteracting = ""
            _event.emit(WalletConfigEvent.SaveLocalFile(result.isSuccess))
        }
    }

    fun deleteAssistedWallet(
        signatures: HashMap<String, String>,
        securityQuestionToken: String,
    ) = viewModelScope.launch {
        val state = getState()
        if (state.verifyToken == null) return@launch
        _event.emit(WalletConfigEvent.Loading(true))
        val result = deleteAssistedWalletUseCase(
            DeleteAssistedWalletUseCase.Param(
                signatures = signatures,
                verifyToken = state.verifyToken,
                securityQuestionToken = securityQuestionToken,
                walletId = walletId,
                groupId = assistedWalletManager.getGroupId(walletId)
            )
        )
        _event.emit(WalletConfigEvent.Loading(false))
        if (result.isSuccess) {
            handleDeleteWallet()
        } else {
            _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    fun importCoinControlNunchuk(filePath: String) = viewModelScope.launch {
        _event.emit(WalletConfigEvent.Loading(true))
        val result = importTxCoinControlUseCase(
            ImportTxCoinControlUseCase.Param(
                walletId = walletId,
                data = filePath,
                force = true
            )
        )
        _event.emit(WalletConfigEvent.Loading(false))
        if (result.isSuccess) {
            _event.emit(WalletConfigEvent.ImportTxCoinControlSuccess)
        } else {
            _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    fun exportCoinControlNunchuk() = viewModelScope.launch {
        createShareFileUseCase("${walletName()}_labels.json").onSuccess { filePath ->
            val result = exportTxCoinControlUseCase(
                ExportTxCoinControlUseCase.Param(
                    walletId = walletId,
                    filePath = filePath
                )
            )
            if (result.isSuccess) {
                _event.emit(WalletConfigEvent.ExportTxCoinControlSuccess(filePath))
            } else {
                _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }.onFailure { showError(it) }
    }

    fun importCoinControlBIP329(filePath: String) = viewModelScope.launch {
        _event.emit(WalletConfigEvent.Loading(true))
        val result = importCoinControlBIP329UseCase(
            ImportCoinControlBIP329UseCase.Param(
                walletId = walletId,
                data = filePath
            )
        )
        _event.emit(WalletConfigEvent.Loading(false))
        if (result.isSuccess) {
            _event.emit(WalletConfigEvent.ImportTxCoinControlSuccess)
        } else {
            _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
        }
    }

    fun exportCoinControlBIP329() = viewModelScope.launch {
        createShareFileUseCase("${walletName()}_BIP329labels.json").onSuccess { filePath ->
            val result = exportCoinControlBIP329UseCase(
                ExportCoinControlBIP329UseCase.Param(
                    walletId = walletId,
                    filePath = filePath
                )
            )
            if (result.isSuccess) {
                _event.emit(WalletConfigEvent.ExportTxCoinControlSuccess(filePath))
            } else {
                _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }.onFailure { showError(it) }
    }

    fun exportDescriptor() = viewModelScope.launch {
        createShareFileUseCase("${walletName()}_descriptor.txt").onSuccess { filePath ->
            val result = getWalletDescriptorUseCase(
                GetWalletDescriptorUseCase.Param(
                    walletId = walletId,
                    filePath = filePath
                )
            )
            if (result.isSuccess) {
                filePathInteracting = filePath
                _event.emit(WalletConfigEvent.ExportDescriptorSuccess(filePath))
            } else {
                _event.emit(WalletConfigEvent.WalletDetailsError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }.onFailure { showError(it) }
    }

    fun setExportEncryptedDescriptor(isOpen: Boolean) =
        _state.update { it.copy(isExportEncryptedDescriptor = isOpen) }

    fun exportEncryptedDescriptor() = viewModelScope.launch {
        setExportEncryptedDescriptor(false)
        // The wallet name becomes a file name, so it must not contain path separators.
        val fileName = walletName().replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { walletId }
        createShareFileUseCase("$fileName.${Bip138Backup.FILE_EXTENSION}").onSuccess { filePath ->
            exportBip138WalletUseCase(ExportBip138WalletUseCase.Param(walletId, filePath))
                .onSuccess {
                    filePathInteracting = it
                    _event.emit(WalletConfigEvent.ExportEncryptedDescriptorSuccess(it))
                }
                .onFailure { showError(it) }
        }.onFailure { showError(it) }
    }

    fun exportInvoice(invoiceInfos: List<InvoiceInfo>, fileName: String) {
        exportInvoicesJob?.cancel()
        exportInvoicesJob = viewModelScope.launch(Dispatchers.IO) {
            _progressFlow.emit(0 to invoiceInfos.size)
            createShareFileUseCase("$fileName.pdf").onSuccess { filePath ->
                exportInvoices.generatePDF(invoiceInfos, filePath, exportInvoicesJob!!)
                filePathInteracting = filePath
                withContext(Dispatchers.Main) {
                    _event.emit(WalletConfigEvent.ExportInvoiceSuccess(filePath))
                }
            }.onFailure {
                _event.emit(WalletConfigEvent.WalletDetailsError(it.message.orUnknownError()))
            }
        }
    }

    fun exportInvoiceAsCSV(fileName: String) {
        exportInvoicesJob?.cancel()
        exportInvoicesJob = viewModelScope.launch {
            _progressFlow.emit(0 to 100)

            val exportDeferred = async(Dispatchers.IO) {
                createShareFileUseCase("$fileName.csv").mapCatching { filePath ->
                    exportTransactionsHistoryUseCase(
                        ExportTransactionsHistoryUseCase.Param(
                            walletId = walletId,
                            filePath = filePath,
                            format = ExportFormat.CSV
                        )
                    )
                    filePathInteracting = filePath
                    filePath
                }
            }

            launch {
                var progress = 0
                while (exportDeferred.isActive && progress < 99) {
                    _progressFlow.emit(progress to 100)
                    delay(100)
                    progress += 5
                }
            }
            val result = exportDeferred.await()
            _progressFlow.emit(100 to 100)

            result.onSuccess { filePath ->
                _event.emit(WalletConfigEvent.ExportInvoiceSuccess(filePath))
            }.onFailure {
                _event.emit(WalletConfigEvent.WalletDetailsError(it.message.orUnknownError()))
            }
        }
    }

    private fun isPrimaryKey(id: String) =
        accountInfo.loginType == SignInMode.PRIMARY_KEY.value && accountInfo.primaryKeyInfo?.xfp == id

    fun isAssistedWallet() = assistedWalletManager.isActiveAssistedWallet(walletId)

    fun isOnChainWallet(): Boolean {
        return isMiniscriptWallet() && isAssistedWallet()
    }

    fun isLiquidWallet(): Boolean =
        state.value.walletExtended.wallet.walletType == WalletType.LIQUID

    fun getUsdtAssetId(): String = state.value.usdtAssetId

    private fun loadLiquidAssetIdsIfNeeded() {
        if (!isLiquidWallet()) return
        if (getState().usdtAssetId.isNotEmpty()) return
        viewModelScope.launch {
            getLiquidAssetIdsUseCase(Unit).onSuccess { ids ->
                _state.update { it.copy(usdtAssetId = ids.usdtAssetId) }
            }
        }
    }

    fun isMiniscriptWallet(): Boolean {
        return state.value.walletExtended.wallet.miniscript.isNotEmpty()
    }

    /**
     * Whether the wallet holds a key of [tag] — what decides if registering the wallet on that
     * device is offered in the export options. A wallet with no such key has nothing to register.
     */
    private fun hasKeyTagged(tag: SignerTag): Boolean =
        state.value.walletExtended.wallet.signers.any { it.tags.contains(tag) }

    fun isLedgerWallet(): Boolean = hasKeyTagged(SignerTag.LEDGER)

    fun isBitBoxWallet(): Boolean = hasKeyTagged(SignerTag.BITBOX)

    /**
     * Portal is identified by its signer type rather than a tag — it has none. Same rule as the
     * tagged devices above: a wallet with no Portal key has nothing to register on one.
     */
    fun isPortalWallet(): Boolean =
        state.value.walletExtended.wallet.signers.any { it.type == SignerType.PORTAL_NFC }

    fun setRegisterWalletOnLedger(isOpen: Boolean) =
        _state.update { it.copy(isRegisterWalletOnLedger = isOpen) }

    fun setRegisterWalletOnBitBox(isOpen: Boolean) =
        _state.update { it.copy(isRegisterWalletOnBitBox = isOpen) }

    fun isServerWallet() = assistedWalletManager.getBriefWallet(walletId) != null

    fun isReplacedOrLocked() = assistedWalletManager.getBriefWallet(walletId)
        ?.let { it.status == WalletStatus.LOCKED.name || it.status == WalletStatus.REPLACED.name } == true

    fun isShowDeleteWallet() = getState().isShowDeleteAssistedWallet || isAssistedWallet().not()

    fun getGroupId() = assistedWalletManager.getGroupId(walletId)

    fun walletName() = getState().walletExtended.wallet.name

    fun walletGapLimit() = getState().walletExtended.wallet.gapLimit

    fun getRole(): AssistedWalletRole {
        return getState().role.toRole
    }

    fun getWalletName() = getState().walletExtended.wallet.name

    fun isHotWalletNeedBackup() = getState().walletExtended.wallet.needBackup

    fun isSignerDeleted() = getState().signers.firstOrNull()?.type == SignerType.UNKNOWN

    fun getTransactions() = getState().transactions

    fun isGroupSandboxWallet() = getState().isGroupSandboxWallet

    fun getFilePathInteracting() = filePathInteracting

    fun isArchived() = getState().walletExtended.wallet.archived

    /**
     * Assisted (server) wallets can be archived once they no longer hold any funds, whether or
     * not they have been deactivated (replaced or locked). Everything else stays archivable.
     */
    fun canArchiveWallet() = !isServerWallet() || hasZeroBalance()

    private fun hasZeroBalance() = getState().walletExtended.wallet.balance.value == 0L

    fun hasMiniscriptTimelock(): Boolean {
        val root = getState().scriptNode ?: return false
        val stack = ArrayDeque<ScriptNode>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (node.type == ScriptNodeType.AFTER.name || node.type == ScriptNodeType.OLDER.name) {
                return true
            }
            node.subs.forEach { stack.add(it) }
        }
        return false
    }

    fun getReplaceWalletId(): String {
        val assistedWallet = getState().assistedWallet
        return assistedWallet?.replaceByWalletId?.takeIf { it.isNotEmpty() } ?: walletId
    }

    fun isReplaceKeyWithTimelock(): Boolean = hasMiniscriptTimelock()

    @Keep
    enum class UpdateAction {
        NAME, GAP_LIMIT, ARCHIVE
    }
}