package com.nunchuk.android.wallet

import android.content.Context
import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.account.PrimaryKeySignerInfoHolder
import com.nunchuk.android.core.domain.CacheDefaultTapsignerMasterSignerXPubUseCase
import com.nunchuk.android.core.domain.HasSignerUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.guestmode.SignInModeHolder
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nav.args.ConfigureWalletArgs
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetNonStandardPathSignersUseCase
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.GetUnusedSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.SendSignerPassphraseUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetGroupSandboxUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerUseCase
import com.nunchuk.android.usecase.signer.GetSupportedSignersUseCase
import com.nunchuk.android.usecase.wallet.GetWallets2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Satochip in Configure wallet: a cached xpub selects the key at once, a missing one asks for a
 * scan, and the scan checks the card before selecting the key.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfigureWalletSatochipTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val getUnused = mockk<GetUnusedSignerFromMasterSignerUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val getCurrentIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val isoDep = mockk<IsoDep>(relaxed = true)

    private val satochipMaster = mockk<MasterSigner>(relaxed = true) {
        every { id } returns XFP
        every { type } returns SignerType.SATOCHIP_NFC
    }
    private val satochipModel = SignerModel(
        id = XFP, name = "Satochip", derivationPath = "", fingerPrint = XFP,
        type = SignerType.SATOCHIP_NFC, isMasterSigner = true,
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun signer(walletType: WalletType, index: Int = 0) = SingleSigner(
        masterSignerId = XFP,
        masterFingerprint = XFP,
        derivationPath = if (walletType == WalletType.SINGLE_SIG) "m/86h/1h/${index}h" else "m/87h/1h/${index}h",
        type = SignerType.SATOCHIP_NFC,
    )

    /** The key's xpub cache: a scan adds the account it read, as the native layer does. */
    private val cache = mutableMapOf<WalletType, List<SingleSigner>>()

    private fun scanReturns(result: Result<SingleSigner>, data: io.mockk.CapturingSlot<GetSatochipSignerUseCase.Data> = slot()) {
        coEvery { getSatochipSigner(capture(data)) } answers {
            result.onSuccess { cache[data.captured.walletType] = listOf(it) }
        }
    }

    private suspend fun viewModel(
        cached: Map<WalletType, List<SingleSigner>>,
        addressType: AddressType = AddressType.TAPROOT,
    ): ConfigureWalletViewModel {
        cache.clear()
        cache.putAll(cached)
        every { getUnused.execute(any(), any(), any()) } answers {
            flowOf(cache[secondArg<WalletType>()].orEmpty())
        }
        coEvery { masterSignerMapper(any(), any()) } returns satochipModel
        val compound = mockk<GetCompoundSignersUseCase> {
            every { execute() } returns flowOf(listOf(satochipMaster) to emptyList())
        }
        val wallets = mockk<GetWallets2UseCase> { coEvery { this@mockk(Unit) } returns Result.success(emptyList()) }
        val supported = mockk<GetSupportedSignersUseCase> { coEvery { this@mockk(Unit) } returns Result.success(emptyList()) }
        val nonStandard = mockk<GetNonStandardPathSignersUseCase> {
            coEvery { this@mockk(any()) } returns Result.success(emptySet())
        }
        val vm = ConfigureWalletViewModel(
            getCompoundSignersUseCase = compound,
            sendSignerPassphraseUseCase = mockk<SendSignerPassphraseUseCase>(),
            masterSignerMapper = masterSignerMapper,
            getUnusedSignerFromMasterSignerUseCase = getUnused,
            getSignerFromMasterSignerUseCase = mockk<GetSignerFromMasterSignerUseCase>(),
            signInModeHolder = mockk<SignInModeHolder>(),
            primaryKeySignerInfoHolder = mockk<PrimaryKeySignerInfoHolder>(),
            savedStateHandle = SavedStateHandle(),
            cacheDefaultTapsignerMasterSignerXPubUseCase = mockk<CacheDefaultTapsignerMasterSignerXPubUseCase>(),
            getWallets2UseCase = wallets,
            getSupportedSignersUseCase = supported,
            getGroupSandboxUseCase = mockk<GetGroupSandboxUseCase>(),
            getSignerUseCase = mockk<GetSignerUseCase>(),
            hasSignerUseCase = mockk<HasSignerUseCase>(),
            singleSignerMapper = mockk<SingleSignerMapper>(),
            getNonStandardPathSignersUseCase = nonStandard,
            getSatochipSignerUseCase = getSatochipSigner,
            getCurrentSignerIndexUseCase = getCurrentIndex,
            context = mockk<Context>(relaxed = true),
        )
        vm.init(ConfigureWalletArgs(walletName = "w", walletType = WalletType.MULTI_SIG, addressType = addressType, quickWalletParam = null))
        // The signer list loads on the IO dispatcher.
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { vm.state.first { it.allSigners.isNotEmpty() } }
        }
        return vm
    }

    private fun ConfigureWalletViewModel.selectedIds() = state.value.selectedSigners.map { it.id }

    /** Collects the events [block] emits. */
    private suspend fun ConfigureWalletViewModel.eventsOf(block: suspend () -> Unit): List<ConfigureWalletEvent> {
        val events = mutableListOf<ConfigureWalletEvent>()
        val job = kotlinx.coroutines.CoroutineScope(dispatcher).launch { event.collect { events += it } }
        block()
        job.cancel()
        return events
    }

    @Test
    fun `a Satochip without a cached xpub is listed`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())
        assertEquals(listOf(XFP), vm.state.value.allSigners.map { it.id })
    }

    @Test
    fun `a cached xpub selects the key without a scan`() = runTest(dispatcher) {
        val vm = viewModel(cached = mapOf(WalletType.SINGLE_SIG to listOf(signer(WalletType.SINGLE_SIG))))

        val events = vm.eventsOf { vm.updateSelectedSigner(satochipModel, true).join() }

        assertTrue(events.none { it is ConfigureWalletEvent.RequestSatochipXpub })
        assertEquals(listOf(XFP), vm.selectedIds())
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `a non-Taproot wallet with a cached xpub needs no scan either`() = runTest(dispatcher) {
        val vm = viewModel(
            cached = mapOf(WalletType.SINGLE_SIG to listOf(signer(WalletType.SINGLE_SIG))),
            addressType = AddressType.NATIVE_SEGWIT,
        )

        val events = vm.eventsOf { vm.updateSelectedSigner(satochipModel, true).join() }

        assertTrue(events.isEmpty())
        assertEquals(listOf(XFP), vm.selectedIds())
    }

    @Test
    fun `a missing xpub asks for a scan and keeps the key unselected`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())

        val events = vm.eventsOf { vm.updateSelectedSigner(satochipModel, true).join() }

        assertEquals(listOf(ConfigureWalletEvent.RequestSatochipXpub(satochipModel)), events)
        assertTrue(vm.selectedIds().isEmpty())
    }

    @Test
    fun `the scan reads the next account for the wallet type and selects the key`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())
        vm.updateSelectedSigner(satochipModel, true).join()
        coEvery { getCurrentIndex(any()) } returns Result.success(2)
        val data = slot<GetSatochipSignerUseCase.Data>()
        scanReturns(Result.success(signer(WalletType.SINGLE_SIG, 3)), data)
        val controller = SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }

        vm.getSatochipXpub(isoDep, controller).join()

        assertEquals(PIN, data.captured.pin)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(WalletType.SINGLE_SIG, data.captured.walletType)
        assertEquals(AddressType.TAPROOT, data.captured.addressType)
        assertEquals(3, data.captured.index)
        assertEquals(listOf(XFP), vm.selectedIds())
        assertEquals("m/86h/1h/3h", vm.state.value.selectedSigners.single().derivationPath)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `an unsupported card shows the Taproot error and leaves the key unselected`() = runTest(dispatcher) {
        for (multisig in listOf(false, true)) {
            val vm = viewModel(cached = emptyMap())
            vm.updateSelectedSigner(satochipModel, true).join()
            coEvery { getCurrentIndex(any()) } returns Result.success(-1)
            scanReturns(Result.failure(SatochipException.TaprootNotSupported(multisig)))
            val controller = SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }

            val events = vm.eventsOf { vm.getSatochipXpub(isoDep, controller).join() }

            assertEquals(listOf(ConfigureWalletEvent.SatochipWalletNotSupported(multisig)), events)
            assertTrue(vm.selectedIds().isEmpty())
            assertFalse(controller.state.value.scan is SatochipNfcController.Scan.InProgress)
        }
    }

    @Test
    fun `a second key makes it multisig, so Continue asks for the multisig xpub`() = runTest(dispatcher) {
        val vm = viewModel(cached = mapOf(WalletType.SINGLE_SIG to listOf(signer(WalletType.SINGLE_SIG))))
        vm.updateSelectedSigner(satochipModel, true).join()
        val other = SignerModel(id = "other", name = "k", derivationPath = "m/87h/1h/0h", fingerPrint = "0000aaaa", isMasterSigner = false)
        vm.updateSelectedSigner(other, true).join()

        val events = vm.eventsOf { vm.handleContinueEvent().join() }

        assertEquals(listOf(ConfigureWalletEvent.RequestSatochipXpub(vm.state.value.selectedSigners.first { it.id == XFP })), events)

        // The scan reads the multisig account; the key stays selected.
        coEvery { getCurrentIndex(any()) } returns Result.success(-1)
        val data = slot<GetSatochipSignerUseCase.Data>()
        scanReturns(Result.success(signer(WalletType.MULTI_SIG)), data)
        vm.getSatochipXpub(isoDep, SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }).join()
        assertEquals(WalletType.MULTI_SIG, data.captured.walletType)
        assertEquals(0, data.captured.index)
        assertEquals(setOf(XFP, "other"), vm.selectedIds().toSet())
    }

    @Test
    fun `a failed account lookup fails the scan without reading the card`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())
        vm.updateSelectedSigner(satochipModel, true).join()
        coEvery { getCurrentIndex(any()) } returns Result.failure(IllegalStateException("db"))
        val controller = SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }

        val events = vm.eventsOf { vm.getSatochipXpub(isoDep, controller).join() }

        assertEquals(listOf(ConfigureWalletEvent.ShowError("db")), events)
        coVerify(exactly = 0) { getSatochipSigner(any()) }
        assertTrue(vm.selectedIds().isEmpty())
        assertEquals(0, controller.requestCode)
    }

    @Test
    fun `the scan keeps the edited path of another selected key`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())
        val other = SignerModel(id = "other", name = "k", derivationPath = "m/87h/1h/7h", fingerPrint = "0000aaaa", isMasterSigner = false)
        vm.updateSelectedSigner(other, true).join()
        vm.updateSelectedSigner(satochipModel, true).join()
        coEvery { getCurrentIndex(any()) } returns Result.success(-1)
        scanReturns(Result.success(signer(WalletType.MULTI_SIG)))

        vm.getSatochipXpub(isoDep, SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }).join()

        val selected = vm.state.value.selectedSigners.associate { it.id to it.derivationPath }
        assertEquals(mapOf("other" to "m/87h/1h/7h", XFP to "m/87h/1h/0h"), selected)
        // Only the start-up load ran; no reload after the scan.
        io.mockk.verify(exactly = 2) { getUnused.execute(any(), any(), any()) }
    }

    @Test
    fun `a scan without a pending key ends as a lost card`() = runTest(dispatcher) {
        val vm = viewModel(cached = emptyMap())
        val controller = SatochipNfcController().apply { start(REQUEST_SATOCHIP_TOP_UP, PIN) }

        vm.getSatochipXpub(isoDep, controller).join()

        coVerify(exactly = 0) { getSatochipSigner(any()) }
        assertEquals(0, controller.requestCode)
    }

    private companion object {
        const val XFP = "73c5da0a"
        const val PIN = "123456"
    }
}
