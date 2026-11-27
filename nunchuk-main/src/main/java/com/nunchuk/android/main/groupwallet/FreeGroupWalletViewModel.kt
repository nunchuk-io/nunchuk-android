package com.nunchuk.android.main.groupwallet

import com.nunchuk.android.core.util.withAppLocale
import com.nunchuk.android.core.util.UiText
import android.app.Application
import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.compose.miniscript.ReplaceKeyData
import com.nunchuk.android.compose.miniscript.TimelockData
import com.nunchuk.android.core.domain.EnableGroupPlatformKeyUseCase
import com.nunchuk.android.core.domain.GetGroupDeviceUIDUseCase
import com.nunchuk.android.core.domain.HasSignerUseCase
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.domain.signer.GetSignerFromTapsignerMasterSignerByPathUseCase
import com.nunchuk.android.core.manager.NcToastManager
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.miniscript.ScriptNodeType
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.NfcXpubScan
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.nfcXpubScanFor
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.PendingSatochipXpub
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipXpubRequest
import com.nunchuk.android.core.satochip.ui.readXpub
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.util.isPlatformKey
import com.nunchuk.android.core.util.filterTaprootSigners
import com.nunchuk.android.core.util.isTaproot
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.listener.GroupDeleteListener
import com.nunchuk.android.listener.GroupOnlineListener
import com.nunchuk.android.listener.GroupSandboxListener
import com.nunchuk.android.main.R
import com.nunchuk.android.model.GroupSandbox
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.TimeLock
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.signer.SupportedSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.MiniscriptTimelockType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetNonStandardPathSignersUseCase
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.free.groupwallet.AddSignerToGroupUseCase
import com.nunchuk.android.usecase.free.groupwallet.CreateGroupSandboxUseCase
import com.nunchuk.android.usecase.free.groupwallet.CreateReplaceGroupUseCase
import com.nunchuk.android.usecase.free.groupwallet.DeleteGroupSandboxUseCase
import com.nunchuk.android.usecase.free.groupwallet.FinalizeGroupSandboxUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetFreeGroupWalletsUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetGroupOnlineUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetGroupSandboxUseCase
import com.nunchuk.android.usecase.free.groupwallet.RemoveSignerFromGroupUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerUseCase
import com.nunchuk.android.usecase.signer.GetSupportedSignersUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import com.nunchuk.android.usecase.signer.SetSlotOccupiedUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.internal.toLongOrDefault
import timber.log.Timber
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

const val KEY_NOT_SYNCED_NAME = "ADDED"

@HiltViewModel
class FreeGroupWalletViewModel @Inject constructor(
    private val getGroupSandboxUseCase: GetGroupSandboxUseCase,
    private val getAllSignersUseCase: GetAllSignersUseCase,
    private val enableGroupPlatformKeyUseCase: EnableGroupPlatformKeyUseCase,
    private val createGroupSandboxUseCase: CreateGroupSandboxUseCase,
    private val masterSignerMapper: MasterSignerMapper,
    private val singleSignerMapper: SingleSignerMapper,
    private val savedStateHandle: SavedStateHandle,
    private val addSignerToGroupUseCase: AddSignerToGroupUseCase,
    private val removeSignerFromGroupUseCase: RemoveSignerFromGroupUseCase,
    private val deleteGroupSandboxUseCase: DeleteGroupSandboxUseCase,
    private val getSignerUseCase: GetSignerUseCase,
    private val getGroupOnlineUseCase: GetGroupOnlineUseCase,
    private val pushEventManager: PushEventManager,
    private val getFreeGroupWalletsUseCase: GetFreeGroupWalletsUseCase,
    private val hasSignerUseCase: HasSignerUseCase,
    private val getSupportedSignersUseCase: GetSupportedSignersUseCase,
    private val getUnusedSignerFromMasterSignerV2UseCase: GetUnusedSignerFromMasterSignerV2UseCase,
    private val getCurrentIndexFromMasterSignerUseCase: GetCurrentIndexFromMasterSignerUseCase,
    private val getSignerFromMasterSignerByIndexUseCase: GetSignerFromMasterSignerByIndexUseCase,
    private val setSlotOccupiedUseCase: SetSlotOccupiedUseCase,
    private val getGroupDeviceUIDUseCase: GetGroupDeviceUIDUseCase,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val getSignerFromTapsignerMasterSignerByPathUseCase: GetSignerFromTapsignerMasterSignerByPathUseCase,
    private val createReplaceGroupUseCase: CreateReplaceGroupUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val finalizeGroupSandboxUseCase: FinalizeGroupSandboxUseCase,
    private val getScriptNodeFromMiniscriptTemplateUseCase: GetScriptNodeFromMiniscriptTemplateUseCase,
    private val application: Application,
    private val getChainSettingFlowUseCase: GetChainSettingFlowUseCase,
    private val getNonStandardPathSignersUseCase: GetNonStandardPathSignersUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
) : ViewModel() {
    val groupId: String
        get() = savedStateHandle.get<String>(FreeGroupWalletActivity.EXTRA_GROUP_ID).orEmpty()
    private val replaceWalletId: String
        get() = savedStateHandle.get<String>(FreeGroupWalletActivity.EXTRA_REPLACE_WALLET_ID)
            .orEmpty()
    private val actionType: FreeGroupActionType
        get() = savedStateHandle.get<FreeGroupActionType>(FreeGroupWalletActivity.EXTRA_ACTION_TYPE)
            ?: FreeGroupActionType.NONE

    private val _uiState = MutableStateFlow(FreeGroupWalletUiState())
    val uiState: StateFlow<FreeGroupWalletUiState> = _uiState.asStateFlow()
    private val singleSigners = mutableListOf<SingleSigner>()
    private val masterSigners = mutableListOf<MasterSigner>()
    private var deviceUID: String = ""
    private var addSignerJob: Job? = null
    private var wallet: Wallet? = null
    private var groupUpdateJob: Job? = null

    // Baseline map (key name -> original signer) for the replace sandbox, captured from the
    // sandbox's first load in replace mode (which holds the wallet's original keys). Used to
    // derive which keys have since been swapped (drives the "Replacing X" annotation).
    // TODO(native): for full cross-device correctness the baseline should come from the
    //  original wallet / sandbox metadata, so replacements made on other devices before this
    //  device first loads the sandbox are also flagged here.
    private var replaceOriginalNamedSigners: Map<String, SignerModel?> = emptyMap()

    // Same baseline as above but the raw SingleSigners, so a replaced key can be reverted to
    // its exact original signer + derivation path (see removeReplacedKey).
    private var replaceOriginalSingleSigners: Map<String, SingleSigner> = emptyMap()

    // Pending timelock changes (node idString -> ReplaceKeyData), kept separate from the
    // key-swap diff and merged into uiState.replaceKeyData so a sandbox refresh doesn't
    // clobber them.
    private val pendingTimelockReplacements = mutableMapOf<String, ReplaceKeyData>()

    // State variables for handling TapSigner caching during addSignerToGroupWithKeyName
    private var pendingAddSignerState: PendingAddSignerState? = null

    // The Satochip read waiting for its "New XPUB needed" scan, and what to do with the key.
    private var pendingSatochipXpub: PendingSatochipXpub? = null

    init {
        loadSigners()
        listenGroupSandbox()
        listenNonStandardPaths()
        listenGroupOnline()
        listenGroupDelete()
        if (replaceWalletId.isEmpty() && actionType == FreeGroupActionType.NONE) {
            if (groupId.isEmpty()) {
                createGroupSandbox()
            } else {
                getGroupOnline()
            }
        }
        if (replaceWalletId.isNotEmpty()) {
            detectReplaceTimelock(replaceWalletId)
        }
        viewModelScope.launch {
            pushEventManager.event.filterIsInstance<PushEvent.LocalUserSignerAdded>()
                .collect {
                    Timber.d("Pushing event: $it")
                    if (isMiniscriptWallet() && _uiState.value.currentKeyToAssign.isNotEmpty()) {
                        // For Miniscript wallets, add the signer to the specific key
                        val keyName = _uiState.value.currentKeyToAssign
                        Timber.tag(TAG)
                            .d("PushEvent: Adding signer to Miniscript key: $keyName")
                        val singleSigner = it.signer

                        // Check if this is key_x_y pattern with master signer
                        if (isKeyPatternXY(keyName) && singleSigner.toModel().isMasterSigner) {
                            Timber.tag(TAG)
                                .d("PushEvent: Handling key_x_y pattern for master signer")
                            addMasterSignerToRelatedKeysInGroup(singleSigner.toModel(), keyName)
                        } else {
                            Timber.tag(TAG)
                                .d("PushEvent: Calling addSignerToGroupWithKeyName for single key")
                            addSignerToGroupWithKeyName(singleSigner, keyName)
                        }

                        _uiState.update { state -> state.copy(currentKeyToAssign = "") }
                        // Reload signers to include the newly created one
                        loadSigners()
                    } else {
                        addSignerToGroup(it.signer)
                        // Reload signers to include the newly created one
                        loadSigners()
                    }
                }
        }
        viewModelScope.launch {
            getSupportedSignersUseCase(Unit).onSuccess { supportedTypes ->
                _uiState.update { it.copy(supportedTypes = supportedTypes) }
            }
        }
        viewModelScope.launch {
            getGroupDeviceUIDUseCase(Unit).onSuccess { uid ->
                deviceUID = uid
            }
        }
        viewModelScope.launch {
            while (isActive) {
                uiState.value.group?.let { group ->
                    updateOccupiedSlots(group)
                }
                delay(30.seconds.inWholeMilliseconds)
            }
        }
        viewModelScope.launch {
            getChainSettingFlowUseCase(Unit)
                .map { it.getOrDefault(Chain.MAIN) }
                .collect {
                    _uiState.update { state -> state.copy(isTestNet = it == Chain.TESTNET) }
                }
        }
    }

    private fun listenGroupOnline() {
        viewModelScope.launch {
            GroupOnlineListener.getGroupFlow().collect { groupOnline ->
                if (groupOnline.groupId == groupId) {
                    _uiState.update { it.copy(numberOfOnlineUsers = groupOnline.online) }
                }
            }
        }
    }

    private fun listenGroupSandbox() {
        groupUpdateJob = viewModelScope.launch {
            GroupSandboxListener.getGroupFlow().collect { groupSandbox ->
                Timber.tag(TAG).d("listenGroupSandbox: received groupId=${groupSandbox.id}")
                if (groupSandbox.id == groupId) {
                    if (groupSandbox.finalized) {
                        _uiState.update { it.copy(finalizedWalletId = groupSandbox.walletId) }
                    } else {
                        updateGroupSandbox(groupSandbox)
                    }
                }
            }
        }
    }

    private fun listenGroupDelete() {
        viewModelScope.launch {
            GroupDeleteListener.groupDeleteFlow.collect { it ->
                Timber.d("GroupDeleteListener $it")
                if (it == groupId) {
                    _uiState.update { it.copy(groupWalletUnavailable = true) }
                }
            }
        }
    }


    /**
     * Flags added keys whose BIP32 path isn't the standard one for this group's wallet (Figma F1,
     * requirements §07), rechecked whenever the keys, address type or wallet type change, so each
     * member sees the flag before anyone creates the wallet. Review wallet stays the final check.
     */
    private fun listenNonStandardPaths() {
        viewModelScope.launch {
            _uiState.map { state ->
                Triple(
                    state.group?.addressType,
                    state.group?.walletType,
                    (state.signers + state.namedSigners.values).filterNotNull()
                        .filter { it.fingerPrint.isNotEmpty() && it.name != KEY_NOT_SYNCED_NAME },
                )
            }
                .distinctUntilChanged()
                .collectLatest { (addressType, walletType, signers) ->
                    val keys = if (addressType == null || walletType == null ||
                        walletType == WalletType.SINGLE_SIG || signers.isEmpty()
                    ) {
                        emptySet()
                    } else {
                        getNonStandardPathSignersUseCase(
                            GetNonStandardPathSignersUseCase.Param(
                                signers = signers.map { it.toSingleSigner() },
                                addressType = addressType,
                                walletType = walletType,
                            )
                        ).getOrDefault(emptySet())
                    }
                    _uiState.update { it.copy(nonStandardPathKeys = keys) }
                }
        }
    }

    private fun loadSigners() {
        viewModelScope.launch {
            getAllSignersUseCase(false).onSuccess { pair ->
                val singleSigner = pair.second.filter { !it.type.isPlatformKey }
                singleSigners.apply {
                    clear()
                    addAll(singleSigner)
                }
                masterSigners.apply {
                    clear()
                    addAll(pair.first)
                }
                val signers = pair.first.filter { !it.type.isPlatformKey }
                    .map { signer ->
                        masterSignerMapper(signer)
                    } + singleSigner.map { signer -> signer.toModel() }
                _uiState.update { it.copy(allSigners = signers) }
            }
        }
    }

    fun createGroupSandbox() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val numOfGroups = getFreeGroupWalletsUseCase(Unit).getOrNull()?.size ?: 0
            val groupName = if (numOfGroups == 0) {
                application.withAppLocale().getString(R.string.nc_group_wallet)
            } else {
                application.withAppLocale().getString(R.string.nc_main_group_wallet_with_index, numOfGroups + 1)
            }

            val currentState = _uiState.value
            val scriptTemplate =
                if (currentState.miniscriptTemplate.isNotEmpty()) currentState.miniscriptTemplate else null

            createGroupSandboxUseCase(
                CreateGroupSandboxUseCase.Params(
                    groupName,
                    2,
                    3,
                    AddressType.NATIVE_SEGWIT,
                    scriptTemplate = scriptTemplate
                )
            ).onSuccess { groupSandbox ->
                savedStateHandle[FreeGroupWalletActivity.EXTRA_GROUP_ID] = groupSandbox.id
                updateGroupSandbox(groupSandbox)
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private fun getGroupOnline() {
        viewModelScope.launch {
            getGroupOnlineUseCase(groupId).onSuccess { groupOnline ->
                _uiState.update { it.copy(numberOfOnlineUsers = groupOnline) }
            }
        }
    }

    fun getGroupSandbox() {
        if (groupId.isNotEmpty()) {
            Timber.tag(TAG).d("getGroupSandbox: groupId=$groupId")
            viewModelScope.launch {
                _uiState.update { it.copy(isRefreshing = true) }
                getGroupSandboxUseCase(groupId).onSuccess { groupSandbox ->
                    savedStateHandle[FreeGroupWalletActivity.EXTRA_REPLACE_WALLET_ID] =
                        groupSandbox.replaceWalletId
                    updateGroupSandbox(groupSandbox)
                }.onFailure {
                    Timber.e("Failed to get group sandbox $it")
                    if (it is NCNativeException && it.message.contains("-7008")) {
                        Timber.d("Group not found, finish screen")
                        _uiState.update { state -> state.copy(isFinishScreen = true) }
                    }
                }
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    private suspend fun updateGroupSandbox(groupSandbox: GroupSandbox) {
        logGroupSandbox("updateGroupSandbox", groupSandbox)
        getSignerOldWallet(groupSandbox.replaceWalletId)
        val signers = mapSigners(groupSandbox.signers)

        // Load miniscript script node if this is a miniscript wallet
        if (groupSandbox.walletType == WalletType.MINISCRIPT && groupSandbox.miniscriptTemplate.isNotEmpty()) {
            loadMiniscriptScriptNode(groupSandbox.miniscriptTemplate, signers, groupSandbox)
        }

        // Extract namedOccupied key names for Miniscript wallets
        val namedOccupiedKeys = if (groupSandbox.walletType == WalletType.MINISCRIPT) {
            val keys = groupSandbox.namedOccupied.keys.toSet()
            keys
        } else {
            emptySet()
        }

        if (replaceWalletId.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    group = groupSandbox,
                    replaceSigners = signers,
                    isInReplaceMode = true,
                    miniscriptTemplate = groupSandbox.miniscriptTemplate,
                    namedOccupied = namedOccupiedKeys
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    group = groupSandbox,
                    signers = signers,
                    isInReplaceMode = false,
                    miniscriptTemplate = groupSandbox.miniscriptTemplate,
                    namedOccupied = namedOccupiedKeys
                )
            }
        }
        updateOccupiedSlots(groupSandbox)
    }

    /**
     * Dumps the raw group sandbox returned by libnunchuk so the assigned keys can be verified
     * (e.g. to confirm whether a key added on another device is present in namedSigners).
     */
    private fun logGroupSandbox(stage: String, groupSandbox: GroupSandbox) {
        Timber.tag(TAG).d(
            "[$stage] id=${groupSandbox.id} walletType=${groupSandbox.walletType} " +
                "m=${groupSandbox.m} n=${groupSandbox.n} replaceWalletId=${groupSandbox.replaceWalletId}"
        )
        Timber.tag(TAG).d(
            "[$stage] namedSigners(${groupSandbox.namedSigners.size})=" +
                groupSandbox.namedSigners.entries.joinToString(prefix = "[", postfix = "]") { (key, signer) ->
                    "$key -> xfp=${signer.masterFingerprint}, path=${signer.derivationPath}, " +
                        "name='${signer.name}', hasXpub=${signer.xpub.isNotEmpty()}"
                }
        )
        Timber.tag(TAG).d(
            "[$stage] signers(${groupSandbox.signers.size})=" +
                groupSandbox.signers.joinToString(prefix = "[", postfix = "]") { signer ->
                    "xfp=${signer.masterFingerprint}, path=${signer.derivationPath}"
                }
        )
        Timber.tag(TAG).d(
            "[$stage] namedOccupied=${groupSandbox.namedOccupied.keys} " +
                "platformKeySlots=${groupSandbox.platformKeySlots}"
        )
    }

    private suspend fun loadMiniscriptScriptNode(
        miniscriptTemplate: String,
        signers: List<SignerModel?>,
        groupSandbox: GroupSandbox
    ) {
        getScriptNodeFromMiniscriptTemplateUseCase(miniscriptTemplate).onSuccess { result ->
            // Compare the keys declared by the policy against the keys libnunchuk actually
            // returned in the sandbox, to spot keys added on another device that did not sync.
            val policyKeyNames = extractKeyNamesFromScriptNode(result.scriptNode)
            val returnedKeyNames = groupSandbox.namedSigners.keys
            Timber.tag(TAG).d("loadMiniscriptScriptNode: policy keys(${policyKeyNames.size})=$policyKeyNames")
            Timber.tag(TAG).d("loadMiniscriptScriptNode: sandbox namedSigners keys(${returnedKeyNames.size})=$returnedKeyNames")
            val missingFromSandbox = policyKeyNames.filterNot { returnedKeyNames.contains(it) }
            if (missingFromSandbox.isNotEmpty()) {
                Timber.tag(TAG)
                    .w("loadMiniscriptScriptNode: keys in policy but MISSING from sandbox namedSigners (not returned by libnunchuk)=$missingFromSandbox")
            }

            // Create scriptNodeMuSig if keyPath.size > 1
            val scriptNodeMuSig = if (result.keyPath.size > 1) {
                ScriptNode(
                    id = listOf(1),
                    type = ScriptNodeType.MUSIG.name,
                    keys = result.keyPath,
                    subs = emptyList(),
                    k = 0,
                    data = byteArrayOf(),
                    timeLock = null
                )
            } else null

            // Create signer map from named signers
            val signerMap =
                createSignerMapFromNamedSigners(signers, result.scriptNode, groupSandbox)

            Timber.tag(TAG)
                .d("loadMiniscriptScriptNode: Updating UI namedSigners=${signerMap.map { "${it.key} -> ${it.value?.fingerPrint}:${it.value?.derivationPath}" }}")
            val unmappedKeys = signerMap.filterValues { it == null }.keys
            if (unmappedKeys.isNotEmpty()) {
                Timber.tag(TAG).w("loadMiniscriptScriptNode: keys with no signer after mapping=$unmappedKeys")
            }

            // Only in the replace flow: every policy key originally had a signer, so a key with
            // no master fingerprint is one held by another participant whose data hasn't synced
            // to this device yet -> render "Waiting to join" instead of an "Add" slot.
            // (Platform-key slots are excluded.) In the create flow a blank key is an empty slot
            // to "Add", so this stays disabled there.
            val waitingToJoinKeys = if (replaceWalletId.isNotEmpty()) {
                groupSandbox.namedSigners
                    .filter { (keyName, signer) ->
                        signer.masterFingerprint.isEmpty() &&
                            !groupSandbox.platformKeySlots.contains(keyName)
                    }
                    .keys
            } else {
                emptySet()
            }
            if (waitingToJoinKeys.isNotEmpty()) {
                Timber.tag(TAG).d("loadMiniscriptScriptNode: waiting-to-join keys=$waitingToJoinKeys")
            }

            if (replaceWalletId.isNotEmpty() &&
                replaceOriginalNamedSigners.isEmpty() &&
                signerMap.values.any { it != null }
            ) {
                // First load of the replace sandbox holds the wallet's original keys.
                replaceOriginalNamedSigners = signerMap
                replaceOriginalSingleSigners = groupSandbox.namedSigners.toMap()
            }

            _uiState.update {
                it.copy(
                    scriptNode = result.scriptNode,
                    keyPath = result.keyPath,
                    scriptNodeMuSig = scriptNodeMuSig,
                    namedSigners = signerMap,
                    waitingToJoinKeys = waitingToJoinKeys,
                    replaceKeyData = if (replaceWalletId.isNotEmpty()) {
                        deriveReplaceKeyData(signerMap) + pendingTimelockReplacements
                    } else {
                        emptyMap()
                    }
                )
            }

        }.onFailure { error ->
            Timber.tag(TAG).e("Failed to load miniscript script node: $error")
        }
    }

    private suspend fun createSignerMapFromNamedSigners(
        signers: List<SignerModel?>,
        scriptNode: ScriptNode,
        groupSandbox: GroupSandbox
    ): Map<String, SignerModel?> {
        val signerMap = mutableMapOf<String, SignerModel?>()
        val platformKeySlots = groupSandbox.platformKeySlots.toSet()
        val miniscriptAssignedKeyOrder = buildMiniscriptAssignedKeyOrder(
            namedSigners = groupSandbox.namedSigners,
            platformKeySlots = platformKeySlots
        )

        if (groupSandbox.walletType == WalletType.MINISCRIPT && groupSandbox.namedSigners.isNotEmpty()) {
            groupSandbox.namedSigners.forEach { (keyName, singleSigner) ->
                if (platformKeySlots.contains(keyName)) {
                    signerMap[keyName] = createPlatformKeySignerModel(keyName)
                    return@forEach
                }
                if (singleSigner.masterFingerprint.isNotEmpty() && singleSigner.xpub.isNotEmpty()) {
                    val existingSigner =
                        signers.find {
                            it?.fingerPrint == singleSigner.masterFingerprint &&
                                    it.derivationPath == singleSigner.derivationPath
                        } ?: signers.find { it?.fingerPrint == singleSigner.masterFingerprint }

                    val model = singleSignerMapper(singleSigner)
                    var signerModel =
                        if (existingSigner != null && existingSigner.name.isNotEmpty()) {
                            model.copy(
                                name = existingSigner.name,
                                isVisible = existingSigner.isVisible
                            )
                        } else {
                            model
                        }

                    val keyOrder = miniscriptAssignedKeyOrder[keyName]
                    if (keyOrder != null && signerModel.isVisible.not()) {
                        signerModel = signerModel.copy(name = application.withAppLocale().getString(R.string.nc_key_with_index, "#$keyOrder"))
                    }

                    signerMap[keyName] = signerModel
                } else {
                    signerMap[keyName] = null
                }
            }
        } else {
            val keyNames = extractKeyNamesFromScriptNode(scriptNode)
            keyNames.forEachIndexed { index, keyName ->
                if (platformKeySlots.contains(keyName)) {
                    signerMap[keyName] = createPlatformKeySignerModel(keyName)
                } else if (index < signers.size) {
                    signerMap[keyName] = signers[index]
                } else {
                    signerMap[keyName] = null
                }
            }
        }

        return signerMap
    }

    private fun buildMiniscriptAssignedKeyOrder(
        namedSigners: Map<String, SingleSigner>,
        platformKeySlots: Set<String>
    ): Map<String, Int> {
        val assignedKeyNames = namedSigners
            .filter { (keyName, signer) ->
                platformKeySlots.contains(keyName).not() &&
                        signer.masterFingerprint.isNotEmpty() &&
                        signer.xpub.isNotEmpty()
            }
            .keys
            .sortedWith(compareByKeyName())

        return assignedKeyNames.mapIndexed { index, keyName ->
            keyName to index.inc()
        }.toMap()
    }

    private fun compareByKeyName(): Comparator<String> = Comparator { first, second ->
        val firstMatch = KEY_NAME_PATTERN.matchEntire(first)
        val secondMatch = KEY_NAME_PATTERN.matchEntire(second)

        when {
            firstMatch != null && secondMatch != null -> {
                val firstX = firstMatch.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
                val firstY = firstMatch.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE
                val secondX = secondMatch.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
                val secondY = secondMatch.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE

                when {
                    firstX != secondX -> firstX.compareTo(secondX)
                    firstY != secondY -> firstY.compareTo(secondY)
                    else -> first.compareTo(second)
                }
            }

            firstMatch != null -> -1
            secondMatch != null -> 1
            else -> first.compareTo(second)
        }
    }

    private fun createPlatformKeySignerModel(keyName: String): SignerModel {
        return SignerModel(
            id = "platform_key_$keyName",
            name = application.withAppLocale().getString(com.nunchuk.android.core.R.string.nc_server_key),
            derivationPath = "",
            fingerPrint = "platform_key_$keyName",
            type = SignerType.PLATFORM,
            isVisible = true,
            isMasterSigner = false,
        )
    }

    private fun extractKeyNamesFromScriptNode(node: ScriptNode): List<String> {
        val keyNames = mutableListOf<String>()

        keyNames.addAll(node.keys)

        node.subs.forEach { subNode ->
            keyNames.addAll(extractKeyNamesFromScriptNode(subNode))
        }

        return keyNames
    }

    private suspend fun mapSigners(
        signers: List<SingleSigner>,
        keepOfflineSignerInfo: Boolean = false,
    ) =
        signers.mapIndexed { index, groupSigner ->
            groupSigner.takeIf { it.masterFingerprint.isNotEmpty() || it.name == KEY_NOT_SYNCED_NAME }
                ?.let { signer ->
                    if (hasSignerUseCase(signer).getOrNull() == true) {
                        singleSignerMapper(getSignerUseCase(signer).getOrThrow()).copy(isVisible = true)
                    } else if (groupSigner.name == KEY_NOT_SYNCED_NAME) {
                        groupSigner.toModel().copy(isVisible = false)
                    } else {
                        val offlineSigner = groupSigner.toModel().copy(isVisible = false)
                        if (keepOfflineSignerInfo) {
                            offlineSigner
                        } else {
                            offlineSigner.copy(name = application.withAppLocale().getString(R.string.nc_key_with_index, "#${index.inc()}"))
                        }
                    }
                }
        }

    private fun updateOccupiedSlots(groupSandbox: GroupSandbox) {
        val currentTimeInSeconds = System.currentTimeMillis() / 1000
        val timeout = 5.minutes.inWholeSeconds

        if (isMiniscriptWallet()) {
            val namedOccupiedKeys =
                groupSandbox.namedOccupied.mapNotNull { (keyName, occupiedData) ->
                    // occupiedData is a tuple (deviceId, timestamp) - we need to check if it's from another device and not expired
                    val deviceId = occupiedData.first.toString()
                    val timestamp = occupiedData.second.toLongOrDefault(0)
                    if (deviceId != deviceUID && timestamp + timeout > currentTimeInSeconds) {
                        keyName
                    } else {
                        null
                    }
                }.toSet()

            _uiState.update {
                it.copy(
                    occupiedSlotsIndex = emptySet(),
                    namedOccupied = namedOccupiedKeys
                )
            }
        } else {
            // For regular wallets, handle occupiedSlots array
            val occupiedSlots =
                groupSandbox.occupiedSlots.mapIndexedNotNull { index, occupiedSlot ->
                    if (occupiedSlot != null && occupiedSlot.deviceId.toString() != deviceUID && occupiedSlot.time + timeout > currentTimeInSeconds) {
                        index
                    } else {
                        null
                    }
                }.toSet()

            _uiState.update {
                it.copy(
                    occupiedSlotsIndex = occupiedSlots,
                    namedOccupied = emptySet()
                )
            }
        }
    }

    fun setCurrentSignerIndex(index: Int) {
        savedStateHandle[CURRENT_SIGNER_INDEX] = index
    }

    fun setCurrentSigner(signer: SignerModel) {
        savedStateHandle[CURRENT_SIGNER] = signer
    }

    fun addSignerToGroup(signer: SingleSigner) {
        addSignerJob = viewModelScope.launch {
            val index = savedStateHandle.get<Int>(CURRENT_SIGNER_INDEX) ?: return@launch
            Timber.d("Add signer to group $signer at index $index")
            val existingSigners = getWalletSigners()
            if (existingSigners.any { it.fingerPrint == signer.masterFingerprint }) {
                _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_key_already_in_wallet)) }
                return@launch
            }
            addSignerToGroup(signer, index)
        }
    }

    private suspend fun addSignerToGroup(signer: SingleSigner, index: Int) {
        _uiState.update { it.copy(isLoading = true) }
        addSignerToGroupUseCase(
            AddSignerToGroupUseCase.Params(
                groupId,
                signer,
                index
            )
        ).onSuccess {
            updateGroupSandbox(it)
        }.onFailure { error ->
            Timber.e("Failed to add signer to group $error")
            _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
        }
        _uiState.update { it.copy(isLoading = false) }
    }

    fun removeSignerFromGroup(index: Int) {
        viewModelScope.launch {
            val isInReplace = wallet != null
            if (isInReplace) {
                wallet?.signers?.getOrNull(index)?.let {
                    addSignerToGroup(it, index)
                }
            } else {
                _uiState.update { it.copy(isLoading = true) }
                removeSignerFromGroupUseCase(
                    RemoveSignerFromGroupUseCase.Params(
                        groupId,
                        index
                    )
                ).onSuccess {
                    updateGroupSandbox(it)
                }.onFailure { error ->
                    Timber.e("Failed to remove signer from group $error")
                    _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
                }
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun deleteGroupSandbox() {
        viewModelScope.launch {
            deleteGroupSandboxUseCase(groupId).onSuccess {
                _uiState.update { it.copy(isFinishScreen = true, group = null) }
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
            }
        }
    }

    fun enableGroupPlatformKey(names: List<String> = emptyList()) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val resolvedNames = if (isMiniscriptWallet()) {
                val existingPlatformKeyNames = _uiState.value.group?.platformKeySlots.orEmpty()
                val currentKeyName = _uiState.value.currentKeyToAssign.takeIf { it.isNotEmpty() }
                (existingPlatformKeyNames + names + listOfNotNull(currentKeyName))
                    .distinct()
            } else {
                names
            }
            enableGroupPlatformKeyUseCase(
                EnableGroupPlatformKeyUseCase.Params(
                    groupId = groupId,
                    names = resolvedNames,
                )
            ).onSuccess { groupSandbox ->
                updateGroupSandbox(groupSandbox)
                NcToastManager.scheduleShowMessage(
                    application.withAppLocale().getString(R.string.nc_new_platform_key_added)
                )
            }.onFailure { error ->
                if (isMiniscriptWallet()) {
                    setSlotOccupied(false)
                }
                _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun onPlatformKeyPoliciesUpdated(groupSandbox: GroupSandbox) {
        viewModelScope.launch {
            updateGroupSandbox(groupSandbox)
        }
    }

    fun markMessageHandled() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun getSuggestedSigners(): List<SupportedSigner> {
        return _uiState.value.let { state ->
            state.supportedTypes.filterTaprootSigners(state.group?.addressType, WalletType.MULTI_SIG)
        }
    }

    fun addExistingSigner(signer: SignerModel) {
        val addressType = _uiState.value.group?.addressType ?: return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            if (signer.isMasterSigner) {
                val masterSigner =
                    masterSigners.find { it.id == signer.fingerPrint } ?: return@launch
                getUnusedSignerFromMasterSignerV2UseCase(
                    GetUnusedSignerFromMasterSignerV2UseCase.Params(
                        masterSigner,
                        WalletType.MULTI_SIG,
                        addressType
                    )
                ).onSuccess { singleSigner ->
                    Timber.d("Unused signer $singleSigner")
                    addSignerToGroup(singleSigner)
                }.onFailure { error ->
                    Timber.e("Failed to add signer to group $error")
                    if (nfcXpubScanFor(masterSigner.type, error) == NfcXpubScan.SATOCHIP) {
                        requestSatochipNextAccount(masterSigner.id, addressType) { addSignerToGroup(it) }
                    } else {
                        _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
                    }
                }
            } else {
                val singleSigner = singleSigners.find {
                    it.masterFingerprint == signer.fingerPrint &&
                            it.derivationPath == signer.derivationPath
                } ?: return@launch
                addSignerToGroup(singleSigner)
            }
        }
        _uiState.update { it.copy(isLoading = false) }
    }

    fun setSlotOccupied(value: Boolean) {
        if (addSignerJob?.isActive == true) return
        viewModelScope.launch {
            if (isMiniscriptWallet()) {
                if (value) {
                    // Setting slot as occupied - use the current key being assigned
                    val currentKey = _uiState.value.currentKeyToAssign
                    if (currentKey.isNotEmpty()) {
                        setSlotOccupiedUseCase(
                            SetSlotOccupiedUseCase.Params(
                                groupId = groupId,
                                index = -1, // Use -1 for Miniscript since we use keyName
                                value = value,
                                keyName = currentKey
                            )
                        ).onSuccess {
                            // Slot occupied successfully
                        }.onFailure {
                            Timber.tag(TAG)
                                .e("Failed to set Miniscript slot occupied for key '$currentKey': $it")
                        }
                    }
                } else {
                    // Clearing slot occupied - only clear if we have a current key or if we're in a state where we need to clear
                    val currentKey = _uiState.value.currentKeyToAssign
                    if (currentKey.isNotEmpty()) {
                        // Clear slot occupied for the specific key that was being assigned
                        setSlotOccupiedUseCase(
                            SetSlotOccupiedUseCase.Params(
                                groupId = groupId,
                                index = -1,
                                value = false,
                                keyName = currentKey
                            )
                        ).onSuccess {
                            // Slot cleared successfully
                        }.onFailure {
                            Timber.tag(TAG)
                                .e("Failed to clear slot occupied for Miniscript key '$currentKey': $it")
                        }
                    }
                }
            } else {
                // For non-Miniscript wallets, use the numeric index
                val index = savedStateHandle.get<Int>(CURRENT_SIGNER_INDEX) ?: return@launch
                setSlotOccupiedUseCase(
                    SetSlotOccupiedUseCase.Params(
                        groupId = groupId,
                        index = index,
                        value = value
                    )
                ).onSuccess {
                    Timber.d("Slot $index is occupied: $value")
                }.onFailure {
                    Timber.e("Failed to set slot occupied $it")
                }
            }
        }
    }

    fun changeBip32Path(masterSignerId: String, newPath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Params(
                    masterSignerId, newPath
                )
            ).onSuccess { singleSigner ->
                if (isMiniscriptWallet()) {
                    // For Miniscript wallets, use the current key assignment
                    val currentKey = _uiState.value.currentKeyToAssign

                    if (currentKey.isNotEmpty()) {
                        addSignerToGroupWithKeyName(
                            singleSigner,
                            currentKey,
                            skipConflictCheck = true
                        )
                    } else {
                        _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_no_key_selected_for_path_change)) }
                    }
                } else {
                    val index = savedStateHandle.get<Int>(CURRENT_SIGNER_INDEX) ?: return@launch
                    addSignerToGroup(singleSigner, index)
                }
            }.onFailure { error ->
                val scan = nfcXpubScanFor(masterSignerType(masterSignerId), error)
                if (scan != NfcXpubScan.NONE) {
                    savedStateHandle[NEW_PATH] = newPath

                    if (isMiniscriptWallet()) {
                        // For Miniscript, we need to store the signer model and current key for caching
                        val currentKey = _uiState.value.currentKeyToAssign

                        if (currentKey.isNotEmpty()) {
                            // Find the signer model from the current namedSigners
                            val currentSigner = _uiState.value.namedSigners[currentKey]
                            if (currentSigner != null) {
                                val pendingState = PendingAddSignerState(
                                    signerModel = currentSigner,
                                    keyName = currentKey,
                                    relatedKeys = listOf(currentKey), // Only the current key
                                    currentIndex = 0,
                                    processedKeyIndex = 0
                                )
                                pendingAddSignerState = pendingState
                                _uiState.update { it.copy(pendingAddSignerState = pendingState) }
                                requestXpubScan(scan, SatochipXpubRequest(masterSignerId, groupAddressType(), path = newPath))
                            } else {
                                _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_signer_not_found_for_path_change)) }
                            }
                        } else {
                            _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_no_key_selected_for_path_change)) }
                        }
                    } else if (scan == NfcXpubScan.SATOCHIP) {
                        // Like the cached case above: the key at the new path replaces the slot's key.
                        val request = SatochipXpubRequest(masterSignerId, groupAddressType(), path = newPath)
                        requestSatochipXpub(request) { signer ->
                            savedStateHandle.get<Int>(CURRENT_SIGNER_INDEX)?.let { addSignerToGroup(signer, it) }
                        }
                    } else {
                        _uiState.update { it.copy(requestCacheTapSignerXpubEvent = true) }
                    }
                } else {
                    _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
                }
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun resetRequestCacheTapSignerXpub() {
        _uiState.update { it.copy(requestCacheTapSignerXpubEvent = false) }
    }

    fun resetRequestSatochipXpub() {
        _uiState.update { it.copy(requestSatochipXpubEvent = false) }
    }

    private fun masterSignerType(masterSignerId: String): SignerType? =
        masterSigners.find { it.id == masterSignerId }?.type

    private fun groupAddressType(): AddressType = _uiState.value.group?.addressType ?: AddressType.TAPROOT

    /**
     * Asks for the scan [scan] names. A TAPSIGNER reads [NEW_PATH] with its CVC; a Satochip reads
     * [request] with its PIN. Both then continue through [resumeAfterXpubRead].
     */
    private fun requestXpubScan(scan: NfcXpubScan, request: SatochipXpubRequest) {
        when (scan) {
            NfcXpubScan.TAPSIGNER -> _uiState.update { it.copy(requestCacheTapSignerXpubEvent = true) }
            NfcXpubScan.SATOCHIP -> requestSatochipXpub(request) { resumeAfterXpubRead(it) }
            NfcXpubScan.NONE -> Unit
        }
    }

    /** A Satochip key with no unused account cached: the scan reads the account after the last used one. */
    private suspend fun requestSatochipNextAccount(
        masterSignerId: String,
        addressType: AddressType,
        onRead: suspend (SingleSigner) -> Unit,
    ) {
        getCurrentSignerIndexUseCase(
            GetCurrentSignerIndexUseCase.Param(masterSignerId, WalletType.MULTI_SIG, addressType)
        ).onSuccess { lastUsed ->
            val request = SatochipXpubRequest(masterSignerId, addressType, index = lastUsed.coerceAtLeast(-1) + 1)
            requestSatochipXpub(request, onRead)
        }.onFailure { error ->
            _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
        }
    }

    private fun requestSatochipXpub(request: SatochipXpubRequest, onRead: suspend (SingleSigner) -> Unit) {
        Timber.tag(TAG).d("Satochip xpub needed: index=${request.index}, path=${request.path}")
        pendingSatochipXpub = PendingSatochipXpub(request, onRead)
        _uiState.update { it.copy(requestSatochipXpubEvent = true, isLoading = false) }
    }

    /** Cancel on the "New XPUB needed" prompt: nothing is added. */
    fun cancelSatochipXpub() {
        clearPendingXpubRead()
    }

    private fun clearPendingXpubRead() {
        pendingSatochipXpub = null
        pendingAddSignerState = null
        _uiState.update { it.copy(pendingAddSignerState = null) }
    }

    /**
     * The scan of the "New XPUB needed" prompt for a Satochip key: reads the pending account or
     * path from the card (refusing another card), then continues adding the key. A wrong PIN asks
     * again and scans again with the same request.
     */
    fun getSatochipXpub(isoDep: IsoDep, controller: SatochipNfcController) {
        val pending = pendingSatochipXpub ?: run {
            controller.onFailure(SatochipException.CardLost())
            return
        }
        viewModelScope.launch {
            when (val result = getSatochipSignerUseCase.readXpub(isoDep, controller, pending.request)) {
                is SatochipActionResult.Success -> {
                    pendingSatochipXpub = null
                    pending.onRead(result.value)
                }

                SatochipActionResult.Handled -> Unit
                is SatochipActionResult.Failed -> {
                    clearPendingXpubRead()
                    val message = result.messageRes?.let { UiText.resource(it) }
                        ?: UiText.Dynamic(result.error.message.orUnknownError())
                    _uiState.update { it.copy(errorMessage = message, isLoading = false) }
                }
            }
        }
    }

    /**
     * Continues after the xpub of a pending account or path was read off the card: a miniscript
     * path change swaps the key, a miniscript add resumes where it stopped, anything else adds
     * the key to the current slot.
     */
    private fun resumeAfterXpubRead(newSigner: SingleSigner) {
        val pendingState = pendingAddSignerState
        if (pendingState == null) {
            addSignerToGroup(newSigner)
            return
        }
        if (_uiState.value.namedSigners[pendingState.keyName] != null) {
            resumePathChangeProcess(newSigner)
        } else {
            resumeAddSignerProcess()
        }
    }

    fun cacheTapSignerXpub(isoDep: IsoDep?, cvc: String) {
        // Check if this is for Miniscript flow (pending state exists)
        if (pendingAddSignerState != null) {
            handleMiniscriptTapSignerCaching(isoDep, cvc)
            return
        }

        // Original flow for non-Miniscript operations
        val signer = savedStateHandle.get<SignerModel>(CURRENT_SIGNER) ?: return
        val newPath = savedStateHandle.get<String>(NEW_PATH) ?: return
        isoDep ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            getSignerFromTapsignerMasterSignerByPathUseCase(
                GetSignerFromTapsignerMasterSignerByPathUseCase.Data(
                    isoDep = isoDep,
                    masterSignerId = signer.id,
                    path = newPath,
                    cvc = cvc
                )
            ).onSuccess { newSigner ->
                addSignerToGroup(newSigner)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = UiText.Dynamic(error.message.orUnknownError()),
                        isLoading = false
                    )
                }
            }
        }
    }

    private fun handleMiniscriptTapSignerCaching(isoDep: IsoDep?, cvc: String) {
        val pendingState = pendingAddSignerState ?: return
        val signerModel = pendingState.signerModel
        val newPath = savedStateHandle.get<String>(NEW_PATH) ?: return

        isoDep ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            // For Miniscript, we need to cache the XPUB using the stored path
            getSignerFromTapsignerMasterSignerByPathUseCase(
                GetSignerFromTapsignerMasterSignerByPathUseCase.Data(
                    isoDep = isoDep,
                    masterSignerId = signerModel.fingerPrint,
                    path = newPath,
                    cvc = cvc
                )
            ).onSuccess { newSigner ->
                resumeAfterXpubRead(newSigner)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = UiText.Dynamic(error.message.orUnknownError()),
                        isLoading = false,
                        requestCacheTapSignerXpubEvent = false,
                        pendingAddSignerState = null
                    )
                }
                pendingAddSignerState = null
            }
        }
    }

    fun createReplaceGroup() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            createReplaceGroupUseCase(replaceWalletId).onSuccess {
                savedStateHandle[FreeGroupWalletActivity.EXTRA_GROUP_ID] = it.id
                updateGroupSandbox(it)
                getSignerOldWallet(replaceWalletId)
                _uiState.update { state -> state.copy(isCreatedReplaceGroup = true) }
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private suspend fun getSignerOldWallet(walletId: String) {
        if (walletId.isEmpty()) return
        if (wallet != null) return
        getWalletDetail2UseCase(walletId).onSuccess { wallet ->
            this.wallet = wallet
            val signers = mapSigners(wallet.signers, keepOfflineSignerInfo = true)
            _uiState.update { it.copy(signers = signers) }
        }
    }

    fun resetReplaceGroup() {
        _uiState.update { it.copy(isCreatedReplaceGroup = false) }
    }

    /**
     * Detects whether the wallet being replaced has a timelock, which selects the replace
     * intro screen variant ("Replace key" vs. "Replace key or change timelock").
     */
    private fun detectReplaceTimelock(walletId: String) {
        viewModelScope.launch {
            getWalletDetail2UseCase(walletId).onSuccess { wallet ->
                if (wallet.miniscript.isEmpty()) return@onSuccess
                getScriptNodeFromMiniscriptTemplateUseCase(wallet.miniscript).onSuccess { result ->
                    _uiState.update {
                        it.copy(isReplaceKeyWithTimelock = hasMiniscriptTimelock(result.scriptNode))
                    }
                }.onFailure {
                    Timber.tag(TAG)
                        .e("Failed to parse original miniscript for replace: $it")
                }
            }.onFailure {
                Timber.tag(TAG)
                    .e("Failed to load original wallet for replace: $it")
            }
        }
    }

    private fun hasMiniscriptTimelock(root: ScriptNode?): Boolean {
        root ?: return false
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

    /**
     * Diffs the current sandbox named signers against the original wallet's keys to build the
     * per-key replacement info. A key counts as "replaced" when its assigned signer
     * (fingerprint + derivation path) differs from the original.
     */
    private fun deriveReplaceKeyData(
        currentNamedSigners: Map<String, SignerModel?>
    ): Map<String, ReplaceKeyData> {
        if (replaceOriginalNamedSigners.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, ReplaceKeyData>()
        currentNamedSigners.forEach { (keyName, current) ->
            val original = replaceOriginalNamedSigners[keyName] ?: return@forEach
            val isReplaced = current != null &&
                    (current.fingerPrint != original.fingerPrint ||
                            current.derivationPath != original.derivationPath)
            if (isReplaced) {
                result[keyName] = ReplaceKeyData(
                    originalSigner = original,
                    replacedSigner = current,
                )
            }
        }
        return result
    }

    /**
     * Reverts a replaced key back to the wallet's exact original signer (fingerprint +
     * derivation path), bypassing the "find unused account index" path so the original BIP32
     * path is restored faithfully and the key no longer shows as replaced.
     * TODO(native): confirm NunchukNativeSdk supports restoring a replaced key in a miniscript
     *  replace group, including when the original signer is not present on this device.
     */
    fun removeReplacedKey(keyName: String) {
        val original = replaceOriginalSingleSigners[keyName] ?: return
        viewModelScope.launch {
            addSignerToGroupWithKeyName(original, keyName, skipConflictCheck = true)
        }
    }

    /**
     * Records a pending timelock change for a node. Drives the changed timelock + green
     * "Replacing existing timelock" annotation in the tree. Stored separately from the
     * key-swap diff and merged into uiState.replaceKeyData.
     * TODO(native): apply the resulting miniscript template to the group sandbox before
     *  finalize, so other devices and the created wallet pick up the timelock change.
     */
    fun updateTimelockReplaceData(originalNode: ScriptNode, timelockData: TimelockData) {
        val newType = when (timelockData.timelockType) {
            MiniscriptTimelockType.ABSOLUTE -> ScriptNodeType.AFTER.name
            MiniscriptTimelockType.RELATIVE -> ScriptNodeType.OLDER.name
        }
        val replacedNode = ScriptNode(
            id = originalNode.id,
            type = newType,
            keys = originalNode.keys,
            subs = originalNode.subs,
            k = originalNode.k,
            data = originalNode.data,
            timeLock = TimeLock(
                value = timelockData.value,
                based = timelockData.timeUnit,
                type = timelockData.timelockType,
            ),
        )
        pendingTimelockReplacements[originalNode.idString] = ReplaceKeyData(
            originalTimeLock = originalNode,
            replacedTimeLock = replacedNode,
        )
        refreshReplaceKeyData()
    }

    fun removeReplacedTimelock(nodeId: String) {
        pendingTimelockReplacements.remove(nodeId)
        refreshReplaceKeyData()
    }

    private fun refreshReplaceKeyData() {
        _uiState.update {
            it.copy(replaceKeyData = deriveReplaceKeyData(it.namedSigners) + pendingTimelockReplacements)
        }
    }

    fun finalizeGroup(group: GroupSandbox) {
        viewModelScope.launch {
            groupUpdateJob?.cancel()
            finalizeGroupSandboxUseCase(
                FinalizeGroupSandboxUseCase.Params(
                    groupId = group.id,
                    signerIndexes = if (group.addressType.isTaproot()) (0 until group.m).toSet() else emptySet()
                )
            ).onSuccess { group ->
                _uiState.update { it.copy(finalizeGroup = group, group = group) }
            }.onFailure { error ->
                // listen group sandbox again
                listenGroupSandbox()
                _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
            }
        }
    }

    fun getWallet() = wallet

    fun markFinalizeGroupHandled() {
        _uiState.update { it.copy(finalizeGroup = null) }
    }

    fun getWalletSigners(): List<SignerModel> = _uiState.value.signers.filterNotNull()

    // Key action methods for Miniscript
    fun setCurrentKeyToAssign(keyName: String) {
        _uiState.update { it.copy(currentKeyToAssign = keyName) }
    }

    fun addExistingSignerForKey(signer: SignerModel, keyName: String) {
        val addressType = _uiState.value.group?.addressType
        if (addressType == null) {
            return
        }

        // For master signers, we don't need to check for existing keys since they can be used across multiple positions
        if (!signer.isMasterSigner) {
            // Check if this signer fingerprint is already used in other keys (only for single signers)
            val isSignerAlreadyUsed =
                checkIfSignerAlreadyUsed(signer.fingerPrint, keyName, signer.isMasterSigner)
            if (isSignerAlreadyUsed) {
                _uiState.update {
                    it.copy(
                        event = FreeGroupWalletEvent.ShowDuplicateSignerWarning(signer, keyName)
                    )
                }
                return
            }
        }

        proceedWithAddingSignerForKey(signer, keyName)
    }

    private fun proceedWithAddingSignerForKey(signer: SignerModel, keyName: String) {
        val addressType = _uiState.value.group?.addressType
        if (addressType == null) {
            Timber.tag(TAG)
                .e("proceedWithAddingSignerForKey: addressType is null, returning")
            return
        }

        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            if (signer.isMasterSigner) {
                val masterSigner = masterSigners.find { it.id == signer.fingerPrint }
                if (masterSigner == null) {
                    Timber.tag(TAG)
                        .e("proceedWithAddingSignerForKey: Master signer not found with id=${signer.fingerPrint}")
                    _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_master_signer_not_found)) }
                    return@launch
                }

                getUnusedSignerFromMasterSignerV2UseCase(
                    GetUnusedSignerFromMasterSignerV2UseCase.Params(
                        masterSigner,
                        WalletType.MULTI_SIG,
                        addressType
                    )
                ).onSuccess { singleSigner ->
                    addUnusedMasterSignerForKey(singleSigner, keyName)
                }.onFailure { error ->
                    Timber.tag(TAG)
                        .e("proceedWithAddingSignerForKey: Failed to get unused signer: $error")
                    if (nfcXpubScanFor(masterSigner.type, error) == NfcXpubScan.SATOCHIP) {
                        requestSatochipNextAccount(masterSigner.id, addressType) {
                            addUnusedMasterSignerForKey(it, keyName)
                        }
                    } else {
                        _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
                    }
                }
            } else {
                val singleSigner = singleSigners.find {
                    it.masterFingerprint == signer.fingerPrint &&
                            it.derivationPath == signer.derivationPath
                }
                if (singleSigner == null) {
                    Timber.tag(TAG)
                        .e("proceedWithAddingSignerForKey: Single signer not found with fingerPrint=${signer.fingerPrint}, derivationPath=${signer.derivationPath}")
                    _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_single_signer_not_found)) }
                    return@launch
                }

                // For Miniscript wallets, check if signer already exists in group
                if (isMiniscriptWallet()) {
                    val existingSignerInGroup = _uiState.value.group?.signers?.find {
                        it.masterFingerprint == singleSigner.masterFingerprint
                    }

                    if (existingSignerInGroup != null) {
                        // Signer already exists in group, just assign to key position
                        assignExistingSignerToKeyPosition(singleSigner.toModel(), keyName)
                    } else {
                        // Signer doesn't exist in group, need to add it
                        addSignerToGroupWithKeyName(singleSigner, keyName)
                    }
                } else {
                    // For non-Miniscript wallets, always add signer to group
                    addSignerToGroupWithKeyName(singleSigner, keyName)
                }
            }
        }
        _uiState.update { it.copy(isLoading = false) }
    }

    /** Puts the unused account of a master key in [keyName] (and, for `key_x_y`, its related keys). */
    private suspend fun addUnusedMasterSignerForKey(singleSigner: SingleSigner, keyName: String) {
        if (isMiniscriptWallet() && isKeyPatternXY(keyName) && singleSigner.toModel().isMasterSigner) {
            addMasterSignerToRelatedKeysInGroup(singleSigner.toModel(), keyName)
        } else {
            addSignerToGroupWithKeyName(singleSigner, keyName)
        }
    }

    private fun checkIfSignerAlreadyUsed(
        fingerPrint: String,
        excludeKeyName: String,
        isMasterSigner: Boolean
    ): Boolean {
        val currentSigners = _uiState.value.namedSigners

//        // For master signers with key pattern key_x_y, check if the fingerprint is used outside the related keys group
        if (isMasterSigner && isKeyPatternXY(excludeKeyName)) {
            val prefix = getKeyPrefix(excludeKeyName)
            val relatedKeys = getAllKeysFromScriptNode(_uiState.value.scriptNode!!)
                .filter { it.startsWith("${prefix}_") }

            // Check if fingerprint is used in keys outside the related group
            val isUsedOutsideRelatedKeys = currentSigners.any { (keyName, signerModel) ->
                val isOutsideRelatedKeys =
                    !relatedKeys.contains(keyName) && signerModel?.fingerPrint == fingerPrint
                isOutsideRelatedKeys
            }

            return isUsedOutsideRelatedKeys
        }

        // For non-master signers or keys that don't follow key_x_y pattern, use original logic
        val isUsedInRegularKeys = currentSigners.any { (keyName, signerModel) ->
            keyName != excludeKeyName && signerModel?.fingerPrint == fingerPrint
        }

        return isUsedInRegularKeys
    }

    private fun isKeyPatternXY(keyName: String): Boolean {
        val components = keyName.split("_")
        val isPattern = components.size >= 3 && components[0] == "key" &&
                components[1].toIntOrNull() != null && components[2].toIntOrNull() != null

        return isPattern
    }

    private fun getKeyPrefix(keyName: String): String {
        val components = keyName.split("_")
        val prefix =
            if (components.size >= 3 && components[0] == "key") "${components[0]}_${components[1]}" else keyName

        return prefix
    }

    private fun getAllKeysFromScriptNode(node: ScriptNode): Set<String> {
        val keys = mutableSetOf<String>()

        // Add keys from current node
        keys.addAll(node.keys)

        // Recursively add keys from sub-nodes
        node.subs.forEach { subNode ->
            keys.addAll(getAllKeysFromScriptNode(subNode))
        }
        return keys
    }

    private fun assignExistingSignerToKeyPosition(signerModel: SignerModel, keyName: String) {
        val currentSigners = _uiState.value.namedSigners.toMutableMap()

        // Check if keyName matches the pattern key_x_y (e.g., key_0_0, key_0_1)
        if (isKeyPatternXY(keyName) && signerModel.isMasterSigner) {
            // For key_x_y pattern with master signers, we should use addMasterSignerToRelatedKeysInGroup
            Timber.tag(TAG)
                .w("assignExistingSignerToKeyPosition: key_x_y pattern should use addMasterSignerToRelatedKeys method instead")

            // Fallback to simple assignment for now
            currentSigners[keyName] = signerModel
        } else {
            // Handle simple key names (A, B, C, D, E, etc.) or non-master signers
            currentSigners[keyName] = signerModel
        }

        _uiState.update {
            it.copy(
                namedSigners = currentSigners
            )
        }
    }

    fun removeSignerForKey(keyName: String) {
        viewModelScope.launch {
            if (isMiniscriptWallet()) {
                // For Miniscript wallets, only remove the specific key that was requested
                // This prevents removing key_0_1 when removing key_0_0
                removeSignerFromGroupWithKeyName(keyName)
            }
        }
    }

    private suspend fun removeSignerFromGroupWithKeyName(keyName: String) {
        _uiState.update { it.copy(isLoading = true) }
        removeSignerFromGroupUseCase(
            RemoveSignerFromGroupUseCase.Params(
                groupId = groupId,
                index = -1, // Use -1 for Miniscript since we use keyName instead of index
                keyName = keyName
            )
        ).onSuccess {
            updateGroupSandbox(it)
        }.onFailure { error ->
            Timber.e("Failed to remove signer from group $error")
            _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
        }
        _uiState.update { it.copy(isLoading = false) }
    }

    fun markEventHandled() {
        _uiState.update { it.copy(event = null) }
    }

    fun isMiniscriptWallet(): Boolean {
        return _uiState.value.group?.walletType == WalletType.MINISCRIPT
    }

    private suspend fun addMasterSignerToRelatedKeysInGroup(
        signerModel: SignerModel,
        keyName: String
    ) {
        val prefix = getKeyPrefix(keyName)
        val relatedKeys = getAllKeysFromScriptNode(_uiState.value.scriptNode!!)
            .filter { it.startsWith("${prefix}_") }
            .sorted() // Sort to ensure consistent order

        val currentNamedSigners = _uiState.value.namedSigners
        val unassignedKeys = relatedKeys.filter { key ->
            currentNamedSigners[key] == null
        }

        Timber.tag(TAG)
            .d("addMasterSignerToRelatedKeysInGroup: relatedKeys=$relatedKeys, unassignedKeys=$unassignedKeys, requestedKey=$keyName")

        val keysToProcess = if (currentNamedSigners[keyName] == null) {
            unassignedKeys
        } else {
            listOf(keyName)
        }

        Timber.tag(TAG)
            .d("addMasterSignerToRelatedKeysInGroup: keysToProcess=$keysToProcess")

        if (keysToProcess.isEmpty()) {
            Timber.tag(TAG)
                .d("addMasterSignerToRelatedKeysInGroup: No keys to process")
            return
        }

        // Get the current index from master signer
        getCurrentIndexFromMasterSignerUseCase(
            GetCurrentIndexFromMasterSignerUseCase.Param(
                xfp = signerModel.fingerPrint,
                walletType = WalletType.MULTI_SIG,
                addressType = _uiState.value.group?.addressType ?: AddressType.TAPROOT
            )
        ).onSuccess { startIndex ->
            val actualStartIndex = if (startIndex == -1) 0 else startIndex

            // For each key to process, get a signer with increasing index using GetSignerFromMasterSignerByIndexUseCase
            var currentIndex = actualStartIndex
            var shouldReturn = false

            for (key in keysToProcess) {
                if (shouldReturn) break

                // Find a non-conflicting signer index
                var nonConflictingIndex = currentIndex
                var signerFound = false

                while (!signerFound) {
                    try {
                        val singleSigner = getSignerFromMasterSignerByIndexUseCase(
                            GetSignerFromMasterSignerByIndexUseCase.Param(
                                masterSignerId = signerModel.fingerPrint,
                                index = nonConflictingIndex,
                                walletType = WalletType.MULTI_SIG,
                                addressType = _uiState.value.group?.addressType
                                    ?: AddressType.TAPROOT
                            )
                        ).getOrThrow()

                        singleSigner?.let { signer ->
                            // Check if this signer conflicts with any existing keys in namedSigners
                            val currentNamedSigners = _uiState.value.namedSigners
                            val hasConflict =
                                currentNamedSigners.any { (existingKeyName, existingSigner) ->
                                    existingSigner != null &&
                                            existingSigner.fingerPrint == signer.masterFingerprint &&
                                            existingSigner.derivationPath == signer.derivationPath
                                }

                            if (!hasConflict) {
                                addSignerToGroupWithKeyName(signer, key, skipConflictCheck = true)
                                signerFound = true
                            } else {
                                nonConflictingIndex++
                            }
                        } ?: run {
                            signerFound = true // Break the while loop to move to next key
                        }
                    } catch (error: Exception) {
                        // Handle NFC key xpub caching case
                        val scan = nfcXpubScanFor(signerModel.type, error)
                        if (scan != NfcXpubScan.NONE) {
                            val isMultisig = isMultisigDerivationPath(signerModel.derivationPath)
                            val newPath =
                                getPath(nonConflictingIndex, _uiState.value.isTestNet, isMultisig)

                            Timber.tag(TAG)
                                .d("addMasterSignerToRelatedKeysInGroup: TapSigner caching needed for key=$key at index $nonConflictingIndex, path=$newPath")

                            // Store the pending state for resuming after caching
                            val pendingState = PendingAddSignerState(
                                signerModel = signerModel,
                                keyName = key, // Use the current key being processed, not the original keyName parameter
                                relatedKeys = keysToProcess,
                                currentIndex = nonConflictingIndex,
                                processedKeyIndex = keysToProcess.indexOf(key)
                            )
                            pendingAddSignerState = pendingState

                            // Store the path for caching
                            savedStateHandle[NEW_PATH] = newPath

                            // Update UI state to request caching
                            _uiState.update { it.copy(isLoading = false, pendingAddSignerState = pendingState) }
                            requestXpubScan(
                                scan,
                                SatochipXpubRequest(signerModel.fingerPrint, groupAddressType(), index = nonConflictingIndex),
                            )

                            shouldReturn = true
                            break
                        }

                        // For other errors, try next index
                        nonConflictingIndex++
                    }
                }

                // Update currentIndex for the next key to start from where we left off
                currentIndex = nonConflictingIndex + 1
            }
        }.onFailure { error ->
            Timber.tag(TAG)
                .e("addMasterSignerToRelatedKeysInGroup: Failed to get current index: $error")
            _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
        }
    }


    private suspend fun addSignerToGroupWithKeyName(
        signer: SingleSigner,
        keyName: String,
        skipConflictCheck: Boolean = false
    ) {
        Timber.tag(TAG)
            .d("addSignerToGroupWithKeyName: START - keyName=$keyName, fingerprint=${signer.masterFingerprint}, derivationPath=${signer.derivationPath}, isMasterSigner=${signer.toModel().isMasterSigner}")
        _uiState.update { it.copy(isLoading = true) }

        // For master signers, check if this signer has already been added to the group
        // Only apply conflict resolution logic if it has been added before
        val finalSigner = if (signer.toModel().isMasterSigner && !skipConflictCheck) {
            // Check both UI state and group sandbox for existing signers
            val currentNamedSigners = _uiState.value.namedSigners
            val groupNamedSigners = _uiState.value.group?.namedSigners ?: emptyMap()

            val isSignerAlreadyInNamedSigners = currentNamedSigners.values.any { existingSigner ->
                existingSigner != null && existingSigner.fingerPrint == signer.masterFingerprint
            } || groupNamedSigners.values.any { existingSigner ->
                existingSigner.masterFingerprint == signer.masterFingerprint
            }

            Timber.tag(TAG)
                .d("addSignerToGroupWithKeyName: keyName=$keyName, masterFingerprint=${signer.masterFingerprint}, isSignerAlreadyInNamedSigners=$isSignerAlreadyInNamedSigners")

            if (isSignerAlreadyInNamedSigners) {
                Timber.tag(TAG)
                    .d("addSignerToGroupWithKeyName: Finding non-conflicting signer for $keyName")

                // Inline the conflict resolution logic
                val signerModel = signer.toModel()

                // Get the current index from master signer
                val nonConflictingSigner = getCurrentIndexFromMasterSignerUseCase(
                    GetCurrentIndexFromMasterSignerUseCase.Param(
                        xfp = signerModel.fingerPrint,
                        walletType = WalletType.MULTI_SIG,
                        addressType = _uiState.value.group?.addressType ?: AddressType.TAPROOT
                    )
                ).fold(
                    onSuccess = { startIndex ->
                        val actualStartIndex = if (startIndex == -1) 0 else startIndex
                        Timber.tag(TAG)
                            .d("addSignerToGroupWithKeyName: startIndex=$startIndex, actualStartIndex=$actualStartIndex")

                        // Find a non-conflicting signer index
                        var nonConflictingIndex = actualStartIndex
                        var foundNonConflictingSigner: SingleSigner? = null

                        while (foundNonConflictingSigner == null && nonConflictingIndex < actualStartIndex + 100) { // Limit to prevent infinite loop
                            Timber.tag(TAG)
                                .d("addSignerToGroupWithKeyName: Checking index $nonConflictingIndex")
                            try {
                                val candidateSigner = getSignerFromMasterSignerByIndexUseCase(
                                    GetSignerFromMasterSignerByIndexUseCase.Param(
                                        masterSignerId = signerModel.fingerPrint,
                                        index = nonConflictingIndex,
                                        walletType = WalletType.MULTI_SIG,
                                        addressType = _uiState.value.group?.addressType
                                            ?: AddressType.TAPROOT
                                    )
                                ).getOrThrow()

                                candidateSigner?.let { candidateSignerResult ->
                                    // Check if this signer conflicts with any existing keys in both namedSigners sources
                                    val hasConflictInUI =
                                        currentNamedSigners.any { (existingKeyName, existingSigner) ->
                                            existingSigner != null &&
                                                    existingSigner.fingerPrint == candidateSignerResult.masterFingerprint &&
                                                    existingSigner.derivationPath == candidateSignerResult.derivationPath
                                        }

                                    val hasConflictInGroup =
                                        groupNamedSigners.any { (existingKeyName, existingSigner) ->
                                            existingSigner.masterFingerprint == candidateSignerResult.masterFingerprint && existingSigner.derivationPath == candidateSignerResult.derivationPath
                                        }

                                    val hasConflict = hasConflictInUI || hasConflictInGroup

                                    Timber.tag(TAG)
                                        .d("addSignerToGroupWithKeyName: index=$nonConflictingIndex, derivationPath=${candidateSignerResult.derivationPath}, hasConflictInUI=$hasConflictInUI, hasConflictInGroup=$hasConflictInGroup, hasConflict=$hasConflict")

                                    if (!hasConflict) {
                                        Timber.tag(TAG)
                                            .d("addSignerToGroupWithKeyName: Found non-conflicting signer at index $nonConflictingIndex with path ${candidateSignerResult.derivationPath}")
                                        foundNonConflictingSigner = candidateSignerResult
                                    } else {
                                        Timber.tag(TAG)
                                            .d("addSignerToGroupWithKeyName: Conflict found at index $nonConflictingIndex, trying next")
                                        nonConflictingIndex++
                                    }
                                } ?: run {
                                    // If we can't get a signer at this index, try the next one
                                    Timber.tag(TAG)
                                        .d("addSignerToGroupWithKeyName: No signer found at index $nonConflictingIndex, trying next")
                                    nonConflictingIndex++
                                }
                            } catch (error: Exception) {
                                // Handle NFC key xpub caching case
                                val scan = nfcXpubScanFor(signerModel.type, error)
                                if (scan != NfcXpubScan.NONE) {
                                    val isMultisig =
                                        isMultisigDerivationPath(signerModel.derivationPath)
                                    val newPath = getPath(
                                        nonConflictingIndex,
                                        _uiState.value.isTestNet,
                                        isMultisig
                                    )

                                    // Store the pending state for resuming after caching
                                    val pendingState = PendingAddSignerState(
                                        signerModel = signerModel,
                                        keyName = keyName,
                                        relatedKeys = emptyList(), // Single key, not related keys
                                        currentIndex = nonConflictingIndex,
                                        processedKeyIndex = 0
                                    )
                                    pendingAddSignerState = pendingState

                                    // Store the path for caching
                                    savedStateHandle[NEW_PATH] = newPath

                                    Timber.tag(TAG)
                                        .d("addSignerToGroupWithKeyName: TapSigner caching needed at index $nonConflictingIndex, requesting cache for path=$newPath")

                                    // Update UI state to request caching
                                    _uiState.update { it.copy(isLoading = false, pendingAddSignerState = pendingState) }
                                    requestXpubScan(
                                        scan,
                                        SatochipXpubRequest(signerModel.fingerPrint, groupAddressType(), index = nonConflictingIndex),
                                    )
                                    foundNonConflictingSigner = null
                                    // Return early since we're going into caching mode
                                    break
                                }

                                Timber.tag(TAG)
                                    .e("addSignerToGroupWithKeyName: Error at index $nonConflictingIndex: $error")
                                nonConflictingIndex++
                            }
                        }

                        Timber.tag(TAG)
                            .d("addSignerToGroupWithKeyName: RESULT - foundNonConflictingSigner=${foundNonConflictingSigner?.derivationPath} at index=${nonConflictingIndex - 1}")
                        foundNonConflictingSigner
                    },
                    onFailure = { error ->
                        Timber.tag(TAG)
                            .e("addSignerToGroupWithKeyName: Failed to get current index: $error")
                        null
                    }
                )

                nonConflictingSigner
            } else {
                Timber.tag(TAG)
                    .d("addSignerToGroupWithKeyName: Using original signer for $keyName")
                signer
            }
        } else {
            signer
        }

        if (finalSigner == null) {
            Timber.tag(TAG)
                .d("addSignerToGroupWithKeyName: Returning early due to null finalSigner (likely caching in progress)")
            return
        }
        val params = AddSignerToGroupUseCase.Params(
            groupId = groupId,
            signer = finalSigner,
            index = -1, // Use -1 for Miniscript since we use keyName instead of index
            keyName = keyName
        )

        Timber.tag(TAG)
            .d("addSignerToGroupWithKeyName: FINAL - Using signer with fingerprint=${finalSigner.masterFingerprint}, derivationPath=${finalSigner.derivationPath} for keyName=$keyName")
        addSignerToGroupWithRetry(params, maxRetries = 3)
    }

    private suspend fun addSignerToGroupWithRetry(
        params: AddSignerToGroupUseCase.Params,
        maxRetries: Int,
        currentAttempt: Int = 1
    ) {
        Timber.tag(TAG)
            .d("addSignerToGroupWithRetry: attempt=$currentAttempt, keyName=${params.keyName}, fingerprint=${params.signer.masterFingerprint}, derivationPath=${params.signer.derivationPath}")
        addSignerToGroupUseCase(params).onSuccess { groupSandbox ->
            Timber.tag(TAG)
                .d("addSignerToGroupWithRetry: SUCCESS - Signer added successfully to keyName=${params.keyName}")
            updateGroupSandbox(groupSandbox)
            _uiState.update { state ->
                state.copy(
                    isLoading = false
                )
            }
        }.onFailure { error ->
            val shouldRetry = error is NCNativeException &&
                    error.message.contains("-7001") == true &&
                    currentAttempt < maxRetries

            if (shouldRetry) {
                delay(100)
                addSignerToGroupWithRetry(params, maxRetries, currentAttempt + 1)
            } else {
                val shouldShowError = currentAttempt >= maxRetries ||
                        !(error is NCNativeException && error.message.contains("-7001") == true)

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = if (shouldShowError) UiText.Dynamic(error.message.orUnknownError()) else null
                    )
                }
            }
        }
    }

    private fun isMultisigDerivationPath(derivationPath: String): Boolean {
        return derivationPath.contains("48h") || derivationPath.contains("48'")
    }

    private fun getPath(index: Int, isTestNet: Boolean, isMultisig: Boolean): String {
        if (isMultisig) {
            return if (isTestNet) "m/48h/1h/${index}h/2h" else "m/48h/0h/${index}h/2h"
        }
        return if (isTestNet) "m/84h/1h/${index}h" else "m/84h/0h/${index}h"
    }

    private fun resumeAddSignerProcess() {
        val pendingState = pendingAddSignerState ?: return
        pendingAddSignerState = null

        // Clear pending state from UI
        _uiState.update { it.copy(pendingAddSignerState = null) }

        // Resume the process from where it left off
        viewModelScope.launch {
            // Distinguish between related keys pattern and single key based on keyName
            if (isKeyPatternXY(pendingState.keyName)) {
                // For key_x_y pattern with master signers, use related keys logic
                Timber.tag(TAG)
                    .d("resumeAddSignerProcess: Resuming related keys process for keyName=${pendingState.keyName}")
                addMasterSignerToRelatedKeysInGroup(
                    pendingState.signerModel,
                    pendingState.keyName
                )
            } else {
                // For single keys or non-master signers, use single key logic
                Timber.tag(TAG)
                    .d("resumeAddSignerProcess: Resuming single key process for keyName=${pendingState.keyName}")

                // Get the signer at the cached index and add it directly
                getSignerFromMasterSignerByIndexUseCase(
                    GetSignerFromMasterSignerByIndexUseCase.Param(
                        masterSignerId = pendingState.signerModel.fingerPrint,
                        index = pendingState.currentIndex,
                        walletType = WalletType.MULTI_SIG,
                        addressType = _uiState.value.group?.addressType ?: AddressType.TAPROOT
                    )
                ).onSuccess { singleSigner ->
                    singleSigner?.let {
                        addSignerToGroupWithKeyName(
                            it,
                            pendingState.keyName,
                            skipConflictCheck = true
                        )
                    } ?: run {
                        Timber.tag(TAG)
                            .e("resumeAddSignerProcess: No signer found at cached index ${pendingState.currentIndex}")
                        _uiState.update { it.copy(errorMessage = UiText.resource(R.string.nc_main_no_signer_found_at_cached_index)) }
                    }
                }.onFailure { error ->
                    Timber.tag(TAG)
                        .e("resumeAddSignerProcess: Failed to get signer at cached index: $error")
                    _uiState.update { it.copy(errorMessage = UiText.Dynamic(error.message.orUnknownError())) }
                }
            }
        }
    }

    private fun resumePathChangeProcess(newSigner: SingleSigner) {
        val pendingState = pendingAddSignerState ?: return
        pendingAddSignerState = null

        // Clear pending state from UI
        _uiState.update { it.copy(pendingAddSignerState = null) }

        // For path changes, we need to replace the signer in the specific key position
        viewModelScope.launch {
            removeSignerFromGroupWithKeyName(pendingState.keyName)
            addSignerToGroupWithKeyName(newSigner, pendingState.keyName, skipConflictCheck = true)
        }
    }

    fun setMiniscriptReuseSigner(reuse: Boolean) {
        _uiState.update { it.copy(miniscriptReuseSigner = reuse) }
    }

    companion object {
        // Single Timber tag for the whole class so the full flow can be filtered together.
        private const val TAG = "FreeGroupWalletViewModel"
        private const val CURRENT_SIGNER_INDEX = "current_signer_index"
        private const val CURRENT_SIGNER = "current_signer"
        private const val NEW_PATH = "new_path"
    }
}

private val KEY_NAME_PATTERN = Regex("""key_(\d+)_(\d+)""")

// Data class for handling pending add signer operations during TapSigner caching
data class PendingAddSignerState(
    val signerModel: SignerModel,
    val keyName: String,
    val relatedKeys: List<String>,
    val currentIndex: Int,
    val processedKeyIndex: Int
)
