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

package com.nunchuk.android.wallet

import com.nunchuk.android.core.util.withAppLocale
import android.content.Context
import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.compose.wallet.pathKey as signerPathKey
import com.nunchuk.android.core.account.PrimaryKeySignerInfoHolder
import com.nunchuk.android.core.domain.CacheDefaultTapsignerMasterSignerXPubUseCase
import com.nunchuk.android.core.domain.HasSignerUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.runSatochipAction
import com.nunchuk.android.core.guestmode.SignInMode
import com.nunchuk.android.core.guestmode.SignInModeHolder
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.util.isTaproot
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nav.args.ConfigureWalletArgs
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetNonStandardPathSignersUseCase
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.GetUnusedSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetGroupSandboxUseCase
import com.nunchuk.android.usecase.pathKey
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerUseCase
import com.nunchuk.android.usecase.signer.GetSupportedSignersUseCase
import com.nunchuk.android.usecase.wallet.GetWallets2UseCase
import com.nunchuk.android.utils.onException
import dagger.hilt.android.lifecycle.HiltViewModel
import com.nunchuk.android.wallet.core.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ConfigureWalletViewModel @Inject constructor(
    private val getCompoundSignersUseCase: GetCompoundSignersUseCase,
    private val sendSignerPassphraseUseCase: SendSignerPassphraseUseCase,
    private val masterSignerMapper: MasterSignerMapper,
    private val getUnusedSignerFromMasterSignerUseCase: GetUnusedSignerFromMasterSignerUseCase,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val signInModeHolder: SignInModeHolder,
    private val primaryKeySignerInfoHolder: PrimaryKeySignerInfoHolder,
    private val savedStateHandle: SavedStateHandle,
    private val cacheDefaultTapsignerMasterSignerXPubUseCase: CacheDefaultTapsignerMasterSignerXPubUseCase,
    private val getWallets2UseCase: GetWallets2UseCase,
    private val getSupportedSignersUseCase: GetSupportedSignersUseCase,
    private val getGroupSandboxUseCase: GetGroupSandboxUseCase,
    private val getSignerUseCase: GetSignerUseCase,
    private val hasSignerUseCase: HasSignerUseCase,
    private val singleSignerMapper: SingleSignerMapper,
    private val getNonStandardPathSignersUseCase: GetNonStandardPathSignersUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private lateinit var args: ConfigureWalletArgs
    private val masterSignerSingleMap = hashMapOf<String, SingleSigner>()
    private val masterSignerMutisigMap = hashMapOf<String, SingleSigner>()

    private val _state = MutableStateFlow(ConfigureWalletState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<ConfigureWalletEvent>()
    val event = _event.asSharedFlow()

    private val masterSignerIdSet = mutableSetOf<String>()
    private val unBackedUpSignerXfpSet = mutableSetOf<String>()

    init {
        getUnBackedUpWallet()
        viewModelScope.launch {
            state.map { it.selectedSigners.size }
                .distinctUntilChanged()
                .collect {
                    _state.update {
                        it.copy(
                            allSigners = mapSigners(it.masterSigners, it.remoteSigners)
                        )
                    }
                }
        }
        viewModelScope.launch {
            state.map { it.selectedSigners }
                .distinctUntilChanged()
                .collectLatest { checkNonStandardPaths(it) }
        }
    }

    /**
     * Flags ticked keys whose BIP32 path isn't the standard one for the wallet the current selection
     * makes (Figma K1, requirements §07): one ticked key is checked as single-sig, two or more as
     * multisig. Unticked keys are never flagged.
     */
    private suspend fun checkNonStandardPaths(selectedSigners: Set<SignerModel>) {
        val keys = if (selectedSigners.isEmpty() || !::args.isInitialized) {
            emptySet()
        } else {
            getNonStandardPathSignersUseCase(
                GetNonStandardPathSignersUseCase.Param(
                    signers = selectedSigners.map { it.toSingleSigner() },
                    addressType = args.addressType,
                    walletType = if (selectedSigners.size == 1) WalletType.SINGLE_SIG else WalletType.MULTI_SIG,
                )
            ).getOrDefault(emptySet())
        }
        _state.update { it.copy(nonStandardPathKeys = keys) }
    }

    private fun getState() = _state.value

    fun init(args: ConfigureWalletArgs) {
        this.args = args
        if (args.addressType.isTaproot()) {
            getSupportedSigner()
        }
        getSigners()
    }

    fun initGroupSandBox(groupSandboxId: String) {
        if (groupSandboxId.isNotEmpty()) {
            viewModelScope.launch {
                getGroupSandboxUseCase(groupSandboxId).onSuccess { group ->
                    val signers = group.signers.mapIndexed { index, signer ->
                        if (hasSignerUseCase(signer).getOrNull() == true) {
                            singleSignerMapper(getSignerUseCase(signer).getOrThrow()).copy(isVisible = true)
                        } else {
                            signer.toModel().copy(isVisible = false, name = context.withAppLocale().getString(R.string.nc_wallet_key_with_index, index + 1))
                        }
                    }
                    _state.update {
                        it.copy(
                            totalRequireSigns = group.m,
                            selectedSigners = signers.toSet(),
                            groupSigners = group.signers
                        )
                    }
                }
            }
        }
    }

    private fun getSupportedSigner() {
        viewModelScope.launch {
            getSupportedSignersUseCase(Unit).onSuccess { supportedSigners ->
                _state.update { it.copy(supportedSigners = supportedSigners) }
            }
        }
    }

    private fun getSigners() {
        getCompoundSignersUseCase.execute()
            .onException {}
            .map { signerPair ->
                masterSignerIdSet.addAll(signerPair.first.map { it.id })
                val singleSigSigners = getUnusedSignerFromMasterSignerUseCase.execute(
                    signerPair.first, WalletType.SINGLE_SIG, args.addressType
                ).first()
                val multiSigSigners = getUnusedSignerFromMasterSignerUseCase.execute(
                    signerPair.first, WalletType.MULTI_SIG, args.addressType
                ).first()
                masterSignerSingleMap.apply {
                    clear()
                    putAll(singleSigSigners.associateBy { it.masterSignerId })
                }
                masterSignerMutisigMap.apply {
                    clear()
                    putAll(multiSigSigners.associateBy { it.masterSignerId })
                }
                _state.update {
                    it.copy(
                        masterSigners = signerPair.first,
                        remoteSigners = signerPair.second,
                        allSigners = mapSigners(signerPair.first, signerPair.second),
                    )
                }
            }
            .flowOn(Dispatchers.IO)
            .onStart { _event.emit(ConfigureWalletEvent.Loading(true)) }
            .onCompletion { _event.emit(ConfigureWalletEvent.Loading(false)) }
            .launchIn(viewModelScope)
    }

    fun cacheTapSignerXpub(isoDep: IsoDep, cvc: String) {
        viewModelScope.launch {
            _event.emit(ConfigureWalletEvent.NfcLoading(true))
            val signer: SignerModel =
                savedStateHandle[EXTRA_CURRENT_SELECTED_MASTER_SIGNER] ?: return@launch
            val result = cacheDefaultTapsignerMasterSignerXPubUseCase(
                CacheDefaultTapsignerMasterSignerXPubUseCase.Data(isoDep, cvc, signer.id)
            )
            _event.emit(ConfigureWalletEvent.NfcLoading(false))
            if (result.isSuccess) {
                updateStateSelectedSigner(true, signer)
                getSigners()
            } else {
                updateStateSelectedSigner(false, signer)
                _event.emit(ConfigureWalletEvent.CacheTapSignerXpubError(result.exceptionOrNull()))
            }
        }
    }

    fun updateSelectedSigner(signer: SignerModel, checked: Boolean) = viewModelScope.launch {
        val masterSigner =
            getState().masterSigners.find { it.device.masterFingerprint == signer.fingerPrint }
        savedStateHandle[EXTRA_CURRENT_SELECTED_MASTER_SIGNER] = signer
        val device = masterSigner?.device
        if (checked && requestSatochipXpubIfMissing(signer, walletTypeWith(signer))) return@launch
        val isShouldCacheXpub = signer.type == SignerType.NFC
                && !(masterSignerSingleMap.contains(signer.id) && masterSignerMutisigMap.contains(
            signer.id
        ))
        if (checked && isShouldCacheXpub) {
            _event.emit(ConfigureWalletEvent.RequestCacheTapSignerXpub(signer))
        } else if (checked && device?.needPassPhraseSent == true) {
            _event.emit(ConfigureWalletEvent.PromptInputPassphrase(signer))
        } else {
            updateStateSelectedSigner(checked, signer)
        }
    }

    /**
     * A Satochip key is added from its xpub cache; when the cache has no unused account for
     * [walletType] (e.g. a Taproot type the card skipped when the key was added), asks for a scan
     * (the "New XPUB needed" prompt) and returns true. The key is selected after the scan.
     */
    private suspend fun requestSatochipXpubIfMissing(signer: SignerModel, walletType: WalletType): Boolean {
        if (signer.type != SignerType.SATOCHIP_NFC || !masterSignerIdSet.contains(signer.id)) return false
        if (signerMapFor(walletType).containsKey(signer.id)) return false
        savedStateHandle[EXTRA_CURRENT_SELECTED_MASTER_SIGNER] = signer
        savedStateHandle[EXTRA_SATOCHIP_WALLET_TYPE] = walletType
        _event.emit(ConfigureWalletEvent.RequestSatochipXpub(signer))
        return true
    }

    /**
     * A ticked Satochip key whose xpub is missing for the wallet the selection makes now (the
     * selection grew from one key to several, or shrank): asks for its scan and returns true.
     */
    private suspend fun requestMissingSatochipXpub(): Boolean {
        val state = getState()
        if (state.groupSigners.isNotEmpty()) return false
        val walletType = walletTypeOf(state.selectedSigners.size)
        return state.selectedSigners.any { requestSatochipXpubIfMissing(it, walletType) }
    }

    /**
     * Scan of the "New XPUB needed" prompt for a Satochip key: checks that the card can do this
     * wallet type, reads the next unused account from the card, then selects the key. A card
     * without Taproot (multisig) support leaves the key unselected.
     */
    fun getSatochipXpub(isoDep: IsoDep, controller: SatochipNfcController) = viewModelScope.launch {
        val signer: SignerModel? = savedStateHandle[EXTRA_CURRENT_SELECTED_MASTER_SIGNER]
        val walletType: WalletType? = savedStateHandle[EXTRA_SATOCHIP_WALLET_TYPE]
        if (signer == null || walletType == null) {
            controller.onFailure(SatochipException.CardLost())
            return@launch
        }
        val result = controller.runSatochipAction { pin ->
            // The account after the last one used in a wallet (0 when none is).
            val lastUsed = getCurrentSignerIndexUseCase(
                GetCurrentSignerIndexUseCase.Param(signer.id, walletType, args.addressType)
            ).getOrElse { return@runSatochipAction Result.failure(it) }
            getSatochipSignerUseCase(
                GetSatochipSignerUseCase.Data(
                    isoDep = isoDep,
                    pin = pin,
                    masterId = signer.id,
                    walletType = walletType,
                    addressType = args.addressType,
                    index = lastUsed.coerceAtLeast(-1) + 1,
                    onProgress = controller::onProgress,
                )
            )
        }
        when (result) {
            is SatochipActionResult.Success -> {
                signerMapFor(walletType)[signer.id] = result.value
                val selected = getState().selectedSigners
                if (selected.none { it.id == signer.id }) {
                    updateStateSelectedSigner(true, signer)
                } else {
                    updateSelectedSigners(selected)
                }
                // Only this key's entry changes; a full reload would drop edited paths of other keys.
                _state.update { it.copy(allSigners = mapSigners(it.masterSigners, it.remoteSigners)) }
            }

            SatochipActionResult.Handled -> Unit
            is SatochipActionResult.Failed -> {
                val error = result.error
                if (error is SatochipException.TaprootNotSupported) {
                    deselectSigner(signer.id)
                    _event.emit(ConfigureWalletEvent.SatochipWalletNotSupported(error.multisig))
                } else {
                    val message = result.messageRes?.let { context.withAppLocale().getString(it) }
                        ?: error.message.orUnknownError()
                    _event.emit(ConfigureWalletEvent.ShowError(message))
                }
            }
        }
    }

    private fun deselectSigner(id: String) {
        val newSet = getState().selectedSigners.filterNot { it.id == id }.toSet()
        updateSelectedSigners(newSet)
        _state.update { it.copy(totalRequireSigns = it.totalRequireSigns.coerceAtMost(newSet.size)) }
    }

    /** The wallet type the selection makes once [signer] is ticked too. */
    private fun walletTypeWith(signer: SignerModel): WalletType =
        walletTypeOf(getState().selectedSigners.count { it.id != signer.id } + 1)

    private fun walletTypeOf(keyCount: Int) = if (keyCount > 1) WalletType.MULTI_SIG else WalletType.SINGLE_SIG

    private fun signerMapFor(walletType: WalletType) =
        if (walletType == WalletType.SINGLE_SIG) masterSignerSingleMap else masterSignerMutisigMap

    fun verifyPassphrase(signer: SignerModel, passphrase: String) {
        viewModelScope.launch {
            sendSignerPassphraseUseCase(
                SendSignerPassphraseUseCase.Param(
                    signerId = signer.id,
                    passphrase = passphrase
                )
            ).onSuccess {
                updateStateSelectedSigner(true, signer)
            }.onFailure { exception ->
                _event.emit(ConfigureWalletEvent.ShowError(exception.message.orEmpty()))
                updateStateSelectedSigner(false, signer)
            }
        }
    }

    fun cancelVerifyPassphrase(signer: SignerModel) {
        updateStateSelectedSigner(false, signer)
    }

    private fun updateStateSelectedSigner(checked: Boolean, signer: SignerModel) {
        val newSet = getState().selectedSigners.toMutableSet()
        if (!checked) {
            newSet.remove(signer)
        } else {
            newSet.add(signer)
        }
        updateSelectedSigners(newSet)
        val state = getState()
        val currentNum = state.totalRequireSigns
        if (currentNum == 0 || state.totalRequireSigns > state.selectedSigners.size) {
            _state.update { it.copy(totalRequireSigns = state.selectedSigners.size) }
        }
    }

    /**
     * Deselects keys dropped on Review wallet ("Remove non-standard keys") so their slots are empty
     * again on key selection. Unticked, they show no flag until ticked again (Figma E1); Required
     * keys drops to the number of keys still ticked.
     */
    fun removeSigners(signers: List<SingleSigner>) {
        if (signers.isEmpty()) return
        val removedKeys = signers.map { it.pathKey() }.toSet()
        val removedXfps = signers.map { it.masterFingerprint.lowercase() }.toSet()
        // A master signer is selected once per device, so its xfp alone identifies it.
        fun SignerModel.isRemoved() = removedKeys.contains(signerPathKey()) ||
            (isMasterSigner && removedXfps.contains(fingerPrint.lowercase()))
        val state = getState()
        val newSet = state.selectedSigners.filterNot { it.isRemoved() }.toSet()
        updateSelectedSigners(newSet)
        _state.update {
            it.copy(
                keySet = it.keySet.filterNot { signer -> signer.isRemoved() }.toSet(),
                totalRequireSigns = it.totalRequireSigns.coerceAtMost(newSet.size),
            )
        }
    }

    fun handleIncreaseRequiredSigners() {
        val state = getState()
        val currentNum = state.totalRequireSigns
        val newVal =
            if (currentNum + 1 <= state.selectedSigners.size) currentNum + 1 else currentNum
        _state.update { it.copy(totalRequireSigns = newVal) }
    }

    fun handleDecreaseRequiredSigners() {
        val state = getState()
        val currentNum = state.totalRequireSigns
        val newVal = if (currentNum - 1 >= 1) currentNum - 1 else currentNum
        _state.update { it.copy(totalRequireSigns = newVal) }
    }

    fun setEnableKeySet(isEnable: Boolean) {
        _state.update {
            it.copy(isKeySetEnable = isEnable)
        }
        handleContinueEvent()
    }

    fun handleContinueEvent() = viewModelScope.launch {
        if (requestMissingSatochipXpub()) return@launch
        val state = getState()
        val hasSigners = state.selectedSigners.isNotEmpty()
        val isValidRequireSigns = state.totalRequireSigns > 0
        if (args.addressType.isTaproot() && state.keySet.isEmpty() && state.isKeySetEnable && !isSingleSig()) {
            _event.emit(ConfigureWalletEvent.OpenConfigKeySet)
        } else if (isValidRequireSigns && hasSigners) {
            val groupSigners = state.groupSigners
            if (groupSigners.isNotEmpty()) {
                // for free group wallet
                val signerMap = state.selectedSigners.associate { it.fingerPrint to it.name }
                _event.emit(
                    ConfigureWalletEvent.AssignSignerCompletedEvent(
                        totalRequireSigns = state.totalRequireSigns,
                        signers = groupSigners.sortedBy { signer -> if (state.keySet.any { it.fingerPrint == signer.masterFingerprint }) 0 else 1 }
                            .map { signer ->
                                signer.copy(name = signerMap[signer.masterFingerprint].orEmpty())
                            },
                    )
                )
            } else {
                val signerMap = getSignerModelMap()
                val keySetSigners = if (args.addressType.isTaproot()) {
                    state.keySet.mapNotNull { signerMap[it.id] } + state.remoteSigners.filter {
                        state.keySet.contains(
                            it.toModel()
                        )
                    }
                } else emptyList()
                val selectedSingleSigners =
                    state.selectedSigners.mapNotNull { signerMap[it.id] } + state.remoteSigners.filter {
                        state.selectedSigners.contains(
                            it.toModel()
                        )
                    }
                val signers = if (args.addressType.isTaproot() && keySetSigners.isNotEmpty()) {
                    selectedSingleSigners.sortedBy { signer -> if (keySetSigners.contains(signer)) 0 else 1 }
                } else {
                    selectedSingleSigners
                }
                _event.emit(
                    ConfigureWalletEvent.AssignSignerCompletedEvent(
                        totalRequireSigns = state.totalRequireSigns,
                        signers = signers,
                    )
                )
            }
        }
    }

    fun changeBip32Path(masterSignerId: String, newPath: String) {
        viewModelScope.launch {
            _event.emit(ConfigureWalletEvent.Loading(true))
            val result = getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Params(
                    masterSignerId, newPath
                )
            )
            _event.emit(ConfigureWalletEvent.Loading(false))
            if (result.isSuccess) {
                getSignerModelMap().apply {
                    set(masterSignerId, result.getOrThrow())
                }
                _state.update {
                    it.copy(
                        allSigners = mapSigners(it.masterSigners, it.remoteSigners)
                    )
                }
                updateSelectedSigners(getState().selectedSigners)
                _event.emit(ConfigureWalletEvent.ChangeBip32Success)
            } else {
                _event.emit(ConfigureWalletEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    private suspend fun mapSigners(
        masterSigners: List<MasterSigner>,
        remoteSigners: List<SingleSigner>
    ): List<SignerModel> {
        val signerMap = getSignerModelMap()
        return masterSigners.mapNotNull { masterSigner ->
            val singleSigner = signerMap[masterSigner.id]
            if (masterSigner.type == SignerType.NFC || masterSigner.type == SignerType.SATOCHIP_NFC) {
                // Card keys are listed even without a cached xpub; selecting one asks for a scan.
                masterSignerMapper(masterSigner, singleSigner?.derivationPath.orEmpty())
            } else if (singleSigner != null) {
                masterSignerMapper(masterSigner, singleSigner.derivationPath)
            } else null
        } + remoteSigners.map(SingleSigner::toModel)
    }

    fun checkShowRiskSignerDialog() = viewModelScope.launch {
        if (requestMissingSatochipXpub()) return@launch
        val hasNonPassphraseSigner =
            getState().selectedSigners.any { selectedSigner -> getState().masterSigners.find { masterSigner -> masterSigner.id == selectedSigner.id }?.device?.needPassPhraseSent == false }

        val isShowRisk =
            signInModeHolder.getCurrentMode() == SignInMode.PRIMARY_KEY && primaryKeySignerInfoHolder.isNeedPassphraseSent()
                .not() && hasNonPassphraseSigner
        _event.emit(ConfigureWalletEvent.ShowRiskSignerDialog(isShowRisk))
    }

    private fun updateSelectedSigners(
        selectedSigners: Set<SignerModel>,
    ) {
        val isSingleSig = selectedSigners.size <= 1
        val signerMap =
            if (isSingleSig) masterSignerSingleMap else masterSignerMutisigMap
        val newSelectedSigner =
            selectedSigners.map {
                val signer = signerMap[it.id]
                if (masterSignerIdSet.contains(it.id) && signer != null) {
                    it.copy(derivationPath = signer.derivationPath, index = signer.index)
                } else {
                    it
                }
            }.toSet()
        _state.update {
            it.copy(
                selectedSigners = newSelectedSigner,
            )
        }
    }

    fun toggleShowPath() {
        _state.update {
            it.copy(isShowPath = it.isShowPath.not())
        }
    }

    private fun getSignerModelMap(): MutableMap<String, SingleSigner> {
        val isSingleSig = getState().selectedSigners.size <= 1
        return if (isSingleSig) masterSignerSingleMap else masterSignerMutisigMap
    }


    fun isShowPath() = getState().isShowPath

    private fun getUnBackedUpWallet() {
        viewModelScope.launch {
            getWallets2UseCase(Unit)
                .onSuccess { wallets ->
                    wallets.filter { it.needBackup }.forEach {
                        unBackedUpSignerXfpSet.add(it.signers.first().masterFingerprint)
                    }
                }
        }
    }

    fun toggleSelectKeySet(signer: SignerModel) {
        val newSet = getState().keySet.toMutableSet()
        if (newSet.contains(signer)) {
            newSet.remove(signer)
        } else {
            newSet.add(signer)
        }
        _state.update {
            it.copy(keySet = newSet)
        }
    }

    fun isUnBackedUpSigner(signer: SignerModel) =
        unBackedUpSignerXfpSet.contains(signer.fingerPrint)

    fun resetKeySet() {
        _state.update {
            it.copy(keySet = emptySet())
        }
    }

    fun isSelectedKeyAvailable() = getState().selectedSigners.isNotEmpty()

    fun showEnableKeySet() = viewModelScope.launch {
        _event.emit(ConfigureWalletEvent.ShowEnableKeySet)
    }

    fun isValueKeySetEnable(): Boolean = getState().isKeySetEnable

    fun isSingleSig(): Boolean = getState().selectedSigners.size == 1

    companion object {
        private const val EXTRA_CURRENT_SELECTED_MASTER_SIGNER = "_a"
        private const val EXTRA_SATOCHIP_WALLET_TYPE = "_satochip_wallet_type"
    }
}

