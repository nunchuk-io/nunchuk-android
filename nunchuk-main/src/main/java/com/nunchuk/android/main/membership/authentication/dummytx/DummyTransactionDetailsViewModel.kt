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

package com.nunchuk.android.main.membership.authentication.dummytx

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.domain.utils.ParseSignerStringUseCase
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.miniscript.ScriptNodeType
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.getFileFromUri
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.main.membership.authentication.WalletAuthenticationEvent
import com.nunchuk.android.model.CoinsGroup
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.transaction.components.details.TransactionMiniscriptUiState
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.CreateShareFileUseCase
import com.nunchuk.android.usecase.GetChainTipUseCase
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.IsScriptNodeSatisfiableUseCase
import com.nunchuk.android.usecase.SaveLocalFileUseCase
import com.nunchuk.android.usecase.membership.GetDummyTxFromPsbtByteArrayUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

@HiltViewModel
internal class DummyTransactionDetailsViewModel @Inject constructor(
    private val getDummyTxFromPsbtByteArrayUseCase: GetDummyTxFromPsbtByteArrayUseCase,
    private val createShareFileUseCase: CreateShareFileUseCase,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val application: Application,
    private val saveLocalFileUseCase: SaveLocalFileUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val getScriptNodeFromMiniscriptTemplateUseCase: GetScriptNodeFromMiniscriptTemplateUseCase,
    private val parseSignerStringUseCase: ParseSignerStringUseCase,
    private val isScriptNodeSatisfiableUseCase: IsScriptNodeSatisfiableUseCase,
    private val getChainTipUseCase: GetChainTipUseCase,
    private val singleSignerMapper: SingleSignerMapper,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val args = DummyTransactionDetailsFragmentArgs.fromSavedStateHandle(savedStateHandle)
    private val walletId = args.walletId
    private val _state = MutableStateFlow(DummyTransactionState())
    val state = _state.asStateFlow()

    /*
     * Sheets and prompts the screen shows over its content. Kept here, not on the fragment, so an
     * open sign sheet comes back after a configuration change and the signed PSBT it delivers
     * still reaches the host. A non-null request shows that key type's sheet.
     */
    private val _openTrezorSuiteDeeplink = MutableStateFlow<String?>(null)
    val openTrezorSuiteDeeplink = _openTrezorSuiteDeeplink.asStateFlow()
    private val _hardwareSignRequest = MutableStateFlow<WalletAuthenticationEvent.RequestSignHardwareKey?>(null)
    val hardwareSignRequest = _hardwareSignRequest.asStateFlow()

    /**
     * The airgap sign flow and the more menu open the same export/import bottom sheet, so remember
     * which one did: the more menu never offers the NFC method because it has no target key.
     */
    var isAirgapSignFlowMenu = false

    fun setOpenTrezorSuiteDeeplink(deeplink: String?) = _openTrezorSuiteDeeplink.update { deeplink }

    fun setHardwareSignRequest(request: WalletAuthenticationEvent.RequestSignHardwareKey?) =
        _hardwareSignRequest.update { request }

    private val _minscriptState = MutableStateFlow(TransactionMiniscriptUiState())
    val miniscriptState = _minscriptState.asStateFlow()

    private val _event = MutableSharedFlow<DummyTransactionDetailEvent>()
    val event = _event.asSharedFlow()

    private val satisfiableMap: MutableMap<String, Boolean> = mutableMapOf()
    private val coinIdsGroups: MutableMap<String, CoinsGroup> = mutableMapOf()

    init {
        startChainTipUpdater()
    }

    fun importTransactionViaFile(walletId: String, uri: Uri) {
        viewModelScope.launch {
            _event.emit(DummyTransactionDetailEvent.LoadingEvent(true))
            val bytes = withContext(ioDispatcher) {
                getFileFromUri(
                    application.contentResolver,
                    uri,
                    application.cacheDir
                )?.let { file ->
                    File(file.absolutePath).readBytes()
                }
            } ?: return@launch
            val result = getDummyTxFromPsbtByteArrayUseCase(
                GetDummyTxFromPsbtByteArrayUseCase.Param(
                    walletId,
                    bytes
                )
            )
            _event.emit(DummyTransactionDetailEvent.LoadingEvent(false))
            if (result.isSuccess) {
                val transaction = result.getOrThrow()
                _event.emit(DummyTransactionDetailEvent.ImportTransactionSuccess(transaction))
            } else {
                _event.emit(DummyTransactionDetailEvent.TransactionError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }


    fun exportTransactionToFile(dataToSign: String) {
        viewModelScope.launch {
            _event.emit(DummyTransactionDetailEvent.LoadingEvent(true))
            createShareFileUseCase("dummy.psbt").onSuccess { filePath ->
                exportTransaction(filePath, dataToSign)
            }.onFailure {
                _event.emit(DummyTransactionDetailEvent.TransactionError(it.message.orUnknownError()))
            }
            _event.emit(DummyTransactionDetailEvent.LoadingEvent(false))
        }
    }

    private fun exportTransaction(filePath: String, dataToSign: String) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(ioDispatcher) {
                    FileOutputStream(filePath).use {
                        it.write(dataToSign.toByteArray(Charsets.UTF_8))
                    }
                }
            }
            if (result.isSuccess) {
                _event.emit(DummyTransactionDetailEvent.ExportToFileSuccess(filePath))
            } else {
                _event.emit(DummyTransactionDetailEvent.TransactionError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun saveLocalFile(dataToSign: String) {
        viewModelScope.launch {
            val result = saveLocalFileUseCase(
                SaveLocalFileUseCase.Params(
                    fileName = "dummy.psbt",
                    fileContent = dataToSign
                )
            )
            _event.emit(DummyTransactionDetailEvent.SaveLocalFile(result.isSuccess))
        }
    }

    fun handleViewMoreEvent() {
        _state.update { it.copy(viewMore = it.viewMore.not()) }
    }

    // Miniscript methods
    private fun clearMiniscriptMaps() {
        satisfiableMap.clear()
    }

    private suspend fun getMiniscriptInfo(
        wallet: Wallet,
        transaction: Transaction,
        enabledSigners: Set<String>,
    ) {
        clearMiniscriptMaps()
        getScriptNodeFromMiniscriptTemplateUseCase(wallet.miniscript).onSuccess { result ->
            val signerMap = parseSignersFromScriptNode(result.scriptNode, transaction).mapValues {
                if (it.value.type == SignerType.SERVER) {
                    it.value.copy(isVisible = false)
                } else {
                    it.value
                }
            }
            val transform = if (enabledSigners.isNotEmpty()) {
                // only show signed button for enabled signers and we set isVisible
                signerMap.mapValues {
                    if (enabledSigners.contains(it.value.fingerPrint)) {
                        it.value.copy(isVisible = true)
                    } else {
                        it.value.copy(
                            isVisible = false
                        )
                    }
                }
            } else {
                signerMap
            }
            _minscriptState.update {
                it.copy(
                    scriptNode = result.scriptNode,
                    // A health check only needs the checked key's signature on the dummy PSBT, so no
                    // branch is greyed out: a key that sits only in a timelocked branch keeps its Sign button.
                    satisfiableMap = if (enabledSigners.isNotEmpty()) emptyMap() else satisfiableMap,
                    coinGroups = coinIdsGroups,
                    signerMap = transform
                )
            }
        }
    }

    private fun startChainTipUpdater() {
        viewModelScope.launch {
            while (true) {
                getChainTipUseCase(Unit)
                    .onSuccess { chainTip ->
                        _minscriptState.update { it.copy(chainTip = chainTip) }
                    }.onFailure {
                        Timber.e(it, "Failed to get chain tip")
                    }
                delay(60000) // Refresh every minute
            }
        }
    }

    private suspend fun parseSignersFromScriptNode(
        node: ScriptNode,
        transaction: Transaction
    ): Map<String, SignerModel> {
        if (!satisfiableMap.containsKey(node.idString)) {
            satisfiableMap[node.idString] = isScriptNodeSatisfiableUseCase(
                IsScriptNodeSatisfiableUseCase.Params(
                    nodeId = node.id.toIntArray(),
                    walletId = walletId,
                    psbt = transaction.psbt
                )
            ).getOrDefault(false)
        }

        if (satisfiableMap[node.idString] == false) {
            node.subs.forEach { subNode ->
                satisfiableMap[subNode.idString] = false
            }
        }

        // Special case for ANDOR node
        if (node.type == ScriptNodeType.ANDOR.name && node.subs.size == 3) {
            val isSatisfiable = isScriptNodeSatisfiableUseCase(
                IsScriptNodeSatisfiableUseCase.Params(
                    nodeId = node.subs[0].id.toIntArray(),
                    walletId = walletId,
                    psbt = transaction.psbt
                )
            ).getOrDefault(false)
            if (isSatisfiable) {
                satisfiableMap[node.subs[0].idString] = true
                satisfiableMap[node.subs[1].idString] = true
                satisfiableMap[node.subs[2].idString] = true
            } else {
                satisfiableMap[node.subs[0].idString] = false
                satisfiableMap[node.subs[1].idString] = false
                satisfiableMap[node.subs[2].idString] = true
            }
        }

        val signerMap = mutableMapOf<String, SignerModel>()
        node.keys.forEach { key ->
            parseSignerStringUseCase(key).getOrNull()?.let { signer ->
                signerMap[key] = singleSignerMapper(signer)
            }
        }
        node.subs.forEach { subNode ->
            signerMap.putAll(parseSignersFromScriptNode(subNode, transaction))
        }
        return signerMap
    }

    fun isMiniscriptWallet(): Boolean {
        return _minscriptState.value.isMiniscriptWallet
    }

    fun loadWallet(transaction: Transaction, enabledSigners: Set<String>) {
        if (walletId.isEmpty()) return
        viewModelScope.launch {
            getWalletDetail2UseCase(walletId).onSuccess { wallet ->
                _minscriptState.update { it.copy(isMiniscriptWallet = wallet.miniscript.isNotEmpty()) }
                if (wallet.miniscript.isNotEmpty()) {
                    getMiniscriptInfo(
                        wallet = wallet,
                        transaction = transaction,
                        enabledSigners = enabledSigners
                    )
                }
            }
        }
    }
}

sealed class DummyTransactionDetailEvent {
    data class LoadingEvent(val isLoading: Boolean) : DummyTransactionDetailEvent()
    data class ImportTransactionSuccess(val transaction: Transaction?) :
        DummyTransactionDetailEvent()

    data class ExportToFileSuccess(val filePath: String) : DummyTransactionDetailEvent()
    data class TransactionError(val error: String) : DummyTransactionDetailEvent()
    data class SaveLocalFile(val isSuccess: Boolean) : DummyTransactionDetailEvent()
}