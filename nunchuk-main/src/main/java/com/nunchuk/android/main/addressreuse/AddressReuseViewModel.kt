package com.nunchuk.android.main.addressreuse

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.main.rollover.toManualFeeRate
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.defaultRate
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.usecase.EstimateFeeForSigningPathsUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.addressreuse.GetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.SetAddressReuseDismissedUseCase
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
) : ViewModel() {
    val walletId: String = savedStateHandle.get<String>(AddressReuseActivity.EXTRA_WALLET_ID).orEmpty()

    private val _state = MutableStateFlow(AddressReuseUiState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<AddressReuseEvent>()
    val event = _event.asSharedFlow()

    private var loadJob: Job? = null
    private var consolidateJob: Job? = null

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

    /** Moving to separate addresses is handled by the host once that flow exists. */
    fun onSeparateSelected() {
        onMoveOptionsDismissed()
        viewModelScope.launch { _event.emit(AddressReuseEvent.MoveToSeparateAddresses) }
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

data class AddressReuseUiState(
    val addresses: List<ReusedAddress> = emptyList(),
    val tags: Map<Int, CoinTag> = emptyMap(),
    val isDismissed: Boolean = false,
    val isLoaded: Boolean = false,
    /** The AR-03 sheet: consolidate into one address or move to separate addresses. */
    val showMoveOptions: Boolean = false,
    /** The last check failed; the list is unknown, so neither the list nor the empty state is shown. */
    val loadError: String? = null,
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

sealed class AddressReuseEvent {
    data object Dismissed : AddressReuseEvent()
    data class Loading(val isLoading: Boolean) : AddressReuseEvent()
    data class Consolidate(val params: ConsolidateParams) : AddressReuseEvent()
    data object MoveToSeparateAddresses : AddressReuseEvent()

    /** Every coin on a reused address is locked or already in a pending transaction. */
    data object NoMovableCoins : AddressReuseEvent()
    data class Error(val message: String) : AddressReuseEvent()
}
