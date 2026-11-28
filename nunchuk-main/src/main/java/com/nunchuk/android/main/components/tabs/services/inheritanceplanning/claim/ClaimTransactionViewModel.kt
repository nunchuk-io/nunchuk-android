package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import com.nunchuk.android.core.util.UiText
import android.content.Context
import android.net.Uri
import android.nfc.NdefRecord
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.domain.ParseWalletDescriptorUseCase
import com.nunchuk.android.core.domain.SignTapSignerPsbtUseCase
import com.nunchuk.android.core.domain.satochip.SignSatochipPsbtUseCase
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.runSatochipAction
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.core.domain.utils.GetTrezorSignTransactionDeeplinkUseCase
import com.nunchuk.android.core.domain.utils.ParseTrezorSignTransactionResponseUseCase
import com.nunchuk.android.core.domain.coldcard.ExportRawPsbtToMk4UseCase
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.TrezorCallbackHolder
import com.nunchuk.android.core.util.TrezorCallbackMethod
import com.nunchuk.android.core.util.formattedName
import com.nunchuk.android.core.util.getFileContentFromUri
import com.nunchuk.android.core.util.isNoInternetException
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.parseTrezorCallback
import com.nunchuk.android.core.util.readableMessage
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nav.args.ClaimTransactionArgs
import com.nunchuk.android.transaction.components.details.TransactionDetailsState
import com.nunchuk.android.transaction.components.details.TransactionMiniscriptUiState
import com.nunchuk.android.transaction.usecase.GetBlockchainExplorerUrlUseCase
import com.nunchuk.android.usecase.CreateShareFileUseCase
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.SaveLocalFileUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.ValueFromAmountUseCase
import com.nunchuk.android.usecase.membership.InheritanceClaimingClaimUseCase
import com.nunchuk.android.usecase.signer.GetPsbtFromMk4UseCase
import com.nunchuk.android.usecase.signer.GetRemoteOrMasterSignerUseCase
import com.nunchuk.android.usecase.signer.SignSoftwarePsbtUseCase
import com.nunchuk.android.usecase.transaction.DecodeTxUseCase
import com.nunchuk.android.type.SignerTag
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.FileOutputStream
import com.nunchuk.android.main.R

@HiltViewModel(assistedFactory = ClaimTransactionViewModel.Factory::class)
class ClaimTransactionViewModel @AssistedInject constructor(
    private val getRemoteOrMasterSignerUseCase: GetRemoteOrMasterSignerUseCase,
    private val singleSignerMapper: SingleSignerMapper,
    private val signSoftwarePsbtUseCase: SignSoftwarePsbtUseCase,
    private val signTapSignerPsbtUseCase: SignTapSignerPsbtUseCase,
    private val signSatochipPsbtUseCase: SignSatochipPsbtUseCase,
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val sendSignerPassphraseUseCase: SendSignerPassphraseUseCase,
    private val inheritanceClaimingClaimUseCase: InheritanceClaimingClaimUseCase,
    private val createShareFileUseCase: CreateShareFileUseCase,
    private val saveLocalFileUseCase: SaveLocalFileUseCase,
    private val exportRawPsbtToMk4UseCase: ExportRawPsbtToMk4UseCase,
    private val getPsbtFromMk4UseCase: GetPsbtFromMk4UseCase,
    private val decodeTxUseCase: DecodeTxUseCase,
    private val valueFromAmountUseCase: ValueFromAmountUseCase,
    private val getBlockchainExplorerUrlUseCase: GetBlockchainExplorerUrlUseCase,
    private val parseWalletDescriptorUseCase: ParseWalletDescriptorUseCase,
    private val getTrezorSignTransactionDeeplinkUseCase: GetTrezorSignTransactionDeeplinkUseCase,
    private val parseTrezorSignTransactionResponseUseCase: ParseTrezorSignTransactionResponseUseCase,
    private val trezorCallbackHolder: TrezorCallbackHolder,
    @ApplicationContext private val applicationContext: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val savedStateHandle: SavedStateHandle,
    @Assisted private val args: ClaimTransactionArgs
) : ViewModel() {

    private val initialTransaction =
        savedStateHandle.get<Transaction>(KEY_SAVED_TRANSACTION) ?: args.transaction
    private val _state = MutableStateFlow(TransactionDetailsState(transaction = initialTransaction))
    val state: StateFlow<TransactionDetailsState> = _state.asStateFlow()
    private val _singleSigners = mutableListOf<SingleSigner>()

    private val _miniscriptState = MutableStateFlow(TransactionMiniscriptUiState())
    val miniscriptState: StateFlow<TransactionMiniscriptUiState> = _miniscriptState.asStateFlow()

    private val _loadingType = MutableStateFlow<LoadingType?>(null)
    val loadingType: StateFlow<LoadingType?> = _loadingType.asStateFlow()

    private val _needPassphrase = MutableStateFlow<String?>(null)
    val needPassphrase: StateFlow<String?> = _needPassphrase.asStateFlow()

    private val _event = MutableSharedFlow<ClaimTransactionEvent>()
    val event = _event.asSharedFlow()

    private val _claimError = MutableStateFlow<UiText?>(null)
    val claimError: StateFlow<UiText?> = _claimError.asStateFlow()

    /** Ledger/BitBox sheet to show; the sheet signs the PSBT and hands it to [handleSignedPsbt]. */
    private val _hardwareSignRequest = MutableStateFlow<HardwareSignRequest?>(null)
    val hardwareSignRequest: StateFlow<HardwareSignRequest?> = _hardwareSignRequest.asStateFlow()

    /** Trezor Suite deeplink awaiting the user's confirmation. */
    private val _trezorSuiteDeeplink = MutableStateFlow<String?>(null)
    val trezorSuiteDeeplink: StateFlow<String?> = _trezorSuiteDeeplink.asStateFlow()

    /**
     * The wallet being claimed, parsed from the descriptor the claim status handed back — the
     * devices below register its policy before signing. There is deliberately no local wallet
     * behind an off-chain claim, so this is the only place it lives.
     */
    private var registrationWallet: Wallet? = null
    private var lastHandledTrezorCallback: String = ""

    init {
        loadSigners()
        viewModelScope.launch {
            trezorCallbackHolder.callbackUri.filterNotNull().collect { callbackUri ->
                if (handleTrezorCallback(callbackUri)) {
                    trezorCallbackHolder.clear(callbackUri)
                }
            }
        }
    }

    private fun loadSigners() {
        if (args.masterSignerIds.size != args.derivationPaths.size) {
            Timber.e("Master signer IDs and derivation paths must have the same size")
            return
        }

        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            try {
                val signers = mutableListOf<SignerModel>()

                val singleSigners = args.masterSignerIds.mapIndexed { index, masterSignerId ->
                    getRemoteOrMasterSignerUseCase(
                        GetRemoteOrMasterSignerUseCase.Data(
                            id = masterSignerId,
                            derivationPath = args.derivationPaths.getOrNull(index).orEmpty()
                        )
                    ).getOrThrow()
                }

                for (singleSigner in singleSigners) {
                    val signerModel = singleSignerMapper(singleSigner)
                    signers.add(signerModel)
                }
                _singleSigners.apply {
                    clear()
                    addAll(singleSigners)
                }

                _state.update { currentState ->
                    currentState.copy(
                        transaction = currentState.transaction,
                        signers = signers,
                        enabledSigners = emptySet()
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to load signers")
            } finally {
                _loadingType.update { null }
            }
        }
    }

    fun checkSoftwarePassphrase(signerModel: SignerModel) {
        val singleSigner = _singleSigners.firstOrNull {
            it.masterFingerprint == signerModel.fingerPrint && it.derivationPath == signerModel.derivationPath
        } ?: return
        viewModelScope.launch {
            if (singleSigner.hasMasterSigner) {
                getMasterSignerUseCase(singleSigner.masterSignerId).onSuccess { masterSigner ->
                    if (masterSigner.device.needPassPhraseSent) {
                        _needPassphrase.update { singleSigner.masterSignerId }
                    } else {
                        signSoftwarePsbt(singleSigner)
                    }
                }.onFailure {
                    Timber.e(it, "Failed to get master signer")
                }
            } else {
                signSoftwarePsbt(singleSigner)
            }
        }
    }

    fun handlePassphrase(passphrase: String) {
        val masterSignerId = _needPassphrase.value ?: return
        viewModelScope.launch {
            sendSignerPassphraseUseCase(
                SendSignerPassphraseUseCase.Param(
                    signerId = masterSignerId,
                    passphrase = passphrase
                )
            ).onSuccess {
                val singleSigner = _singleSigners.firstOrNull {
                    it.masterSignerId == masterSignerId
                } ?: return@launch
                signSoftwarePsbt(singleSigner)
                _needPassphrase.update { null }
            }.onFailure {
                Timber.e(it, "Failed to send passphrase")
            }
        }
    }

    private fun signSoftwarePsbt(singleSigner: SingleSigner) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            val transaction = _state.value.transaction

            val result = signSoftwarePsbtUseCase(
                SignSoftwarePsbtUseCase.Param(
                    masterSignerId = singleSigner.masterSignerId,
                    signers = _singleSigners,
                    psbt = transaction.psbt,
                    subAmount = valueFromAmountUseCase(transaction.subAmount).getOrThrow(),
                    feeRate = valueFromAmountUseCase(transaction.feeRate).getOrThrow(),
                    fee = valueFromAmountUseCase(transaction.fee).getOrThrow(),
                    subtractFeeFromAmount = transaction.subtractFeeFromAmount
                )
            )

            _loadingType.update { null }

            if (result.isSuccess) {
                val signedTransaction = result.getOrThrow()
                updateTransaction(signedTransaction)
            } else {
                Timber.e(result.exceptionOrNull(), "Failed to sign PSBT with software signer")
            }
        }
    }

    fun signTapSignerPsbt(isoDep: IsoDep, cvc: String) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Nfc }
            val transaction = _state.value.transaction

            val result = signTapSignerPsbtUseCase(
                SignTapSignerPsbtUseCase.Data(
                    isoDep = isoDep,
                    cvc = cvc,
                    signers = _singleSigners,
                    psbt = transaction.psbt,
                    subAmount = valueFromAmountUseCase(transaction.subAmount).getOrThrow(),
                    feeRate = valueFromAmountUseCase(transaction.feeRate).getOrThrow(),
                    fee = valueFromAmountUseCase(transaction.fee).getOrThrow(),
                    subtractFeeFromAmount = transaction.subtractFeeFromAmount
                )
            )

            _loadingType.update { null }

            if (result.isSuccess) {
                val signedTransaction = result.getOrThrow()
                updateTransaction(signedTransaction)
            } else {
                Timber.e(result.exceptionOrNull(), "Failed to sign PSBT with tap signer")
            }
        }
    }

    /** The claim key a Satochip scan signs for; set when its Sign is tapped. */
    fun requestSignBySatochip(signer: SignerModel) {
        savedStateHandle[KEY_SATOCHIP_XFP] = signer.fingerPrint
    }

    /**
     * The Satochip sign scan found a card; the PIN is in [controller]. The card signs the claiming
     * PSBT against the claimed wallet when the server sent its descriptor, otherwise against the
     * claim's own keys: for these (non-Taproot) inputs the card only needs its key among the
     * wallet's signers. Another card is refused before anything is signed.
     */
    fun signSatochipPsbt(isoDep: IsoDep, controller: SatochipNfcController) {
        viewModelScope.launch {
            val xfp = savedStateHandle.get<String>(KEY_SATOCHIP_XFP)
            if (_singleSigners.isEmpty()) {
                // The claim keys did not load: nothing to sign against, so do not touch the card.
                controller.onSuccess()
                _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_invalid_signature_try_again)))
                return@launch
            }
            val wallet = satochipSigningWallet()
            val result = controller.runSatochipAction { pin ->
                signSatochipPsbtUseCase(
                    SignSatochipPsbtUseCase.Data(
                        isoDep = isoDep,
                        pin = pin,
                        wallet = wallet,
                        psbt = _state.value.transaction.psbt,
                        expectedXfp = xfp,
                        onProgress = controller::onProgress,
                    )
                )
            }
            when (result) {
                is SatochipActionResult.Success -> {
                    _loadingType.update { LoadingType.Normal }
                    runCatching { decodeSignedPsbt(result.value) }.onFailure {
                        Timber.e(it, "Failed to decode the Satochip-signed PSBT")
                        _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_invalid_signature_try_again)))
                    }.onSuccess {
                        // The card returned the PSBT without its signature: say so instead of nothing.
                        val signed = _state.value.transaction.signers.any { (signerXfp, isSigned) ->
                            isSigned && signerXfp.equals(xfp, ignoreCase = true)
                        }
                        if (!signed) {
                            _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_invalid_signature_try_again)))
                        }
                    }
                    _loadingType.update { null }
                }

                is SatochipActionResult.Failed -> _event.emit(
                    ClaimTransactionEvent.ShowError(
                        result.messageRes?.let { UiText.resource(it) }
                            ?: UiText.Dynamic(result.error.message.orUnknownError())
                    )
                )

                SatochipActionResult.Handled -> Unit
            }
        }
    }

    private suspend fun satochipSigningWallet(): Wallet =
        registrationWallet
            ?: args.registrationBsms.takeIf { it.isNotBlank() }
                ?.let { bsms -> parseWalletDescriptorUseCase(bsms).getOrNull() }
                ?.also { registrationWallet = it }
            ?: Wallet(
                totalRequireSigns = _singleSigners.size.coerceAtLeast(1),
                signers = _singleSigners.toList(),
                addressType = AddressType.NATIVE_SEGWIT,
            )

    fun checkAndClaimIfAllSigned(transaction: Transaction) {
        val signedCount = transaction.signers.values.count { it }
        if (signedCount == args.masterSignerIds.size) {
            performClaim(transaction)
        }
    }

    private fun performClaim(transaction: Transaction) {
        viewModelScope.launch {
            _claimError.update { null }
            _loadingType.update { LoadingType.Normal }
            inheritanceClaimingClaimUseCase(
                InheritanceClaimingClaimUseCase.Param(
                    magic = args.magic,
                    psbt = transaction.psbt,
                )
            ).onSuccess { transactionAdditional ->
                _claimError.update { null }
                _state.update { currentState ->
                    currentState.copy(
                        transaction = currentState.transaction.copy(
                            status = transactionAdditional.status
                        )
                    )
                }
            }.onFailure { exception ->
                Timber.e(exception, "Failed to claim inheritance transaction")
                val errorMessage = if (exception.isNoInternetException) {
                    UiText.resource(R.string.nc_network_unreachable_try_again_later)
                } else {
                    UiText.Dynamic(exception.readableMessage())
                }
                _claimError.update { errorMessage }
            }
            _loadingType.update { null }
        }
    }

    fun updateTransaction(transaction: Transaction) {
        savedStateHandle[KEY_SAVED_TRANSACTION] = transaction
        _state.update { it.copy(transaction = transaction.copy(changeIndex = args.transaction.changeIndex, m = args.masterSignerIds.size)) }
        checkAndClaimIfAllSigned(transaction)
    }

    /**
     * A PSBT scanned back over QR. The import screen decodes it with no wallet, which only finds the
     * signature when the device kept the PSBT metadata; SeedSigner and Krux strip it, so the same
     * PSBT would come back unsigned. Decode it again against the claim's signers, as a file is.
     */
    fun importSignedTransaction(transaction: Transaction) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            try {
                decodeSignedPsbt(transaction.psbt)
            } catch (e: Exception) {
                Timber.e(e, "Failed to decode the imported PSBT against the claim signers")
                updateTransaction(transaction)
            }
            _loadingType.update { null }
        }
    }

    fun importPsbtFromFile(uri: Uri) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            try {
                val fileContent = withContext(ioDispatcher) {
                    getFileContentFromUri(applicationContext.contentResolver, uri)
                } ?: throw Exception("Failed to read file content")
                decodeSignedPsbt(fileContent)
            } catch (_: Exception) {
                _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_invalid_signature_try_again)))
            }
            _loadingType.update { null }
        }
    }

    /** A signed PSBT from any signer, decoded against the claim's signers and taken as the tx. */
    private suspend fun decodeSignedPsbt(psbt: String) {
        val currentTx = _state.value.transaction
        val transaction = decodeTxUseCase(
            DecodeTxUseCase.Param(
                signers = _singleSigners,
                psbt = psbt,
                subAmount = valueFromAmountUseCase(currentTx.subAmount).getOrThrow(),
                feeRate = valueFromAmountUseCase(currentTx.feeRate).getOrThrow(),
                fee = valueFromAmountUseCase(currentTx.fee).getOrThrow(),
                subtractFeeFromAmount = currentTx.subtractFeeFromAmount
            )
        ).getOrThrow()
        updateTransaction(transaction)
    }

    /**
     * The wallet a Ledger/BitBox/Trezor needs, from the descriptor the claim status returned.
     * The server only sends it when a key requires registration; without it these devices have
     * nothing to register or build a deeplink from, and the user is told so.
     */
    private suspend fun resolveRegistrationWallet(tag: SignerTag): Wallet? =
        registrationWallet
            ?: args.registrationBsms.takeIf { it.isNotBlank() }
                ?.let { bsms -> parseWalletDescriptorUseCase(bsms).getOrNull() }
                ?.also { registrationWallet = it }
            ?: run {
                _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_cannot_load_wallet_for_signing, tag.formattedName)))
                null
            }

    /** Ledger and BitBox sign in-app; [tag] only decides which sheet the screen puts up. */
    fun requestSignByHardware(signer: SignerModel, tag: SignerTag) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            resolveRegistrationWallet(tag)?.let { wallet ->
                _hardwareSignRequest.update {
                    HardwareSignRequest(
                        tag = tag,
                        fingerprint = signer.fingerPrint,
                        psbt = _state.value.transaction.psbt,
                        wallet = wallet,
                    )
                }
            }
            _loadingType.update { null }
        }
    }

    fun dismissHardwareSignRequest() = _hardwareSignRequest.update { null }

    /** The in-app sheet signed the PSBT. */
    fun handleSignedPsbt(signedPsbt: String) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            runCatching { decodeSignedPsbt(signedPsbt) }.onFailure {
                _event.emit(ClaimTransactionEvent.ShowError(UiText.resource(R.string.nc_main_invalid_signature_try_again)))
            }
            _loadingType.update { null }
        }
    }

    /** Trezor signs out of the app: build the Trezor Suite deeplink, the screen confirms it. */
    fun requestSignByTrezor(signer: SignerModel) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            resolveRegistrationWallet(SignerTag.TREZOR)?.let { wallet ->
                savedStateHandle[KEY_TREZOR_XFP] = signer.fingerPrint
                getTrezorSignTransactionDeeplinkUseCase(
                    GetTrezorSignTransactionDeeplinkUseCase.Param(
                        wallet = wallet,
                        psbt = _state.value.transaction.psbt,
                        xfp = signer.fingerPrint,
                    )
                ).onSuccess { deeplink -> _trezorSuiteDeeplink.update { deeplink } }
                    .onFailure { _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError())) }
            }
            _loadingType.update { null }
        }
    }

    fun dismissTrezorSuiteDialog() = _trezorSuiteDeeplink.update { null }

    /**
     * Same guards as the other Trezor callback handlers: not ours unless it is a sign-transaction
     * reply, handled once per URI, and only when Suite actually returned something.
     */
    private fun handleTrezorCallback(callbackUri: String): Boolean {
        // The key this screen sent to Suite; absent means the reply is not ours.
        val requestedXfp = savedStateHandle.get<String>(KEY_TREZOR_XFP) ?: return false
        val callback = parseTrezorCallback(callbackUri)
            ?.takeIf { it.method == TrezorCallbackMethod.SIGN_TRANSACTION }
            ?: return false
        if (lastHandledTrezorCallback == callback.rawUri) return true
        lastHandledTrezorCallback = callback.rawUri
        savedStateHandle.remove<String>(KEY_TREZOR_XFP)
        val xfp = callback.xfp.ifBlank { requestedXfp }
        if (callback.response.isBlank()) return true

        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            resolveRegistrationWallet(SignerTag.TREZOR)?.let { wallet ->
                parseTrezorSignTransactionResponseUseCase(
                    ParseTrezorSignTransactionResponseUseCase.Param(
                        wallet = wallet,
                        psbt = _state.value.transaction.psbt,
                        xfp = xfp,
                        response = callback.response,
                    )
                ).mapCatching { signedPsbt -> decodeSignedPsbt(signedPsbt) }
                    .onFailure { _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError())) }
            }
            _loadingType.update { null }
        }
        return true
    }

    fun viewOnBlockExplorer() {
        viewModelScope.launch {
            getBlockchainExplorerUrlUseCase(
                GetBlockchainExplorerUrlUseCase.Params(txId = _state.value.transaction.txId)
            ).onSuccess { url ->
                _event.emit(ClaimTransactionEvent.OpenBlockExplorer(url))
            }.onFailure {
                _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError()))
            }
        }
    }

    /** [fileName] comes from the signer's FILE route. */
    fun saveLocalFile(psbt: String, fileName: String) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            val result = saveLocalFileUseCase(
                SaveLocalFileUseCase.Params(
                    fileName = fileName,
                    fileContent = psbt
                )
            )
            _loadingType.update { null }
            _event.emit(ClaimTransactionEvent.SaveLocalFile(result.isSuccess))
        }
    }

    fun exportTransactionToFile(psbt: String, fileName: String) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.Normal }
            createShareFileUseCase(fileName).onSuccess { filePath ->
                writePsbtToFile(filePath, psbt)
            }.onFailure {
                _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError()))
                _loadingType.update { null }
            }
        }
    }

    private fun writePsbtToFile(filePath: String, psbt: String) {
        viewModelScope.launch {
            val result = runCatching {
                FileOutputStream(filePath).use {
                    it.write(psbt.toByteArray(Charsets.UTF_8))
                }
            }
            _loadingType.update { null }
            if (result.isSuccess) {
                _event.emit(ClaimTransactionEvent.ExportToFileSuccess(filePath))
            } else {
                _event.emit(ClaimTransactionEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun handleExportTransactionToMk4(ndef: Ndef) {
        viewModelScope.launch {
            val psbt = _state.value.transaction.psbt
            if (psbt.isEmpty()) return@launch
            _loadingType.update { LoadingType.ColdCard }
            val result = exportRawPsbtToMk4UseCase(ExportRawPsbtToMk4UseCase.Data(psbt, ndef))
            _loadingType.update { null }
            if (result.isSuccess) {
                _event.emit(ClaimTransactionEvent.ExportTransactionToMk4Success)
            } else {
                _event.emit(ClaimTransactionEvent.ShowError(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun handleImportTransactionFromMk4(records: List<NdefRecord>) {
        viewModelScope.launch {
            _loadingType.update { LoadingType.ColdCard }
            getPsbtFromMk4UseCase(records.toTypedArray()).onSuccess { importedPsbt ->
                runCatching { decodeSignedPsbt(importedPsbt) }.onSuccess {
                    _event.emit(ClaimTransactionEvent.ImportTransactionFromMk4Success)
                }.onFailure {
                    _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError()))
                }
            }.onFailure {
                _event.emit(ClaimTransactionEvent.ShowError(it.message.orUnknownError()))
            }
            _loadingType.update { null }
        }
    }

    enum class LoadingType {
        Normal, Nfc, ColdCard
    }

    companion object {
        private const val KEY_SAVED_TRANSACTION = "saved_transaction"
        private const val KEY_TREZOR_XFP = "claim_trezor_xfp"
        private const val KEY_SATOCHIP_XFP = "claim_satochip_xfp"
    }

    @AssistedFactory
    interface Factory {
        fun create(
            args: ClaimTransactionArgs
        ): ClaimTransactionViewModel
    }
}

/** What the Ledger/BitBox sheet needs to sign the claiming PSBT for one key. */
data class HardwareSignRequest(
    val tag: SignerTag,
    val fingerprint: String,
    val psbt: String,
    val wallet: Wallet,
)

sealed class ClaimTransactionEvent {
    data class SaveLocalFile(val isSuccess: Boolean) : ClaimTransactionEvent()
    data class ExportToFileSuccess(val filePath: String) : ClaimTransactionEvent()
    data class ShowError(val message: UiText) : ClaimTransactionEvent() {
        constructor(message: String) : this(UiText.Dynamic(message))
    }
    data class OpenBlockExplorer(val url: String) : ClaimTransactionEvent()
    data object ExportTransactionToMk4Success : ClaimTransactionEvent()
    data object ImportTransactionFromMk4Success : ClaimTransactionEvent()
}
