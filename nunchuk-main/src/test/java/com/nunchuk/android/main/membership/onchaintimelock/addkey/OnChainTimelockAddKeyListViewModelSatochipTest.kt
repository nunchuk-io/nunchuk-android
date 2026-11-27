package com.nunchuk.android.main.membership.onchaintimelock.addkey

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.google.gson.Gson
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipAccountReader
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.VerifyType
import com.nunchuk.android.main.membership.model.AddKeyOnChainData
import com.nunchuk.android.share.membership.MembershipStepManager
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetRemoteSignerUseCase
import com.nunchuk.android.usecase.membership.CheckRequestAddDesktopKeyStatusUseCase
import com.nunchuk.android.usecase.membership.GetMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SaveMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SyncDraftWalletUseCase
import com.nunchuk.android.usecase.membership.SyncKeyUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A Satochip filling both accounts of an on-chain timelock key slot. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnChainTimelockAddKeyListViewModelSatochipTest {
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val getMembershipStep = mockk<GetMembershipStepUseCase>()
    private val stepManager = mockk<MembershipStepManager>(relaxed = true)
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val saveMembershipStep = mockk<SaveMembershipStepUseCase>()
    private val checkDesktopKey = mockk<CheckRequestAddDesktopKeyStatusUseCase>()
    private val syncKey = mockk<SyncKeyUseCase>()
    private val syncDraftWallet = mockk<SyncDraftWalletUseCase>()
    private val getRemoteSigner = mockk<GetRemoteSignerUseCase>()
    private val getUnusedSigner = mockk<GetUnusedSignerFromMasterSignerV2UseCase>()
    private val getChainSetting = mockk<GetChainSettingFlowUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val controller = SatochipNfcController()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private var currentStep: MembershipStep? = ACCT_0_STEP
    private val slot = AddKeyOnChainData(steps = listOf(ACCT_0_STEP, ACCT_1_STEP))

    private val satochip = MasterSigner(id = XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val tapsigner = MasterSigner(id = TAPSIGNER_XFP, name = "TAPSIGNER", type = SignerType.NFC)
    private val satochipModel = satochip.toModel()
    private val account0 = account(0)
    private val account1 = account(1)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        every { getMembershipStep(any()) } returns flowOf(Result.success(emptyList()))
        every { stepManager.localMembershipPlan } returns MembershipPlan.HONEY_BADGER
        every { stepManager.currentStep } answers { currentStep }
        every { stepManager.setCurrentStep(any()) } answers { currentStep = firstArg() }
        coEvery { getAllSigners(any()) } returns Result.success(listOf(satochip, tapsigner) to emptyList())
        coEvery { masterSignerMapper(any(), any()) } answers { firstArg<MasterSigner>().toModel() }
        coEvery { checkDesktopKey(any()) } returns Result.success(false)
        coEvery { syncDraftWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        coEvery { getRemoteSigner(any()) } returns Result.failure(IllegalStateException("not on server"))
        every { getChainSetting(Unit) } returns flowOf(Result.success(Chain.TESTNET))
        every { pushEventManager.event } returns emptyFlow()
        coEvery { syncKey(any()) } returns Result.success(Unit)
        coEvery { saveMembershipStep(any()) } returns Result.success(Unit)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a picked Satochip fills account 0, then account 1 off the same card, with no scan when cached`() {
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 0) } returns
            SatochipKeyResolver.Outcome.Resolved(account0)
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) } returns
            SatochipKeyResolver.Outcome.Resolved(account1)
        val synced = mutableListOf<SyncKeyUseCase.Param>()
        coEvery { syncKey(capture(synced)) } returns Result.success(Unit)
        val vm = viewModel()

        vm.addExistingSatochipKey(satochipModel, slot, walletId = "")

        assertEquals(listOf(ACCT_0_STEP to account0, ACCT_1_STEP to account1), synced.map { it.step to it.signer })
        assertTrue(synced.all { it.signer.type == SignerType.SATOCHIP_NFC && it.walletType == WalletType.MINISCRIPT })
        assertFalse(vm.state.value.requestSatochipXpub)
    }

    @Test
    fun `an uncached account 1 asks for the scan of the slot's card, which then uploads it`() {
        currentStep = ACCT_1_STEP
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) } returns
            SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account1)
        val vm = viewModel()

        vm.handleSignerIndexCheck(slot.withAccount0(), satochipModel, walletId = "")

        assertTrue(vm.state.value.requestSatochipXpub)
        coVerify(exactly = 0) { syncKey(any()) }
        vm.onSatochipXpubRequestHandled()
        vm.onSatochipCardScanned(isoDep, controller)

        coVerify(exactly = 1) { syncKey(match { it.step == ACCT_1_STEP && it.signer == account1 }) }
        // Satochip never goes through the hardware-key server lookup.
        coVerify(exactly = 0) { getRemoteSigner(any()) }
    }

    @Test
    fun `account 1 from another card shows the wrong-card message and the slot keeps account 0 only`() {
        currentStep = ACCT_1_STEP
        coEvery { resolver.resolve(XFP, any(), any(), 1) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val vm = viewModel()
        val events = mutableListOf<AddKeyListEvent>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }

        vm.handleSignerIndexCheck(slot.withAccount0(), satochipModel, walletId = "")
        vm.onSatochipCardScanned(isoDep, controller)

        assertTrue(events.contains(AddKeyListEvent.ShowErrorRes(CoreR.string.nc_satochip_wrong_card)))
        coVerify(exactly = 0) { syncKey(any()) }
        coVerify(exactly = 0) { saveMembershipStep(any()) }
        job.cancel()
    }

    @Test
    fun `a configurable-draft slot reads its own account, with no account 1 chained after it`() {
        currentStep = ACCT_1_STEP
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) } returns
            SatochipKeyResolver.Outcome.Resolved(account1)
        val synced = mutableListOf<SyncKeyUseCase.Param>()
        coEvery { syncKey(capture(synced)) } returns Result.success(Unit)
        val vm = viewModel(mapOf("active_draft_account" to 1))

        vm.addExistingSatochipKey(satochipModel, slot, walletId = "")

        assertEquals(listOf(account1), synced.map { it.signer })
        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), 0) }
    }

    @Test
    fun `a TAPSIGNER keeps the TAPSIGNER branch and never reaches the Satochip reader`() {
        coEvery { getUnusedSigner(any()) } returns Result.failure(IllegalStateException("boom"))
        val vm = viewModel()
        val tapsignerModel = tapsigner.toModel()

        vm.addExistingTapSignerKey(tapsignerModel, slot, walletId = "")
        vm.addExistingSatochipKey(tapsignerModel, slot, walletId = "")
        vm.handleSignerIndexCheck(slot, tapsignerModel, walletId = "")

        coVerify(exactly = 1) { getUnusedSigner(any()) }
        coVerify(exactly = 1) { getRemoteSigner(any()) }
        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), any()) }
    }

    @Test
    fun `cancelling the prompt drops the waiting account`() {
        coEvery { resolver.resolve(XFP, any(), any(), 1) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val vm = viewModel()
        vm.handleSignerIndexCheck(slot.withAccount0(), satochipModel, walletId = "")

        vm.cancelSatochipXpub()

        io.mockk.verify { resolver.cancel() }
    }

    private fun AddKeyOnChainData.withAccount0() = updateStep(ACCT_0_STEP, account0.toSignerModel(), VerifyType.APP_VERIFIED)

    private fun SingleSigner.toSignerModel() = SignerModel(
        id = masterSignerId, name = name, derivationPath = derivationPath, fingerPrint = masterFingerprint,
        type = type, isMasterSigner = false,
    )

    private fun MasterSigner.toModel() = SignerModel(
        id = id, name = name, derivationPath = "", fingerPrint = id, type = type, isMasterSigner = true,
    )

    private fun account(index: Int) = SingleSigner(
        name = "Satochip",
        masterFingerprint = XFP,
        masterSignerId = XFP,
        derivationPath = "m/48h/1h/${index}h/2h",
        xpub = "tpubAccount$index",
        type = SignerType.SATOCHIP_NFC,
    )

    private fun viewModel(savedState: Map<String, Any?> = emptyMap()) = OnChainTimelockAddKeyListViewModel(
        getAllSignersUseCase = getAllSigners,
        savedStateHandle = SavedStateHandle(savedState),
        getMembershipStepUseCase = getMembershipStep,
        membershipStepManager = stepManager,
        nfcFileManager = mockk(relaxed = true),
        masterSignerMapper = masterSignerMapper,
        saveMembershipStepUseCase = saveMembershipStep,
        gson = Gson(),
        updateRemoteSignerUseCase = mockk(relaxed = true),
        checkRequestAddDesktopKeyStatusUseCase = checkDesktopKey,
        syncKeyUseCase = syncKey,
        syncDraftWalletUseCase = syncDraftWallet,
        getIndexFromPathUseCase = mockk(relaxed = true),
        getSignerFromMasterSignerByIndexUseCase = mockk(relaxed = true),
        getRemoteSignerUseCase = getRemoteSigner,
        getUnusedSignerFromMasterSignerV2UseCase = getUnusedSigner,
        getSignerFromTapsignerMasterSignerByPathUseCase = mockk(relaxed = true),
        singleSignerMapper = mockk(relaxed = true),
        pushEventManager = pushEventManager,
        getChainSettingFlowUseCase = getChainSetting,
        setKeyVerifiedUseCase = mockk(relaxed = true),
        updateDraftPrimaryInheritanceUseCase = mockk(relaxed = true),
        resetDraftPrimaryInheritanceUseCase = mockk(relaxed = true),
        addDraftFallbackInheritanceUseCase = mockk(relaxed = true),
        updateDraftFallbackInheritanceUseCase = mockk(relaxed = true),
        removeDraftFallbackInheritanceUseCase = mockk(relaxed = true),
        draftKeySlotHolder = mockk(relaxed = true),
        satochipAccountReader = SatochipAccountReader(resolver),
    )

    private companion object {
        val ACCT_0_STEP = MembershipStep.HONEY_ADD_HARDWARE_KEY_1_TIMELOCK
        val ACCT_1_STEP = MembershipStep.HONEY_ADD_HARDWARE_KEY_1
        const val XFP = "73c5da0a"
        const val TAPSIGNER_XFP = "11112222"
    }
}
