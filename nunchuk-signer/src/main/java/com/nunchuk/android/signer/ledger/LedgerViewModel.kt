package com.nunchuk.android.signer.ledger

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.model.inheritance.RecoveredKey
import com.nunchuk.android.core.domain.utils.GetBip32PathUseCase
import com.nunchuk.android.core.ledger.LedgerBleController
import com.nunchuk.android.core.ledger.LedgerDevice
import com.nunchuk.android.core.ledger.LedgerRequest
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.core.util.formattedName
import com.nunchuk.android.core.util.generateUniqueSignerName
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.signer.R
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.LedgerUserInteraction
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.CheckExistingKeyUseCase
import com.nunchuk.android.signer.util.createDeviceAccountKeys
import com.nunchuk.android.usecase.CreateSignerUseCase
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.ResultExistingKey
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LedgerScanUiState(
    val isScanning: Boolean = false,
    val devices: List<LedgerDevice> = emptyList(),
    val selectedAddress: String? = null,
    val statusText: UiText? = null,
    val isProcessing: Boolean = false,
    /**
     * True from the Connect tap until the device conversation (fingerprint + every xpub) ends or
     * fails. Guards a second connect — e.g. after the activity is recreated mid-connect.
     */
    val isConnecting: Boolean = false,
    // Wallet config chosen on the "Select wallet & address type" screen; drives get-xpub + createSigner.
    val walletType: WalletType = WalletType.SINGLE_SIG,
    val addressType: AddressType = AddressType.NATIVE_SEGWIT,
    val accountIndex: Int = 0,
    /**
     * Consecutive accounts to read in this one session, starting at [accountIndex]. A miniscript
     * "Reuse keys across policies" slot holds one xpub per policy, and Ledger hands them all over
     * in the same connection (only the unlock / open-Bitcoin-app prompts are per session), so the
     * user pairs the device once. 1 for every other caller.
     */
    val accountCount: Int = 1,
    // Set once the xpub is fetched: the signer waits on the name step (standalone flow) and/or
    // the replace-key confirmation before being persisted.
    val pendingSigner: SingleSigner? = null,
    val existingKeyType: ResultExistingKey? = null,
    val replaceExistingKey: Boolean = false,
    // Prefilled into the "Name your key" field; the connected device name when we have one.
    val defaultSignerName: String = "",
) {
    val selectedDevice: LedgerDevice?
        get() = devices.firstOrNull { it.id == selectedAddress }
}

sealed class LedgerScanEvent {
    data object NavigateToSetKeyName : LedgerScanEvent()

    data class OpenSignerInfo(val signer: SingleSigner) : LedgerScanEvent()

    data class Error(val message: UiText) : LedgerScanEvent()

    /** Verify mode: the restored device matched; [key] is null when its path could not be built. */
    data class Verified(val xfp: String, val key: RecoveredKey?) : LedgerScanEvent()

    /**
     * Verify mode read a device other than the one being verified. The host hands [actualXfp]
     * back as a stand-in key so the seed-phrase host can show "This key doesn't match".
     */
    data class MismatchedDevice(val actualXfp: String) : LedgerScanEvent()

    /** Bluetooth is off; the host owns the "enable Bluetooth" launcher. */
    data object RequestEnableBluetooth : LedgerScanEvent()
}

/**
 * Drives the Ledger add-key flow and owns its transport ([LedgerBleController]), built on the
 * application context so it outlives activity recreation (rotation, fold, resize) and is closed
 * exactly once in [onCleared]. Mirrors [com.nunchuk.android.core.ledger.LedgerSheetViewModel].
 *
 * The caller's per-flow options come from the activity intent via [SavedStateHandle]. Anything
 * that needs the Activity (permission / enable-Bluetooth launchers, setResult + finish) is
 * surfaced as a [LedgerScanEvent] over a buffered channel, so a result that lands while the
 * activity is being recreated is delivered once the new one collects.
 */
@HiltViewModel
class LedgerViewModel @Inject constructor(
    @ApplicationContext context: Context,
    nativeSdk: NunchukNativeSdk,
    savedStateHandle: SavedStateHandle,
    private val createSignerUseCase: CreateSignerUseCase,
    private val getBip32PathUseCase: GetBip32PathUseCase,
    private val checkExistingKeyUseCase: CheckExistingKeyUseCase,
    private val getCompoundSignersUseCase: GetCompoundSignersUseCase,
    private val pushEventManager: PushEventManager,
) : ViewModel() {

    /** Assisted/group membership flows auto-name the key; standalone lets the user name it. */
    val isMembershipFlow: Boolean =
        savedStateHandle.get<Boolean>(LedgerActivity.EXTRA_IS_MEMBERSHIP_FLOW) ?: false

    /**
     * Verifying a seed-phrase backup: the key already exists and the user restored its seed onto
     * this device, so connecting is the whole check. Read the fingerprint and the account xpub,
     * hand them back and let the caller mark the key verified — no key created.
     */
    val isVerifyXfpOnly: Boolean =
        savedStateHandle.get<Boolean>(LedgerActivity.EXTRA_VERIFY_XFP_ONLY) ?: false

    /** Set when the key has to come off a specific device — the other account of an on-chain pair,
     *  or, when verifying a seed-phrase backup, the key that backup belongs to. */
    private val expectedXfp: String =
        savedStateHandle.get<String>(LedgerActivity.EXTRA_EXPECTED_XFP).orEmpty()

    private val _state = MutableStateFlow(
        LedgerScanUiState(
            accountCount = (savedStateHandle.get<Int>(LedgerActivity.EXTRA_ACCOUNT_COUNT) ?: 1)
                .coerceAtLeast(1),
        ).let { initial ->
            if (isMembershipFlow) {
                // Assisted/group membership wallets take multisig keys only, so the config is
                // fixed here instead of on the (skipped) select-wallet-type step. Free group
                // wallet is not this mode.
                initial.copy(
                    walletType = WalletType.MULTI_SIG,
                    addressType = AddressType.NATIVE_SEGWIT,
                    accountIndex = savedStateHandle.get<Int>(LedgerActivity.EXTRA_ACCOUNT_INDEX) ?: 0,
                )
            } else {
                initial
            }
        }
    )
    val state = _state.asStateFlow()

    /** Key names already taken in the app, so a generated name never collides with one. */
    private var existingSignerNames: List<String> = emptyList()

    // Buffered, not a SharedFlow: a result (e.g. the created signer) that lands while the
    // activity is being recreated is delivered once it collects again.
    private val _event = Channel<LedgerScanEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    /** Accounts read from the connected device so far, in account-index order. */
    private var collectedSigners: List<SingleSigner> = emptyList()

    /** Fingerprint of the connected device, read before its xpub(s). */
    private var masterFingerprint: String = ""

    private val listener = object : LedgerBleController.Listener {
        override fun onScanResults(devices: List<LedgerDevice>) = setDevices(devices)

        override fun onScanFinished(found: Int) {
            setScanning(false)
            if (found == 0) setStatus(UiText.resource(R.string.nc_ledger_no_devices_found))
        }

        override fun onConnecting(device: LedgerDevice) {
            setScanning(false)
            setStatus(UiText.resource(R.string.nc_ledger_connecting, device.name))
        }

        override fun onInteraction(interaction: LedgerUserInteraction) {
            setStatus(interactionText(interaction))
        }

        override fun onCommandComplete(request: LedgerRequest, result: String) {
            when (request) {
                LedgerRequest.MASTER_FINGERPRINT -> onMasterFingerprintReceived(result)

                LedgerRequest.XPUB -> {
                    if (isVerifyXfpOnly) {
                        _state.update { it.copy(isConnecting = false) }
                        onVerifyXpubReceived(masterFingerprint = masterFingerprint, xpub = result)
                        return
                    }
                    onXpubReceived(masterFingerprint = masterFingerprint, xpub = result)
                }

                // Only the inline sheets drive sign-message / register / sign-psbt / show-address.
                LedgerRequest.SIGN_MESSAGE,
                LedgerRequest.REGISTER_WALLET,
                LedgerRequest.SIGN_PSBT,
                LedgerRequest.GET_WALLET_ADDRESS -> Unit
            }
        }

        override fun onCommandFailed(request: LedgerRequest, statusWord: Int, message: String) {
            // Add-key doesn't branch on the status word; surface as a plain error.
            setScanning(false)
            reportError(UiText.Dynamic(message))
        }

        override fun onError(message: String) {
            setScanning(false)
            reportError(UiText.Dynamic(message))
        }

        override fun onBluetoothDisabled() {
            _state.update { it.copy(isScanning = false, isConnecting = false) }
            send(LedgerScanEvent.RequestEnableBluetooth)
        }
    }

    private val controller: LedgerBleController = LedgerBleController(context, nativeSdk, listener)

    fun hasBlePermissions(): Boolean = controller.hasBlePermissions()

    fun requiredPermissions(): Array<String> = controller.requiredPermissions()

    fun onPermissionsDenied() {
        send(LedgerScanEvent.Error(UiText.resource(R.string.nc_ledger_bluetooth_permission_required)))
    }

    /** The user declined the system "turn on Bluetooth" prompt (or it couldn't be shown). */
    fun onBluetoothStillOff() {
        setScanning(false)
        setStatus(UiText.resource(R.string.nc_ledger_bluetooth_off))
    }

    /** No-op while connected and talking to the device: a scan would stop that conversation. */
    fun startScan() {
        if (_state.value.isConnecting) return
        _state.update { it.copy(statusText = null, isScanning = true) }
        controller.startScan()
    }

    fun refreshUsb() {
        if (_state.value.isConnecting) return
        controller.refreshUsb()
    }

    /**
     * Connects to the selected device and reads its fingerprint once the transport is ready.
     * No-op while a connection is already in flight — after recreation the new screen would
     * otherwise start a second one over the first.
     */
    fun connect() {
        val current = _state.value
        if (current.isConnecting) return
        val device = current.selectedDevice ?: return
        masterFingerprint = ""
        // A fresh device conversation: drop anything a failed earlier attempt collected.
        collectedSigners = emptyList()
        _state.update { it.copy(isConnecting = true) }
        controller.connect(device)
        controller.whenReady { controller.getMasterFingerprint() }
    }

    /** The user left the device picker: drop the transport so the next attempt starts clean. */
    fun closeConnection() {
        controller.close()
        _state.update { it.copy(isConnecting = false, isScanning = false) }
    }

    private fun onMasterFingerprintReceived(result: String) {
        // Both accounts of an on-chain key slot have to come off one device, otherwise the wallet
        // is built from a key the user never meant to add. In verify mode the same check is what
        // proves the restored seed is the inheritance key.
        if (expectedXfp.isNotEmpty() && !result.equals(expectedXfp, ignoreCase = true)) {
            if (isVerifyXfpOnly) {
                _state.update { it.copy(isConnecting = false) }
                send(LedgerScanEvent.MismatchedDevice(result))
                return
            }
            reportError(UiText.resource(R.string.nc_added_key_xfp_mismatch))
            return
        }
        masterFingerprint = result
        // Verify mode reads the restored account too: a configurable on-chain draft verifies the
        // backup against it, not only the fingerprint.
        val config = _state.value
        controller.getExtendedPublicKey(config.walletType, config.addressType, config.accountIndex)
    }

    private fun setScanning(isScanning: Boolean) = _state.update { it.copy(isScanning = isScanning) }

    private fun setDevices(devices: List<LedgerDevice>) = _state.update { state ->
        // Keep the current selection only if it's still present in the refreshed list.
        val selection = state.selectedAddress?.takeIf { addr -> devices.any { it.id == addr } }
        state.copy(devices = devices, selectedAddress = selection)
    }

    fun selectDevice(address: String) = _state.update { it.copy(selectedAddress = address) }

    private fun setStatus(text: UiText?) = _state.update { it.copy(statusText = text) }

    fun setWalletConfig(walletType: WalletType, addressType: AddressType, index: Int) = _state.update {
        it.copy(walletType = walletType, addressType = addressType, accountIndex = index)
    }

    private fun reportError(message: UiText) = viewModelScope.launch {
        _state.update { it.copy(isProcessing = false, isConnecting = false) }
        _event.send(LedgerScanEvent.Error(message))
    }

    private fun send(event: LedgerScanEvent) = viewModelScope.launch { _event.send(event) }

    /** Verify mode: hand back the restored account so the backup is checked against it. */
    private fun onVerifyXpubReceived(masterFingerprint: String, xpub: String) = viewModelScope.launch {
        val config = _state.value
        val xfp = masterFingerprint.lowercase()
        val path = getBip32PathUseCase(
            GetBip32PathUseCase.Param(
                index = config.accountIndex,
                walletType = config.walletType,
                addressType = config.addressType,
            )
        ).getOrNull()
        _event.send(
            LedgerScanEvent.Verified(
                xfp = xfp,
                key = path?.let { RecoveredKey(xfp = xfp, derivationPath = it, xpub = xpub) },
            )
        )
    }

    /**
     * Confluence "Get XPUB": builds the SingleSigner from the device master fingerprint
     * + extended public key, tagged as a Ledger hardware signer. Membership flows persist it
     * straight away under the auto-generated name; standalone add-key sends the user to the
     * "Name your key" step first. Either way, a key already in the app has to clear the replace
     * confirmation.
     *
     * When the caller asked for more than one account ([LedgerScanUiState.accountCount]) this is
     * one lap of a loop: the signer is collected and the next account is requested over the same
     * session, so all of them are created together once the last xpub is in.
     */
    private fun onXpubReceived(
        masterFingerprint: String,
        xpub: String,
    ) = viewModelScope.launch {
        val config = _state.value
        val index = config.accountIndex + collectedSigners.size
        _state.update { it.copy(isProcessing = true) }
        getBip32PathUseCase(
            GetBip32PathUseCase.Param(
                index = index,
                walletType = config.walletType,
                addressType = config.addressType,
            )
        ).onSuccess { path ->
            val signer = SingleSigner(
                name = SignerTag.LEDGER.formattedName,
                xpub = xpub,
                derivationPath = path,
                masterFingerprint = masterFingerprint.lowercase(),
                type = SignerType.HARDWARE,
                tags = listOf(SignerTag.LEDGER),
            )
            collectedSigners = collectedSigners + signer
            if (collectedSigners.size < config.accountCount) {
                // Same connection, next account: only the device prompts are per-session, so no
                // further user interaction is needed.
                controller.getExtendedPublicKey(
                    config.walletType,
                    config.addressType,
                    config.accountIndex + collectedSigners.size,
                )
                return@launch
            }
            // Every account is in; the device conversation is over.
            _state.update { it.copy(isConnecting = false) }
            // The replace confirmation is about the device, not one of its accounts, so it is
            // asked once — for the first account — and applies to every key created below.
            val firstSigner = collectedSigners.first()
            checkExistingKeyUseCase(CheckExistingKeyUseCase.Params(singleSigner = firstSigner))
                .onSuccess { existingKeyType ->
                    // Read the names before either naming path needs them, so a slow signer
                    // load can't hand out a name that is already taken.
                    refreshExistingSignerNames()
                    _state.update {
                        it.copy(
                            isProcessing = false,
                            pendingSigner = firstSigner,
                            existingKeyType = existingKeyType.takeIf { type -> type != ResultExistingKey.None },
                            replaceExistingKey = false,
                            // Spec names the key after the connected bluetooth/usb device.
                            defaultSignerName = uniqueName(
                                config.selectedDevice?.name?.takeIf(String::isNotBlank)
                                    ?: SignerTag.LEDGER.formattedName
                            ),
                        )
                    }
                    if (existingKeyType == ResultExistingKey.None) {
                        continueToNaming()
                    }
                }.onFailure { e -> reportError(UiText.Dynamic(e.message.orUnknownError())) }
        }.onFailure { e -> reportError(UiText.Dynamic(e.message.orUnknownError())) }
    }

    fun confirmExistingKeyDialog() {
        if (_state.value.pendingSigner == null) return
        _state.update { it.copy(existingKeyType = null, replaceExistingKey = true) }
        viewModelScope.launch { continueToNaming() }
    }

    fun dismissExistingKeyDialog() {
        collectedSigners = emptyList()
        _state.update {
            it.copy(pendingSigner = null, existingKeyType = null, replaceExistingKey = false)
        }
    }

    /**
     * Membership flows auto-name the key "Ledger", stepping up to "Ledger 2", "Ledger 3"… when
     * that name is taken. Standalone add-key stops on the "Name your key" step instead and lets
     * the user name it.
     */
    private suspend fun continueToNaming() {
        if (isMembershipFlow) {
            createSigner(uniqueName(SignerTag.LEDGER.formattedName))
        } else {
            _event.send(LedgerScanEvent.NavigateToSetKeyName)
        }
    }

    private fun uniqueName(baseName: String) =
        generateUniqueSignerName(baseName, existingSignerNames)

    private suspend fun refreshExistingSignerNames() {
        runCatching { getCompoundSignersUseCase.execute().first() }
            .onSuccess { (masterSigners, remoteSigners) ->
                existingSignerNames = masterSigners.map { it.name } + remoteSigners.map { it.name }
            }
    }

    fun createLedgerSigner(name: String) {
        val signerName = name.trim()
        if (signerName.isEmpty()) return
        viewModelScope.launch { createSigner(signerName) }
    }

    private suspend fun createSigner(name: String) {
        val accounts = collectedSigners
        if (accounts.isEmpty()) return
        _state.update { it.copy(isProcessing = true) }
        createDeviceAccountKeys(
            accounts = accounts,
            name = name,
            replace = _state.value.replaceExistingKey,
            takenNames = existingSignerNames,
            createSignerUseCase = createSignerUseCase,
            onCreated = { pushEventManager.push(PushEvent.LocalUserSignerAdded(it)) },
        ).onSuccess { firstCreated ->
            collectedSigners = emptyList()
            _state.update {
                it.copy(
                    isProcessing = false,
                    pendingSigner = null,
                    existingKeyType = null,
                    replaceExistingKey = false,
                )
            }
            _event.send(LedgerScanEvent.OpenSignerInfo(firstCreated))
        }.onFailure { e ->
            _state.update { it.copy(isProcessing = false) }
            _event.send(LedgerScanEvent.Error(UiText.Dynamic(e.message.orUnknownError())))
        }
    }

    private fun interactionText(interaction: LedgerUserInteraction): UiText = when (interaction) {
        LedgerUserInteraction.UNLOCK_DEVICE -> UiText.resource(R.string.nc_ledger_unlock_device)
        LedgerUserInteraction.CONFIRM_OPEN_APP -> UiText.resource(R.string.nc_ledger_confirm_open_app)
        LedgerUserInteraction.VERIFY_ADDRESS -> UiText.resource(R.string.nc_ledger_verify_address)
        LedgerUserInteraction.REGISTER_WALLET -> UiText.resource(R.string.nc_ledger_register_wallet)
        LedgerUserInteraction.SIGN_MESSAGE -> UiText.resource(R.string.nc_ledger_confirm_sign_message)
        LedgerUserInteraction.SIGN_TRANSACTION -> UiText.resource(R.string.nc_ledger_confirm_sign_transaction)
        LedgerUserInteraction.NONE -> UiText.resource(R.string.nc_ledger_communicating)
    }

    override fun onCleared() {
        controller.close()
        super.onCleared()
    }
}
