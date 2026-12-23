package com.nunchuk.android.core.ledger

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.R
import com.nunchuk.android.core.domain.utils.HealthCheckSingleSignerUseCase
import com.nunchuk.android.core.domain.utils.LedgerAddressVerifier
import com.nunchuk.android.core.domain.utils.LedgerMessageSigner
import com.nunchuk.android.core.domain.utils.LedgerTransactionSigner
import com.nunchuk.android.core.domain.utils.LedgerWalletRegistrar
import com.nunchuk.android.core.domain.utils.LedgerWrongDeviceException
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.LedgerUserInteraction
import com.nunchuk.android.usecase.GetRemoteSignerUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the connected Ledger is asked to do once the transport is ready. */
sealed interface LedgerSheetAction {
    /** Label of the sheet's primary button, e.g. "Sign transaction" / "Sign message". */
    @get:StringRes
    val connectButtonText: Int

    /** Confluence "2. Sign transaction": verify the device, register if needed, sign + import. */
    data class SignTransaction(
        val walletId: String,
        val txId: String,
        val masterFingerprint: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_ledger_sign_transaction
    }

    /**
     * Same device conversation as [SignTransaction] for a PSBT that isn't a wallet transaction
     * (a dummy transaction): sign [psbt] with the wallet registered as [walletId] and hand the
     * signed PSBT back instead of importing it.
     */
    data class SignPsbt(
        val walletId: String,
        val psbt: String,
        val masterFingerprint: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_ledger_sign_transaction
    }

    /**
     * [SignPsbt] for a [wallet] that isn't stored locally, so it can't be looked up by id: the
     * sign-in dummy transaction, whose wallet is parsed from the BSMS the user pasted.
     */
    data class SignPsbtWithWallet(
        val wallet: Wallet,
        val psbt: String,
        val masterFingerprint: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_ledger_sign_transaction
    }

    /**
     * Confluence "3. Sign message": verify the device is [masterFingerprint], then sign
     * [message] with the key at [derivationPath] and hand the signature back.
     */
    data class SignMessage(
        val masterFingerprint: String,
        val derivationPath: String,
        val message: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_ledger_sign_message
    }

    /**
     * Confluence "Sign message" health check: sign a fixed message with the key at
     * [derivationPath] and verify the signature against the stored [masterFingerprint] signer.
     */
    data class HealthCheck(
        val masterFingerprint: String,
        val derivationPath: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_ledger_sign_message
    }

    /**
     * Register [walletId] on the device and stop there — the wallet's "Ledger" export option,
     * which is the registration every other wallet command opens with, offered on its own.
     */
    data class RegisterWallet(val walletId: String) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_register_wallet_on_device
    }

    /**
     * Confluence "4. Show address on device": register the wallet if needed, show [address] on
     * the device and check the address it derived matches.
     */
    data class VerifyAddress(
        val walletId: String,
        val address: String,
    ) : LedgerSheetAction {
        override val connectButtonText: Int get() = R.string.nc_verify_address_on_device
    }
}

data class LedgerSheetUiState(
    val isScanning: Boolean = false,
    val devices: List<LedgerDevice> = emptyList(),
    val selectedDeviceId: String? = null,
    val statusText: UiText? = null,
    /** True once the device conversation has begun; guards re-connecting mid-flow. */
    val isBusy: Boolean = false,
) {
    val selectedDevice: LedgerDevice?
        get() = devices.firstOrNull { it.id == selectedDeviceId }
}

sealed class LedgerSheetEvent {
    /** The signed PSBT was imported into the wallet; the host should refresh and dismiss. */
    data object SignTransactionSuccess : LedgerSheetEvent()

    /** A dummy transaction was signed; the host turns [signedPsbt] into a signature. */
    data class SignPsbtSuccess(val signedPsbt: String) : LedgerSheetEvent()

    /** A message was signed; the host turns [signature] into a signed-message export. */
    data class SignMessageSuccess(val signature: String) : LedgerSheetEvent()

    /** Health check finished; the outcome is handed to the host (SignerInfo) to display. */
    data class HealthCheckResult(
        val isSuccess: Boolean,
        val errorMessage: String? = null,
    ) : LedgerSheetEvent()

    /** The device showed the address; [isMatch] is whether it derived the one we display. */
    data class VerifyAddressResult(val isMatch: Boolean) : LedgerSheetEvent()

    /** The wallet policy was approved on the device; the host should report and dismiss. */
    data object RegisterWalletSuccess : LedgerSheetEvent()

    /** Connected Ledger isn't the signer we're signing for — ask for the right device. */
    data object WrongDevice : LedgerSheetEvent()

    data class Error(val message: UiText) : LedgerSheetEvent()

    /** Bluetooth is off; the host owns the "enable Bluetooth" launcher. */
    data object RequestEnableBluetooth : LedgerSheetEvent()
}

/**
 * Owns one Ledger sheet session: the BLE/USB transport ([LedgerBleController]), the
 * [LedgerControllerExecutor] adapting it to suspend commands, and whichever
 * [LedgerSheetAction] the host asked for.
 *
 * The transport lives here rather than in the composable so it survives recomposition and is
 * closed exactly once. Everything the transport can't do itself (runtime permissions, turning
 * Bluetooth on) is surfaced as an event for the host to launch.
 */
@HiltViewModel
class LedgerSheetViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    nativeSdk: NunchukNativeSdk,
    private val ledgerTransactionSigner: LedgerTransactionSigner,
    private val ledgerMessageSigner: LedgerMessageSigner,
    private val ledgerAddressVerifier: LedgerAddressVerifier,
    private val ledgerWalletRegistrar: LedgerWalletRegistrar,
    private val getRemoteSignerUseCase: GetRemoteSignerUseCase,
    private val healthCheckSingleSignerUseCase: HealthCheckSingleSignerUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(LedgerSheetUiState())
    val state = _state.asStateFlow()

    // Buffered, not a SharedFlow: a result (e.g. the signed PSBT) that lands while the sheet is
    // being recreated after a configuration change is delivered once it collects again.
    private val _event = Channel<LedgerSheetEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    /** Counts the sheets shown so far, so a result can be matched to the one that asked for it. */
    private var attempt = 0

    /** Set while a health check is in flight; the signature arrives as a command result. */
    private var pendingHealthCheck: LedgerSheetAction.HealthCheck? = null

    private val listener: LedgerBleController.Listener = object : LedgerBleController.Listener {
        override fun onScanResults(devices: List<LedgerDevice>) = _state.update { state ->
            // Keep the current selection only if it's still present in the refreshed list.
            val selection = state.selectedDeviceId?.takeIf { id -> devices.any { it.id == id } }
            state.copy(devices = devices, selectedDeviceId = selection)
        }

        override fun onScanFinished(found: Int) {
            _state.update { it.copy(isScanning = false) }
            if (found == 0) setStatus(UiText.resource(R.string.nc_ledger_no_devices_found))
        }

        override fun onConnecting(device: LedgerDevice) {
            _state.update { it.copy(isScanning = false) }
            setStatus(UiText.resource(R.string.nc_ledger_connecting, device.name))
        }

        override fun onInteraction(interaction: LedgerUserInteraction) {
            setStatus(interactionText(interaction))
        }

        override fun onCommandComplete(request: LedgerRequest, result: String) = when {
            // Health check drives a single command directly; verify the signature it returned.
            request == LedgerRequest.SIGN_MESSAGE && !executor.isAwaiting ->
                verifyHealthCheck(signature = result)
            // Everything else runs through a coordinator; hand results to the executor.
            else -> executor.deliverComplete(result)
        }

        override fun onCommandFailed(request: LedgerRequest, statusWord: Int, message: String) {
            if (executor.isAwaiting) {
                executor.deliverFailure(statusWord, message)
            } else {
                // Health check doesn't branch on the status word; surface as a plain error.
                failPendingHealthCheck()
                emit(LedgerSheetEvent.Error(UiText.Dynamic(message)))
            }
        }

        override fun onError(message: String) {
            // A transport error mid-command fails the in-flight sign; otherwise it's a scan error.
            if (executor.isAwaiting) {
                executor.deliverFailure(statusWord = 0, message = message)
            } else {
                failPendingHealthCheck()
                _state.update { it.copy(isScanning = false) }
                emit(LedgerSheetEvent.Error(UiText.Dynamic(message)))
            }
        }

        override fun onBluetoothDisabled() {
            _state.update { it.copy(isScanning = false) }
            emit(LedgerSheetEvent.RequestEnableBluetooth)
        }
    }

    private val controller: LedgerBleController = LedgerBleController(context, nativeSdk, listener)
    private val executor: LedgerControllerExecutor = LedgerControllerExecutor(controller)

    fun hasBlePermissions(): Boolean = controller.hasBlePermissions()

    fun requiredPermissions(): Array<String> = controller.requiredPermissions()

    fun onPermissionsDenied() {
        emit(
            LedgerSheetEvent.Error(
                UiText.resource(R.string.nc_ledger_bluetooth_permission_required)
            )
        )
    }

    /** The user declined the system "turn on Bluetooth" prompt (or it couldn't be shown). */
    fun onBluetoothStillOff() {
        _state.update { it.copy(isScanning = false) }
        setStatus(UiText.resource(R.string.nc_ledger_bluetooth_off))
    }

    fun startScan() {
        _state.update { it.copy(statusText = null, isScanning = true) }
        controller.startScan()
    }

    fun refreshUsb() = controller.refreshUsb()

    fun selectDevice(deviceId: String) = _state.update { it.copy(selectedDeviceId = deviceId) }

    /**
     * Connects to the selected device and runs [action] once the transport is ready. No-op
     * while a command is already in flight — it's a multi-step device conversation and
     * reconnecting mid-way would drop it.
     */
    fun connect(action: LedgerSheetAction) {
        if (_state.value.isBusy) return
        val device = _state.value.selectedDevice ?: return
        // Busy from the tap, not from the first device command: connecting — and over USB the
        // permission prompt — happens first, and until then nothing on screen would move.
        _state.update { it.copy(isBusy = true) }
        controller.connect(device)
        controller.whenReady { start(action) }
    }

    private fun start(action: LedgerSheetAction) {
        when (action) {
            is LedgerSheetAction.SignTransaction -> signTransaction(action)
            is LedgerSheetAction.SignPsbt -> signPsbt(action)
            is LedgerSheetAction.SignPsbtWithWallet -> signPsbt(action)
            is LedgerSheetAction.SignMessage -> signMessage(action)
            is LedgerSheetAction.HealthCheck -> {
                pendingHealthCheck = action
                controller.signMessage(action.derivationPath, HEALTH_CHECK_MESSAGE)
            }

            is LedgerSheetAction.VerifyAddress -> verifyAddress(action)
            is LedgerSheetAction.RegisterWallet -> registerWallet(action)
        }
    }

    private fun signTransaction(action: LedgerSheetAction.SignTransaction) = viewModelScope.launch {
        val attempt = attempt
        runCatching {
            ledgerTransactionSigner.sign(
                executor = executor,
                walletId = action.walletId,
                txId = action.txId,
                expectedXfp = action.masterFingerprint,
            )
        }.onSuccess {
            deliver(attempt, LedgerSheetEvent.SignTransactionSuccess, isBusy = true)
        }.onFailure { e ->
            emitSignFailure(attempt, e)
        }
    }

    private fun signPsbt(action: LedgerSheetAction.SignPsbt) = signPsbt {
        ledgerTransactionSigner.signPsbt(
            executor = executor,
            walletId = action.walletId,
            psbt = action.psbt,
            expectedXfp = action.masterFingerprint,
        )
    }

    private fun signPsbt(action: LedgerSheetAction.SignPsbtWithWallet) = signPsbt {
        ledgerTransactionSigner.signPsbt(
            executor = executor,
            wallet = action.wallet,
            psbt = action.psbt,
            expectedXfp = action.masterFingerprint,
            // Nothing to cache the registration in: the wallet has no local storage.
            cacheRegistration = false,
        )
    }

    private fun signPsbt(sign: suspend () -> String) = viewModelScope.launch {
        val attempt = attempt
        runCatching { sign() }
            .onSuccess { signedPsbt -> deliver(attempt, LedgerSheetEvent.SignPsbtSuccess(signedPsbt), isBusy = true) }
            .onFailure { e -> emitSignFailure(attempt, e) }
    }

    private fun signMessage(action: LedgerSheetAction.SignMessage) = viewModelScope.launch {
        val attempt = attempt
        runCatching {
            ledgerMessageSigner.sign(
                executor = executor,
                expectedXfp = action.masterFingerprint,
                derivationPath = action.derivationPath,
                message = action.message,
            )
        }.onSuccess { signature ->
            deliver(attempt, LedgerSheetEvent.SignMessageSuccess(signature))
        }.onFailure { e ->
            emitSignFailure(attempt, e)
        }
    }

    private fun verifyAddress(action: LedgerSheetAction.VerifyAddress) = viewModelScope.launch {
        val attempt = attempt
        runCatching {
            ledgerAddressVerifier.verify(
                executor = executor,
                walletId = action.walletId,
                address = action.address,
            )
        }.onSuccess { isMatch ->
            deliver(attempt, LedgerSheetEvent.VerifyAddressResult(isMatch))
        }.onFailure { e ->
            emitSignFailure(attempt, e)
        }
    }

    private fun registerWallet(action: LedgerSheetAction.RegisterWallet) = viewModelScope.launch {
        val attempt = attempt
        runCatching {
            ledgerWalletRegistrar.registerWallet(executor = executor, walletId = action.walletId)
        }.onSuccess {
            deliver(attempt, LedgerSheetEvent.RegisterWalletSuccess)
        }.onFailure { e ->
            emitSignFailure(attempt, e)
        }
    }

    /** Reports a failed command and leaves the sheet retryable (e.g. after connecting the right device). */
    private suspend fun emitSignFailure(attempt: Int, e: Throwable) {
        when (e) {
            is LedgerWrongDeviceException -> deliver(attempt, LedgerSheetEvent.WrongDevice)
            else -> deliver(attempt, LedgerSheetEvent.Error(UiText.Dynamic(e.message.orUnknownError())))
        }
    }

    /**
     * Verifies the signature the Ledger just produced over [HEALTH_CHECK_MESSAGE] against the
     * stored remote signer (matched by xfp + path). A signature from the wrong device simply
     * fails verification, so there's no separate device check here.
     */
    private fun verifyHealthCheck(signature: String) {
        val action = pendingHealthCheck ?: return
        pendingHealthCheck = null
        val attempt = attempt
        viewModelScope.launch {
            getRemoteSignerUseCase(
                GetRemoteSignerUseCase.Data(
                    id = action.masterFingerprint,
                    derivationPath = action.derivationPath,
                )
            ).onSuccess { signer ->
                healthCheckSingleSignerUseCase(
                    HealthCheckSingleSignerUseCase.Param(
                        signer = signer,
                        message = HEALTH_CHECK_MESSAGE,
                        signature = signature,
                    )
                ).onSuccess { status ->
                    emitHealthCheckResult(attempt, isSuccess = status == HealthStatus.SUCCESS)
                }.onFailure { e ->
                    emitHealthCheckResult(attempt, isSuccess = false, errorMessage = e.message)
                }
            }.onFailure { e ->
                emitHealthCheckResult(attempt, isSuccess = false, errorMessage = e.message)
            }
        }
    }

    /**
     * Clears an in-flight health check so the user can retry with the same sheet. A sign in
     * flight is deliberately left busy — its coroutine is still suspended inside
     * [LedgerTransactionSigner], and reconnecting would start a second one.
     */
    private fun failPendingHealthCheck() {
        if (pendingHealthCheck == null) return
        pendingHealthCheck = null
        _state.update { it.copy(isBusy = false) }
    }

    private suspend fun emitHealthCheckResult(
        attempt: Int,
        isSuccess: Boolean,
        errorMessage: String? = null,
    ) = deliver(attempt, LedgerSheetEvent.HealthCheckResult(isSuccess, errorMessage))

    /**
     * Reports the result of [attempt], unless its sheet is gone: the work itself still finishes
     * (e.g. importing the signature), but the next sheet must not take the result for its own.
     */
    private suspend fun deliver(attempt: Int, event: LedgerSheetEvent, isBusy: Boolean = false) {
        if (attempt != this.attempt) return
        _state.update { it.copy(isBusy = isBusy) }
        _event.send(event)
    }

    /**
     * Tears the transport down and clears the picked device / status. The ViewModel is scoped
     * to the host screen, so the sheet calls this when it goes away rather than relying on
     * [onCleared] — otherwise a second attempt would resume a stale session.
     */
    fun closeSession() {
        attempt++
        controller.close()
        // End a command still waiting on the device, or the next sheet's transport error would be
        // taken for its answer and never shown.
        if (executor.isAwaiting) executor.deliverFailure(statusWord = 0, message = "")
        pendingHealthCheck = null
        _state.update { LedgerSheetUiState() }
        // A finished attempt's leftovers must not reach the next sheet.
        while (_event.tryReceive().isSuccess) Unit
    }

    private fun setStatus(text: UiText) = _state.update { it.copy(statusText = text) }

    private fun emit(event: LedgerSheetEvent) = viewModelScope.launch {
        // Everything routed through here ends the attempt (denied permission, Bluetooth off,
        // transport error), so release the button for a retry.
        _state.update { it.copy(isBusy = false) }
        _event.send(event)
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

    companion object {
        // Confluence "Sign message" health-check message. Signed on the device and verified
        // here with HealthCheckSingleSigner (same constant Trezor's health check uses).
        private const val HEALTH_CHECK_MESSAGE = "Run health check"
    }
}
