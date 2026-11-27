package com.nunchuk.android.main.membership.key

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.model.MembershipStepInfo
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.share.membership.MembershipStepManager
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.membership.CheckRequestAddDesktopKeyStatusUseCase
import com.nunchuk.android.usecase.membership.GetMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SaveMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SyncDraftWalletUseCase
import com.nunchuk.android.usecase.membership.SyncKeyUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A Satochip in a personal assisted wallet's key slot. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddKeyListViewModelSatochipTest {
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val getMembershipStep = mockk<GetMembershipStepUseCase>()
    private val stepManager = mockk<MembershipStepManager>(relaxed = true)
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val saveMembershipStep = mockk<SaveMembershipStepUseCase>()
    private val checkDesktopKey = mockk<CheckRequestAddDesktopKeyStatusUseCase>()
    private val syncKey = mockk<SyncKeyUseCase>()
    private val syncDraftWallet = mockk<SyncDraftWalletUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val controller = SatochipNfcController()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private val newSatochip = MasterSigner(id = NEW_XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val usedSatochip = MasterSigner(id = USED_XFP, name = "Satochip 2", type = SignerType.SATOCHIP_NFC)
    private val tapsigner = MasterSigner(id = TAPSIGNER_XFP, name = "TAPSIGNER", type = SignerType.NFC)
    private val account = SingleSigner(
        name = "Satochip",
        masterFingerprint = NEW_XFP,
        masterSignerId = NEW_XFP,
        derivationPath = "m/48h/1h/0h/2h",
        xpub = "tpubAccount",
        type = SignerType.SATOCHIP_NFC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        every { getMembershipStep(any()) } returns flowOf(Result.success(emptyList()))
        every { stepManager.localMembershipPlan } returns MembershipPlan.HONEY_BADGER
        every { stepManager.currentStep } returns MembershipStep.HONEY_ADD_HARDWARE_KEY_1
        every { stepManager.isKeyExisted(any()) } answers { firstArg<String>() == USED_XFP }
        every { stepManager.isKeySavedForStep(any(), any()) } returns false
        coEvery { getAllSigners(any()) } returns Result.success(listOf(newSatochip, usedSatochip, tapsigner) to emptyList())
        coEvery { masterSignerMapper(any(), any()) } answers {
            val signer = firstArg<MasterSigner>()
            SignerModel(
                id = signer.id, name = signer.name, derivationPath = "", fingerPrint = signer.id,
                type = signer.type, isMasterSigner = true,
            )
        }
        coEvery { checkDesktopKey(any()) } returns Result.success(false)
        coEvery { syncDraftWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        every { pushEventManager.event } returns emptyFlow()
        coEvery { syncKey(any()) } returns Result.success(Unit)
        coEvery { saveMembershipStep(any()) } returns Result.success(Unit)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `existing Satochip keys exclude those already on the wallet and other key types`() {
        val vm = viewModel()

        assertEquals(listOf(NEW_XFP), vm.getSatochips().map { it.fingerPrint })
    }

    @Test
    fun `a cached Satochip account is uploaded and saved for the step, typed SATOCHIP_NFC`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val sync = slot<SyncKeyUseCase.Param>()
        coEvery { syncKey(capture(sync)) } returns Result.success(Unit)
        val saved = slot<MembershipStepInfo>()
        coEvery { saveMembershipStep(capture(saved)) } returns Result.success(Unit)
        val vm = viewModel()

        vm.addExistingSatochipKey(vm.getSatochips().single())

        assertEquals(MembershipStep.HONEY_ADD_HARDWARE_KEY_1, sync.captured.step)
        assertEquals(SignerType.SATOCHIP_NFC, sync.captured.signer.type)
        assertEquals(account, sync.captured.signer)
        assertEquals(NEW_XFP, saved.captured.masterSignerId)
        assertTrue(saved.captured.extraData.contains("SATOCHIP_NFC"))
        assertFalse(vm.state.value.requestSatochipXpub)
    }

    @Test
    fun `an uncached account asks for the Satochip scan, which then uploads the key`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val vm = viewModel()

        vm.addExistingSatochipKey(vm.getSatochips().single())
        assertTrue(vm.state.value.requestSatochipXpub)
        coVerify(exactly = 0) { syncKey(any()) }
        vm.onSatochipXpubRequestHandled()
        assertFalse(vm.state.value.requestSatochipXpub)

        vm.onSatochipCardScanned(isoDep, controller)

        coVerify { syncKey(match { it.signer == account }) }
    }

    @Test
    fun `a wrong card shows its message and uploads nothing`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val vm = viewModel()
        val events = mutableListOf<AddKeyListEvent>()
        val job = CoroutineScope(Dispatchers.Unconfined).launchCollect(vm, events)

        vm.addExistingSatochipKey(vm.getSatochips().single())
        vm.onSatochipCardScanned(isoDep, controller)

        assertTrue(events.contains(AddKeyListEvent.ShowErrorRes(CoreR.string.nc_satochip_wrong_card)))
        coVerify(exactly = 0) { syncKey(any()) }
        job.cancel()
    }

    @Test
    fun `cancelling the prompt drops the waiting request`() {
        val vm = viewModel()

        vm.cancelSatochipXpub()

        io.mockk.verify { resolver.cancel() }
    }

    private fun CoroutineScope.launchCollect(
        vm: AddKeyListViewModel,
        events: MutableList<AddKeyListEvent>,
    ) = launch { vm.event.collect { events.add(it) } }

    private fun viewModel() = AddKeyListViewModel(
        getAllSignersUseCase = getAllSigners,
        savedStateHandle = SavedStateHandle(),
        getMembershipStepUseCase = getMembershipStep,
        membershipStepManager = stepManager,
        nfcFileManager = mockk(relaxed = true),
        masterSignerMapper = masterSignerMapper,
        saveMembershipStepUseCase = saveMembershipStep,
        gson = com.google.gson.Gson(),
        updateRemoteSignerUseCase = mockk(relaxed = true),
        checkRequestAddDesktopKeyStatusUseCase = checkDesktopKey,
        ncDataStore = mockk(relaxed = true),
        syncKeyUseCase = syncKey,
        syncDraftWalletUseCase = syncDraftWallet,
        getIndexFromPathUseCase = mockk(relaxed = true),
        pushEventManager = pushEventManager,
        setKeyVerifiedUseCase = mockk(relaxed = true),
        tapSignerKeyResolver = mockk(relaxed = true),
        satochipKeyResolver = resolver,
    )

    private companion object {
        const val NEW_XFP = "73c5da0a"
        const val USED_XFP = "3f635a63"
        const val TAPSIGNER_XFP = "11112222"
    }
}
