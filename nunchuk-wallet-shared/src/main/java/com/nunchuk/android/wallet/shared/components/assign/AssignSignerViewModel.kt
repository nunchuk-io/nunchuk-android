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

package com.nunchuk.android.wallet.shared.components.assign

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.GetDefaultSignersFromMasterSignersUseCase
import com.nunchuk.android.arch.vm.NunchukViewModel
import com.nunchuk.android.core.domain.CacheDefaultTapsignerMasterSignerXPubUseCase
import com.nunchuk.android.core.domain.HasSignerUseCase
import com.nunchuk.android.core.domain.SendErrorEventUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.matrix.SessionHolder
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipXpubRequest
import com.nunchuk.android.core.satochip.ui.readXpub
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.readableMessage
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.GetUnusedSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.JoinWalletUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.utils.onException
import com.nunchuk.android.wallet.shared.R
import com.nunchuk.android.wallet.shared.components.assign.AssignSignerEvent.ShowError
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

internal class AssignSignerViewModel @AssistedInject constructor(
    @Assisted private val args: AssignSignerArgs,
    @Assisted private val savedStateHandle: SavedStateHandle,
    private val getCompoundSignersUseCase: GetCompoundSignersUseCase,
    private val getUnusedSignerUseCase: GetUnusedSignerFromMasterSignerUseCase,
    private val joinWalletUseCase: JoinWalletUseCase,
    private val sendErrorEventUseCase: SendErrorEventUseCase,
    private val hasSignerUseCase: HasSignerUseCase,
    private val sessionHolder: SessionHolder,
    private val masterSignerMapper: MasterSignerMapper,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val cacheDefaultTapsignerMasterSignerXPubUseCase: CacheDefaultTapsignerMasterSignerXPubUseCase,
    private val getDefaultSignersFromMasterSignersUseCase: GetDefaultSignersFromMasterSignersUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
) : NunchukViewModel<AssignSignerState, AssignSignerEvent>() {

    override val initialState = AssignSignerState()

    fun init() {
        updateState { initialState }
    }

    fun filterSigners(signer: SingleSigner) {
        viewModelScope.launch {
            hasSignerUseCase(signer)
                .onSuccess {
                    updateState {
                        val newList = filterRecSigners.toMutableList()
                        newList.add(signer)
                        copy(
                            filterRecSigners = newList
                        )
                    }
                }
        }
    }

    fun cacheTapSignerXpub(isoDep: IsoDep, cvc: String) {
        viewModelScope.launch {
            val signer: SignerModel = savedStateHandle[EXTRA_CURRENT_MASTER_SIGNER] ?: return@launch
            val result = cacheDefaultTapsignerMasterSignerXPubUseCase(
                CacheDefaultTapsignerMasterSignerXPubUseCase.Data(isoDep, cvc, signer.id)
            )
            if (result.isSuccess) {
                val signerResult = getDefaultSignersFromMasterSignersUseCase(
                    GetDefaultSignersFromMasterSignersUseCase.Params(
                        listOf(signer.id),
                        WalletType.MULTI_SIG,
                        args.addressType
                    )
                )
                if (signerResult.isSuccess) {
                    val newSigner = signerResult.getOrThrow()
                    handleSelected(newSigner.first().toModel(), true)
                    updateState {
                        copy(masterSignerMap = masterSignerMap.toMutableMap().apply {
                            set(signer.id, newSigner.first())
                        })
                    }
                } else {
                    handleSelected(signer, false)
                }
            } else {
                handleSelected(signer, false)
                setEvent(AssignSignerEvent.CacheTapSignerXpubError(result.exceptionOrNull()))
            }
        }
    }

    fun getSigners(walletType: WalletType, addressType: AddressType) {
        getCompoundSignersUseCase.execute()
            .flatMapLatest { signerPair ->
                getUnusedSignerUseCase.execute(
                    signerPair.first, walletType, addressType
                ).map { signers ->
                    AssignSignerState(
                        masterSigners = signerPair.first,
                        remoteSigners = signerPair.second,
                        masterSignerMap = signers.associateBy { it.masterSignerId }
                    )
                }
            }
            .flowOn(Dispatchers.IO)
            .onException {
                updateState {
                    copy(
                        masterSigners = emptyList(),
                        remoteSigners = emptyList(),
                    )
                }
            }.onEach { newState ->
                updateState {
                    copy(
                        masterSigners = newState.masterSigners,
                        remoteSigners = newState.remoteSigners,
                        masterSignerMap = newState.masterSignerMap,
                    )
                }
            }
            .flowOn(Dispatchers.Main)
            .launchIn(viewModelScope)
    }

    fun updateSelectedXfps(model: SignerModel, checked: Boolean) {
        if (model.type == SignerType.NFC && model.derivationPath.isEmpty()) {
            savedStateHandle[EXTRA_CURRENT_MASTER_SIGNER] = model
            setEvent(AssignSignerEvent.RequestCacheTapSignerXpub)
        } else if (checked && model.type == SignerType.SATOCHIP_NFC && model.derivationPath.isEmpty()) {
            // No unused account of this wallet type cached: the key is selected after the scan.
            savedStateHandle[EXTRA_CURRENT_MASTER_SIGNER] = model
            setEvent(AssignSignerEvent.RequestSatochipXpub)
        } else {
            handleSelected(model, checked)
        }
    }

    /**
     * The scan of the "New XPUB needed" prompt for a Satochip key: reads the account after the
     * last one used (refusing another card), then selects the key with it.
     */
    fun getSatochipXpub(isoDep: IsoDep, controller: SatochipNfcController) {
        val signer: SignerModel = savedStateHandle[EXTRA_CURRENT_MASTER_SIGNER] ?: run {
            controller.onFailure(SatochipException.CardLost())
            return
        }
        viewModelScope.launch {
            val lastUsed = getCurrentSignerIndexUseCase(
                GetCurrentSignerIndexUseCase.Param(signer.id, args.walletType, args.addressType)
            ).getOrElse {
                controller.onFailure(it)
                setEvent(ShowError(it.message.orUnknownError()))
                return@launch
            }
            val request = SatochipXpubRequest(
                masterId = signer.id,
                addressType = args.addressType,
                index = lastUsed.coerceAtLeast(-1) + 1,
                walletType = args.walletType,
            )
            when (val result = getSatochipSignerUseCase.readXpub(isoDep, controller, request)) {
                is SatochipActionResult.Success -> {
                    val newSigner = result.value
                    updateState {
                        copy(masterSignerMap = masterSignerMap.toMutableMap().apply { set(signer.id, newSigner) })
                    }
                    val masterSigner = getState().masterSigners.find { it.id == signer.id }
                    val model = masterSigner?.let { masterSignerMapper(it, newSigner.derivationPath) }
                        ?: newSigner.toModel()
                    handleSelected(model, true)
                }

                SatochipActionResult.Handled -> Unit
                is SatochipActionResult.Failed -> {
                    val messageRes = result.messageRes
                    if (messageRes != null) {
                        setEvent(AssignSignerEvent.ShowErrorRes(messageRes))
                    } else {
                        setEvent(ShowError(result.error.message.orUnknownError()))
                    }
                }
            }
        }
    }

    fun getMasterSignerMap() = getState().masterSignerMap

    fun changeBip32Path(masterSignerId: String, newPath: String) {
        viewModelScope.launch {
            setEvent(AssignSignerEvent.Loading(true))
            val result = getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Params(
                    masterSignerId, newPath
                )
            )
            setEvent(AssignSignerEvent.Loading(false))
            if (result.isSuccess) {
                val newMap = getState().masterSignerMap.toMutableMap().apply {
                    set(masterSignerId, result.getOrThrow())
                }
                updateState {
                    copy(masterSignerMap = newMap)
                }
                setEvent(AssignSignerEvent.ChangeBip32Success)
            } else {
                setEvent(ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun handleContinueEvent() {
        val state = getState()
        val unusedSignerSigners =
            state.selectedSigner.asSequence().map { state.masterSignerMap[it.id] }.filterNotNull()
                .toList()
        val remoteSigners = if (state.filterRecSigners.isNotEmpty()) state.filterRecSigners.filter {
            state.selectedSigner.contains(it.toModel())
        }
        else state.remoteSigners.filter { state.selectedSigner.contains(it.toModel()) }

        if (unusedSignerSigners.isEmpty() && remoteSigners.isEmpty()) {
            event(AssignSignerEvent.ShowErrorRes(R.string.nc_wallet_no_keys_found))
            return
        }

        viewModelScope.launch {
            if (sessionHolder.hasActiveRoom()) {
                sessionHolder.getActiveRoomId().let { roomId ->
                    joinWalletUseCase.execute(
                        roomId,
                        if (state.filterRecSigners.isNotEmpty()) remoteSigners else remoteSigners + unusedSignerSigners
                    ).flowOn(Dispatchers.IO)
                        .onStart { setEvent(AssignSignerEvent.Loading(true)) }
                        .onCompletion { setEvent(AssignSignerEvent.Loading(false)) }
                        .onException {
                            event(ShowError(it.readableMessage()))
                            sendErrorEvent(roomId, it, sendErrorEventUseCase::execute)
                        }.onEach { event(AssignSignerEvent.AssignSignerCompletedEvent(roomId)) }
                        .flowOn(Dispatchers.Main).launchIn(viewModelScope)
                }
            }
        }
    }

    suspend fun mapSigners(
        masterSigners: List<MasterSigner>,
        remoteSigners: List<SingleSigner>
    ): List<SignerModel> {
        val state = getState()
        val masterSignerModels = masterSigners.map { signer ->
            masterSignerMapper(signer, state.masterSignerMap[signer.id]?.derivationPath.orEmpty())
        }
        val signers = if (args.signers.isNotEmpty()) {
            masterSignerModels + state.filterRecSigners.map(SingleSigner::toModel)
        } else {
            masterSignerModels + remoteSigners.map(SingleSigner::toModel)
        }
        return signers
    }

    private fun handleSelected(model: SignerModel, checked: Boolean) {
        val newSet = getState().selectedSigner.toMutableSet().apply {
            if (checked) add(model) else remove(model)
        }
        updateState {
            copy(
                selectedSigner = newSet
            )
        }
        val state = getState()
        val currentNum = state.totalRequireSigns
        if (currentNum == 0 || state.totalRequireSigns > state.selectedSigner.size) {
            updateState { copy(totalRequireSigns = state.selectedSigner.size) }
        }
    }

    fun toggleShowPath() {
        updateState {
            copy(
                isShowPath = isShowPath.not()
            )
        }
    }

    fun isShowPath() = getState().isShowPath

    @AssistedFactory
    internal interface Factory {
        fun create(
            args: AssignSignerArgs,
            savedStateHandle: SavedStateHandle
        ): AssignSignerViewModel
    }

    companion object {
        private const val EXTRA_CURRENT_MASTER_SIGNER = "_a"
    }
}