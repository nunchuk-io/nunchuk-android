package com.nunchuk.android.signer.ledger

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.hardware.HardwareTransportKind
import com.nunchuk.android.core.ledger.LedgerBleController
import com.nunchuk.android.core.ledger.LedgerDevice
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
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
class LedgerViewModelTest {
    private val device = LedgerDevice(id = "AA:BB", name = "Nano X", transport = HardwareTransportKind.BLE)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkConstructor(LedgerBleController::class)
        every { anyConstructed<LedgerBleController>().connect(any()) } returns Unit
        every { anyConstructed<LedgerBleController>().whenReady(any()) } returns Unit
        every { anyConstructed<LedgerBleController>().close() } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun `a second tap while connecting does not reconnect`() {
        val viewModel = connectingViewModel()

        viewModel.connect()

        verify(exactly = 1) { anyConstructed<LedgerBleController>().connect(device) }
    }

    @Test
    fun `Bluetooth being off lets the user connect again`() {
        val viewModel = connectingViewModel()

        viewModel.listener().onBluetoothDisabled()
        assertFalse(viewModel.state.value.isConnecting)
        viewModel.connect()

        verify(exactly = 2) { anyConstructed<LedgerBleController>().connect(device) }
    }

    @Test
    fun `a connection that never became ready lets the user connect again`() {
        val viewModel = connectingViewModel()

        viewModel.listener().onError("disconnected")
        viewModel.connect()

        verify(exactly = 2) { anyConstructed<LedgerBleController>().connect(device) }
    }

    private fun connectingViewModel() = LedgerViewModel(
        context = RuntimeEnvironment.getApplication(),
        nativeSdk = mockk(relaxed = true),
        savedStateHandle = SavedStateHandle(),
        createSignerUseCase = mockk(),
        getBip32PathUseCase = mockk(),
        checkExistingKeyUseCase = mockk(),
        getCompoundSignersUseCase = mockk(),
        pushEventManager = mockk(),
    ).apply {
        listener().onScanResults(listOf(device))
        selectDevice(device.id)
        connect()
        assertTrue(state.value.isConnecting)
    }

    private fun LedgerViewModel.listener() = LedgerViewModel::class.java.getDeclaredField("listener")
        .apply { isAccessible = true }
        .get(this) as LedgerBleController.Listener
}
