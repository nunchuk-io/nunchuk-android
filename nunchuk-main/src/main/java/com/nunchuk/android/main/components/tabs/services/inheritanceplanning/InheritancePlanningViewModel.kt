package com.nunchuk.android.main.components.tabs.services.inheritanceplanning

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import androidx.annotation.Keep
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.domain.wallet.GetWalletBsmsUseCase
import com.nunchuk.android.core.util.InheritanceSourceFlow
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.main.membership.model.toGroupWalletType
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.beneficiaryschedules.InheritanceBeneficiaryScheduleConfig
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.fallbacksettings.InheritanceFallbackSettingsValue
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.sharesecretinfo.toInheritanceKeyRoutes
import com.nunchuk.android.model.InheritanceKey
import com.nunchuk.android.model.Period
import com.nunchuk.android.model.TimelockBased
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.WalletServer
import com.nunchuk.android.model.byzantine.GroupWalletType
import com.nunchuk.android.model.inheritance.ClaimOption
import com.nunchuk.android.model.inheritance.InheritanceNotificationSettings
import com.nunchuk.android.model.inheritance.OnChainInheritancePolicy
import com.nunchuk.android.model.signer.SignerServer
import com.nunchuk.android.share.membership.MembershipFragment
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.CreateShareFileUseCase
import com.nunchuk.android.usecase.SaveLocalFileUseCase
import com.nunchuk.android.usecase.byzantine.GetGroupUseCase
import com.nunchuk.android.usecase.byzantine.SyncGroupWalletUseCase
import com.nunchuk.android.usecase.wallet.GetServerWalletUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class InheritancePlanningViewModel @Inject constructor(
    private val getGroupUseCase: GetGroupUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val getServerWalletUseCase: GetServerWalletUseCase,
    private val syncGroupWalletUseCase: SyncGroupWalletUseCase,
    private val createShareFileUseCase: CreateShareFileUseCase,
    private val getWalletBsmsUseCase: GetWalletBsmsUseCase,
    private val saveLocalFileUseCase: SaveLocalFileUseCase,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    accountManager: AccountManager,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val groupId = savedStateHandle.get<String>(MembershipFragment.EXTRA_GROUP_ID).orEmpty()
    private val walletId =
        savedStateHandle.get<String>(InheritancePlanningActivity.EXTRA_WALLET_ID).orEmpty()

    private val _state = MutableStateFlow(
        InheritancePlanningState(
            groupId = savedStateHandle.get<String>(
                MembershipFragment.EXTRA_GROUP_ID
            ).orEmpty(),
            userEmail = accountManager.getAccount().email,
            setupOrReviewParam = InheritancePlanningParam.SetupOrReview(walletId = walletId)
        )
    )
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<InheritancePlanningEvent>()
    val event = _event.asSharedFlow()

    val setupOrReviewParam: InheritancePlanningParam.SetupOrReview
        get() = state.value.setupOrReviewParam

    init {
        if (groupId.isNotEmpty()) {
            viewModelScope.launch {
                getGroupUseCase(GetGroupUseCase.Params(groupId))
                    .filter { it.isSuccess }
                    .map { it.getOrThrow() }
                    .collect { groupBrief ->
                        _state.update { it.copy(groupWalletType = groupBrief.walletConfig.toGroupWalletType()) }
                    }
            }
        }

        viewModelScope.launch {
            if (groupId.isNotEmpty()) {
                syncGroupWalletUseCase(groupId).onSuccess { wallet ->
                    updateKeyTypes(wallet)
                }
            } else {
                getServerWalletUseCase(walletId).onSuccess { wallet ->
                    updateKeyTypes(wallet)
                }
            }
        }
    }

    private fun updateKeyTypes(wallet: WalletServer) {
        val inheritanceKeys = wallet.signers.filter { it.tags.contains(SignerTag.INHERITANCE.name) }
            .distinctBy { it.xfp }
            .map { key ->
                InheritanceKeyInfo(
                    type = key.toInheritanceKeyType(),
                    claimOptions = key.claimOptions,
                )
            }
        // Primary inheritance's own unlock time when the server sends a policy; the wallet timelock otherwise.
        val timelock = wallet.onChainInheritancePolicy?.primary?.timelock ?: wallet.timelock
        _state.update {
            it.copy(
                inheritanceKeys = inheritanceKeys,
                walletType = wallet.walletType,
                onChainInheritancePolicy = wallet.onChainInheritancePolicy,
                setupOrReviewParam = it.setupOrReviewParam.copy(
                    activationDate = if (wallet.walletType == WalletType.MINISCRIPT) timelock.timelockValue * 1000 else it.setupOrReviewParam.activationDate,
                    selectedZoneId = timelock.timezone.takeIf { zone -> zone.isNotEmpty() } ?: it.setupOrReviewParam.selectedZoneId,
                    timelockBased = timelock.based,
                    blockHeight = timelock.blockHeight
                )
            )
        }
    }

    fun setOrUpdate(param: InheritancePlanningParam.SetupOrReview) {
        _state.update {
            it.copy(
                setupOrReviewParam = param,
                initialSetupOrReviewParam = it.initialSetupOrReviewParam ?: param.snapshot(),
            )
        }
    }

    fun getGroupWalletType(): GroupWalletType? {
        return state.value.groupWalletType
    }

    fun isMiniscriptWallet() = state.value.walletType == WalletType.MINISCRIPT

    fun handleShareBsms() {
        _state.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            getWalletDetail2UseCase(walletId).onSuccess { currentWallet ->
                createShareFileUseCase("${currentWallet.id}.bsms").onSuccess { filePath ->
                    exportWallet(filePath, currentWallet)
                }.onFailure {
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(InheritancePlanningEvent.Failure(it.message.orUnknownError()))
                }
            }
        }
    }

    fun saveBSMSToLocal() {
        _state.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            getWalletDetail2UseCase(walletId).onSuccess { currentWallet ->
                getWalletBsmsUseCase(currentWallet).onSuccess { bsmsData ->
                    val result = saveLocalFileUseCase(
                        SaveLocalFileUseCase.Params(
                            "${currentWallet.id}.bsms",
                            bsmsData
                        )
                    )
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(InheritancePlanningEvent.SaveLocalFile(result.isSuccess))
                }.onFailure {
                    _state.update { it.copy(isLoading = false) }
                    _event.emit(InheritancePlanningEvent.SaveLocalFile(false))
                }
            }
        }
    }

    private suspend fun exportWallet(filePath: String, wallet: Wallet) {
        getWalletBsmsUseCase(wallet).onSuccess { bsmsData ->
            withContext(ioDispatcher) {
                File(filePath).writeText(bsmsData)
            }
            _state.update { it.copy(isLoading = false) }
            _event.emit(InheritancePlanningEvent.Success(filePath))
        }.onFailure {
            _state.update { it.copy(isLoading = false) }
            _event.emit(InheritancePlanningEvent.Failure(it.message.orUnknownError()))
        }
    }
}

sealed class InheritancePlanningEvent {
    data class Success(val filePath: String) : InheritancePlanningEvent()
    data class Failure(val message: String) : InheritancePlanningEvent()
    data class SaveLocalFile(val isSuccess: Boolean) : InheritancePlanningEvent()
}

data class InheritancePlanningState(
    val groupId: String = "",
    val groupWalletType: GroupWalletType? = null,
    /** The plan's inheritance key(s) as the server reports them, in wallet order. */
    val inheritanceKeys: List<InheritanceKeyInfo> = emptyList(),
    val walletType: WalletType = WalletType.MULTI_SIG,
    /** On-chain only; null when the server sends none. */
    val onChainInheritancePolicy: OnChainInheritancePolicy? = null,
    val userEmail: String = "",
    val setupOrReviewParam: InheritancePlanningParam.SetupOrReview,
    val initialSetupOrReviewParam: InheritancePlanningParam.SetupOrReview? = null,
    val isLoading: Boolean = false
) {
    val isMiniscriptWallet: Boolean
        get() = walletType == WalletType.MINISCRIPT

    /** Configurable on-chain plans only; null keeps the legacy single-inheritance-key copy. */
    val primaryInheritance: PrimaryInheritanceInfo?
        get() = onChainInheritancePolicy?.toPrimaryInheritanceInfo(setupOrReviewParam.inheritanceKeys)

    /** Configurable on-chain plans only; empty when the plan has no fallback (or is legacy). */
    val fallbackInheritances: List<FallbackInheritanceInfo>
        get() = onChainInheritancePolicy?.toFallbackInheritanceInfos(setupOrReviewParam.inheritanceKeys).orEmpty()

    /**
     * The primary route's M-of-N from the wallet alone, for setup screens shown before the plan
     * lists its keys. Null keeps the legacy copy.
     */
    val primaryInheritancePolicy: PrimaryInheritancePolicyInfo?
        get() = onChainInheritancePolicy?.toPrimaryInheritancePolicyInfo()

    /**
     * How the plan's inheritance key(s) reach the Beneficiary, as recorded on the server. Empty on a
     * legacy plan, which predates the choice — see `toInheritanceKeyRoutes()`.
     *
     * A plan may hold more than one inheritance key. Every route any of them uses has to be shared,
     * so this is the **union** across keys — never the intersection. Screens that speak about one
     * key at a time read [inheritanceKeys] instead.
     */
    val inheritanceClaimOptions: List<ClaimOption>
        get() = inheritanceKeys.flatMap { it.claimOptions }.distinct()

    /**
     * How many inheritance keys the plan has. Never zero — the wallet may not have arrived yet, and
     * every screen that counts keys would otherwise read that as a plural.
     */
    val inheritanceKeyCount: Int
        get() = inheritanceKeys.size.coerceAtLeast(1)

    /**
     * The keys that have an encrypted backup, as 1-based positions in the plan — one Backup Password
     * screen each, and the position is what the "Inheritance Key x/y" label counts.
     *
     * No keys at all means the wallet has not arrived yet (or this is a legacy plan); both read as a
     * single key with an encrypted backup, the same way an empty `claim_options` does, so the step
     * is never skipped on a stale read.
     */
    val backupPasswordKeyIndexes: List<Int>
        get() = if (inheritanceKeys.isEmpty()) listOf(1)
        else inheritanceKeys.mapIndexedNotNull { index, key -> (index + 1).takeIf { key.hasEncryptedBackup } }

    /** The keys the Beneficiary receives as a seed phrase, as 1-based positions in the plan. */
    val seedPhraseKeyIndexes: List<Int>
        get() = inheritanceKeys.mapIndexedNotNull { index, key -> (index + 1).takeIf { key.sharesSeedPhrase } }

    /**
     * At least one inheritance key reaches the Beneficiary as a seed phrase, so the plan's copy has
     * to talk about the key rather than about a Backup Password.
     */
    val sharesInheritanceSeedPhrase: Boolean
        get() = seedPhraseKeyIndexes.isNotEmpty()

    /** What kind of device the key at [keyIndex] (1-based) is. */
    fun inheritanceKeyTypeAt(keyIndex: Int): InheritanceKeyType =
        inheritanceKeys.getOrNull(keyIndex - 1)?.type ?: InheritanceKeyType.TAPSIGNER
}

/** One of the plan's inheritance keys: what device it is, and how it reaches the Beneficiary. */
data class InheritanceKeyInfo(
    val type: InheritanceKeyType,
    val claimOptions: List<ClaimOption> = emptyList(),
) {
    /** The routes this key offers — a legacy plan's empty list reads as an encrypted backup. */
    val routes: List<ClaimOption>
        get() = claimOptions.toInheritanceKeyRoutes()

    /** There is a Backup Password for the owner to note down, so that step applies to this key. */
    val hasEncryptedBackup: Boolean
        get() = ClaimOption.ENCRYPTED_BACKUP in routes

    /** The Beneficiary receives this key's seed phrase, so the key screen has to say so. */
    val sharesSeedPhrase: Boolean
        get() = ClaimOption.SEED_PHRASE in routes
}

/**
 * Which "Backup Password" copy a key gets. Under BYOH an inheritance key can be any supported
 * device, so anything that is neither a TAPSIGNER nor a COLDCARD takes the generic wording rather
 * than being mislabelled as a COLDCARD.
 */
private fun SignerServer.toInheritanceKeyType(): InheritanceKeyType = when {
    type == SignerType.NFC -> InheritanceKeyType.TAPSIGNER
    type == SignerType.COLDCARD_NFC || tags.contains(SignerTag.COLDCARD.name) -> InheritanceKeyType.COLDCARD
    else -> InheritanceKeyType.OTHER
}

private fun InheritancePlanningParam.SetupOrReview.snapshot(): InheritancePlanningParam.SetupOrReview {
    return copy(
        emails = emails.toList(),
        inheritanceKeys = inheritanceKeys.toList(),
        beneficiaryAllocations = beneficiaryAllocations.toList(),
        individualScheduleConfigs = individualScheduleConfigs.toMap(),
        notificationSettings = notificationSettings?.copy(
            perEmailSettings = notificationSettings.perEmailSettings.toList()
        ),
    )
}

@Keep
enum class InheritanceKeyType {
    TAPSIGNER, COLDCARD, OTHER
}

@Keep
enum class InheritanceSetupFlowType {
    OLD_FLOW,
    SINGLE_BENEFICIARY,
    MULTI_BENEFICIARY,
}

@Keep
enum class InheritanceBufferPeriodApplyType {
    FIRST_WITHDRAWAL_ONLY,
    EVERY_WITHDRAWAL,
}

@Keep
enum class InheritanceReleaseMethodType {
    SHARED_SCHEDULE,
    INDIVIDUAL_SCHEDULES,
}

@Parcelize
@Keep
data class InheritanceBeneficiaryAllocation(
    val email: String,
    val allocationPercent: Int,
    val magic: String = "",
    val note: String = "",
) : Parcelable

sealed class InheritancePlanningParam {
    data class SetupOrReview(
        val activationDate: Long = 0L,
        val selectedZoneId: String = "",
        val walletId: String,
        val emails: List<String> = emptyList(),
        val isNotify: Boolean = false,
        val notificationSettings: InheritanceNotificationSettings? = null,
        val magicalPhrase: String = "",
        val bufferPeriod: Period? = null,
        val fallbackSettings: InheritanceFallbackSettingsValue? = null,
        val note: String = "",
        val verifyToken: String = "",
        val planFlow: Int = 0,
        val sourceFlow: Int = InheritanceSourceFlow.NONE,
        val groupId: String = "",
        val dummyTransactionId: String = "",
        /** The plan's keys from the server; on a configurable on-chain plan, each carries its condition. */
        val inheritanceKeys: List<InheritanceKey> = emptyList(),
        val setupFlowType: InheritanceSetupFlowType = InheritanceSetupFlowType.OLD_FLOW,
        val releaseMethodType: InheritanceReleaseMethodType = InheritanceReleaseMethodType.SHARED_SCHEDULE,
        val beneficiaryAllocations: List<InheritanceBeneficiaryAllocation> = emptyList(),
        val sharedScheduleConfig: InheritanceBeneficiaryScheduleConfig? = null,
        val individualScheduleConfigs: Map<String, InheritanceBeneficiaryScheduleConfig> = emptyMap(),
        val isSharedScheduleConfigured: Boolean = false,
        val bufferPeriodApplyType: InheritanceBufferPeriodApplyType? = null,
        val timelockBased: TimelockBased = TimelockBased.TIME_LOCK,
        val blockHeight: Long? = null,
    ) : InheritancePlanningParam()
}
