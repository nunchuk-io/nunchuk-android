package com.nunchuk.android.main.addressreuse

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.main.rollover.toManualFeeRate
import com.nunchuk.android.model.Amount
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.defaultRate
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.usecase.EstimateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.addressreuse.ConsolidateServerException
import com.nunchuk.android.usecase.addressreuse.CreateConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.DraftConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.EstimateConsolidateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.addressreuse.GetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.SeparateTransactionsSummary
import com.nunchuk.android.usecase.addressreuse.movedAmount
import com.nunchuk.android.usecase.addressreuse.toSeparateTransactionsSummary
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.SetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.isMovableReusedCoin
import com.nunchuk.android.usecase.addressreuse.withMovableCoins
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import com.nunchuk.android.usecase.wallet.GetUnusedWalletAddressUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import javax.inject.Inject

/** Activity-scoped state of the address-reuse flow. */
@HiltViewModel
class AddressReuseViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val getReusedAddressesUseCase: GetReusedAddressesUseCase,
    private val getAllTagsUseCase: GetAllTagsUseCase,
    private val getAddressReuseDismissedUseCase: GetAddressReuseDismissedUseCase,
    private val setAddressReuseDismissedUseCase: SetAddressReuseDismissedUseCase,
    private val getUnusedWalletAddressUseCase: GetUnusedWalletAddressUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val estimateFeeUseCase: EstimateFeeUseCase,
    private val estimateFeeForSigningPathsUseCase: EstimateFeeForSigningPathsUseCase,
    private val draftConsolidateTransactionsUseCase: DraftConsolidateTransactionsUseCase,
    private val estimateConsolidateFeeForSigningPathsUseCase: EstimateConsolidateFeeForSigningPathsUseCase,
    private val createConsolidateTransactionsUseCase: CreateConsolidateTransactionsUseCase,
    private val assistedWalletManager: AssistedWalletManager,
) : ViewModel() {
    val walletId: String = savedStateHandle.get<String>(AddressReuseActivity.EXTRA_WALLET_ID).orEmpty()

    private val _state = MutableStateFlow(
        AddressReuseUiState(
            // A restored separate screen shows the variant of this wallet until it drafts again.
            separate = savedStateHandle.get<SeparateParams>(KEY_SEPARATE_PARAMS).toRestoredUiState()
        )
    )
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<AddressReuseEvent>()
    val event = _event.asSharedFlow()

    private var loadJob: Job? = null
    private var consolidateJob: Job? = null
    private var separateJob: Job? = null

    /**
     * Transactions created on the device whose server upload failed; Continue retries only the
     * upload. Saved, so a restored process or a new attempt never creates a second set.
     */
    private var pendingServerUpload: PendingSeparateUpload?
        get() = savedStateHandle[KEY_PENDING_SEPARATE_UPLOAD]
        set(value) {
            savedStateHandle[KEY_PENDING_SEPARATE_UPLOAD] = value
        }

    /**
     * The consolidation waiting for the fee screen. Saved so the signing-path picker's result still
     * finds it after the process was killed in the background.
     */
    var pendingConsolidate: ConsolidateParams?
        get() = savedStateHandle[KEY_PENDING_CONSOLIDATE]
        private set(value) {
            savedStateHandle[KEY_PENDING_CONSOLIDATE] = value
        }

    /** The only signing path found by [countConsolidateSigningPaths]. */
    var signingPath: SigningPath? = null
        private set

    init {
        viewModelScope.launch {
            getAddressReuseDismissedUseCase(walletId).collect { result ->
                _state.update { it.copy(isDismissed = result.getOrDefault(false)) }
            }
        }
        loadReusedAddresses()
    }

    /** Reads the reused addresses again, e.g. after a coin was locked or unlocked in coin detail. */
    fun loadReusedAddresses() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            getAllTagsUseCase(walletId).onSuccess { tags ->
                _state.update { it.copy(tags = tags.associateBy(CoinTag::id)) }
            }
            getReusedAddressesUseCase(walletId)
                .onSuccess { addresses ->
                    _state.update { it.copy(addresses = addresses, isLoaded = true, loadError = null) }
                }
                .onFailure { error ->
                    _state.update { it.copy(isLoaded = true, loadError = error.message.orUnknownError()) }
                    _event.emit(AddressReuseEvent.Error(error.message.orUnknownError()))
                }
        }
    }

    /**
     * Coins on one reused address go straight to Consolidate; coins on 2+ addresses ask how to move
     * them first. Locked coins and coins already in a pending transaction are never moved.
     */
    fun onMoveClicked() {
        if (pendingServerUpload != null) {
            // Transactions of an earlier "Move to separate addresses" still owe their upload.
            viewModelScope.launch { _event.emit(AddressReuseEvent.OpenSeparateBroadcast) }
            return
        }
        val movable = _state.value.addresses.withMovableCoins()
        when {
            movable.isEmpty() -> viewModelScope.launch { _event.emit(AddressReuseEvent.NoMovableCoins) }

            movable.size == 1 -> consolidate()
            else -> _state.update { it.copy(showMoveOptions = true) }
        }
    }

    fun onMoveOptionsDismissed() = _state.update { it.copy(showMoveOptions = false) }

    fun onConsolidateSelected() {
        onMoveOptionsDismissed()
        consolidate()
    }

    /**
     * Move to separate addresses: drafts one transaction per reused address at the default
     * fee rate for the summary. An error, or no transaction at all, keeps the user on the list.
     */
    fun onSeparateSelected() {
        onMoveOptionsDismissed()
        if (separateJob?.isActive == true) return
        if (pendingServerUpload != null) {
            // The transactions exist already; only their upload is owed.
            viewModelScope.launch { _event.emit(AddressReuseEvent.OpenSeparateBroadcast) }
            return
        }
        separateJob = viewModelScope.launch {
            _event.emit(AddressReuseEvent.Loading(true))
            val wallet = getWalletDetail2UseCase(walletId).getOrElse {
                // Without the wallet the signing-path step can't be decided.
                _event.emit(AddressReuseEvent.Loading(false))
                _event.emit(AddressReuseEvent.Error(it.message.orUnknownError()))
                return@launch
            }
            val isMiniscript = wallet.miniscript.isNotEmpty()
            val isAssisted = assistedWalletManager.getWalletPlan(walletId) != MembershipPlan.NONE
            separateParams = SeparateParams(isMiniscript = isMiniscript, isAssisted = isAssisted)
            _state.update { it.copy(separate = SeparateUiState(isAssisted = isAssisted)) }
            val drafted = loadSeparateDrafts()
            _event.emit(AddressReuseEvent.Loading(false))
            if (drafted) _event.emit(AddressReuseEvent.OpenSeparateSummary)
        }
    }

    /**
     * Counts the miniscript signing paths that can move each reused address to its own new address.
     * With exactly one, it is kept as the path of the move.
     */
    suspend fun countSeparateSigningPaths(): Result<Int> =
        estimateConsolidateFeeForSigningPathsUseCase(
            EstimateConsolidateFeeForSigningPathsUseCase.Params(walletId = walletId, separateAddress = true)
        ).map { paths ->
            separateSingleSigningPath = paths.singleOrNull()?.first
            paths.size
        }.onFailure {
            _event.emit(AddressReuseEvent.Error(it.message.orUnknownError()))
        }

    /** The only signing path found by [countSeparateSigningPaths]. */
    var separateSingleSigningPath: SigningPath? = null
        private set

    /** An earlier attempt created the transactions; only their server upload is left. */
    val hasPendingUpload: Boolean get() = pendingServerUpload != null

    /** The fee screen is opened with [signingPath]; the review and creation spend with it. */
    fun onSeparateSigningPathSelected(signingPath: SigningPath?) {
        separateParams = separateParams.copy(signingPath = signingPath)
    }

    /**
     * The fee screen returned [feeRate]: drafts the transactions again with it for the
     * review.
     */
    fun onSeparateFeeSelected(feeRate: Amount) {
        if (separateJob?.isActive == true) return
        separateParams = separateParams.copy(feeRate = feeRate)
        separateJob = viewModelScope.launch {
            _event.emit(AddressReuseEvent.Loading(true))
            val drafted = loadSeparateDrafts()
            _event.emit(AddressReuseEvent.Loading(false))
            if (drafted) _event.emit(AddressReuseEvent.OpenSeparateReview)
        }
    }

    /** Drafts again when a separate screen has nothing to show, e.g. after the process was restored. */
    fun ensureSeparateDrafts() {
        // With an upload owed the coins are spent already; only the retry is left to do.
        if (_state.value.separate.summary != null || separateJob?.isActive == true || pendingServerUpload != null) return
        separateJob = viewModelScope.launch {
            _event.emit(AddressReuseEvent.Loading(true))
            loadSeparateDrafts()
            _event.emit(AddressReuseEvent.Loading(false))
        }
    }

    /** Drafts with the current [separateParams] and shows the summary and review rows. */
    private suspend fun loadSeparateDrafts(): Boolean {
        // The locked/pending check and the tags need the addresses (a restored screen drafts at once).
        loadJob?.join()
        val params = separateParams
        val transactions = draftSeparate(params.feeRate, params.signingPath).getOrNull() ?: return false
        val tags = _state.value.tags
        val coins = _state.value.addresses.flatMap { it.unspentOutputs }
        _state.update { state ->
            state.copy(
                separate = state.separate.copy(
                    summary = transactions.toSeparateTransactionsSummary(),
                    isAssisted = params.isAssisted,
                    transactions = transactions.map { tx -> tx.toSeparateRow(coins, tags) },
                )
            )
        }
        return true
    }

    /** Drafts the separate transactions; an error or an empty draft is reported as an event. */
    private suspend fun draftSeparate(feeRate: Amount, signingPath: SigningPath?): Result<List<Transaction>> {
        val result = draftConsolidateTransactionsUseCase(
            DraftConsolidateTransactionsUseCase.Params(
                walletId = walletId,
                separateAddress = true,
                feeRate = feeRate,
                signingPath = signingPath,
            )
        )
        val transactions = result.getOrElse {
            _event.emit(AddressReuseEvent.Error(it.message.orUnknownError()))
            return result
        }
        if (transactions.isEmpty()) {
            _event.emit(AddressReuseEvent.NoSeparateTransactions)
            return Result.failure(IllegalStateException("No transaction drafted"))
        }
        // The library spends every coin left on a reused address, locked or pending ones included.
        if (transactions.spendAnyOf(_state.value.addresses.unmovableOutpoints())) {
            _event.emit(AddressReuseEvent.SeparateSpendsUnmovableCoins)
            return Result.failure(IllegalStateException("Draft spends locked or pending coins"))
        }
        return result
    }

    fun onRandomizeBroadcastChanged(randomize: Boolean) {
        separateParams = separateParams.copy(randomizeBroadcast = randomize)
        _state.update { it.copy(separate = it.separate.copy(randomizeBroadcast = randomize)) }
    }

    fun onBroadcastDaysChanged(days: Int) {
        separateParams = separateParams.copy(days = days)
        _state.update { it.copy(separate = it.separate.copy(days = days)) }
    }

    /**
     * Creates the transactions (broadcast Continue). Assisted wallets also send them to the server, which
     * broadcasts them at random times when asked to.
     */
    fun createSeparateTransactions() {
        if (separateJob?.isActive == true) return
        val params = separateParams
        val separate = _state.value.separate
        val pendingUpload = pendingServerUpload
        // Nothing reviewed (e.g. the restored draft was refused): never create blindly.
        if (pendingUpload == null && separate.summary == null) return
        separateJob = viewModelScope.launch {
            _event.emit(AddressReuseEvent.Loading(true))
            if (pendingUpload == null && !isReviewStillValid(separate)) {
                _event.emit(AddressReuseEvent.Loading(false))
                return@launch
            }
            createConsolidateTransactionsUseCase(
                CreateConsolidateTransactionsUseCase.Params(
                    walletId = walletId,
                    groupId = assistedWalletManager.getGroupId(walletId),
                    isAssisted = params.isAssisted,
                    feeRate = params.feeRate,
                    separateAddress = true,
                    signingPath = params.signingPath,
                    randomizeBroadcast = params.isAssisted && separate.randomizeBroadcast,
                    days = separate.days,
                    createdTxIds = pendingUpload?.txIds,
                    alreadyBatched = pendingUpload?.batched == true,
                )
            ).onSuccess { transactions ->
                pendingServerUpload = null
                loadReusedAddresses()
                _event.emit(AddressReuseEvent.Loading(false))
                if (transactions.isEmpty()) {
                    _event.emit(AddressReuseEvent.NoSeparateTransactions)
                } else {
                    _event.emit(AddressReuseEvent.SeparateTransactionsCreated(transactions.size))
                }
            }.onFailure {
                if (it is ConsolidateServerException) {
                    pendingServerUpload = PendingSeparateUpload(
                        txIds = it.transactions.map(Transaction::txId),
                        batched = it.batched,
                    )
                } else if (pendingUpload != null) {
                    // The owed transactions can't be read any more (e.g. deleted): stop retrying them.
                    pendingServerUpload = null
                }
                // Coins of transactions created before the failure are pending now.
                loadReusedAddresses()
                _event.emit(AddressReuseEvent.Loading(false))
                _event.emit(AddressReuseEvent.Error(it.message.orUnknownError()))
            }
        }
    }

    /**
     * The library creates from the wallet's current coins, not from the reviewed drafts, so draft
     * again right before creating: refuse locked or pending coins (reported by the draft), and send the
     * user back to the review when the transactions changed since.
     */
    private suspend fun isReviewStillValid(reviewed: SeparateUiState): Boolean {
        loadJob?.join()
        val params = separateParams
        val transactions = draftSeparate(params.feeRate, params.signingPath).getOrNull() ?: return false
        val current = transactions.toSeparateTransactionsSummary()
        if (current == reviewed.summary) return true
        val tags = _state.value.tags
        val coins = _state.value.addresses.flatMap { it.unspentOutputs }
        _state.update { state ->
            state.copy(
                separate = state.separate.copy(
                    summary = current,
                    transactions = transactions.map { tx -> tx.toSeparateRow(coins, tags) },
                )
            )
        }
        _event.emit(AddressReuseEvent.SeparateReviewChanged)
        return false
    }

    /** Wallet facts and choices of the separate move, kept across process death. */
    var separateParams: SeparateParams
        get() = savedStateHandle[KEY_SEPARATE_PARAMS] ?: SeparateParams()
        private set(value) {
            savedStateHandle[KEY_SEPARATE_PARAMS] = value
        }

    /** Moves every movable coin on reused addresses to one unused receive address of this wallet. */
    private fun consolidate() {
        if (consolidateJob?.isActive == true) return
        val movable = _state.value.addresses.withMovableCoins()
        val inputs = movable.flatMap { it.unspentOutputs }
        if (inputs.isEmpty()) return
        val spentFromAddresses = movable.filter { it.hasSpent }.map { it.address }
        consolidateJob = viewModelScope.launch {
            _event.emit(AddressReuseEvent.Loading(true))
            val address = getUnusedWalletAddressUseCase(walletId).map { it.firstOrNull() }
            val freshAddress = address.getOrNull()
            if (freshAddress.isNullOrEmpty()) {
                _event.emit(AddressReuseEvent.Loading(false))
                _event.emit(AddressReuseEvent.Error(address.exceptionOrNull()?.message.orUnknownError()))
                return@launch
            }
            val isMiniscript = getWalletDetail2UseCase(walletId).getOrNull()?.miniscript.isNullOrEmpty().not()
            val params = ConsolidateParams(
                address = freshAddress,
                inputs = inputs,
                isMiniscript = isMiniscript,
                spentFromAddresses = spentFromAddresses,
            )
            pendingConsolidate = params
            signingPath = null
            _event.emit(AddressReuseEvent.Loading(false))
            _event.emit(AddressReuseEvent.Consolidate(params))
        }
    }

    /**
     * Counts the miniscript signing paths that can spend [params]: all its coins to its address, fee
     * taken from the amount. With exactly one, it is kept in [signingPath].
     */
    suspend fun countConsolidateSigningPaths(params: ConsolidateParams): Int {
        val feeRate = estimateFeeUseCase(Unit).getOrNull()?.defaultRate?.toManualFeeRate() ?: Amount.ZER0
        val paths = estimateFeeForSigningPathsUseCase(
            EstimateFeeForSigningPathsUseCase.Params(
                walletId = walletId,
                outputs = mapOf(params.address to params.amount),
                inputs = params.txInputs,
                feeRate = feeRate,
                subtractFeeFromAmount = true,
            )
        ).getOrNull().orEmpty()
        signingPath = paths.singleOrNull()?.first
        return paths.size
    }

    fun onDismissClicked() {
        viewModelScope.launch {
            setAddressReuseDismissedUseCase(walletId)
                .onSuccess { _event.emit(AddressReuseEvent.Dismissed) }
                .onFailure { _event.emit(AddressReuseEvent.Error(it.message.orUnknownError())) }
        }
    }
}

private const val KEY_PENDING_CONSOLIDATE = "pending_consolidate"
private const val KEY_SEPARATE_PARAMS = "separate_params"
private const val KEY_PENDING_SEPARATE_UPLOAD = "pending_separate_upload"

/**
 * Transactions created on the device whose server upload is still owed. Only their IDs are saved;
 * the retry reads them from the device.
 */
@Parcelize
data class PendingSeparateUpload(
    val txIds: List<String>,
    val batched: Boolean,
) : Parcelable

/** The screen state a restored process starts from: the wallet variant and broadcast choices. */
private fun SeparateParams?.toRestoredUiState(): SeparateUiState =
    if (this == null) {
        SeparateUiState()
    } else {
        SeparateUiState(isAssisted = isAssisted, randomizeBroadcast = randomizeBroadcast, days = days)
    }

/** Lets the library pick the fee rate. */
private val DEFAULT_FEE_RATE = Amount(-1)

/** Outpoints of the reused coins that must not move: locked, or already in a pending transaction. */
internal fun List<ReusedAddress>.unmovableOutpoints(): Set<String> =
    flatMap { it.unspentOutputs }.filterNot { it.isMovableReusedCoin }.map { "${it.txid}:${it.vout}" }.toSet()

/** Whether any of these transactions spends one of [outpoints]. */
internal fun List<Transaction>.spendAnyOf(outpoints: Set<String>): Boolean =
    outpoints.isNotEmpty() && any { tx -> tx.inputs.any { "${it.first}:${it.second}" in outpoints } }

/** The draft [tx] as a review row, with the tags of the coins it spends. */
internal fun Transaction.toSeparateRow(coins: List<UnspentOutput>, tags: Map<Int, CoinTag>): SeparateTransactionRow {
    val spent = inputs.map { "${it.first}:${it.second}" }.toSet()
    val tagIds = coins.filter { "${it.txid}:${it.vout}" in spent }.flatMap { it.tags }.toSet()
    return SeparateTransactionRow(
        address = outputs.firstOrNull()?.first.orEmpty(),
        amount = movedAmount,
        fee = fee,
        tags = tagIds.mapNotNull { tags[it] }.associateBy(CoinTag::id),
    )
}

data class AddressReuseUiState(
    val addresses: List<ReusedAddress> = emptyList(),
    val tags: Map<Int, CoinTag> = emptyMap(),
    val isDismissed: Boolean = false,
    val isLoaded: Boolean = false,
    /** The move-coins sheet: consolidate into one address or move to separate addresses. */
    val showMoveOptions: Boolean = false,
    /** The last check failed; the list is unknown, so neither the list nor the empty state is shown. */
    val loadError: String? = null,
    /** Move to separate addresses: summary, review and broadcast choices. */
    val separate: SeparateUiState = SeparateUiState(),
) {
    val coinCount: Int get() = addresses.sumOf { it.unspentOutputs.size }

    val intro: ReusedAddressesIntro?
        get() = when {
            addresses.isEmpty() -> null
            addresses.size > 1 -> ReusedAddressesIntro.MULTIPLE_ADDRESSES
            coinCount == 1 && addresses.first().hasSpent -> ReusedAddressesIntro.SINGLE_COIN
            else -> ReusedAddressesIntro.SINGLE_ADDRESS
        }

    val isEmpty: Boolean get() = isLoaded && loadError == null && addresses.isEmpty()
    val showMove: Boolean get() = addresses.isNotEmpty()
    val showDismiss: Boolean get() = addresses.isNotEmpty() && !isDismissed
}

/** Intro copy and primary CTA variant of the list (multiple addresses, one address, one coin). */
enum class ReusedAddressesIntro { MULTIPLE_ADDRESSES, SINGLE_ADDRESS, SINGLE_COIN }

/** One consolidation transaction: [inputs] all go to [address], the fee taken from the amount. */
@Parcelize
data class ConsolidateParams(
    val address: String,
    val inputs: List<UnspentOutput>,
    val isMiniscript: Boolean,
    /** Addresses of [inputs] already spent from, for the grouped coin selection of Customize. */
    val spentFromAddresses: List<String> = emptyList(),
) : Parcelable {
    @IgnoredOnParcel
    val amount: Amount get() = Amount(inputs.sumOf { it.amount.value })
    @IgnoredOnParcel
    val txInputs: List<TxInput> get() = inputs.map { TxInput(it.txid, it.vout) }
}

/** Wallet facts and the user's choices for "Move to separate addresses". */
@Parcelize
data class SeparateParams(
    val isMiniscript: Boolean = false,
    val isAssisted: Boolean = false,
    val signingPath: SigningPath? = null,
    /** -1 lets the library pick the rate. */
    val feeRate: Amount = DEFAULT_FEE_RATE,
    val randomizeBroadcast: Boolean = true,
    val days: Int = DEFAULT_BROADCAST_DAYS,
) : Parcelable

/** The screens of "Move to separate addresses": summary, review, broadcast. */
data class SeparateUiState(
    val summary: SeparateTransactionsSummary? = null,
    val transactions: List<SeparateTransactionRow> = emptyList(),
    /** Assisted wallets can let the server randomize the broadcast; free wallets get a reminder. */
    val isAssisted: Boolean = false,
    val randomizeBroadcast: Boolean = true,
    val days: Int = DEFAULT_BROADCAST_DAYS,
)

/** Days within which the server broadcasts the transactions, preselected as in the design. */
const val DEFAULT_BROADCAST_DAYS = 4

/** One transaction of the review: [amount] goes to [address], [fee] taken from it. */
data class SeparateTransactionRow(
    val address: String,
    val amount: Amount,
    val fee: Amount,
    val tags: Map<Int, CoinTag> = emptyMap(),
)

sealed class AddressReuseEvent {
    data object Dismissed : AddressReuseEvent()
    data class Loading(val isLoading: Boolean) : AddressReuseEvent()
    data class Consolidate(val params: ConsolidateParams) : AddressReuseEvent()
    data object OpenSeparateSummary : AddressReuseEvent()
    data object OpenSeparateReview : AddressReuseEvent()

    /** The transactions changed since the review (coins moved or arrived): review them again. */
    data object SeparateReviewChanged : AddressReuseEvent()

    /** Back to "Before you continue" to retry an upload that failed after the creation. */
    data object OpenSeparateBroadcast : AddressReuseEvent()

    /** The library drafted or created no transaction: no reused address can pay its own fee. */
    data object NoSeparateTransactions : AddressReuseEvent()

    /** The library would also spend locked coins or coins already in a pending transaction. */
    data object SeparateSpendsUnmovableCoins : AddressReuseEvent()
    data class SeparateTransactionsCreated(val count: Int) : AddressReuseEvent()

    /** Every coin on a reused address is locked or already in a pending transaction. */
    data object NoMovableCoins : AddressReuseEvent()
    data class Error(val message: String) : AddressReuseEvent()
}
