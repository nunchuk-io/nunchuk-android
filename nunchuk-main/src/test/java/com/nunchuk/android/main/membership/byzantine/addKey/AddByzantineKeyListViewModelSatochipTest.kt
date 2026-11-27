package com.nunchuk.android.main.membership.byzantine.addKey

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.share.membership.MembershipStepManager
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.membership.GetMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SaveMembershipStepUseCase
import com.nunchuk.android.usecase.membership.SyncDraftWalletUseCase
import com.nunchuk.android.usecase.membership.SyncKeyUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.wallet.GetWallets2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A Satochip in a group assisted wallet's key slot. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddByzantineKeyListViewModelSatochipTest {
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val getMembershipStep = mockk<GetMembershipStepUseCase>()
    private val stepManager = mockk<MembershipStepManager>(relaxed = true)
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val saveMembershipStep = mockk<SaveMembershipStepUseCase>()
    private val syncKey = mockk<SyncKeyUseCase>()
    private val syncDraftWallet = mockk<SyncDraftWalletUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val getWallets = mockk<GetWallets2UseCase>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val controller = SatochipNfcController()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private val newSatochip = MasterSigner(id = NEW_XFP, name = "Satochip 2", type = SignerType.SATOCHIP_NFC)
    private val usedSatochip = MasterSigner(id = USED_XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val tapsigner = MasterSigner(id = TAPSIGNER_XFP, name = "TAPSIGNER", type = SignerType.NFC)
    private val account = SingleSigner(
        name = "Satochip 2",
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
        every { stepManager.currentStep } returns MembershipStep.BYZANTINE_ADD_HARDWARE_KEY_1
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
        coEvery { syncDraftWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        every { pushEventManager.event } returns emptyFlow()
        coEvery { getWallets(Unit) } returns Result.success(emptyList())
        coEvery { syncKey(any()) } returns Result.success(Unit)
        coEvery { saveMembershipStep(any()) } returns Result.success(Unit)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `existing Satochip keys exclude those already on the wallet and other key types`() {
        assertEquals(listOf(NEW_XFP), viewModel().getSatochips().map { it.fingerPrint })
    }

    @Test
    fun `the resolved Satochip account is uploaded to the group, typed SATOCHIP_NFC`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val sync = slot<SyncKeyUseCase.Param>()
        coEvery { syncKey(capture(sync)) } returns Result.success(Unit)
        val vm = viewModel()

        vm.addExistingSatochipKey(vm.getSatochips().single())
        assertTrue(vm.state.value.requestSatochipXpub)
        vm.onSatochipCardScanned(isoDep, controller)

        assertEquals(GROUP_ID, sync.captured.groupId)
        assertEquals(MembershipStep.BYZANTINE_ADD_HARDWARE_KEY_1, sync.captured.step)
        assertEquals(SignerType.SATOCHIP_NFC, sync.captured.signer.type)
        coVerify { saveMembershipStep(match { it.masterSignerId == NEW_XFP && it.groupId == GROUP_ID }) }
    }

    private fun viewModel() = AddByzantineKeyListViewModel(
        savedStateHandle = SavedStateHandle(mapOf("group_id" to GROUP_ID, "is_add_only" to false, "role" to "MASTER")),
        getMembershipStepUseCase = getMembershipStep,
        membershipStepManager = stepManager,
        nfcFileManager = mockk(relaxed = true),
        masterSignerMapper = masterSignerMapper,
        saveMembershipStepUseCase = saveMembershipStep,
        gson = com.google.gson.Gson(),
        updateRemoteSignerUseCase = mockk(relaxed = true),
        syncKeyUseCase = syncKey,
        syncDraftWalletUseCase = syncDraftWallet,
        pushEventManager = pushEventManager,
        getAllSignersUseCase = getAllSigners,
        getIndexFromPathUseCase = mockk(relaxed = true),
        ncDataStore = mockk(relaxed = true),
        getWallets2UseCase = getWallets,
        setKeyVerifiedUseCase = mockk(relaxed = true),
        tapSignerKeyResolver = mockk(relaxed = true),
        satochipKeyResolver = resolver,
    )

    private companion object {
        const val GROUP_ID = "group-1"
        const val NEW_XFP = "3f635a63"
        const val USED_XFP = "73c5da0a"
        const val TAPSIGNER_XFP = "11112222"
    }
}
