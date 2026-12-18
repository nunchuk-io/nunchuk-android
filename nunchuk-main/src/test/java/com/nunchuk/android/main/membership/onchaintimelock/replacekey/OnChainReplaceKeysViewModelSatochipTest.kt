package com.nunchuk.android.main.membership.onchaintimelock.replacekey

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipAccountReader
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.main.membership.model.AddReplaceKeyOnChainData
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.OnChainReplaceKeyStep
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.wallet.ReplaceWalletStatus
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetRemoteSignerUseCase
import com.nunchuk.android.usecase.replace.GetReplaceWalletStatusUseCase
import com.nunchuk.android.usecase.replace.ReplaceKeyUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import com.nunchuk.android.usecase.wallet.GetServerWalletUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** On-chain replace of a key by a Satochip: both accounts of the slot come off one card. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnChainReplaceKeysViewModelSatochipTest {
    private val getWalletDetail = mockk<GetWalletDetail2UseCase>()
    private val getReplaceWalletStatus = mockk<GetReplaceWalletStatusUseCase>()
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val replaceKey = mockk<ReplaceKeyUseCase>()
    private val getServerWallet = mockk<GetServerWalletUseCase>()
    private val getRemoteSigner = mockk<GetRemoteSignerUseCase>()
    private val getUnusedSigner = mockk<GetUnusedSignerFromMasterSignerV2UseCase>()
    private val getChainSetting = mockk<GetChainSettingFlowUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val controller = SatochipNfcController()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private val slot = AddReplaceKeyOnChainData(
        steps = listOf(OnChainReplaceKeyStep.HARDWARE_KEY_TIMELOCK, OnChainReplaceKeyStep.HARDWARE_KEY),
        fingerPrint = REPLACED_XFP,
    )
    private val satochip = MasterSigner(id = XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val tapsigner = MasterSigner(id = TAPSIGNER_XFP, name = "TAPSIGNER", type = SignerType.NFC)
    private val account0 = account(0)
    private val account1 = account(1)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { getWalletDetail(any()) } returns Result.failure(IllegalStateException("offline"))
        coEvery { getServerWallet(any()) } returns Result.failure(IllegalStateException("offline"))
        coEvery { getReplaceWalletStatus(any()) } returns Result.success(ReplaceWalletStatus())
        coEvery { getAllSigners(any()) } returns Result.success(listOf(satochip, tapsigner) to emptyList())
        coEvery { masterSignerMapper(any(), any()) } answers { firstArg<MasterSigner>().toModel() }
        coEvery { replaceKey(any()) } returns Result.success(Unit)
        coEvery { getRemoteSigner(any()) } returns Result.failure(IllegalStateException("not on server"))
        every { getChainSetting(Unit) } returns flowOf(Result.success(Chain.TESTNET))
        every { pushEventManager.event } returns emptyFlow()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a picked Satochip replaces both accounts of the slot, account 1 off the same card`() {
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 0) } returns
            SatochipKeyResolver.Outcome.Resolved(account0)
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) } returns
            SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account1)
        val replaced = mutableListOf<ReplaceKeyUseCase.Param>()
        coEvery { replaceKey(capture(replaced)) } returns Result.success(Unit)
        val vm = viewModel()
        vm.setReplacingXfp(REPLACED_XFP)
        vm.setCurrentStep(OnChainReplaceKeyStep.HARDWARE_KEY_TIMELOCK)

        vm.addExistingSatochipKey(satochip.toModel(), slot, walletId = WALLET_ID)
        assertTrue(vm.uiState.value.requestSatochipXpub)
        vm.onSatochipXpubRequestHandled()
        vm.onSatochipCardScanned(isoDep, controller)

        assertEquals(listOf(account0, account1), replaced.map { it.signer })
        assertTrue(replaced.all { it.xfp == REPLACED_XFP && it.walletId == WALLET_ID && it.signer.type == SignerType.SATOCHIP_NFC })
        assertEquals(OnChainReplaceKeyStep.HARDWARE_KEY, vm.getCurrentStep())
    }

    @Test
    fun `account 1 from another card shows the wrong-card message and replaces nothing`() {
        coEvery { resolver.resolve(XFP, any(), any(), 1) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val vm = viewModel()
        vm.setCurrentStep(OnChainReplaceKeyStep.HARDWARE_KEY)
        val events = mutableListOf<OnChainReplaceKeyEvent>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }

        vm.handleSignerIndexCheck(slot, satochip.toModel(), walletId = WALLET_ID)
        vm.onSatochipCardScanned(isoDep, controller)

        assertTrue(events.contains(OnChainReplaceKeyEvent.ShowErrorRes(CoreR.string.nc_satochip_wrong_card)))
        coVerify(exactly = 0) { replaceKey(any()) }
        coVerify(exactly = 0) { getRemoteSigner(any()) }
        job.cancel()
    }

    @Test
    fun `a configurable wallet reads the slot's own account off the Satochip`() {
        val request = ConfigurableReplaceRequest(
            originalXfp = REPLACED_XFP, keyIndex = 3, accountIndex = 1, isInheritance = false,
        )
        coEvery { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) } returns
            SatochipKeyResolver.Outcome.Resolved(account1)
        val replaced = mutableListOf<ReplaceKeyUseCase.Param>()
        coEvery { replaceKey(capture(replaced)) } returns Result.success(Unit)
        val vm = viewModel(mapOf("configurable_replace_request" to request, "REPLACE_XFP" to REPLACED_XFP))

        vm.addExistingSatochipKey(satochip.toModel(), data = null, walletId = WALLET_ID)

        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), 0) }
        assertEquals(listOf(account1), replaced.map { it.signer })
        assertEquals(3, replaced.single().keyIndex)
    }

    @Test
    fun `a TAPSIGNER keeps the TAPSIGNER branch`() {
        coEvery { getUnusedSigner(any()) } returns Result.failure(IllegalStateException("boom"))
        val vm = viewModel()

        vm.addExistingTapSignerKey(tapsigner.toModel(), slot, walletId = WALLET_ID)
        vm.addExistingSatochipKey(tapsigner.toModel(), slot, walletId = WALLET_ID)
        vm.handleSignerIndexCheck(slot, tapsigner.toModel(), walletId = WALLET_ID)

        coVerify(exactly = 1) { getUnusedSigner(any()) }
        coVerify(exactly = 1) { getRemoteSigner(any()) }
        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), any()) }
    }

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

    private fun viewModel(extraState: Map<String, Any?> = emptyMap()) = OnChainReplaceKeysViewModel(
        getWalletDetail2UseCase = getWalletDetail,
        createWallet2UseCase = mockk(relaxed = true),
        getGroupUseCase = mockk(relaxed = true),
        accountManager = mockk(relaxed = true),
        getReplaceWalletStatusUseCase = getReplaceWalletStatus,
        finalizeReplaceKeyUseCase = mockk(relaxed = true),
        initReplaceKeyUseCase = mockk(relaxed = true),
        getAllSignersUseCase = getAllSigners,
        masterSignerMapper = masterSignerMapper,
        replaceKeyUseCase = replaceKey,
        updateRemoteSignerUseCase = mockk(relaxed = true),
        resetReplaceKeyUseCase = mockk(relaxed = true),
        savedStateHandle = SavedStateHandle(mapOf("wallet_id" to WALLET_ID, "group_id" to "") + extraState),
        nfcFileManager = mockk(relaxed = true),
        singleSignerMapper = mockk(relaxed = true),
        syncPersonalWallets = mockk(relaxed = true),
        syncGroupWalletsUseCase = mockk(relaxed = true),
        syncGroupWalletUseCase = mockk(relaxed = true),
        getServerWalletUseCase = getServerWallet,
        pushEventManager = pushEventManager,
        getIndexFromPathUseCase = mockk(relaxed = true),
        removeKeyReplacementUseCase = mockk(relaxed = true),
        getSignerFromMasterSignerByIndexUseCase = mockk(relaxed = true),
        getRemoteSignerUseCase = getRemoteSigner,
        getUnusedSignerFromMasterSignerV2UseCase = getUnusedSigner,
        getSignerFromTapsignerMasterSignerByPathUseCase = mockk(relaxed = true),
        getChainSettingFlowUseCase = getChainSetting,
        setReplaceKeyVerifiedUseCase = mockk(relaxed = true),
        satochipAccountReader = SatochipAccountReader(resolver),
        onChainVerifyKeyResolver = mockk(relaxed = true),
    )

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val REPLACED_XFP = "aabbccdd"
        const val XFP = "73c5da0a"
        const val TAPSIGNER_XFP = "11112222"
    }
}
