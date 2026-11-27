package com.nunchuk.android.wallet.shared.components.assign

import android.annotation.SuppressLint
import android.nfc.tech.IsoDep
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.GetUnusedSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Shared (chat) wallet: a Satochip key with no cached account asks for its scan, not TAPSIGNER's. */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("RestrictedApi")
class AssignSignerViewModelSatochipTest {
    private val getCompoundSigners = mockk<GetCompoundSignersUseCase>()
    private val getUnusedSigners = mockk<GetUnusedSignerFromMasterSignerUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val getCurrentSignerIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val masterSignerMapper = mockk<MasterSignerMapper>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val satochip = MasterSigner(id = XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val satochipRow = model(XFP, SignerType.SATOCHIP_NFC, derivationPath = "")
    private val readSigner = SingleSigner(
        name = "Satochip",
        masterFingerprint = XFP,
        masterSignerId = XFP,
        derivationPath = "m/48h/1h/1h/2h",
        type = SignerType.SATOCHIP_NFC,
    )
    private val selectedRow = model(XFP, SignerType.SATOCHIP_NFC, derivationPath = "m/48h/1h/1h/2h")

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
        every { getCompoundSigners.execute() } returns flowOf(listOf(satochip) to emptyList())
        // No unused account of this wallet type cached: the key has no entry, so its row has no path.
        every { getUnusedSigners.execute(any(), any(), any()) } returns flowOf(emptyList())
        coEvery { getCurrentSignerIndex(any()) } returns Result.success(0)
        coEvery { masterSignerMapper(satochip, "m/48h/1h/1h/2h") } returns selectedRow
    }

    @After
    fun tearDown() {
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
    }

    @Test
    fun `a Satochip key without a cached account asks for the Satochip scan`() {
        val vm = viewModel()

        vm.updateSelectedXfps(satochipRow, true)

        assertEquals(AssignSignerEvent.RequestSatochipXpub, vm.event.value)
        assertTrue(vm.state.value!!.selectedSigner.isEmpty())
    }

    @Test
    fun `a TAPSIGNER without a cached account still asks for the TAPSIGNER scan`() {
        val vm = viewModel()

        vm.updateSelectedXfps(model("a1b2c3d4", SignerType.NFC, derivationPath = ""), true)

        assertEquals(AssignSignerEvent.RequestCacheTapSignerXpub, vm.event.value)
    }

    @Test
    fun `a Satochip key with a cached account is selected without a scan`() {
        val vm = viewModel()

        vm.updateSelectedXfps(selectedRow, true)

        assertEquals(setOf(selectedRow), vm.state.value!!.selectedSigner)
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `the scan reads the next account and selects the key`() {
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(readSigner)
        val vm = viewModel()
        vm.updateSelectedXfps(satochipRow, true)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertEquals(XFP, data.captured.masterId)
        assertEquals(1, data.captured.index)
        assertEquals(WalletType.MULTI_SIG, data.captured.walletType)
        assertEquals(AddressType.NATIVE_SEGWIT, data.captured.addressType)
        assertEquals(readSigner, vm.getMasterSignerMap()[XFP])
        assertEquals(setOf(selectedRow), vm.state.value!!.selectedSigner)
        assertEquals(0, controller.requestCode)
    }

    @Test
    fun `another card shows the wrong-card message and selects nothing`() {
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.WrongCard())
        val vm = viewModel()
        vm.updateSelectedXfps(satochipRow, true)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertEquals(AssignSignerEvent.ShowErrorRes(CoreR.string.nc_satochip_wrong_card), vm.event.value)
        assertTrue(vm.state.value!!.selectedSigner.isEmpty())
    }

    private fun viewModel() = AssignSignerViewModel(
        args = AssignSignerArgs(
            walletName = "Shared",
            walletType = WalletType.MULTI_SIG,
            addressType = AddressType.NATIVE_SEGWIT,
            totalSigns = 2,
            requireSigns = 1,
            signers = emptyList(),
        ),
        savedStateHandle = SavedStateHandle(),
        getCompoundSignersUseCase = getCompoundSigners,
        getUnusedSignerUseCase = getUnusedSigners,
        joinWalletUseCase = mockk(relaxed = true),
        sendErrorEventUseCase = mockk(relaxed = true),
        hasSignerUseCase = mockk(relaxed = true),
        sessionHolder = mockk(relaxed = true),
        masterSignerMapper = masterSignerMapper,
        getSignerFromMasterSignerUseCase = mockk(relaxed = true),
        cacheDefaultTapsignerMasterSignerXPubUseCase = mockk(relaxed = true),
        getDefaultSignersFromMasterSignersUseCase = mockk(relaxed = true),
        getSatochipSignerUseCase = getSatochipSigner,
        getCurrentSignerIndexUseCase = getCurrentSignerIndex,
    ).apply {
        init()
        getSigners(WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT)
        // The key list loads on the IO dispatcher.
        val deadline = System.currentTimeMillis() + 5_000
        while (state.value?.masterSigners.isNullOrEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        check(state.value?.masterSigners == listOf(satochip)) { "keys not loaded" }
    }

    private fun model(xfp: String, type: SignerType, derivationPath: String) = SignerModel(
        id = xfp,
        name = "Key",
        derivationPath = derivationPath,
        fingerPrint = xfp,
        type = type,
        isMasterSigner = true,
    )

    private companion object {
        const val XFP = "73c5da0a"
        const val PIN = "123456"
    }
}
