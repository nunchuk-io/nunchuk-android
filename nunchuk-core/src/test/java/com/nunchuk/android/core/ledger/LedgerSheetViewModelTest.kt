package com.nunchuk.android.core.ledger

import com.nunchuk.android.core.domain.utils.LedgerCommandExecutor
import com.nunchuk.android.core.domain.utils.LedgerMessageSigner
import com.nunchuk.android.core.hardware.HardwareTransportKind
import com.nunchuk.android.core.util.UiText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LedgerSheetViewModelTest {
    private val device = LedgerDevice(id = "AA:BB", name = "Nano X", transport = HardwareTransportKind.BLE)
    private val messageSigner = mockk<LedgerMessageSigner>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val events = mutableListOf<LedgerSheetEvent>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkConstructor(LedgerBleController::class)
        every { anyConstructed<LedgerBleController>().connect(any()) } returns Unit
        every { anyConstructed<LedgerBleController>().whenReady(any()) } answers { firstArg<() -> Unit>()() }
        every { anyConstructed<LedgerBleController>().close() } returns Unit
    }

    @After
    fun tearDown() {
        scope.cancel()
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun `a result is delivered to the sheet that asked for it`() {
        val signature = signatureOf("first")
        val viewModel = viewModel()
        viewModel.connect(action("first"))

        signature.complete("signature")
        scope.launch { viewModel.event.collect(events::add) }

        assertEquals(listOf(LedgerSheetEvent.SignMessageSuccess("signature")), events)
        assertFalse(viewModel.state.value.isBusy)
    }

    @Test
    fun `a result that lands after the sheet closed does not reach the next one`() {
        val first = signatureOf("first")
        signatureOf("second")
        val viewModel = viewModel()
        viewModel.connect(action("first"))
        viewModel.closeSession()

        viewModel.selectDevice()
        viewModel.connect(action("second"))
        scope.launch { viewModel.event.collect(events::add) }
        first.complete("signature")

        assertTrue(events.isEmpty())
        assertTrue(viewModel.state.value.isBusy)
    }

    @Test
    fun `closing mid-command leaves the next sheet able to report its own error`() {
        every { anyConstructed<LedgerBleController>().getMasterFingerprint() } returns Unit
        coEvery { messageSigner.sign(any(), any(), any(), any()) } coAnswers {
            firstArg<LedgerCommandExecutor>().getMasterFingerprint()
        }
        val viewModel = viewModel()
        viewModel.connect(action("first"))
        viewModel.closeSession()

        every { anyConstructed<LedgerBleController>().whenReady(any()) } returns Unit
        viewModel.selectDevice()
        viewModel.connect(action("second"))
        scope.launch { viewModel.event.collect(events::add) }
        viewModel.listener().onError("disconnected")

        assertEquals(listOf(LedgerSheetEvent.Error(UiText.Dynamic("disconnected"))), events)
        assertFalse(viewModel.state.value.isBusy)
    }

    private fun signatureOf(message: String) = CompletableDeferred<String>().also { signature ->
        coEvery { messageSigner.sign(any(), any(), any(), message) } coAnswers { signature.await() }
    }

    private fun action(message: String) = LedgerSheetAction.SignMessage(
        masterFingerprint = "73c5da0a",
        derivationPath = "m/84h/0h/0h",
        message = message,
    )

    private fun viewModel() = LedgerSheetViewModel(
        context = RuntimeEnvironment.getApplication(),
        nativeSdk = mockk(relaxed = true),
        ledgerTransactionSigner = mockk(),
        ledgerMessageSigner = messageSigner,
        ledgerAddressVerifier = mockk(),
        ledgerWalletRegistrar = mockk(),
        getRemoteSignerUseCase = mockk(),
        healthCheckSingleSignerUseCase = mockk(),
    ).apply { selectDevice() }

    private fun LedgerSheetViewModel.listener() =
        LedgerSheetViewModel::class.java.getDeclaredField("listener")
            .apply { isAccessible = true }
            .get(this) as LedgerBleController.Listener

    private fun LedgerSheetViewModel.selectDevice() {
        listener().onScanResults(listOf(device))
        selectDevice(device.id)
    }
}
