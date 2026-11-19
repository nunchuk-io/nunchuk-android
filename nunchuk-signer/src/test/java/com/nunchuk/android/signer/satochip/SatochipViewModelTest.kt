package com.nunchuk.android.signer.satochip

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.domain.satochip.CreateSatochipMasterSignerUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipStatusUseCase
import com.nunchuk.android.core.domain.satochip.InitSatochipUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.SatochipScannedStatus
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.UpdateMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SatochipViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    private val getStatus = mockk<GetSatochipStatusUseCase>()
    private val createSigner = mockk<CreateSatochipMasterSignerUseCase>()
    private val initSatochip = mockk<InitSatochipUseCase>()
    private val updateMasterSigner = mockk<UpdateMasterSignerUseCase>()
    private val getCompoundSigners = mockk<GetCompoundSignersUseCase>()
    private val getSignerFromMasterSigner = mockk<GetSignerFromMasterSignerUseCase>()
    private val getWalletDetail = mockk<GetWalletDetail2UseCase>()
    private val getMasterSigner = mockk<GetMasterSignerUseCase>()
    private val mapper = mockk<MasterSignerMapper>()
    private val pushEventManager = mockk<PushEventManager>(relaxed = true)
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val createData = mutableListOf<CreateSatochipMasterSignerUseCase.Data>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { getCompoundSigners.execute() } returns flowOf(
            listOf(MasterSigner(id = "11111111", name = "Satochip", type = SignerType.SATOCHIP_NFC)) to
                emptyList<SingleSigner>()
        )
        coEvery { mapper.invoke(any(), any()) } answers {
            val signer = firstArg<MasterSigner>()
            SignerModel(id = signer.id, name = signer.name, derivationPath = "", fingerPrint = signer.id, type = signer.type, isMasterSigner = true)
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(
        args: SatochipArgs = SatochipArgs(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(mapOf(SatochipArgs.EXTRA_ARGS to args)),
    ) = SatochipViewModel(
        savedStateHandle = savedStateHandle,
        getSatochipStatusUseCase = getStatus,
        createSatochipMasterSignerUseCase = createSigner,
        initSatochipUseCase = initSatochip,
        updateMasterSignerUseCase = updateMasterSigner,
        getCompoundSignersUseCase = getCompoundSigners,
        getSignerFromMasterSignerUseCase = getSignerFromMasterSigner,
        getWalletDetail2UseCase = getWalletDetail,
        getMasterSignerUseCase = getMasterSigner,
        masterSignerMapper = mapper,
        pushEventManager = pushEventManager,
    )

    private fun TestScope.events(vm: SatochipViewModel): List<SatochipEvent> {
        val events = mutableListOf<SatochipEvent>()
        backgroundScope.launch(dispatcher) { vm.event.collect { events += it } }
        return events
    }

    private fun status(setupDone: Boolean, seeded: Boolean) = SatochipCardStatus(
        setupDone = setupDone,
        seeded = seeded,
        needs2FA = false,
        pinRemaining = 5,
        supportsTaproot = true,
        supportsTaprootMultisig = true,
        supportsFactoryReset = true,
    )

    private fun scanStatus(vm: SatochipViewModel, setupDone: Boolean, seeded: Boolean) {
        coEvery { getStatus.invoke(any()) } returns Result.success(status(setupDone, seeded))
        controller.start(STATUS_CODE, requirePin = false)
        controller.onTagDiscovered()
        vm.onStatusScanned(isoDep, controller)
    }

    private fun scanKey(vm: SatochipViewModel, result: Result<SatochipLocalMatch>, pin: String = "1234") {
        coEvery { createSigner.invoke(any()) } answers {
            createData += firstArg<CreateSatochipMasterSignerUseCase.Data>()
            result
        }
        controller.start(KEY_CODE)
        controller.confirmPin(pin)
        controller.onTagDiscovered()
        vm.onKeyScanned(isoDep, controller)
    }

    private val satochip = MasterSigner(id = "abcd1234", name = "Satochip 2", type = SignerType.SATOCHIP_NFC)

    // Router

    @Test
    fun `a blank card goes to PIN setup`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanStatus(vm, setupDone = false, seeded = false)
        assertEquals(listOf(SatochipEvent.OpenSetupPin), events)
        assertEquals(SatochipNfcController.Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `a card with a PIN but no seed goes to the seed source`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanStatus(vm, setupDone = true, seeded = false)
        assertEquals(listOf(SatochipEvent.OpenSeedSource), events)
    }

    @Test
    fun `a seeded card asks for the PIN and scans again`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanStatus(vm, setupDone = true, seeded = true)
        assertEquals(listOf(SatochipEvent.RequestKeyScan), events)
    }

    @Test
    fun `a card scanned on Home is routed without a status scan`() = runTest(dispatcher) {
        val vm = viewModel(SatochipArgs(scannedStatus = SatochipScannedStatus(setupDone = true, seeded = true)))
        val events = events(vm)
        vm.routeScannedStatus()
        assertEquals(listOf(SatochipEvent.RequestKeyScan), events)
        coVerify(exactly = 0) { getStatus.invoke(any()) }

        // A recreated screen does not ask for the PIN again.
        vm.routeScannedStatus()
        assertEquals(1, events.size)
    }

    @Test
    fun `set up card after a factory reset opens Set up PIN without a status scan`() = runTest(dispatcher) {
        val vm = viewModel(SatochipArgs.afterFactoryReset())
        val events = events(vm)
        vm.routeScannedStatus()
        assertEquals(listOf(SatochipEvent.OpenSetupPin), events)
        coVerify(exactly = 0) { getStatus.invoke(any()) }
    }

    @Test
    fun `a lost card is reported by the controller, not as a screen error`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { getStatus.invoke(any()) } returns Result.failure(SatochipException.CardLost())
        controller.start(STATUS_CODE, requirePin = false)
        controller.onTagDiscovered()
        vm.onStatusScanned(isoDep, controller)
        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `an error the controller does not map is shown by the screen`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { getStatus.invoke(any()) } returns Result.failure(IllegalStateException("boom"))
        controller.start(STATUS_CODE, requirePin = false)
        controller.onTagDiscovered()
        vm.onStatusScanned(isoDep, controller)
        assertEquals(listOf(SatochipEvent.Error("boom")), events)
    }

    // Local match

    @Test
    fun `a new key is created under the next free default name, then named`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))

        val data = createData.single()
        assertEquals("1234", data.pin)
        assertEquals("Satochip 2", data.name)
        assertFalse(data.replaceExisting)
        assertEquals(listOf(SatochipEvent.OpenName("Satochip 2")), events)
        assertEquals(satochip, vm.state.value.createdSigner)
        assertNull(controller.pin)

        val renamed = slot<MasterSigner>()
        coEvery { updateMasterSigner.invoke(capture(renamed)) } returns Result.success(true)
        vm.saveName("  My card ")
        assertEquals("My card", renamed.captured.name)
        assertEquals(SatochipEvent.OpenKeyInfo(satochip.copy(name = "My card"), justAdded = true), events.last())
    }

    @Test
    fun `keeping the default name opens Key Info without renaming`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))
        vm.saveName("Satochip 2")
        coVerify(exactly = 0) { updateMasterSigner.invoke(any()) }
        assertEquals(SatochipEvent.OpenKeyInfo(satochip, justAdded = true), events.last())
    }

    @Test
    fun `a card already in the app opens Key Info without the added toast`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanKey(vm, Result.success(SatochipLocalMatch.AlreadySatochip(satochip)))
        assertEquals(listOf(SatochipEvent.OpenKeyInfo(satochip, justAdded = false)), events)
    }

    @Test
    fun `a key of another type asks first, and Yes replaces it under its name`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val typeChange = SatochipLocalMatch.DifferentType(
            xfp = "abcd1234", existingName = "Hot key", existingType = SignerType.SOFTWARE,
            isSoftware = true, isMasterSigner = true,
        )
        scanKey(vm, Result.success(typeChange))
        assertEquals(typeChange, vm.state.value.typeChange)
        assertTrue(events.isEmpty())

        vm.confirmTypeChange()
        assertNull(vm.state.value.typeChange)
        assertEquals(listOf(SatochipEvent.RequestKeyScan), events)

        val replaced = satochip.copy(name = "Hot key")
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", replaced)))
        val data = createData.last()
        assertTrue(data.replaceExisting)
        assertEquals("abcd1234", data.expectedXfp)
        assertEquals("Hot key", data.name)
        assertEquals(SatochipEvent.OpenKeyInfo(replaced, justAdded = true), events.last())
    }

    @Test
    fun `a confirmed type change is dropped when the flow starts over with a status scan`() = runTest(dispatcher) {
        val vm = viewModel()
        events(vm)
        scanKey(
            vm,
            Result.success(
                SatochipLocalMatch.DifferentType("abcd1234", "Tap", SignerType.NFC, isSoftware = false, isMasterSigner = true)
            ),
        )
        vm.confirmTypeChange()
        controller.cancelPin()

        scanStatus(vm, setupDone = true, seeded = true)
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))
        val data = createData.last()
        assertFalse(data.replaceExisting)
        assertNull(data.expectedXfp)
    }

    @Test
    fun `the name screen still saves after process death`() = runTest(dispatcher) {
        val handle = SavedStateHandle(mapOf(SatochipArgs.EXTRA_ARGS to SatochipArgs()))
        val first = viewModel(savedStateHandle = handle)
        events(first)
        scanKey(first, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))

        // A new view model over the saved state: the in-memory signer is gone.
        val restored = viewModel(savedStateHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        val events = events(restored)
        coEvery { getMasterSigner.invoke("abcd1234") } returns Result.success(satochip)
        coEvery { updateMasterSigner.invoke(any()) } returns Result.success(true)
        restored.saveName("Card")
        assertEquals(SatochipEvent.OpenKeyInfo(satochip.copy(name = "Card"), justAdded = true), events.last())
    }

    @Test
    fun `a failed hand-off to the wallet is reported and the screen stays`() = runTest(dispatcher) {
        val vm = viewModel(SatochipArgs(walletId = "wallet"))
        val events = events(vm)
        coEvery { getWalletDetail.invoke("wallet") } returns Result.failure(IllegalStateException("no wallet"))
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))
        vm.saveName("Satochip 2")
        assertEquals(SatochipEvent.Error("no wallet"), events.last())
        assertFalse(events.contains(SatochipEvent.Close))
    }

    @Test
    fun `No on the type change leaves the existing key and closes`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanKey(
            vm,
            Result.success(
                SatochipLocalMatch.DifferentType("abcd1234", "Tap", SignerType.NFC, isSoftware = false, isMasterSigner = true)
            ),
        )
        vm.cancelTypeChange()
        assertNull(vm.state.value.typeChange)
        assertEquals(listOf(SatochipEvent.Close), events)
        assertEquals(1, createData.size)
        assertFalse(createData.single().replaceExisting)
    }

    @Test
    fun `a wrong PIN asks for it again and shows no screen error`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        scanKey(vm, Result.failure(SatochipException.IncorrectPin(2)))
        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.PinDialog.Enter(remainingAttempts = 2), controller.state.value.pinDialog)
    }

    @Test
    fun `a caller that wants the key gets it back for new and existing cards`() = runTest(dispatcher) {
        val vm = viewModel(SatochipArgs(returnResult = true))
        val events = events(vm)
        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))
        scanKey(vm, Result.success(SatochipLocalMatch.AlreadySatochip(satochip)))
        assertEquals(2, events.size)
        events.forEach {
            assertTrue(it is SatochipEvent.ReturnSigner)
            assertEquals("abcd1234", (it as SatochipEvent.ReturnSigner).signer.fingerPrint)
        }
    }

    @Test
    fun `a key added for a free group is handed to the group and the screen closes`() = runTest(dispatcher) {
        val vm = viewModel(SatochipArgs(groupId = "group"))
        val events = events(vm)
        val single = SingleSigner(masterFingerprint = "abcd1234", type = SignerType.SATOCHIP_NFC)
        val param = slot<GetSignerFromMasterSignerUseCase.Param>()
        coEvery { getSignerFromMasterSigner.invoke(capture(param)) } returns Result.success(single)

        scanKey(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip)))
        vm.saveName("Satochip 2")

        assertEquals(WalletType.MULTI_SIG, param.captured.walletType)
        assertEquals(0, param.captured.index)
        coVerify { pushEventManager.push(PushEvent.LocalUserSignerAdded(single)) }
        assertEquals(SatochipEvent.Close, events.last())
    }

    // Init scan (setup of a blank / unseeded card)

    private val initData = mutableListOf<InitSatochipUseCase.Data>()

    private fun initRequest(pin: String = "1234") = com.nunchuk.android.signer.satochip.setup.SatochipInitRequest(
        pin = pin,
        retries = 10,
        mnemonic = "abandon ability able",
        passphrase = "pp",
        expectedXfp = "abcd1234",
    )

    private fun scanInit(vm: SatochipViewModel, result: Result<SatochipLocalMatch>, onInitialized: () -> Unit = {}) {
        coEvery { initSatochip.invoke(any()) } answers {
            initData += firstArg<InitSatochipUseCase.Data>()
            result
        }
        controller.start(INIT_CODE, requirePin = false)
        controller.onTagDiscovered()
        vm.onInitScanned(isoDep, controller, initRequest(), onInitialized)
    }

    @Test
    fun `the init scan writes the setup and opens the name screen`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        var initialized = false

        scanInit(vm, Result.success(SatochipLocalMatch.New("abcd1234", satochip))) { initialized = true }

        val data = initData.single()
        assertEquals("1234", data.pin)
        assertEquals(10, data.retries)
        assertEquals("abandon ability able", data.mnemonic)
        assertEquals("pp", data.passphrase)
        assertEquals("abcd1234", data.expectedXfp)
        assertEquals("Satochip 2", data.name)
        assertTrue(initialized)
        assertEquals(SatochipEvent.OpenName("Satochip 2"), events.single())
        assertEquals(SatochipNfcController.Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `a card holding another seed is refused with its own message and the setup is kept`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        var initialized = false

        scanInit(vm, Result.failure(SatochipException.WrongCard())) { initialized = true }

        assertFalse(initialized)
        assertEquals(
            SatochipEvent.ErrorRes(com.nunchuk.android.core.R.string.nc_satochip_setup_other_seed),
            events.single(),
        )
        assertEquals(SatochipNfcController.Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `a wrong card PIN on init asks for it again and keeps the setup`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        var initialized = false

        scanInit(vm, Result.failure(SatochipException.IncorrectPin(4))) { initialized = true }

        assertFalse(initialized)
        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.PinDialog.Enter(remainingAttempts = 4), controller.state.value.pinDialog)
    }

    @Test
    fun `an init scan whose card key exists as another type asks to change the type`() = runTest(dispatcher) {
        val vm = viewModel()
        val typeChange = SatochipLocalMatch.DifferentType("abcd1234", "Hot", SignerType.SOFTWARE, true, true)

        scanInit(vm, Result.success(typeChange))

        assertEquals(typeChange, vm.state.value.typeChange)
    }

    @Test
    fun `an init scan without setup data closes the scan and reports an error`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        controller.start(INIT_CODE, requirePin = false)
        controller.onTagDiscovered()

        vm.onInitScanned(isoDep, controller, request = null, onInitialized = {})

        assertEquals(SatochipEvent.Error(null), events.single())
        assertEquals(SatochipNfcController.Scan.Idle, controller.state.value.scan)
        coVerify(exactly = 0) { initSatochip.invoke(any()) }
    }

    private companion object {
        const val STATUS_CODE = 28
        const val KEY_CODE = 19
        const val INIT_CODE = 29
    }
}
