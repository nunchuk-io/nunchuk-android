package com.nunchuk.android.signer.bitbox

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.bitbox.BitBoxController
import com.nunchuk.android.core.bitbox.BitBoxDevice
import com.nunchuk.android.core.bitbox.BitBoxRequest
import com.nunchuk.android.core.bitbox.isBitBoxFirmwareTooNew
import com.nunchuk.android.core.bitbox.isOperationError
import com.nunchuk.android.core.bitbox.isSessionLost
import com.nunchuk.android.core.bitbox.isUserCancellation
import com.nunchuk.android.core.bitbox.statusUiText
import com.nunchuk.android.core.domain.utils.GetBip32PathUseCase
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.core.util.formattedName
import com.nunchuk.android.core.util.generateUniqueSignerName
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.inheritance.RecoveredKey
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.signer.R
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.BitBoxErrorCode
import com.nunchuk.android.type.BitBoxUserInteraction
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
import java.util.Locale
import javax.inject.Inject

/**
 * Drives the BitBox add-key flow, mirroring [com.nunchuk.android.signer.ledger.LedgerViewModel]
 * with the BitBox-only steps added: the pairing-code confirmation, and the two dead ends
 * (BitBoxApp required, attestation invalid).
 *
 * Owns the transport ([BitBoxController]) on the application context, the way
 * [com.nunchuk.android.core.bitbox.BitBoxSheetViewModel] does, so a connection survives the
 * activity being recreated (rotation, fold, resize) and is closed exactly once in [onCleared].
 * Every decision about where the flow goes next is made here and delivered as a [BitBoxScanEvent]
 * over a buffered channel — a result landing mid-recreation reaches the new activity — so
 * readiness is never evaluated in two places.
 */
@HiltViewModel
class BitBoxViewModel @Inject constructor(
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
        savedStateHandle.get<Boolean>(BitBoxActivity.EXTRA_IS_MEMBERSHIP_FLOW) ?: false

    /**
     * Verifying a seed-phrase backup: the key already exists and the user restored its seed onto
     * this device, so connecting is the whole check. Read the fingerprint and the account xpub,
     * hand them back and let the caller mark the key verified — no key created.
     */
    val isVerifyXfpOnly: Boolean =
        savedStateHandle.get<Boolean>(BitBoxActivity.EXTRA_VERIFY_XFP_ONLY) ?: false

    /** Set when the key has to come off a specific device — the other account of an on-chain pair,
     *  or, when verifying a seed-phrase backup, the key that backup belongs to. */
    private val expectedXfp: String =
        savedStateHandle.get<String>(BitBoxActivity.EXTRA_EXPECTED_XFP).orEmpty()

    private val _state = MutableStateFlow(
        BitBoxScanUiState(
            accountCount = (savedStateHandle.get<Int>(BitBoxActivity.EXTRA_ACCOUNT_COUNT) ?: 1)
                .coerceAtLeast(1),
        ).let { initial ->
            if (isMembershipFlow) {
                // Assisted/group membership wallets take multisig keys only, so the config is
                // fixed here instead of on the (skipped) select-wallet-type step.
                initial.copy(
                    walletType = WalletType.MULTI_SIG,
                    addressType = AddressType.NATIVE_SEGWIT,
                    accountIndex = savedStateHandle.get<Int>(BitBoxActivity.EXTRA_ACCOUNT_INDEX) ?: 0,
                )
            } else {
                initial
            }
        }
    )
    val state = _state.asStateFlow()

    // Buffered, not a SharedFlow: a result (e.g. the created signer) that lands while the
    // activity is being recreated is delivered once it collects again.
    private val _event = Channel<BitBoxScanEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    /** Key names already taken in the app, so a generated name never collides with one. */
    private var existingSignerNames: List<String> = emptyList()

    /** Accounts read from the connected device so far, in account-index order. */
    private var collectedSigners: List<SingleSigner> = emptyList()

    /**
     * Whether this connection has already had its Noise session rebuilt once. Reset on connect,
     * so a device that keeps losing its session reports instead of looping.
     */
    private var sessionRebuilt = false

    /**
     * Firmware version from the last successful `initialize()`. An `UNSUPPORTED_FIRMWARE` failure
     * carries no version of its own, so this is what lets the message say which end of the
     * supported window the device is on.
     */
    private var lastFirmwareVersion: String = ""

    private val listener = object : BitBoxController.Listener {
        override fun onScanResults(devices: List<BitBoxDevice>) = setDevices(devices)

        override fun onScanFinished(found: Int) {
            setScanning(false)
            if (found == 0) setStatus(UiText.resource(R.string.nc_bitbox_no_devices_found))
        }

        override fun onConnecting(device: BitBoxDevice) {
            setScanning(false)
            setStatus(UiText.resource(R.string.nc_ledger_connecting, device.name))
        }

        override fun onInteraction(interaction: BitBoxUserInteraction) {
            setStatus(interaction.statusUiText())
        }

        override fun onPairingCode(code: String) {
            onPairingCodeReceived(code)
        }

        override fun onProgress(request: BitBoxRequest, progress: Double) {
            // Only the firmware-upgrade path reports progress, and that lives in BitBoxApp now.
        }

        override fun onCommandComplete(request: BitBoxRequest) {
            when (request) {
                BitBoxRequest.INITIALIZE -> {
                    val result = controller.initializeResult()
                    if (result == null) {
                        reportError(UiText.resource(R.string.nc_bitbox_initialize_failed))
                        return
                    }
                    lastFirmwareVersion = result.device.firmwareVersion
                    onInitializeResult(
                        isAttestationInvalid = result.isAttestationInvalid,
                        isFirmwareUpgradeRequired = result.device.firmwareUpgradeRequired,
                        isDeviceInitialized = result.device.initialized,
                        // Confluence §0 gates the far end of the window too. BitBoxApp can't fix
                        // it — the device is ahead of Nunchuk, not behind — so this reports
                        // rather than routing to the "continue in BitBoxApp" screen.
                        unsupportedFirmwareMessage = firmwareMessage(tooNew = true)
                            .takeIf { result.device.firmwareVersion.isBitBoxFirmwareTooNew() },
                    )
                }

                BitBoxRequest.MASTER_FINGERPRINT -> {
                    val fingerprint = controller.resultString()
                    // Both accounts of an on-chain key slot have to come off one device, otherwise
                    // the wallet is built from a key the user never meant to add. In verify mode
                    // the same check is what proves the restored seed is the inheritance key.
                    if (expectedXfp.isNotEmpty() && !fingerprint.equals(expectedXfp, ignoreCase = true)) {
                        if (isVerifyXfpOnly) {
                            send(BitBoxScanEvent.MismatchedDevice(fingerprint))
                            return
                        }
                        reportError(UiText.resource(R.string.nc_added_key_xfp_mismatch))
                        return
                    }
                    // Verify mode reads the restored account as well (path, then xpub): a
                    // configurable on-chain draft verifies the backup against it.
                    onMasterFingerprintReceived(fingerprint)
                }

                BitBoxRequest.XPUB -> {
                    if (isVerifyXfpOnly) {
                        onVerifyXpubReceived(controller.resultString())
                    } else {
                        onXpubReceived(controller.resultString())
                    }
                }

                // Every other command belongs to the sign / health-check flows, not add-key.
                else -> Unit
            }
        }

        override fun onCommandFailed(
            request: BitBoxRequest,
            code: BitBoxErrorCode,
            message: String,
            deviceCode: Int,
        ) {
            setScanning(false)
            when {
                // Confluence §6: a lost Noise session is rebuilt rather than reported — the
                // transport is still up, and initialize() replaces the native session. Capped at
                // one attempt per connection so a device failing this way can't spin.
                code.isSessionLost() && !sessionRebuilt -> {
                    sessionRebuilt = true
                    setStatus(UiText.resource(com.nunchuk.android.core.R.string.nc_bitbox_reconnecting))
                    // initialize() builds a brand-new native session over the transport that is
                    // still connected, and its result restarts the add-key chain from the top —
                    // which is what §6's "restart the operation" amounts to here.
                    controller.initialize()
                }

                // The user said the codes don't match, or declined on the device — not an error
                // worth a toast, just drop back to the picker.
                code.isUserCancellation() -> setProcessing(false)

                // Nunchuk can't prepare the device any more, so route these to the hand-off
                // screen rather than showing a raw protocol message.
                code == BitBoxErrorCode.DEVICE_UNINITIALIZED -> onDeviceNotReady()

                code == BitBoxErrorCode.ATTESTATION -> onAttestationInvalid()

                // "Unsupported" covers both ends of the window and they need opposite actions,
                // so name the version and say which way to go.
                code == BitBoxErrorCode.UNSUPPORTED_FIRMWARE -> reportError(
                    firmwareMessage(tooNew = lastFirmwareVersion.isBitBoxFirmwareTooNew())
                )

                // §6's operation errors: the message alone rarely says which device state was
                // wrong, so the firmware's own error number goes with it.
                code.isOperationError() && deviceCode != 0 -> reportError(
                    UiText.resource(
                        com.nunchuk.android.core.R.string.nc_bitbox_device_error,
                        message,
                        deviceCode,
                    )
                )

                else -> reportError(UiText.Dynamic(message))
            }
        }

        override fun onReboot(request: BitBoxRequest) {
            // Nothing in add-key reboots the device (factory reset / firmware live in BitBoxApp).
            setProcessing(false)
        }

        override fun onDisconnected() {
            setProcessing(false)
            setStatus(UiText.resource(R.string.nc_bitbox_disconnected))
        }

        override fun onError(message: String) {
            setScanning(false)
            reportError(UiText.Dynamic(message))
        }

        override fun onBluetoothDisabled() {
            _state.update { it.copy(isScanning = false, isProcessing = false) }
            send(BitBoxScanEvent.RequestEnableBluetooth)
        }
    }

    private val controller: BitBoxController = BitBoxController(context, nativeSdk, listener)

    fun hasBlePermissions(): Boolean = controller.hasBlePermissions()

    fun requiredPermissions(): Array<String> = controller.requiredPermissions()

    fun onPermissionsDenied() {
        send(BitBoxScanEvent.Error(UiText.resource(R.string.nc_bitbox_bluetooth_permission_required)))
    }

    /** The user declined the system "turn on Bluetooth" prompt (or it couldn't be shown). */
    fun onBluetoothStillOff() {
        setScanning(false)
        setStatus(UiText.resource(R.string.nc_bitbox_bluetooth_off))
    }

    /** No-op while a device conversation is running: scanning stops the connection's scan state. */
    fun startScan() {
        if (_state.value.isProcessing) return
        _state.update {
            it.copy(
                statusText = UiText.resource(com.nunchuk.android.core.R.string.nc_bitbox_scanning),
                isScanning = true,
            )
        }
        controller.startScan()
    }

    fun refreshUsb() {
        if (_state.value.isProcessing) return
        controller.refreshUsb()
    }

    /**
     * Connects to the selected device and opens the session with `initialize()`, whose result
     * decides whether the device is usable at all. No-op while a conversation is already in
     * flight — after recreation the new screen would otherwise start a second one over the first.
     */
    fun connect() {
        val current = _state.value
        if (current.isProcessing) return
        val device = current.selectedDevice ?: return
        collectedSigners = emptyList()
        sessionRebuilt = false
        _state.update { it.copy(isProcessing = true) }
        controller.connect(device)
        controller.whenReady { controller.initialize() }
    }

    /** The user answered the pairing-code comparison. */
    fun confirmPairing(accepted: Boolean) = controller.confirmPairing(accepted)

    /** The user left the device picker (or the flow): drop the transport so a retry starts clean. */
    fun closeConnection() {
        controller.close()
        _state.update { it.copy(isProcessing = false, isScanning = false) }
    }

    private fun setScanning(isScanning: Boolean) = _state.update { it.copy(isScanning = isScanning) }

    private fun setDevices(devices: List<BitBoxDevice>) = _state.update { state ->
        // Keep the current selection only if it's still present in the refreshed list.
        val selection = state.selectedAddress?.takeIf { addr -> devices.any { it.id == addr } }
        state.copy(devices = devices, selectedAddress = selection)
    }

    fun selectDevice(address: String) = _state.update { it.copy(selectedAddress = address) }

    private fun setStatus(text: UiText?) = _state.update { it.copy(statusText = text) }

    private fun setProcessing(isProcessing: Boolean) = _state.update { it.copy(isProcessing = isProcessing) }

    fun setTransport(isUsb: Boolean) = _state.update { it.copy(isUsbTransport = isUsb) }

    fun setWalletConfig(walletType: WalletType, addressType: AddressType, index: Int) =
        _state.update {
            it.copy(walletType = walletType, addressType = addressType, accountIndex = index)
        }

    private fun reportError(message: UiText) = viewModelScope.launch {
        _state.update { it.copy(isProcessing = false) }
        _event.send(BitBoxScanEvent.Error(message))
    }

    private fun send(event: BitBoxScanEvent) = viewModelScope.launch { _event.send(event) }

    /**
     * Firmware copy naming the version and the direction to move in. Falls back to copy that
     * covers both directions when the version is unknown — better than telling someone to update
     * a device that is already ahead of us.
     */
    private fun firmwareMessage(tooNew: Boolean): UiText {
        val version = lastFirmwareVersion.trim()
        if (version.isEmpty()) {
            return UiText.resource(com.nunchuk.android.core.R.string.nc_bitbox_firmware_unsupported)
        }
        val res = if (tooNew) {
            com.nunchuk.android.core.R.string.nc_bitbox_firmware_too_new
        } else {
            com.nunchuk.android.core.R.string.nc_bitbox_firmware_too_old
        }
        return UiText.resource(res, version)
    }

    /** Verify mode: the restored device matched; hand back its fingerprint and account. */
    private fun onVerifyXpubReceived(xpub: String) {
        val config = _state.value
        val xfp = config.masterFingerprint.lowercase(Locale.getDefault())
        val key = if (xpub.isNotEmpty() && config.derivationPath.isNotEmpty()) {
            RecoveredKey(xfp = xfp, derivationPath = config.derivationPath, xpub = xpub)
        } else {
            null
        }
        send(BitBoxScanEvent.Verified(xfp = xfp, key = key))
    }

    /** An AWAITING_USER step surfaced a pairing code — send the user to compare it. */
    private fun onPairingCodeReceived(code: String) = viewModelScope.launch {
        _state.update { it.copy(pairingCode = code) }
        _event.send(BitBoxScanEvent.NavigateToConfirmPairing(code))
    }

    /**
     * Initialization finished. Gates are checked in the order the Confluence page prescribes:
     * attestation first (a device we can't authenticate must not be used at all), then whether
     * the firmware is upgrade-only, then whether the device has been set up. Anything short of
     * ready hands off to BitBoxApp; a ready device continues to the fingerprint.
     */
    /**
     * @param unsupportedFirmwareMessage set when the device is *ahead* of the integration
     * (Confluence §0's "10.0 or newer"). That is the one not-usable case BitBoxApp can't fix, so
     * it is reported rather than routed to the "continue in BitBoxApp" hand-off.
     */
    private fun onInitializeResult(
        isAttestationInvalid: Boolean,
        isFirmwareUpgradeRequired: Boolean,
        isDeviceInitialized: Boolean,
        unsupportedFirmwareMessage: UiText? = null,
    ) = viewModelScope.launch {
        when {
            isAttestationInvalid -> emitNotUsable(BitBoxScanEvent.NavigateToAttestationWarning)
            unsupportedFirmwareMessage != null -> reportError(unsupportedFirmwareMessage)
            isFirmwareUpgradeRequired || !isDeviceInitialized ->
                emitNotUsable(BitBoxScanEvent.NavigateToBitBoxAppRequired)
            // Stay in the processing state: the device conversation continues straight away.
            else -> {
                // Over BLE the app side is authenticated by bonding, so pairing can resolve
                // without the user ever answering — take the code screen down rather than
                // leaving it stranded.
                _event.send(BitBoxScanEvent.DismissConfirmPairing)
                controller.getMasterFingerprint()
            }
        }
    }

    /** The device reported it is uninitialized or on upgrade-only firmware — design screen 05B. */
    private fun onDeviceNotReady() = viewModelScope.launch {
        emitNotUsable(BitBoxScanEvent.NavigateToBitBoxAppRequired)
    }

    /** The device failed its genuineness check — design screen 05C. */
    private fun onAttestationInvalid() = viewModelScope.launch {
        emitNotUsable(BitBoxScanEvent.NavigateToAttestationWarning)
    }

    /** Both dead ends stop the spinner: nothing further is asked of the device. */
    private suspend fun emitNotUsable(event: BitBoxScanEvent) {
        _state.update { it.copy(isProcessing = false) }
        _event.send(event)
    }

    /**
     * The device reported its master fingerprint. Resolve the derivation path for the chosen
     * wallet config and ask the caller to read the xpub at it.
     */
    private fun onMasterFingerprintReceived(masterFingerprint: String) = viewModelScope.launch {
        val config = _state.value
        _state.update { it.copy(isProcessing = true, masterFingerprint = masterFingerprint) }
        getBip32PathUseCase(
            GetBip32PathUseCase.Param(
                index = config.accountIndex,
                walletType = config.walletType,
                addressType = config.addressType,
            )
        ).onSuccess { path ->
            _state.update { it.copy(derivationPath = path) }
            controller.getExtendedPublicKey(path)
        }.onFailure { e -> reportError(UiText.Dynamic(e.message.orUnknownError())) }
    }

    /**
     * Confluence "Get XPUB": builds the SingleSigner from the master fingerprint read earlier
     * plus this extended public key, tagged as a BitBox hardware signer. Membership flows persist
     * it straight away under the auto-generated name; standalone add-key sends the user to the
     * "Name your key" step first. Either way, a key already in the app has to clear the replace
     * confirmation.
     */
    private fun onXpubReceived(xpub: String) = viewModelScope.launch {
        val config = _state.value
        if (config.masterFingerprint.isEmpty() || config.derivationPath.isEmpty()) {
            reportError(UiText.Dynamic("Missing BitBox key details"))
            return@launch
        }
        _state.update { it.copy(isProcessing = true) }
        val signer = SingleSigner(
            name = SignerTag.BITBOX.formattedName,
            xpub = xpub,
            derivationPath = config.derivationPath,
            masterFingerprint = config.masterFingerprint.lowercase(),
            type = SignerType.HARDWARE,
            tags = listOf(SignerTag.BITBOX),
        )
        collectedSigners = collectedSigners + signer
        if (collectedSigners.size < config.accountCount) {
            requestNextAccount(config.accountIndex + collectedSigners.size)
            return@launch
        }
        // The replace confirmation is about the device, not one of its accounts, so it is asked
        // once — for the first account — and applies to every key created below.
        val firstSigner = collectedSigners.first()
        checkExistingKeyUseCase(CheckExistingKeyUseCase.Params(singleSigner = firstSigner))
            .onSuccess { existingKeyType ->
                // Read the names before either naming path needs them, so a slow signer load
                // can't hand out a name that is already taken.
                refreshExistingSignerNames()
                _state.update {
                    it.copy(
                        isProcessing = false,
                        pendingSigner = firstSigner,
                        existingKeyType = existingKeyType.takeIf { type -> type != ResultExistingKey.None },
                        replaceExistingKey = false,
                        // Design names the key after the connected device.
                        defaultSignerName = uniqueName(
                            config.selectedDevice?.name?.takeIf(String::isNotBlank)
                                ?: SignerTag.BITBOX.formattedName
                        ),
                    )
                }
                if (existingKeyType == ResultExistingKey.None) {
                    continueToNaming()
                }
            }.onFailure { e -> reportError(UiText.Dynamic(e.message.orUnknownError())) }
    }

    /**
     * Reads the next account over the session that is already open. Only the pairing/unlock steps
     * are per-session, so this needs nothing further from the user.
     */
    private suspend fun requestNextAccount(index: Int) {
        val config = _state.value
        getBip32PathUseCase(
            GetBip32PathUseCase.Param(
                index = index,
                walletType = config.walletType,
                addressType = config.addressType,
            )
        ).onSuccess { path ->
            _state.update { it.copy(derivationPath = path) }
            controller.getExtendedPublicKey(path)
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
     * Membership flows auto-name the key "BitBox", stepping up to "BitBox 2", "BitBox 3"… when
     * that name is taken. Standalone add-key stops on the "Name your key" step instead.
     */
    private suspend fun continueToNaming() {
        if (isMembershipFlow) {
            createSigner(uniqueName(SignerTag.BITBOX.formattedName))
        } else {
            _event.send(BitBoxScanEvent.NavigateToSetKeyName)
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

    fun createBitBoxSigner(name: String) {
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
            _event.send(BitBoxScanEvent.OpenSignerInfo(firstCreated))
        }.onFailure { e ->
            _state.update { it.copy(isProcessing = false) }
            _event.send(BitBoxScanEvent.Error(UiText.Dynamic(e.message.orUnknownError())))
        }
    }
}
