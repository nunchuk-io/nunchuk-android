package com.nunchuk.android.main.membership.replacekey

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.manager.AssistedWalletManager
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.wallet.ReplaceWalletStatus
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.byzantine.GetGroupUseCase
import com.nunchuk.android.usecase.byzantine.SyncGroupWalletUseCase
import com.nunchuk.android.usecase.replace.GetReplaceWalletStatusUseCase
import com.nunchuk.android.usecase.replace.ReplaceKeyUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.wallet.GetServerWalletUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A Satochip as the replacement key of an assisted wallet, personal and group. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReplaceKeysViewModelSatochipTest {
    private val getWalletDetail = mockk<GetWalletDetail2UseCase>()
    private val getReplaceWalletStatus = mockk<GetReplaceWalletStatusUseCase>()
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val singleSignerMapper = mockk<SingleSignerMapper>()
    private val replaceKey = mockk<ReplaceKeyUseCase>()
    private val getGroup = mockk<GetGroupUseCase>()
    private val syncGroupWallet = mockk<SyncGroupWalletUseCase>()
    private val getServerWallet = mockk<GetServerWalletUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val assistedWalletManager = mockk<AssistedWalletManager>()
    private val getIndexFromPath = mockk<com.nunchuk.android.usecase.GetIndexFromPathUseCase>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val controller = SatochipNfcController()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private val walletSatochip = SingleSigner(
        name = "Satochip", masterFingerprint = WALLET_SATOCHIP_XFP, masterSignerId = WALLET_SATOCHIP_XFP,
        derivationPath = "m/48h/1h/0h/2h", type = SignerType.SATOCHIP_NFC,
    )
    private val walletSoftware = SingleSigner(
        name = "Key", masterFingerprint = REPLACED_XFP, masterSignerId = REPLACED_XFP,
        derivationPath = "m/48h/1h/0h/2h", type = SignerType.SOFTWARE,
    )
    private val account = SingleSigner(
        name = "Satochip 2", masterFingerprint = NEW_XFP, masterSignerId = NEW_XFP,
        derivationPath = "m/48h/1h/1h/2h", xpub = "tpubAccount", type = SignerType.SATOCHIP_NFC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val wallet = mockk<Wallet>()
        every { wallet.signers } returns listOf(walletSatochip, walletSoftware)
        every { wallet.addressType } returns AddressType.NATIVE_SEGWIT
        coEvery { getWalletDetail(WALLET_ID) } returns Result.success(wallet)
        coEvery { singleSignerMapper(any()) } answers {
            val signer = firstArg<SingleSigner>()
            SignerModel(
                id = signer.masterFingerprint, name = signer.name, derivationPath = signer.derivationPath,
                fingerPrint = signer.masterFingerprint, type = signer.type, isMasterSigner = false,
            )
        }
        coEvery { getReplaceWalletStatus(any()) } returns Result.success(ReplaceWalletStatus())
        coEvery { getAllSigners(any()) } returns Result.success(
            listOf(
                masterSigner(NEW_XFP, SignerType.SATOCHIP_NFC),
                masterSigner(WALLET_SATOCHIP_XFP, SignerType.SATOCHIP_NFC),
                masterSigner(TAPSIGNER_XFP, SignerType.NFC),
            ) to emptyList()
        )
        coEvery { masterSignerMapper(any(), any()) } answers {
            val signer = firstArg<MasterSigner>()
            SignerModel(
                id = signer.id, name = signer.name, derivationPath = "", fingerPrint = signer.id,
                type = signer.type, isMasterSigner = true,
            )
        }
        coEvery { replaceKey(any()) } returns Result.success(Unit)
        every { getGroup(any()) } returns emptyFlow()
        coEvery { syncGroupWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        coEvery { getServerWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        every { pushEventManager.event } returns emptyFlow()
        every { assistedWalletManager.isActiveAssistedWallet(any()) } returns true
        coEvery { getIndexFromPath(any()) } returns Result.success(0)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `existing Satochip keys exclude the wallet's own keys and other key types`() {
        val vm = viewModel()

        assertEquals(listOf(NEW_XFP), vm.getSatochips().map { it.fingerPrint })
    }

    @Test
    fun `a cached Satochip account replaces the slot, typed SATOCHIP_NFC, in the personal wallet`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val param = slot<ReplaceKeyUseCase.Param>()
        coEvery { replaceKey(capture(param)) } returns Result.success(Unit)
        val vm = viewModel()
        vm.setReplacingXfp(REPLACED_XFP)

        vm.addExistingSatochipKey(vm.getSatochips().single())

        coVerify { resolver.resolve(NEW_XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, null) }
        assertEquals(WALLET_ID, param.captured.walletId)
        assertEquals("", param.captured.groupId)
        assertEquals(REPLACED_XFP, param.captured.xfp)
        assertEquals(account, param.captured.signer)
        assertEquals(SignerType.SATOCHIP_NFC, param.captured.signer.type)
        assertFalse(vm.uiState.value.requestSatochipXpub)
    }

    @Test
    fun `an uncached account asks for the scan, which then replaces the slot in the group wallet`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val vm = viewModel(groupId = GROUP_ID)
        vm.setReplacingXfp(REPLACED_XFP)

        vm.addExistingSatochipKey(vm.getSatochips().single())
        assertTrue(vm.uiState.value.requestSatochipXpub)
        coVerify(exactly = 0) { replaceKey(any()) }
        vm.onSatochipXpubRequestHandled()
        assertFalse(vm.uiState.value.requestSatochipXpub)

        vm.onSatochipCardScanned(isoDep, controller)

        coVerify {
            replaceKey(match {
                it.groupId == GROUP_ID && it.walletId == WALLET_ID && it.xfp == REPLACED_XFP && it.signer == account
            })
        }
    }

    @Test
    fun `a wrong card shows its message and replaces nothing`() {
        coEvery { resolver.resolve(NEW_XFP, any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val vm = viewModel()
        vm.setReplacingXfp(REPLACED_XFP)

        vm.addExistingSatochipKey(vm.getSatochips().single())
        vm.onSatochipCardScanned(isoDep, controller)

        assertEquals(CoreR.string.nc_satochip_wrong_card, vm.uiState.value.messageRes)
        assertEquals("wrong card", vm.uiState.value.message)
        coVerify(exactly = 0) { replaceKey(any()) }
        vm.onHandledMessage()
        assertNull(vm.uiState.value.messageRes)
    }

    @Test
    fun `cancelling the prompt drops the waiting request`() {
        val vm = viewModel()

        vm.cancelSatochipXpub()

        verify { resolver.cancel() }
    }

    private fun masterSigner(id: String, type: SignerType) = MasterSigner(id = id, name = id, type = type)

    private fun viewModel(groupId: String = "") = ReplaceKeysViewModel(
        getWalletDetail2UseCase = getWalletDetail,
        createWallet2UseCase = mockk(relaxed = true),
        getGroupUseCase = getGroup,
        accountManager = mockk(relaxed = true),
        getReplaceWalletStatusUseCase = getReplaceWalletStatus,
        finalizeReplaceKeyUseCase = mockk(relaxed = true),
        initReplaceKeyUseCase = mockk(relaxed = true),
        getAllSignersUseCase = getAllSigners,
        masterSignerMapper = masterSignerMapper,
        replaceKeyUseCase = replaceKey,
        updateRemoteSignerUseCase = mockk(relaxed = true),
        resetReplaceKeyUseCase = mockk(relaxed = true),
        savedStateHandle = SavedStateHandle(mapOf("wallet_id" to WALLET_ID, "group_id" to groupId)),
        nfcFileManager = mockk(relaxed = true),
        singleSignerMapper = singleSignerMapper,
        syncPersonalWallets = mockk(relaxed = true),
        syncGroupWalletsUseCase = mockk(relaxed = true),
        syncGroupWalletUseCase = syncGroupWallet,
        getServerWalletUseCase = getServerWallet,
        pushEventManager = pushEventManager,
        assistedWalletManager = assistedWalletManager,
        getIndexFromPathUseCase = getIndexFromPath,
        updateWalletUseCase = mockk(relaxed = true),
        ncDataStore = mockk(relaxed = true),
        removeKeyReplacementUseCase = mockk(relaxed = true),
        setReplaceKeyVerifiedUseCase = mockk(relaxed = true),
        tapSignerKeyResolver = mockk(relaxed = true),
        satochipKeyResolver = resolver,
    )

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val GROUP_ID = "group-1"
        const val REPLACED_XFP = "aabbccdd"
        const val NEW_XFP = "3f635a63"
        const val WALLET_SATOCHIP_XFP = "73c5da0a"
        const val TAPSIGNER_XFP = "11112222"
    }
}
