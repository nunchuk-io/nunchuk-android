package com.nunchuk.android.signer.satochip

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.domain.satochip.CreateSatochipMasterSignerUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipStatusUseCase
import com.nunchuk.android.core.domain.satochip.InitSatochipUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.satochipErrorMessageRes
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.SATOCHIP_DEFAULT_KEY_NAME
import com.nunchuk.android.core.util.generateUniqueSignerName
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.signer.satochip.setup.SatochipInitRequest
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.UpdateMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nunchuk.android.core.R as CoreR

/**
 * Add-key flow of a Satochip card.
 *
 * 1. Status scan (no PIN) → [route]: a blank card goes to PIN setup, a card without a seed to the
 *    seed source (both end in the init scan, [onInitScanned]), a seeded card asks for the PIN and
 *    is read ([SatochipEvent.RequestKeyScan]).
 * 2. Key scan: the key is created in the same scan under a free default name
 *    ([CreateSatochipMasterSignerUseCase]), so naming it afterwards needs no second scan. A card
 *    already in the app, or a key of another type, creates nothing.
 * 3. [SatochipLocalMatch]: New → "Name your key" (or straight back to a caller that wants the key);
 *    AlreadySatochip → Key Info; DifferentType → the "change key type?" dialog, whose Yes scans
 *    again with `replaceExisting`.
 */
@HiltViewModel
class SatochipViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val getSatochipStatusUseCase: GetSatochipStatusUseCase,
    private val createSatochipMasterSignerUseCase: CreateSatochipMasterSignerUseCase,
    private val initSatochipUseCase: InitSatochipUseCase,
    private val updateMasterSignerUseCase: UpdateMasterSignerUseCase,
    private val getCompoundSignersUseCase: GetCompoundSignersUseCase,
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val masterSignerMapper: MasterSignerMapper,
    private val pushEventManager: PushEventManager,
) : ViewModel() {
    val args: SatochipArgs = savedStateHandle.get<SatochipArgs>(SatochipArgs.EXTRA_ARGS) ?: SatochipArgs()

    private val _state = MutableStateFlow(SatochipUiState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<SatochipEvent>()
    val event = _event.asSharedFlow()

    /**
     * The type change the user confirmed: the card's fingerprint and the name the key keeps. The
     * next key scan replaces the existing key only on that card. Kept across process death.
     */
    private var replaceXfp: String?
        get() = savedStateHandle[KEY_REPLACE_XFP]
        set(value) = savedStateHandle.set(KEY_REPLACE_XFP, value)
    private var replaceName: String?
        get() = savedStateHandle[KEY_REPLACE_NAME]
        set(value) = savedStateHandle.set(KEY_REPLACE_NAME, value)

    /** Id of the key the key scan created, so "Name your key" still works after process death. */
    private var createdSignerId: String?
        get() = savedStateHandle[KEY_CREATED_SIGNER_ID]
        set(value) = savedStateHandle.set(KEY_CREATED_SIGNER_ID, value)

    private val isWalletFlow: Boolean
        get() = args.walletId.isNotEmpty() || args.groupId.isNotEmpty()

    /** Continue from the status the caller already read (Home "Tap NFC"). */
    fun routeScannedStatus() {
        val status = args.scannedStatus ?: return
        // Only once: a recreated screen restores its own step instead.
        if (savedStateHandle.get<Boolean>(KEY_SCANNED_STATUS_ROUTED) == true) return
        savedStateHandle[KEY_SCANNED_STATUS_ROUTED] = true
        viewModelScope.launch { route(status.setupDone, status.seeded) }
    }

    /** The status scan found a card: read its status and route. */
    fun onStatusScanned(isoDep: IsoDep, controller: SatochipNfcController) {
        clearReplace()
        viewModelScope.launch {
            getSatochipStatusUseCase(GetSatochipStatusUseCase.Data(isoDep))
                .onSuccess { status ->
                    controller.onSuccess()
                    route(status.setupDone, status.seeded)
                }.onFailure { e -> onCardError(e, controller) }
        }
    }

    private suspend fun route(setupDone: Boolean, seeded: Boolean) {
        _event.emit(
            when {
                !setupDone -> SatochipEvent.OpenSetupPin
                !seeded -> SatochipEvent.OpenSeedSource
                else -> SatochipEvent.RequestKeyScan
            }
        )
    }

    /** The key scan found a card: the PIN is in [controller]. */
    fun onKeyScanned(isoDep: IsoDep, controller: SatochipNfcController) {
        val pin = controller.pin ?: run {
            controller.onFailure(SatochipException.CardLost())
            return
        }
        viewModelScope.launch {
            val expectedXfp = replaceXfp
            val replace = expectedXfp != null
            val name = replaceName.takeIf { replace } ?: defaultKeyName()
            createSatochipMasterSignerUseCase(
                CreateSatochipMasterSignerUseCase.Data(
                    isoDep = isoDep,
                    pin = pin,
                    name = name,
                    replaceExisting = replace,
                    onProgress = controller::onProgress,
                    expectedXfp = expectedXfp,
                )
            ).onSuccess { match ->
                controller.onSuccess()
                clearReplace()
                onLocalMatch(match, replaced = replace)
            }.onFailure { e -> onCardError(e, controller) }
        }
    }

    /**
     * The init scan of the setup flow found a card: set the PIN if the card has none, import the
     * seed, and add the key under a free default name ([InitSatochipUseCase]). [request] comes from
     * the setup screens; [onInitialized] runs once the card holds the seed, to wipe that data.
     * A card that already held another seed is refused before any key is created.
     */
    fun onInitScanned(
        isoDep: IsoDep,
        controller: SatochipNfcController,
        request: SatochipInitRequest?,
        onInitialized: () -> Unit,
    ) {
        if (request == null) {
            // The setup data is gone (process death between the PIN dialog and the scan).
            controller.onSuccess()
            viewModelScope.launch { _event.emit(SatochipEvent.Error(message = null)) }
            return
        }
        clearReplace()
        viewModelScope.launch {
            initSatochipUseCase(
                InitSatochipUseCase.Data(
                    isoDep = isoDep,
                    pin = request.pin,
                    mnemonic = request.mnemonic,
                    passphrase = request.passphrase,
                    name = defaultKeyName(),
                    retries = request.retries,
                    expectedXfp = request.expectedXfp,
                    onProgress = controller::onProgress,
                )
            ).onSuccess { match ->
                controller.onSuccess()
                onInitialized()
                onLocalMatch(match, replaced = false)
            }.onFailure { e ->
                if (e is SatochipException.WrongCard) {
                    controller.onFailure(e)
                    _event.emit(SatochipEvent.ErrorRes(CoreR.string.nc_satochip_setup_other_seed))
                } else {
                    onCardError(e, controller)
                }
            }
        }
    }

    private suspend fun onLocalMatch(match: SatochipLocalMatch, replaced: Boolean) {
        when (match) {
            is SatochipLocalMatch.New -> {
                val signer = match.masterSigner ?: run {
                    _event.emit(SatochipEvent.Error(message = null))
                    return
                }
                when {
                    args.returnResult -> returnSigner(signer)
                    replaced -> finishAdded(signer, justAdded = true)
                    else -> {
                        createdSignerId = signer.id
                        _state.update { it.copy(createdSigner = signer) }
                        _event.emit(SatochipEvent.OpenName(signer.name))
                    }
                }
            }

            is SatochipLocalMatch.AlreadySatochip -> if (args.returnResult) {
                returnSigner(match.masterSigner)
            } else {
                finishAdded(match.masterSigner, justAdded = false)
            }

            is SatochipLocalMatch.DifferentType -> _state.update { it.copy(typeChange = match) }
        }
    }

    /** "Change key type?" → Yes: scan the card again and replace the existing key. */
    fun confirmTypeChange() {
        val typeChange = _state.value.typeChange ?: return
        replaceXfp = typeChange.xfp
        replaceName = typeChange.existingName.ifBlank { SATOCHIP_DEFAULT_KEY_NAME }
        _state.update { it.copy(typeChange = null) }
        viewModelScope.launch { _event.emit(SatochipEvent.RequestKeyScan) }
    }

    /** "Change key type?" → No: leave the existing key as it is and go back to the caller. */
    fun cancelTypeChange() {
        clearReplace()
        _state.update { it.copy(typeChange = null) }
        viewModelScope.launch { _event.emit(SatochipEvent.Close) }
    }

    /** "Name your key" → Continue. */
    fun saveName(name: String) {
        val newName = name.trim()
        if (newName.isEmpty()) return
        viewModelScope.launch {
            val signer = createdSigner() ?: run {
                _event.emit(SatochipEvent.Error(message = null))
                return@launch
            }
            if (newName == signer.name) {
                finishAdded(signer, justAdded = true)
                return@launch
            }
            _state.update { it.copy(isLoading = true) }
            val renamed = signer.copy(name = newName)
            updateMasterSignerUseCase(renamed)
                .onSuccess {
                    _state.update { it.copy(isLoading = false, createdSigner = renamed) }
                    finishAdded(renamed, justAdded = true)
                }.onFailure { e ->
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(SatochipEvent.Error(e.message.orUnknownError()))
                }
        }
    }

    private suspend fun createdSigner(): MasterSigner? = _state.value.createdSigner
        ?: createdSignerId?.let { id ->
            getMasterSignerUseCase(id).getOrNull()?.also { signer ->
                _state.update { it.copy(createdSigner = signer) }
            }
        }

    private fun clearReplace() {
        replaceXfp = null
        replaceName = null
    }

    /**
     * Key Info, or back to the free wallet / group the key was added to. A failed hand-off is
     * reported and the screen stays, so Continue can try again.
     */
    private suspend fun finishAdded(signer: MasterSigner, justAdded: Boolean) {
        if (isWalletFlow) {
            addToWallet(signer)
                .onSuccess { _event.emit(SatochipEvent.Close) }
                .onFailure { e -> _event.emit(SatochipEvent.Error(e.message.orUnknownError())) }
        } else {
            _event.emit(SatochipEvent.OpenKeyInfo(signer, justAdded))
        }
    }

    private suspend fun returnSigner(signer: MasterSigner) {
        _event.emit(SatochipEvent.ReturnSigner(masterSignerMapper(signer)))
    }

    /** Hands the key's first account to the free wallet or group screen, as the TAPSIGNER flow does. */
    private suspend fun addToWallet(signer: MasterSigner): Result<Unit> = runCatching {
        val walletType = if (args.walletId.isNotEmpty()) {
            val wallet = getWalletDetail2UseCase(args.walletId).getOrThrow()
            if (wallet.signers.size > 1) WalletType.MULTI_SIG else WalletType.SINGLE_SIG
        } else {
            WalletType.MULTI_SIG
        }
        val singleSigner = getSignerFromMasterSignerUseCase(
            GetSignerFromMasterSignerUseCase.Param(
                xfp = signer.id,
                walletType = walletType,
                addressType = AddressType.NATIVE_SEGWIT,
                index = 0,
            )
        ).getOrThrow() ?: error("No key for ${signer.name}")
        pushEventManager.push(PushEvent.LocalUserSignerAdded(singleSigner))
    }

    private suspend fun defaultKeyName(): String {
        val names = runCatching { getCompoundSignersUseCase.execute().first() }
            .map { (masters, remotes) -> masters.map { it.name } + remotes.map { it.name } }
            .getOrDefault(emptyList())
        return generateUniqueSignerName(SATOCHIP_DEFAULT_KEY_NAME, names)
    }

    private suspend fun onCardError(e: Throwable, controller: SatochipNfcController) {
        if (controller.onFailure(e)) return
        val messageRes = e.satochipErrorMessageRes()
        _event.emit(
            if (messageRes != null) SatochipEvent.ErrorRes(messageRes)
            else SatochipEvent.Error(e.message.orUnknownError())
        )
    }
}

private const val KEY_REPLACE_XFP = "satochip_replace_xfp"
private const val KEY_REPLACE_NAME = "satochip_replace_name"
private const val KEY_CREATED_SIGNER_ID = "satochip_created_signer_id"
private const val KEY_SCANNED_STATUS_ROUTED = "satochip_scanned_status_routed"

data class SatochipUiState(
    /** The key created by the key scan, waiting for its name. */
    val createdSigner: MasterSigner? = null,
    /** Set while the "change key type?" dialog is up. */
    val typeChange: SatochipLocalMatch.DifferentType? = null,
    val isLoading: Boolean = false,
)

sealed interface SatochipEvent {
    data object OpenSetupPin : SatochipEvent
    data object OpenSeedSource : SatochipEvent

    /** Ask for the PIN, then scan the card to read (and add) its key. */
    data object RequestKeyScan : SatochipEvent
    data class OpenName(val defaultName: String) : SatochipEvent
    data class OpenKeyInfo(val signer: MasterSigner, val justAdded: Boolean) : SatochipEvent
    data class ReturnSigner(val signer: SignerModel) : SatochipEvent
    data object Close : SatochipEvent
    data class Error(val message: String?) : SatochipEvent
    data class ErrorRes(val messageRes: Int) : SatochipEvent
}
