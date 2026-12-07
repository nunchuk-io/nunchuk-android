package com.nunchuk.android.signer.satochip.setup

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.satochip.SATOCHIP_DEFAULT_PIN_RETRIES
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.usecase.CheckMnemonicUseCase
import com.nunchuk.android.usecase.GenerateMnemonicUseCase
import com.nunchuk.android.usecase.GetMasterFingerprintUseCase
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
 * Setup of a blank or unseeded Satochip: PIN (blank card only) → seed (create + back up + verify,
 * or import) → passphrase → the init scan, run by the activity with [initRequest].
 *
 * Scoped to the activity. The PIN, the seed and the passphrase live in this object only: never in
 * the [SavedStateHandle] or the saved instance state, and they are wiped by [clear] once the card
 * is initialized and when the flow is left ([onCleared]). After process death they are gone, and
 * the activity starts the setup again ([attach]).
 */
@HiltViewModel
class SatochipSetupViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val generateMnemonicUseCase: GenerateMnemonicUseCase,
    private val checkMnemonicUseCase: CheckMnemonicUseCase,
    private val getMasterFingerprintUseCase: GetMasterFingerprintUseCase,
) : ViewModel() {
    private val args: SatochipArgs = savedStateHandle.get<SatochipArgs>(SatochipArgs.EXTRA_ARGS) ?: SatochipArgs()

    private val _state = MutableStateFlow(SatochipSetupUiState(isAssisted = args.isAssisted))
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<SatochipSetupEvent>()
    val event = _event.asSharedFlow()

    /** New PIN of a blank card; null for a card that already has one (asked at the init scan). */
    private var newPin: String? = null
    private var mnemonic: String? = null
    private var passphrase: String = ""
    private var expectedXfp: String? = null

    /** False when nothing was entered yet, or it was lost with the process. */
    val hasSecrets: Boolean
        get() = newPin != null || mnemonic != null || _state.value.words.isNotEmpty() ||
            _state.value.importText.isNotEmpty()

    private var attached = false

    /**
     * Called by the activity in every `onCreate`. True the first time only: a new ViewModel. A restored
     * activity that gets a new one was recreated after process death, and the setup data is gone; one
     * that gets the old one went through a configuration change, and the data is still here.
     */
    fun attach(): Boolean {
        val isNew = !attached
        attached = true
        return isNew
    }

    fun selectRetries(retries: Int) {
        if (retries in PIN_ATTEMPT_OPTIONS) _state.update { it.copy(retries = retries) }
    }

    /** "Set up PIN" → Continue. Returns the error to show, or null and goes on to the seed source. */
    fun submitPin(pin: String, confirm: String): SatochipPinValidator.PinError? {
        val error = SatochipPinValidator.validate(pin, confirm)
        if (error == null) {
            newPin = pin
            emit(SatochipSetupEvent.OpenSeedSource)
        }
        return error
    }

    fun selectCreate() = emit(SatochipSetupEvent.OpenSeedLength)

    fun selectImport() {
        clearSeed()
        emit(SatochipSetupEvent.OpenImport)
    }

    /** Seed length → Continue: a new seed, or the one already shown when the length is the same. */
    fun createSeed(wordCount: Int) {
        if (wordCount !in SEED_LENGTHS) return
        val current = _state.value.words
        if (current.size == wordCount) {
            // Same length: keep the words the user may have written down; they are verified again.
            mnemonic = null
            emit(SatochipSetupEvent.OpenBackup)
            return
        }
        viewModelScope.launch {
            generateMnemonicUseCase(wordCount)
                .onSuccess { generated ->
                    clearSeed()
                    _state.update { it.copy(words = generated.split(" ")) }
                    _event.emit(SatochipSetupEvent.OpenBackup)
                }.onFailure { _event.emit(SatochipSetupEvent.Error(it.message.orUnknownError())) }
        }
    }

    /** "Back up seed phrase" → Continue: a fresh set of questions. */
    fun onBackedUp() {
        val words = _state.value.words
        if (words.isEmpty()) return
        _state.update { it.copy(questions = SatochipSeedQuiz.create(words), selections = emptyMap()) }
        emit(SatochipSetupEvent.OpenVerify)
    }

    fun selectWord(position: Int, word: String) {
        _state.update { it.copy(selections = it.selections + (position to word)) }
    }

    /** "Confirm seed phrase" → Continue. A wrong answer clears the choices and shows the toast. */
    fun verifyWords() {
        val state = _state.value
        if (SatochipSeedQuiz.isCorrect(state.questions, state.selections)) {
            mnemonic = state.words.joinToString(" ")
            emit(SatochipSetupEvent.OpenPassphrase)
        } else {
            _state.update { it.copy(selections = emptyMap()) }
            emit(SatochipSetupEvent.ErrorRes(CoreR.string.nc_satochip_incorrect_words))
        }
    }

    /** What is typed on "Import seed phrase"; kept here (memory only) across navigation. */
    fun updateImportText(text: String) {
        _state.update { it.copy(importText = text, isImportInvalid = false) }
    }

    /** "Import seed phrase" → Continue: checked with the BIP39 word list and checksum. */
    fun importSeed(input: String) {
        val phrase = normalizeSeedPhrase(input)
        viewModelScope.launch {
            val valid = phrase.isNotEmpty() &&
                runCatching { checkMnemonicUseCase.execute(phrase).first() }.getOrDefault(false)
            if (valid) {
                // Keeps the typed words, so coming back from the passphrase still shows them.
                clearSeed(keepImportText = true)
                mnemonic = phrase
                _event.emit(SatochipSetupEvent.OpenPassphrase)
            } else {
                // Shown under the field (Figma SETUP-05a), not as a toast; cleared on the next edit.
                _state.update { it.copy(isImportInvalid = true) }
            }
        }
    }

    /** "I don’t need a passphrase". */
    fun skipPassphrase() = initialize("")

    /** "Set passphrase". Returns the error to show, or null and starts the init scan. */
    fun submitPassphrase(passphrase: String, confirm: String): PassphraseError? {
        val error = validatePassphrase(passphrase, confirm)
        if (error == null) initialize(passphrase)
        return error
    }

    private fun initialize(passphrase: String) {
        val seed = mnemonic ?: run {
            emit(SatochipSetupEvent.Restart)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            getMasterFingerprintUseCase(GetMasterFingerprintUseCase.Param(seed, passphrase))
                .onSuccess { xfp ->
                    this@SatochipSetupViewModel.passphrase = passphrase
                    expectedXfp = xfp
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(SatochipSetupEvent.RequestInitScan(requirePin = newPin == null))
                }.onFailure { e ->
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(SatochipSetupEvent.Error(e.message.orUnknownError()))
                }
        }
    }

    /**
     * What the init scan writes to the card. [cardPin] is the PIN typed in the Enter-PIN dialog: for a
     * card that already has one, or after the card refused a PIN (a card set up in an earlier,
     * interrupted scan). It wins over the new PIN of "Set up PIN", which is used for a blank card.
     * Null when the setup data is gone.
     */
    fun initRequest(cardPin: String?): SatochipInitRequest? {
        val pin = cardPin ?: newPin ?: return null
        val seed = mnemonic ?: return null
        return SatochipInitRequest(
            pin = pin,
            retries = _state.value.retries,
            mnemonic = seed,
            passphrase = passphrase,
            expectedXfp = expectedXfp,
        )
    }

    /** Wipes the PIN, the seed and the passphrase. */
    fun clear() {
        newPin = null
        clearSeed()
        _state.update { SatochipSetupUiState(isAssisted = it.isAssisted) }
    }

    private fun clearSeed(keepImportText: Boolean = false) {
        mnemonic = null
        passphrase = ""
        expectedXfp = null
        _state.update {
            it.copy(
                words = emptyList(),
                questions = emptyList(),
                selections = emptyMap(),
                importText = if (keepImportText) it.importText else "",
                isImportInvalid = false,
            )
        }
    }

    override fun onCleared() {
        clear()
        super.onCleared()
    }

    private fun emit(event: SatochipSetupEvent) {
        viewModelScope.launch { _event.emit(event) }
    }

    enum class PassphraseError { MISMATCH, UNSUPPORTED_CHARACTERS }

    companion object {
        val PIN_ATTEMPT_OPTIONS = listOf(3, SATOCHIP_DEFAULT_PIN_RETRIES, 10)
        val SEED_LENGTHS = listOf(12, 24)

        fun validatePassphrase(passphrase: String, confirm: String): PassphraseError? = when {
            !SatochipPinValidator.isSupportedPassphrase(passphrase) -> PassphraseError.UNSUPPORTED_CHARACTERS
            passphrase != confirm -> PassphraseError.MISMATCH
            else -> null
        }
    }
}

/** What [SatochipSetupViewModel] holds for the init scan. Memory only. */
class SatochipInitRequest(
    val pin: String,
    val retries: Int,
    val mnemonic: String,
    val passphrase: String,
    val expectedXfp: String?,
) {
    override fun toString() = "SatochipInitRequest(retries=$retries)"
}

data class SatochipSetupUiState(
    val isAssisted: Boolean = false,
    val retries: Int = SATOCHIP_DEFAULT_PIN_RETRIES,
    /** The generated seed shown on "Back up seed phrase". */
    val words: List<String> = emptyList(),
    val questions: List<SeedWordQuestion> = emptyList(),
    /** Position → chosen word on "Confirm seed phrase". */
    val selections: Map<Int, String> = emptyMap(),
    /** The phrase typed on "Import seed phrase". */
    val importText: String = "",
    /** The last "Continue" on "Import seed phrase" found the phrase invalid. */
    val isImportInvalid: Boolean = false,
    val isLoading: Boolean = false,
) {
    override fun toString() = "SatochipSetupUiState(retries=$retries, words=${words.size}, isLoading=$isLoading)"
}

sealed interface SatochipSetupEvent {
    data object OpenSeedSource : SatochipSetupEvent
    data object OpenSeedLength : SatochipSetupEvent
    data object OpenBackup : SatochipSetupEvent
    data object OpenVerify : SatochipSetupEvent
    data object OpenImport : SatochipSetupEvent
    data object OpenPassphrase : SatochipSetupEvent

    /** Scan the card to initialize it; [requirePin]: the card already has a PIN, ask for it first. */
    data class RequestInitScan(val requirePin: Boolean) : SatochipSetupEvent

    /** The setup data was lost (process death): start the setup again. */
    data object Restart : SatochipSetupEvent
    data class Error(val message: String) : SatochipSetupEvent
    data class ErrorRes(@StringRes val messageRes: Int) : SatochipSetupEvent
}
