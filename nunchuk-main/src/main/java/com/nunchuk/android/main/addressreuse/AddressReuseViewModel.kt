package com.nunchuk.android.main.addressreuse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.usecase.addressreuse.GetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.SetAddressReuseDismissedUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Activity-scoped state of the address-reuse flow. */
@HiltViewModel
class AddressReuseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getReusedAddressesUseCase: GetReusedAddressesUseCase,
    private val getAllTagsUseCase: GetAllTagsUseCase,
    private val getAddressReuseDismissedUseCase: GetAddressReuseDismissedUseCase,
    private val setAddressReuseDismissedUseCase: SetAddressReuseDismissedUseCase,
) : ViewModel() {
    val walletId: String = savedStateHandle.get<String>(AddressReuseActivity.EXTRA_WALLET_ID).orEmpty()

    private val _state = MutableStateFlow(AddressReuseUiState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<AddressReuseEvent>()
    val event = _event.asSharedFlow()

    private var loadJob: Job? = null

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

    /** Moving the coins is not available yet; the CTA is a no-op for now. */
    fun onMoveClicked() = Unit

    fun onDismissClicked() {
        viewModelScope.launch {
            setAddressReuseDismissedUseCase(walletId)
                .onSuccess { _event.emit(AddressReuseEvent.Dismissed) }
                .onFailure { _event.emit(AddressReuseEvent.Error(it.message.orUnknownError())) }
        }
    }
}

data class AddressReuseUiState(
    val addresses: List<ReusedAddress> = emptyList(),
    val tags: Map<Int, CoinTag> = emptyMap(),
    val isDismissed: Boolean = false,
    val isLoaded: Boolean = false,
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

sealed class AddressReuseEvent {
    data object Dismissed : AddressReuseEvent()
    data class Error(val message: String) : AddressReuseEvent()
}
