package com.nunchuk.android.app.miniscript

import android.nfc.tech.IsoDep
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.R
import com.nunchuk.android.app.miniscript.configurewallet.MiniscriptConfigureWallet
import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.domain.signer.GetSignerFromTapsignerMasterSignerByPathUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.miniscript.ScriptNodeType
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.NfcXpubScan
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.nfcXpubScanFor
import com.nunchuk.android.core.satochip.ui.PendingSatochipXpub
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipXpubRequest
import com.nunchuk.android.core.satochip.ui.readXpub
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.util.filterTaprootSigners
import com.nunchuk.android.core.util.isTaproot
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.signer.SupportedSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.CreateMiniscriptWalletUseCase
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.GetNonStandardPathSignersUseCase
import com.nunchuk.android.compose.wallet.pathKey
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
import com.nunchuk.android.usecase.signer.GetSupportedSignersUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import com.nunchuk.android.core.signer.signerKey

@HiltViewModel
class MiniscriptSharedWalletViewModel @Inject constructor(
    private val getScriptNodeFromMiniscriptTemplateUseCase: GetScriptNodeFromMiniscriptTemplateUseCase,
    private val getAllSignersUseCase: GetAllSignersUseCase,
    private val masterSignerMapper: MasterSignerMapper,
    private val getSupportedSignersUseCase: GetSupportedSignersUseCase,
    private val getUnusedSignerFromMasterSignerV2UseCase: GetUnusedSignerFromMasterSignerV2UseCase,
    private val pushEventManager: PushEventManager,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val getSignerFromMasterSignerByIndexUseCase: GetSignerFromMasterSignerByIndexUseCase,
    private val getCurrentIndexFromMasterSignerUseCase: GetCurrentIndexFromMasterSignerUseCase,
    private val createMiniscriptWalletUseCase: CreateMiniscriptWalletUseCase,
    private val singleSignerMapper: SingleSignerMapper,
    private val getSignerFromTapsignerMasterSignerByPathUseCase: GetSignerFromTapsignerMasterSignerByPathUseCase,
    private val getChainSettingFlowUseCase: GetChainSettingFlowUseCase,
    private val accountManager: AccountManager,
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val sendSignerPassphraseUseCase: SendSignerPassphraseUseCase,
    private val getNonStandardPathSignersUseCase: GetNonStandardPathSignersUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(MiniscriptSharedWalletState())
    val uiState = _uiState.asStateFlow()

    private val singleSigners = mutableListOf<SingleSigner>()
    private val masterSigners = mutableListOf<MasterSigner>()
    private val keyPositionMap = mutableMapOf<String, String>()
    private var currentKeyToAssign: String = ""
    private var oldSigners: Set<String> = emptySet()
    
    // New state variables for handling TapSigner caching during addSignerToState
    private var pendingAddSignerState: PendingAddSignerState? = null

    // The Satochip read waiting for its "New XPUB needed" scan, and what to do with the key.
    private var pendingSatochipXpub: PendingSatochipXpub? = null

    init {
        loadInfo()
        viewModelScope.launch {
            pushEventManager.event.filterIsInstance<PushEvent.LocalUserSignerAdded>()
                .collect {
                    Timber.d("Pushing event: $it")
                    if (currentKeyToAssign.isNotEmpty()) {
                        val signerModel = it.signer.toModel()
                        addSignerToState(signerModel, currentKeyToAssign)
                        setCurrentKeyToAssign(advanceKeyToAssign(signerModel, currentKeyToAssign))
                        loadInfo()
                    }
                }
        }
        viewModelScope.launch {
            getChainSettingFlowUseCase(Unit)
                .map { it.getOrDefault(Chain.MAIN) }
                .collect {
                    _uiState.update { state -> state.copy(isTestNet = it == Chain.TESTNET) }
                }
        }
        // Configure wallet flags a key on a non-standard path as soon as it is assigned.
        viewModelScope.launch {
            _uiState.map { it.signers to it.addressType }
                .distinctUntilChanged()
                .collectLatest { checkNonStandardPathsNow() }
        }
    }

    fun init(args: MiniscriptConfigureWallet) {
        _uiState.update {
            it.copy(
                addressType = args.addressType,
                miniscriptTemplate = args.template,
                walletName = args.walletName,
                reuseSigner = args.reuseSigner,
            )
        }
        getScriptNodeFromTemplate(args.template)
        getSupportedSigners(args.addressType)
    }

    fun setCurrentKeyToAssign(keyName: String) {
        currentKeyToAssign = keyName
        _uiState.update { it.copy(currentKeyToAssign = keyName) }
    }

    private fun loadInfo() {
        viewModelScope.launch {
            getAllSignersUseCase(true).onSuccess { pair ->
                singleSigners.apply {
                    clear()
                    addAll(pair.second)
                }
                masterSigners.apply {
                    clear()
                    addAll(pair.first)
                }
                val signers = pair.first.map { signer ->
                    masterSignerMapper(signer)
                } + pair.second.map { signer -> signer.toModel() }
                _uiState.update { it.copy(allSigners = signers) }

                Timber.tag(TAG).d("Loaded signers: $signers")
                // Store the current signers for comparison later, keyed on XFP + path so another
                // account of a device already in the app still counts as a new key.
                oldSigners = signers.map { it.signerKey() }.toSet()
            }
        }
    }

    fun checkForNewlyAddedSigner() {
        if (currentKeyToAssign.isEmpty()) return

        viewModelScope.launch {
            getAllSignersUseCase(true).onSuccess { pair ->
                val currentSigners = pair.first.map { masterSignerMapper(it) }
                    .plus(pair.second.map { it.toModel() })
                // Compared on XFP *and* path: a second account of a device that is already in the
                // app shares its XFP, and on XFP alone it would look like nothing was added.
                val newSigners = currentSigners.filter { !oldSigners.contains(it.signerKey()) }
                    .sortedBy { it.derivationPath }
                newSigners.forEach { signer ->
                    if (currentKeyToAssign.isEmpty()) return@forEach
                    addSignerToState(signer, currentKeyToAssign)
                    setCurrentKeyToAssign(advanceKeyToAssign(signer, currentKeyToAssign))
                }
                // Update oldSigners with current state after processing
                oldSigners = currentSigners.map { it.signerKey() }.toSet()
            }
        }
    }

    private fun getSupportedSigners(type: AddressType) {
        viewModelScope.launch {
            _uiState.mapNotNull { type }.distinctUntilChanged()
                .collect { addressType ->
                    if (addressType.isTaproot() && _uiState.value.supportedTypes.isEmpty()) {
                        getSupportedSignersUseCase(Unit).onSuccess { supportedTypes ->
                            _uiState.update { it.copy(supportedTypes = supportedTypes) }
                        }
                    }
                }
            getSupportedSignersUseCase(Unit).onSuccess { supportedTypes ->
                _uiState.update { it.copy(supportedTypes = supportedTypes) }
            }
        }
    }

    fun getScriptNodeFromTemplate(template: String) {
        viewModelScope.launch {
            getScriptNodeFromMiniscriptTemplateUseCase(template).onSuccess { result ->
                Timber.tag(TAG).d("MiniscriptSharedWalletViewModel - scriptNode: ${result.scriptNode} - keyPath: ${result.keyPath}")
                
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
                
                _uiState.update {
                    it.copy(
                        scriptNode = result.scriptNode,
                        keyPaths = result.keyPath,
                        scriptNodeMuSig = scriptNodeMuSig,
                        areAllKeysAssigned = areAllKeysAssigned(result.scriptNode, it.signers)
                    )
                }
                mapKeyPositions(result.scriptNode, "")
                // Also map keys from scriptNodeMuSig if it exists
                scriptNodeMuSig?.let { mapKeyPositions(it, "") }
            }.onFailure {
                Timber.tag(TAG).e("MiniscriptSharedWalletViewModel - error: $it")
            }
        }
    }

    private fun mapKeyPositions(node: ScriptNode?, prefix: String) {
        node?.let { scriptNode ->
            scriptNode.keys.forEachIndexed { index, key ->
                val position = if (prefix.isEmpty()) "${index + 1}" else "$prefix.${index + 1}"
                keyPositionMap[key] = position
            }
            scriptNode.subs.forEachIndexed { index, subNode ->
                val newPrefix = if (prefix.isEmpty()) "${index + 1}" else "$prefix.${index + 1}"
                mapKeyPositions(subNode, newPrefix)
            }
        }
    }

    fun addExistingSigner(signer: SignerModel, keyName: String) {
        // Check if this signer fingerprint is already used in other keys
        val isSignerAlreadyUsed = checkIfSignerAlreadyUsed(signer.fingerPrint, keyName, signer.isMasterSigner)
        
        if (isSignerAlreadyUsed) {
            _uiState.update { 
                it.copy(
                    event = MiniscriptSharedWalletEvent.ShowDuplicateSignerWarning(signer, keyName)
                ) 
            }
            return
        }
        
        proceedWithAddingSigner(signer, keyName)
    }
    
    private fun proceedWithAddingSigner(signer: SignerModel, keyName: String) {
        val addressType = _uiState.value.addressType
        viewModelScope.launch {
            if (signer.isMasterSigner) {
                val masterSigner =
                    masterSigners.find { it.id == signer.fingerPrint } ?: return@launch
                
                // Check if this master signer's XFP already exists in state.signers
                val existingDerivationPaths = _uiState.value.signers.values
                    .filterNotNull()
                    .filter { it.fingerPrint == signer.fingerPrint }
                    .map { it.derivationPath }
                    .toSet()
                
                if (existingDerivationPaths.isNotEmpty()) {
                    Timber.tag(TAG).d("Master signer XFP ${signer.fingerPrint} already exists, finding non-duplicate derivation path")
                    // Find the next available index that doesn't produce a duplicate derivation path
                    findNonDuplicateSignerByIndex(masterSigner.id, existingDerivationPaths, keyName)
                } else {
                    // No existing signers with this XFP, use the standard flow
                    getUnusedSignerFromMasterSignerV2UseCase(
                        GetUnusedSignerFromMasterSignerV2UseCase.Params(
                            masterSigner,
                            WalletType.MULTI_SIG,
                            addressType
                        )
                    ).onSuccess { singleSigner ->
                        Timber.d("Unused signer $singleSigner")
                        addSignerToState(singleSigner.toModel(), keyName)
                    }.onFailure { error ->
                        Timber.e("Failed to add signer to group $error")
                        if (nfcXpubScanFor(masterSigner.type, error) == NfcXpubScan.SATOCHIP) {
                            requestSatochipNextAccount(masterSigner.id) { addSignerToState(it.toModel(), keyName) }
                        } else {
                            _uiState.update { it.copy(event = MiniscriptSharedWalletEvent.Error(error.message.orUnknownError())) }
                        }
                    }
                }
            } else {
                // Reusing the very same account twice would build the wallet from one xpub in two
                // policies, so prefer the account the user picked and fall back to another account
                // of the same device that the wallet isn't using yet.
                val usedKeys = _uiState.value.signers.filterKeys { it != keyName }
                    .values.filterNotNull().map { it.signerKey() }.toSet()
                val freeAccounts = singleSigners.filter {
                    it.masterFingerprint == signer.fingerPrint && it.signerKey() !in usedKeys
                }
                val singleSigner = freeAccounts.firstOrNull { it.derivationPath == signer.derivationPath }
                    ?: freeAccounts.minByOrNull { it.derivationPath }
                if (singleSigner == null) {
                    _uiState.update {
                        it.copy(
                            event = MiniscriptSharedWalletEvent.ErrorRes(
                                R.string.nc_miniscript_add_another_account_of_key
                            )
                        )
                    }
                    return@launch
                }
                addSignerToState(singleSigner.toModel(), keyName)
            }
        }
    }
    
    private suspend fun findNonDuplicateSignerByIndex(masterSignerId: String, existingDerivationPaths: Set<String>, keyName: String) {
        val currentSigners = _uiState.value.signers.toMutableMap()
        
        // Check if keyName follows the key_x_y pattern
        val components = keyName.split("_")
        if (components.size > 2) {
            Timber.tag(TAG).d("Handling master signer case for key pattern: $keyName")
            // Extract the prefix (key_x)
            val prefix = "${components[0]}_${components[1]}"

            // Find all keys in wallet that share the same prefix and don't have signers yet
            val relatedKeys = getAllWalletKeys()
                .filter { it.startsWith(prefix) }
                .filter { currentSigners[it] == null } // Only unassigned keys
                .sorted() // Sort to ensure consistent order

            Timber.tag(TAG).d("Found unassigned related keys: $relatedKeys")

            if (relatedKeys.isEmpty()) {
                Timber.tag(TAG).d("No unassigned related keys found")
                return
            }

            // Find the starting index that avoids duplicate derivation paths
            var currentIndex = 0
            val maxAttempts = 100
            var assignedKeys = 0
            val mutableExistingPaths = existingDerivationPaths.toMutableSet()
            
            while (assignedKeys < relatedKeys.size && currentIndex < maxAttempts) {
                val currentKey = relatedKeys[assignedKeys]
                
                try {
                    getSignerFromMasterSignerByIndexUseCase(
                        GetSignerFromMasterSignerByIndexUseCase.Param(
                            masterSignerId = masterSignerId,
                            index = currentIndex,
                            walletType = WalletType.MULTI_SIG,
                            addressType = _uiState.value.addressType
                        )
                    ).onSuccess { singleSigner ->
                        singleSigner?.let { 
                            val signerModel = singleSignerMapper(it)
                            
                            // Check if this derivation path already exists
                            if (!mutableExistingPaths.contains(signerModel.derivationPath)) {
                                Timber.tag(TAG).d("Found non-duplicate signer at index $currentIndex with path ${signerModel.derivationPath} for key: $currentKey")
                                
                                // Add the signer to the currentSigners map
                                currentSigners[currentKey] = signerModel
                                mutableExistingPaths.add(signerModel.derivationPath)
                                
                                // Update UI state immediately
                                _uiState.update { state ->
                                    state.copy(
                                        signers = currentSigners.toMap(),
                                        areAllKeysAssigned = areAllKeysAssigned(state.scriptNode, currentSigners.toMap())
                                    )
                                }
                                
                                assignedKeys++
                                Timber.tag(TAG).d("Assigned signer to key: $currentKey (${assignedKeys}/${relatedKeys.size})")
                            } else {
                                Timber.tag(TAG).d("Signer at index $currentIndex has duplicate path ${signerModel.derivationPath}, trying next index")
                            }
                        } ?: run {
                            Timber.tag(TAG).e("No signer found at index $currentIndex")
                        }
                    }.onFailure { error ->
                        val scan = nfcXpubScanFor(masterSignerType(masterSignerId), error)
                        if (scan != NfcXpubScan.NONE) {
                            // Handle NFC key xpub caching case
                            val isMultisig = isMultisigDerivationPath(_uiState.value.signers.values.filterNotNull().firstOrNull()?.derivationPath ?: "")
                            val newPath = getPath(currentIndex, _uiState.value.isTestNet, isMultisig)
                            
                            // Check if this path would be duplicate before caching
                            if (!mutableExistingPaths.contains(newPath)) {
                                // Store the pending state for resuming the process
                                pendingAddSignerState = PendingAddSignerState(
                                    masterSignerFingerPrint = masterSignerId,
                                    derivationPath = newPath,
                                    keyName = keyName,
                                    relatedKeys = relatedKeys,
                                    currentIndex = currentIndex,
                                    processedKeyIndex = assignedKeys
                                )
                                
                                savedStateHandle[NEW_PATH] = newPath
                                _uiState.update {
                                    it.copy(
                                        currentKey = currentKey,
                                        currentSignerFingerPrint = masterSignerId,
                                        requestCacheTapSignerXpubEvent = scan == NfcXpubScan.TAPSIGNER
                                    )
                                }
                                if (scan == NfcXpubScan.SATOCHIP) requestSatochipXpub(accountRequest(masterSignerId, currentIndex))
                                return
                            } else {
                                Timber.tag(TAG).d("Generated path $newPath would be duplicate, trying next index")
                            }
                        } else {
                            Timber.tag(TAG).e("Failed to get signer at index $currentIndex: $error")
                        }
                    }
                } catch (e: Exception) {
                    Timber.tag(TAG).e("Exception while getting signer at index $currentIndex: $e")
                }
                
                currentIndex++
            }
            
            // Update final state if we successfully assigned all keys
            if (assignedKeys == relatedKeys.size) {
                _uiState.update {
                    it.copy(
                        signers = currentSigners,
                        areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
                    )
                }
                Timber.tag(TAG).d("Successfully assigned signers to all ${assignedKeys} related keys")
            } else {
                Timber.tag(TAG).e("Could not assign signers to all related keys. Assigned: $assignedKeys, Total: ${relatedKeys.size}")
                _uiState.update { 
                    it.copy(event = MiniscriptSharedWalletEvent.ErrorRes(R.string.nc_miniscript_no_derivation_paths_for_related_keys))
                }
            }
        } else {
            // Handle non-pattern keys (original single-key logic)
            var currentIndex = 0
            val maxAttempts = 100
            
            while (currentIndex < maxAttempts) {
                try {
                    getSignerFromMasterSignerByIndexUseCase(
                        GetSignerFromMasterSignerByIndexUseCase.Param(
                            masterSignerId = masterSignerId,
                            index = currentIndex,
                            walletType = WalletType.MULTI_SIG,
                            addressType = _uiState.value.addressType
                        )
                    ).onSuccess { singleSigner ->
                        singleSigner?.let { 
                            val signerModel = singleSignerMapper(it)
                            
                            if (!existingDerivationPaths.contains(signerModel.derivationPath)) {
                                Timber.tag(TAG).d("Found non-duplicate signer at index $currentIndex with path ${signerModel.derivationPath}")
                                currentSigners[keyName] = signerModel
                                _uiState.update {
                                    it.copy(
                                        signers = currentSigners,
                                        areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
                                    )
                                }
                                return
                            } else {
                                Timber.tag(TAG).d("Signer at index $currentIndex has duplicate path ${signerModel.derivationPath}, trying next index")
                            }
                        }
                    }.onFailure { error ->
                        Timber.tag(TAG).e("Failed to get signer at index $currentIndex: $error")
                    }
                } catch (e: Exception) {
                    Timber.tag(TAG).e("Exception while getting signer at index $currentIndex: $e")
                }
                
                currentIndex++
            }
            
            _uiState.update { 
                it.copy(event = MiniscriptSharedWalletEvent.ErrorRes(R.string.nc_miniscript_no_derivation_path_for_key))
            }
        }
    }
    
    private fun checkIfSignerAlreadyUsed(fingerPrint: String, excludeKeyName: String, isMasterSigner: Boolean): Boolean {
        // For master signers, always return false (allow usage)
        if (isMasterSigner) {
            return false
        }
        
        val currentSigners = _uiState.value.signers

        // Policies of the same slot are meant to hold the same key at another account, so a hit
        // inside the group is the reuse working, not a clash to warn about — another account is
        // picked for it in proceedWithAddingSigner.
        val groupKeys = groupKeys(excludeKeyName).toSet()

        // For non-master signers or keys that don't follow key_x_y pattern, use original logic
        val isUsedInRegularKeys = currentSigners.any { (keyName, signerModel) ->
            keyName != excludeKeyName && keyName !in groupKeys &&
                    signerModel?.fingerPrint == fingerPrint
        }
        
        val keyPath = _uiState.value.keyPaths
        val isUsedInTaprootKey = keyPath.isNotEmpty() && 
            keyPath.any { keyName -> 
                keyName != excludeKeyName && keyName !in groupKeys &&
                        currentSigners[keyName]?.fingerPrint == fingerPrint
            }
        
        return isUsedInRegularKeys || isUsedInTaprootKey
    }
    
    private fun isKeyPatternXY(keyName: String): Boolean {
        val components = keyName.split("_")
        return components.size >= 3 && components[0] == "key"
    }
    
    private fun getKeyPrefix(keyName: String): String {
        val components = keyName.split("_")
        return if (components.size >= 3) "${components[0]}_${components[1]}" else keyName
    }
    
    private fun checkIfSignerWithSamePathAlreadyUsed(fingerPrint: String, derivationPath: String, excludeKeyName: String): Boolean {
        val currentSigners = _uiState.value.signers
        val keyPath = _uiState.value.keyPaths
        
        Timber.tag(TAG).d("Checking duplicate - fingerPrint: $fingerPrint, derivationPath: $derivationPath, excludeKeyName: $excludeKeyName")
        Timber.tag(TAG).d("Current signers: ${currentSigners.mapValues { "${it.value?.fingerPrint}:${it.value?.derivationPath}" }}")
        Timber.tag(TAG).d("Key path: $keyPath")
        
        // Check if the fingerprint + derivation path combination is used in any other key
        val isUsedInSigners = currentSigners.any { (keyName, signerModel) ->
            val matches = keyName != excludeKeyName && 
                signerModel?.fingerPrint == fingerPrint && 
                signerModel.derivationPath == derivationPath
            if (matches) {
                Timber.tag(TAG).d("Found duplicate in signers - keyName: $keyName, signer: ${signerModel?.fingerPrint}:${signerModel?.derivationPath}")
            }
            matches
        }
        
        val result = isUsedInSigners
        Timber.tag(TAG).d("Duplicate check result: $result")
        
        return result
    }
    
    fun proceedWithDuplicateSigner(signer: SignerModel, keyName: String) {
        // Enable showing BIP32 paths and proceed with adding the signer
        _uiState.update { it.copy(showBip32PathForDuplicates = true) }
        proceedWithAddingSigner(signer, keyName)
    }

    private fun addSignerToState(signerModel: SignerModel, keyName: String) {
        Timber.tag(TAG).d("Adding signer: $signerModel to key: $keyName")
        
        val currentSigners = _uiState.value.signers.toMutableMap()

        // If keyName matches the pattern key_x_y, we need to handle master signer case
        val components = keyName.split("_")
        if (components.size > 2 && signerModel.isMasterSigner) {
            Timber.tag(TAG).d("Handling master signer case for key: $keyName")
            // Extract the prefix (key_x)
            val prefix = "${components[0]}_${components[1]}"

            // Find all keys in wallet that share the same prefix
            val relatedKeys = getAllWalletKeys()
                .filter { it.startsWith(prefix) }
                .sorted() // Sort to ensure consistent order

            Timber.tag(TAG).d("Found related keys: $relatedKeys")

            // Get the first available index from the master signer
            viewModelScope.launch {
                getCurrentIndexFromMasterSignerUseCase(
                    GetCurrentIndexFromMasterSignerUseCase.Param(
                        xfp = signerModel.fingerPrint,
                        walletType = WalletType.MULTI_SIG,
                        addressType = _uiState.value.addressType
                    )
                ).onSuccess { startIndex ->
                    Timber.tag(TAG).d("Got start index: $startIndex for master signer: ${signerModel.fingerPrint}")
                    // Reset startIndex to 0 if it's -1
                    val actualStartIndex = if (startIndex == -1) 0 else startIndex

                    // For each related key, get a signer with increasing index
                    var currentIndex = actualStartIndex
                    relatedKeys.forEach { key ->
                        // Only assign a signer if the key hasn't been assigned yet
                        if (currentSigners[key] == null) {
                            Timber.tag(TAG).d("Getting signer at index: $currentIndex for unassigned key: $key")
                            Timber.tag(TAG).d("Using master signer: $signerModel for key: $key")
                            getSignerFromMasterSignerByIndexUseCase(
                                GetSignerFromMasterSignerByIndexUseCase.Param(
                                    masterSignerId = signerModel.fingerPrint,
                                    index = currentIndex,
                                    walletType = WalletType.MULTI_SIG,
                                    addressType = _uiState.value.addressType
                                )
                            ).onSuccess { singleSigner ->
                                singleSigner?.let {
                                    // Add the signer to the currentSigners map
                                    val model = singleSignerMapper(it)
                                    currentSigners[key] = model
                                    Timber.tag(TAG).d("Added signer: ${model} to key: $key")

                                    // Update UI state immediately
                                    _uiState.update { state ->
                                        state.copy(
                                            signers = currentSigners.toMap(),
                                            areAllKeysAssigned = areAllKeysAssigned(state.scriptNode, currentSigners.toMap())
                                        )
                                    }
                                } ?: run {
                                    Timber.tag(TAG).e("No signer found for key: $key at index: $currentIndex")
                                }
                            }.onFailure { error ->
                                Timber.tag(TAG).e("Failed to get signer for key: $key at index: $currentIndex, error: $error")

                                // Handle NFC key xpub caching case
                                val scan = nfcXpubScanFor(signerModel.type, error)
                                if (scan != NfcXpubScan.NONE) {
                                    Timber.tag(TAG).d("Handling TapSigner caching for key: $key at index: $currentIndex")

                                    val isMultisig = isMultisigDerivationPath(signerModel.derivationPath)
                                    val newPath = getPath(currentIndex, _uiState.value.isTestNet, isMultisig)

                                    // Store the pending state
                                    pendingAddSignerState = PendingAddSignerState(
                                        masterSignerFingerPrint = signerModel.fingerPrint,
                                        derivationPath = signerModel.derivationPath,
                                        keyName = keyName,
                                        relatedKeys = relatedKeys,
                                        currentIndex = currentIndex,
                                        processedKeyIndex = relatedKeys.indexOf(key)
                                    )

                                    // Store the path and signer for caching
                                    savedStateHandle[NEW_PATH] = newPath
                                    _uiState.update {
                                        it.copy(
                                            currentKey = key,
                                            currentSignerFingerPrint = signerModel.fingerPrint,
                                            requestCacheTapSignerXpubEvent = scan == NfcXpubScan.TAPSIGNER
                                        )
                                    }
                                    if (scan == NfcXpubScan.SATOCHIP) {
                                        requestSatochipXpub(accountRequest(signerModel.fingerPrint, currentIndex))
                                    }
                                    return@launch
                                }
                            }
                            currentIndex++
                        } else {
                            Timber.tag(TAG).d("Skipping already assigned key: $key with signer: ${currentSigners[key]}")
                        }
                    }

                    _uiState.update {
                        it.copy(
                            signers = currentSigners,
                            areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
                        )
                    }
                    Timber.tag(TAG).d("Updated state with new signers: $currentSigners")
                }
            }
        } else {
            Timber.tag(TAG).d("Handling non-master signer case or old key format")
            // Hardware and air-gapped keys can't derive another account in the app, so each
            // account of the device is its own key. They arrive one at a time: drop this one in
            // the slot the user tapped, or — when that is taken by another account of the same
            // device — in the next empty policy of the same reuse group.
            if (currentSigners.values.any { it?.signerKey() == signerModel.signerKey() }) {
                Timber.tag(TAG).d("Signer ${signerModel.signerKey()} is already assigned, skipping")
                return
            }
            val targetKey = keyName.takeIf { currentSigners[it] == null }
                ?: nextUnassignedKeyInGroup(keyName).ifEmpty { keyName }
            currentSigners[targetKey] = signerModel

            _uiState.update {
                it.copy(
                    signers = currentSigners,
                    areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
                )
            }
            Timber.tag(TAG).d("Updated state with new signer: $signerModel for key: $targetKey")
        }
    }

    /**
     * Keys of the reuse group [keyName] belongs to — every policy that holds the same key slot,
     * i.e. `key_<slot>_*`. A key outside that naming is a group of its own.
     */
    private fun groupKeys(keyName: String): List<String> {
        if (!isKeyPatternXY(keyName)) return listOf(keyName)
        val prefix = "${getKeyPrefix(keyName)}_"
        return getAllWalletKeys().filter { it.startsWith(prefix) }.sorted()
    }

    /** First policy of [keyName]'s reuse group that still has no key, or "" when the group is full. */
    private fun nextUnassignedKeyInGroup(keyName: String): String {
        val signers = _uiState.value.signers
        return groupKeys(keyName).firstOrNull { signers[it] == null }.orEmpty()
    }

    /**
     * Slot to wait for a key for, now that [signerModel] has landed in [keyName]. A master signer
     * fills its whole reuse group off one master key, so nothing is left to wait for; the accounts
     * of a hardware or air-gapped device arrive one key at a time, so the next empty policy of the
     * same group is where the following one belongs.
     */
    private fun advanceKeyToAssign(signerModel: SignerModel, keyName: String): String =
        if (signerModel.isMasterSigner) "" else nextUnassignedKeyInGroup(keyName)

    /**
     * Accounts of one device the slot the user is filling needs — one per policy that reuses it.
     * Ledger and BitBox read them all in a single session; every other add-key flow ignores this
     * and adds the one key it always did.
     */
    fun getRequiredAccountCount(): Int {
        val keyName = currentKeyToAssign.ifEmpty { return 1 }
        val signers = _uiState.value.signers
        return groupKeys(keyName).count { signers[it] == null }.coerceAtLeast(1)
    }

    fun removeSigner(keyName: String) {
        Timber.tag(TAG).d("Removing signer for key: $keyName")
        
        val currentSigners = _uiState.value.signers.toMutableMap()

        // Remove the signer for the specified key (works for both regular and taproot signers)
        currentSigners[keyName] = null
        Timber.tag(TAG).d("Removed signer for key: $keyName")

        _uiState.update {
            it.copy(
                signers = currentSigners,
                areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
            )
        }
        Timber.tag(TAG).d("Updated state after removing signer. Current signers: $currentSigners")
    }

    private fun areAllKeysAssigned(scriptNode: ScriptNode?, signers: Map<String, SignerModel?>): Boolean {
        if (scriptNode == null) return false
        val allKeys = getAllKeysFromScriptNode(scriptNode)
        val areScriptKeysAssigned = allKeys.all { keyName -> signers[keyName] != null }
        
        // Check if taproot keys are assigned when keyPath is present
        val keyPath = _uiState.value.keyPaths
        val scriptNodeMuSig = _uiState.value.scriptNodeMuSig
        
        val isTaprootKeyAssigned = if (keyPath.isNotEmpty()) {
            if (keyPath.size == 1) {
                // Single key scenario - check if the keyPath key has a signer assigned
                keyPath.all { keyName -> signers[keyName] != null }
            } else {
                // Multi-key scenario - check if all keys in scriptNodeMuSig are assigned
                scriptNodeMuSig?.let { muSigNode ->
                    muSigNode.keys.all { keyName -> signers[keyName] != null }
                } == true
            }
        } else {
            true // No taproot key required
        }

        return areScriptKeysAssigned && isTaprootKeyAssigned
    }

    private fun getAllKeysFromScriptNode(node: ScriptNode): Set<String> {
        val keys = node.keys.toMutableSet()
        node.subs.forEach { subNode ->
            keys.addAll(getAllKeysFromScriptNode(subNode))
        }
        return keys
    }

    private fun getAllWalletKeys(): Set<String> {
        val keys = mutableSetOf<String>()
        
        _uiState.value.scriptNode?.let { scriptNode ->
            keys.addAll(getAllKeysFromScriptNode(scriptNode))
        }
        
        _uiState.value.scriptNodeMuSig?.let { scriptNodeMuSig ->
            keys.addAll(getAllKeysFromScriptNode(scriptNodeMuSig))
        }
        
        return keys
    }

    fun getSuggestedSigners(): List<SupportedSigner> {
        return _uiState.value.let { state ->
            state.supportedTypes.filterTaprootSigners(state.addressType, WalletType.MINISCRIPT)
        }
    }

    fun onEventHandled() {
        Timber.tag(TAG).d("onEventHandled called, clearing event: ${_uiState.value.event}")
        _uiState.update { it.copy(event = null) }
    }

    fun changeBip32Path(keyName: String, signer: SignerModel) {
        Timber.tag(TAG).d("changeBip32Path called - keyName: $keyName, signer: ${signer.fingerPrint}")
        _uiState.update {
            it.copy(
                currentKey = keyName,
                currentSignerFingerPrint = signer.fingerPrint,
                event = MiniscriptSharedWalletEvent.OpenChangeBip32Path(keyName, signer)
            )
        }
    }

    fun updateBip32Path(masterSignerId: String, newPath: String) {
        viewModelScope.launch {
            val currentKey = _uiState.value.currentKey
            if (currentKey.isEmpty()) {
                return@launch
            }
            getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Params(
                    masterSignerId, newPath
                )
            ).onSuccess { newSigner ->
                Timber.tag(TAG).d("updateBip32Path - Got new signer for path $newPath: $newSigner")
                // After getting the new signer, check if passphrase is needed
                getMasterSignerUseCase(
                    masterSignerId
                ).onSuccess { masterSigner ->
                    Timber.tag(TAG).d("updateBip32Path - Got master signer: $masterSigner")
                    if (masterSigner.device.needPassPhraseSent == true) {
                        Timber.tag(TAG).d("Master signer requires passphrase, emitting RequestPassphrase event")
                        _uiState.update {
                            it.copy(
                                pendingPassphraseState = PendingPassphraseState(
                                    masterSignerId = masterSignerId,
                                    newPath = newPath,
                                    currentKey = currentKey,
                                    newSigner = newSigner
                                ),
                                event = MiniscriptSharedWalletEvent.RequestPassphrase
                            )
                        }
                        return@launch
                    } else {
                        Timber.tag(TAG).d("Master signer does not require passphrase, continuing with normal flow")
                        // No passphrase needed, continue with the normal flow
                        continueWithBip32Update(newSigner, currentKey, masterSignerId, newPath)
                    }
                }.onFailure { error ->
                    Timber.tag(TAG).e("Failed to get master signer: $error")
                    _uiState.update {
                        it.copy(
                            event = MiniscriptSharedWalletEvent.Error(error.message.orUnknownError()),
                            currentKey = "",
                            currentSignerFingerPrint = null,
                            pendingBip32Update = null
                        )
                    }
                }
            }.onFailure { error ->
                val scan = nfcXpubScanFor(masterSignerType(masterSignerId), error)
                if (scan != NfcXpubScan.NONE) {
                    savedStateHandle[NEW_PATH] = newPath
                    _uiState.update { 
                        it.copy(
                            requestCacheTapSignerXpubEvent = scan == NfcXpubScan.TAPSIGNER,
                            pendingBip32Update = PendingBip32Update(masterSignerId, newPath, currentKey)
                        ) 
                    }
                    if (scan == NfcXpubScan.SATOCHIP) {
                        requestSatochipXpub(SatochipXpubRequest(masterSignerId, _uiState.value.addressType, path = newPath))
                    }
                } else {
                    Timber.tag(TAG).e("Failed to change bip32 path $error")
                    _uiState.update {
                        it.copy(
                            event = MiniscriptSharedWalletEvent.Error(error.message.orUnknownError()),
                            currentKey = "",
                            currentSignerFingerPrint = null,
                            pendingBip32Update = null
                        )
                    }
                }
            }
        }
    }
    
    private suspend fun continueWithBip32Update(newSigner: SingleSigner, currentKey: String, masterSignerId: String, newPath: String) {
        val newSignerModel = singleSignerMapper(newSigner)

        // Check if this update would create a duplicate signer (same fingerprint + same derivation path)
        val wouldCreateDuplicate = checkIfSignerWithSamePathAlreadyUsed(
            newSignerModel.fingerPrint, 
            newSignerModel.derivationPath, 
            currentKey
        )

        if (wouldCreateDuplicate) {
            Timber.tag(TAG).d("BIP32 Update - Showing duplicate warning dialog")
            // Store the pending update and show warning dialog
            _uiState.update {
                it.copy(
                    event = MiniscriptSharedWalletEvent.ShowDuplicateSignerUpdateWarning(
                        newSignerModel, 
                        currentKey
                    ),
                    pendingBip32Update = PendingBip32Update(masterSignerId, newPath, currentKey)
                )
            }
        } else {
            Timber.tag(TAG).d("BIP32 Update - No duplicate found, proceeding with update")
            proceedWithBip32Update(newSignerModel, currentKey)
        }
    }
    
    private fun proceedWithBip32Update(newSignerModel: SignerModel, currentKey: String) {
        val currentSigners = _uiState.value.signers.toMutableMap()
        currentSigners[currentKey] = newSignerModel
        _uiState.update {
            it.copy(
                signers = currentSigners,
                event = MiniscriptSharedWalletEvent.Bip32PathChanged(newSignerModel),
                currentKey = "",
                currentSignerFingerPrint = null,
                pendingBip32Update = null,
                areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
            )
        }
    }
    
    fun proceedWithDuplicateBip32Update() {
        val pendingUpdate = _uiState.value.pendingBip32Update ?: return
        
        viewModelScope.launch {
            getSignerFromMasterSignerUseCase(
                GetSignerFromMasterSignerUseCase.Params(
                    pendingUpdate.masterSignerId, 
                    pendingUpdate.newPath
                )
            ).onSuccess { newSigner ->
                val newSignerModel = singleSignerMapper(newSigner)
                
                // Enable showing BIP32 paths and proceed with the update
                _uiState.update { it.copy(showBip32PathForDuplicates = true) }
                proceedWithBip32Update(newSignerModel, pendingUpdate.currentKey)
                
            }.onFailure { error ->
                Timber.e("Failed to proceed with duplicate bip32 update: $error")
                _uiState.update {
                    it.copy(
                        pendingBip32Update = null
                    )
                }
            }
        }
    }

    fun submitPassphrase(passphrase: String) {
        val pendingState = _uiState.value.pendingPassphraseState ?: run {
            return
        }
        
        viewModelScope.launch {

            sendSignerPassphraseUseCase(
                SendSignerPassphraseUseCase.Param(
                    signerId = pendingState.masterSignerId,
                    passphrase = passphrase
                )
            ).onSuccess {
                // Passphrase sent successfully, continue with the BIP32 update flow
                val newSignerModel = singleSignerMapper(pendingState.newSigner)
                val currentKey = pendingState.currentKey
                
                Timber.tag(TAG).d("Passphrase sent successfully, continuing with BIP32 update")
                
                // Check if this update would create a duplicate signer
                val wouldCreateDuplicate = checkIfSignerWithSamePathAlreadyUsed(
                    newSignerModel.fingerPrint, 
                    newSignerModel.derivationPath, 
                    currentKey
                )
                
                if (wouldCreateDuplicate) {
                    _uiState.update {
                        it.copy(
                            event = MiniscriptSharedWalletEvent.ShowDuplicateSignerUpdateWarning(
                                newSignerModel, 
                                currentKey
                            ),
                            pendingBip32Update = PendingBip32Update(
                                pendingState.masterSignerId, 
                                pendingState.newPath, 
                                currentKey
                            ),
                            pendingPassphraseState = null
                        )
                    }
                    return@launch
                }
                
                // No duplicate found, proceed with the update
                proceedWithBip32Update(newSignerModel, currentKey)
                _uiState.update { it.copy(pendingPassphraseState = null) }
                
            }.onFailure { error ->
                Timber.e("Failed to send passphrase: $error")
                _uiState.update {
                    it.copy(
                        pendingPassphraseState = null
                    )
                }
            }
        }
    }

    fun getKeySignerMap(): Map<String, SingleSigner> {
        val result = mutableMapOf<String, SingleSigner>()
        val scriptNode = _uiState.value.scriptNode ?: return result
        val scriptNodeMuSig = _uiState.value.scriptNodeMuSig
        val signers = _uiState.value.signers
        val keyPath = _uiState.value.keyPaths

        fun traverseNode(node: ScriptNode) {
            // Process keys in current node
            node.keys.forEach { key ->
                signers[key]?.let { signerModel ->
                    result[key] = signerModel.toSingleSigner()
                }
            }

            // Recursively process sub-nodes
            node.subs.forEach { subNode ->
                traverseNode(subNode)
            }
        }

        traverseNode(scriptNode)
        
        scriptNodeMuSig?.let { musigNode ->
            Timber.tag(TAG).d("Adding MuSig keys to keySignerMap: ${musigNode.keys}")
            musigNode.keys.forEach { key ->
                signers[key]?.let { signerModel ->
                    result[key] = signerModel.toSingleSigner()
                }
            }
        }
        
        keyPath.forEach { key ->
            signers[key]?.let { signerModel ->
                Timber.tag(TAG).d("Adding taproot key to keySignerMap: $key -> $signerModel")
                result[key] = signerModel.toSingleSigner()
            }
        }
        
        return result
    }

    private var createWalletJob: Job? = null

    /** Keys (see `pathKey`) whose BIP32 path isn't standard, computed from the current signers. */
    private suspend fun loadNonStandardPathKeys(): Set<String> {
        val state = _uiState.value
        return getNonStandardPathSignersUseCase(
            GetNonStandardPathSignersUseCase.Param(
                signers = state.signers.values.filterNotNull().map { it.toSingleSigner() },
                addressType = state.addressType,
                walletType = WalletType.MINISCRIPT,
            )
        ).getOrDefault(emptySet())
    }

    /** Flags the keys inline when Review wallet opens. */
    fun checkNonStandardPaths() {
        viewModelScope.launch { checkNonStandardPathsNow() }
    }

    private suspend fun checkNonStandardPathsNow() {
        val keys = loadNonStandardPathKeys()
        _uiState.update { it.copy(nonStandardPathKeys = keys) }
    }

    /**
     * Create wallet: re-checks the current signers (never relies on the inline check having
     * finished), then either shows the compatibility sheet or creates the wallet.
     */
    fun onCreateWalletClicked() {
        if (createWalletJob?.isActive == true) return
        createWalletJob = viewModelScope.launch {
            val keys = loadNonStandardPathKeys()
            _uiState.update {
                it.copy(nonStandardPathKeys = keys, showKeyCompatibilityWarning = keys.isNotEmpty())
            }
            if (keys.isEmpty()) createMiniscriptWallet()
        }
    }

    fun dismissKeyCompatibilityWarning() {
        _uiState.update { it.copy(showKeyCompatibilityWarning = false) }
    }

    fun createAnyway() {
        dismissKeyCompatibilityWarning()
        createMiniscriptWallet()
    }

    /** "Remove non-standard keys": empties those slots so they can be re-added on key selection. */
    fun removeNonStandardSigners() {
        val keys = _uiState.value.nonStandardPathKeys
        _uiState.value.signers
            .filterValues { signer -> signer != null && keys.contains(signer.pathKey()) }
            .keys
            .forEach(::removeSigner)
        _uiState.update { it.copy(nonStandardPathKeys = emptySet(), showKeyCompatibilityWarning = false) }
    }

    fun createMiniscriptWallet() {
        val signers = _uiState.value.signers.values.filterNotNull()

        if (signers.isEmpty()) {
            _uiState.update { it.copy(event = MiniscriptSharedWalletEvent.ErrorRes(R.string.nc_miniscript_no_signers_assigned)) }
            return
        }

        viewModelScope.launch {
            createMiniscriptWalletUseCase(
                CreateMiniscriptWalletUseCase.Params(
                    miniscriptTemplate = _uiState.value.miniscriptTemplate,
                    signerMap = getKeySignerMap(),
                    name = _uiState.value.walletName,
                    description = "",
                    addressType = _uiState.value.addressType.ordinal,
                    allowUsedSigner = true,
                    decoyPin = accountManager.getAccount().decoyPin
                )
            ).onSuccess { wallet ->
                Timber.tag(TAG).d("About to emit CreateWalletSuccess event with wallet: $wallet")
                _uiState.update {
                    it.copy(
                        event = MiniscriptSharedWalletEvent.CreateWalletSuccess(wallet)
                    )
                }
                Timber.tag(TAG).d("CreateWalletSuccess event emitted")
            }.onFailure { error ->
                Timber.e("Failed to create miniscript wallet: $error")
                _uiState.update { it.copy(event = MiniscriptSharedWalletEvent.Error(error.message.orUnknownError())) }
            }
        }
    }

    fun resetRequestCacheTapSignerXpub() {
        _uiState.update { it.copy(requestCacheTapSignerXpubEvent = false) }
    }

    fun cacheTapSignerXpub(isoDep: IsoDep?, cvc: String) {
        val masterSignerId = _uiState.value.currentSignerFingerPrint ?: return
        val newPath = savedStateHandle.get<String>(NEW_PATH) ?: return
        Timber.tag(TAG).d("Caching tap signer xpub $masterSignerId with path: $newPath")
        isoDep ?: return
        viewModelScope.launch {
            getSignerFromTapsignerMasterSignerByPathUseCase(
                GetSignerFromTapsignerMasterSignerByPathUseCase.Data(
                    isoDep = isoDep,
                    masterSignerId = masterSignerId,
                    path = newPath,
                    cvc = cvc
                )
            ).onSuccess { newSigner ->
                onXpubRead(newSigner)
            }.onFailure { error ->
                Timber.tag(TAG).e("Failed to cache tap signer xpub: $error")
                onXpubReadFailed(MiniscriptSharedWalletEvent.Error(error.message.orUnknownError()))
            }
        }
    }

    fun resetRequestSatochipXpub() {
        _uiState.update { it.copy(requestSatochipXpubEvent = false) }
    }

    private fun masterSignerType(masterSignerId: String) = masterSigners.find { it.id == masterSignerId }?.type

    private fun accountRequest(masterSignerId: String, index: Int) =
        SatochipXpubRequest(masterSignerId, _uiState.value.addressType, index = index)

    /** Asks for the "New XPUB needed" prompt and a Satochip scan reading [request]. */
    private fun requestSatochipXpub(request: SatochipXpubRequest, onRead: suspend (SingleSigner) -> Unit = ::onXpubRead) {
        Timber.tag(TAG).d("Satochip xpub needed: index=${request.index}, path=${request.path}")
        pendingSatochipXpub = PendingSatochipXpub(request, onRead)
        _uiState.update { it.copy(requestSatochipXpubEvent = true) }
    }

    /** A Satochip key with no unused account cached: the scan reads the account after the last used one. */
    private suspend fun requestSatochipNextAccount(masterSignerId: String, onRead: suspend (SingleSigner) -> Unit) {
        val addressType = _uiState.value.addressType
        getCurrentSignerIndexUseCase(
            GetCurrentSignerIndexUseCase.Param(masterSignerId, WalletType.MULTI_SIG, addressType)
        ).onSuccess { lastUsed ->
            requestSatochipXpub(SatochipXpubRequest(masterSignerId, addressType, index = lastUsed.coerceAtLeast(-1) + 1), onRead)
        }.onFailure { error ->
            _uiState.update { it.copy(event = MiniscriptSharedWalletEvent.Error(error.message.orUnknownError())) }
        }
    }

    /** Cancel on the "New XPUB needed" prompt: nothing is assigned. */
    fun cancelSatochipXpub() {
        pendingSatochipXpub = null
        pendingAddSignerState = null
        _uiState.update { it.copy(pendingBip32Update = null) }
    }

    /**
     * The scan of the "New XPUB needed" prompt for a Satochip key: reads the pending account or
     * path from the card (refusing another card), then continues like a TAPSIGNER read. A wrong
     * PIN asks again and scans again with the same request.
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
                    pendingSatochipXpub = null
                    val messageRes = result.messageRes
                    onXpubReadFailed(
                        if (messageRes != null) MiniscriptSharedWalletEvent.ErrorRes(messageRes)
                        else MiniscriptSharedWalletEvent.Error(result.error.message.orUnknownError())
                    )
                }
            }
        }
    }

    /** The xpub of the pending path or account was read off the card (TAPSIGNER or Satochip). */
    private suspend fun onXpubRead(newSigner: SingleSigner) {
        Timber.tag(TAG).d("new signer $newSigner")
        val currentKey = _uiState.value.currentKey
        if (currentKey.isNotEmpty()) {
            val newSignerModel = singleSignerMapper(newSigner)

            // Check if this update would create a duplicate (only if it's a BIP32 path change)
            val pendingUpdate = _uiState.value.pendingBip32Update
            if (pendingUpdate != null) {
                Timber.tag(TAG).d("Xpub read - Pending BIP32 update found, checking for duplicates")
                val wouldCreateDuplicate = checkIfSignerWithSamePathAlreadyUsed(
                    newSignerModel.fingerPrint,
                    newSignerModel.derivationPath,
                    currentKey
                )

                if (wouldCreateDuplicate) {
                    Timber.tag(TAG).d("Xpub read - Duplicate found, showing warning dialog")
                    // Store the pending update and show warning dialog
                    _uiState.update {
                        it.copy(
                            event = MiniscriptSharedWalletEvent.ShowDuplicateSignerUpdateWarning(
                                newSignerModel,
                                currentKey
                            ),
                            requestCacheTapSignerXpubEvent = false
                        )
                    }
                    return
                }
                Timber.tag(TAG).d("Xpub read - No duplicate found")
            } else {
                Timber.tag(TAG).d("Xpub read - No pending BIP32 update found")
            }

            proceedWithBip32Update(newSignerModel, currentKey)
        }

        // If we have a pending addSignerToState process, resume it
        if (pendingAddSignerState != null) {
            resumeAddSignerProcess()
        }
    }

    private fun onXpubReadFailed(event: MiniscriptSharedWalletEvent) {
        _uiState.update {
            it.copy(
                event = event,
                requestCacheTapSignerXpubEvent = false,
                pendingBip32Update = null
            )
        }
        // Clear pending state on failure
        pendingAddSignerState = null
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

        Timber.tag(TAG).d("Resuming addSignerToState process for key: ${pendingState.keyName}")

        // Resume the process from where it left off
        val currentSigners = _uiState.value.signers.toMutableMap()
        val relatedKeys = pendingState.relatedKeys
        val masterSignerFingerPrint = pendingState.masterSignerFingerPrint
        val derivationPath = pendingState.derivationPath

        viewModelScope.launch {
            // Continue from the index where we left off
            var currentIndex = pendingState.currentIndex
            val startFromIndex = pendingState.processedKeyIndex

            // Process remaining keys starting from where we left off
            for (i in startFromIndex until relatedKeys.size) {
                val key = relatedKeys[i]

                // Only assign a signer if the key hasn't been assigned yet
                if (currentSigners[key] == null) {
                    Timber.tag(TAG).d("Resuming - Getting signer at index: $currentIndex for key: $key")

                    getSignerFromMasterSignerByIndexUseCase(
                        GetSignerFromMasterSignerByIndexUseCase.Param(
                            masterSignerId = masterSignerFingerPrint,
                            index = currentIndex,
                            walletType = WalletType.MULTI_SIG,
                            addressType = _uiState.value.addressType
                        )
                    ).onSuccess { singleSigner ->
                        singleSigner?.let {
                            val model = singleSignerMapper(it)
                            currentSigners[key] = model
                            Timber.tag(TAG).d("Resumed - Added signer: ${model} to key: $key")

                            // Update UI state immediately
                            _uiState.update { state ->
                                state.copy(
                                    signers = currentSigners.toMap(),
                                    areAllKeysAssigned = areAllKeysAssigned(state.scriptNode, currentSigners.toMap())
                                )
                            }
                        } ?: run {
                            Timber.tag(TAG).e("Resumed - No signer found for key: $key at index: $currentIndex")
                        }
                    }.onFailure { error ->
                        Timber.tag(TAG).e("Resumed - Failed to get signer for key: $key at index: $currentIndex, error: $error")

                        // Handle nested NFC key xpub caching case if needed
                        val scan = nfcXpubScanFor(masterSignerType(masterSignerFingerPrint), error)
                        if (scan != NfcXpubScan.NONE) {
                            val isMultisig = isMultisigDerivationPath(derivationPath)
                            val newPath = getPath(currentIndex, _uiState.value.isTestNet, isMultisig)

                            pendingAddSignerState = PendingAddSignerState(
                                masterSignerFingerPrint = masterSignerFingerPrint,
                                derivationPath = derivationPath,
                                keyName = pendingState.keyName,
                                relatedKeys = relatedKeys,
                                currentIndex = currentIndex,
                                processedKeyIndex = i
                            )

                            savedStateHandle[NEW_PATH] = newPath
                            _uiState.update {
                                it.copy(
                                    currentKey = key,
                                    currentSignerFingerPrint = masterSignerFingerPrint,
                                    requestCacheTapSignerXpubEvent = scan == NfcXpubScan.TAPSIGNER
                                )
                            }
                            if (scan == NfcXpubScan.SATOCHIP) {
                                requestSatochipXpub(accountRequest(masterSignerFingerPrint, currentIndex))
                            }
                            return@launch
                        }
                    }
                    currentIndex++
                } else {
                    Timber.tag(TAG).d("Resumed - Skipping already assigned key: $key")
                    // The key the scan stopped at now holds the account just read off the card,
                    // so the next key starts from the account after it.
                    if (i == startFromIndex) currentIndex++
                }
            }

            _uiState.update {
                it.copy(
                    signers = currentSigners,
                    areAllKeysAssigned = areAllKeysAssigned(it.scriptNode, currentSigners)
                )
            }
            Timber.tag(TAG).d("Resumed - Updated state with signers: $currentSigners")
        }
    }

    fun clearAndResetState() {
        singleSigners.clear()
        masterSigners.clear()
        keyPositionMap.clear()
        currentKeyToAssign = ""
        oldSigners = emptySet()
        pendingAddSignerState = null
        pendingSatochipXpub = null
        
        // Preserve important values that should not be reset
        val currentState = _uiState.value
        _uiState.value = MiniscriptSharedWalletState(
            isTestNet = currentState.isTestNet,
            reuseSigner = currentState.reuseSigner,
        )
        
        // Reload basic info
        loadInfo()
    }

    companion object {
        private const val NEW_PATH = "new_path"
        private const val TAG = "miniscript-feature"
    }
}

data class MiniscriptSharedWalletState(
    val scriptNode: ScriptNode? = null,
    val scriptNodeMuSig: ScriptNode? = null,
    val keyPaths: List<String> = emptyList(),
    val supportedTypes: List<SupportedSigner> = emptyList(),
    val signers: Map<String, SignerModel?> = emptyMap(),
    val allSigners: List<SignerModel> = emptyList(),
    val addressType: AddressType = AddressType.ANY,
    val event: MiniscriptSharedWalletEvent? = null,
    val areAllKeysAssigned: Boolean = false,
    val currentKey: String = "",
    val currentSignerFingerPrint: String? = null,
    val miniscriptTemplate: String = "",
    val walletName: String = "",
    val requestCacheTapSignerXpubEvent: Boolean = false,
    /** A Satochip key needs the "New XPUB needed" prompt and a scan; see `getSatochipXpub`. */
    val requestSatochipXpubEvent: Boolean = false,
    val isTestNet: Boolean = false,
    val currentKeyToAssign: String = "",
    val showBip32PathForDuplicates: Boolean = false,
    val pendingBip32Update: PendingBip32Update? = null,
    val pendingPassphraseState: PendingPassphraseState? = null,
    val reuseSigner: Boolean = false,
    val nonStandardPathKeys: Set<String> = emptySet(),
    val showKeyCompatibilityWarning: Boolean = false,
)

sealed class MiniscriptSharedWalletEvent {
    data class Error(val message: String) : MiniscriptSharedWalletEvent()
    data class ErrorRes(@StringRes val resId: Int) : MiniscriptSharedWalletEvent()
    data class OpenChangeBip32Path(val keyName: String, val signer: SignerModel) :
        MiniscriptSharedWalletEvent()

    data class Bip32PathChanged(val signer: SignerModel) : MiniscriptSharedWalletEvent()
    data class CreateWalletSuccess(val wallet: Wallet) : MiniscriptSharedWalletEvent()
    data object RequestCacheTapSignerXpub : MiniscriptSharedWalletEvent()
    data class ShowDuplicateSignerWarning(val signer: SignerModel, val keyName: String) : MiniscriptSharedWalletEvent()
    data class ShowDuplicateSignerUpdateWarning(val signer: SignerModel, val keyName: String) : MiniscriptSharedWalletEvent()
    data object RequestPassphrase : MiniscriptSharedWalletEvent()
}

data class PendingAddSignerState(
    val masterSignerFingerPrint: String,
    val derivationPath: String,
    val keyName: String,
    val relatedKeys: List<String>,
    val currentIndex: Int,
    val processedKeyIndex: Int
)

data class PendingBip32Update(
    val masterSignerId: String,
    val newPath: String,
    val currentKey: String
)

data class PendingPassphraseState(
    val masterSignerId: String,
    val newPath: String,
    val currentKey: String,
    val newSigner: SingleSigner
)