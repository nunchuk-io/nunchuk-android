package com.nunchuk.android.core.satochip.ui

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.R
import com.nunchuk.android.core.domain.satochip.FactoryResetSatochipStepUseCase
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_FACTORY_RESET
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.factoryResetStepFor
import com.nunchuk.android.core.satochip.ui.SatochipFactoryResetViewModel.Dialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Event
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Scan
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SatochipFactoryResetViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val useCase = mockk<FactoryResetSatochipStepUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()
    private val viewModel by lazy { SatochipFactoryResetViewModel(useCase) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.controllerEvents(): List<Event> {
        val events = mutableListOf<Event>()
        backgroundScope.launch(dispatcher) { controller.event.collect { events += it } }
        return events
    }

    private fun stepReturns(vararg steps: SatochipFactoryResetStep) {
        coEvery { useCase(any()) } returnsMany steps.map { Result.success(it) }
    }

    /** Scan the card: the reset scan is waiting, a tag is found, and the view model runs the step. */
    private fun scanCard() {
        assertEquals(REQUEST_SATOCHIP_FACTORY_RESET, controller.requestCode)
        controller.onTagDiscovered()
        viewModel.onScanned(isoDep, controller)
    }

    @Test
    fun `confirmation, then a scan without PIN`() = runTest(dispatcher) {
        val events = controllerEvents()
        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        viewModel.request()
        assertEquals(Dialog.Confirm, viewModel.dialog.value)

        viewModel.scan(controller)

        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertEquals(PinDialog.Hidden, controller.state.value.pinDialog)
        assertEquals(Scan.Waiting, controller.state.value.scan)
        assertNull(controller.pin)
        assertEquals(listOf(Event.StartScan(REQUEST_SATOCHIP_FACTORY_RESET)), events)
    }

    @Test
    fun `cancel at the confirmation sends nothing`() = runTest(dispatcher) {
        val events = controllerEvents()
        viewModel.request()
        viewModel.dismiss()
        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertTrue(events.isEmpty())
        coVerify(exactly = 0) { useCase(any()) }
    }

    @Test
    fun `repeated remaining scans, then done`() = runTest(dispatcher) {
        stepReturns(
            factoryResetStepFor(0xFF02),
            factoryResetStepFor(0xFF01),
            factoryResetStepFor(0xFF00),
        )
        viewModel.request()
        viewModel.scan(controller)

        scanCard()
        assertEquals(Dialog.RemoveCard(2), viewModel.dialog.value)
        // The scan dialog closes between two scans: the card must leave the field.
        assertEquals(Scan.Idle, controller.state.value.scan)

        viewModel.scan(controller)
        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        scanCard()
        assertEquals(Dialog.RemoveCard(1), viewModel.dialog.value)

        viewModel.scan(controller)
        scanCard()
        assertEquals(Dialog.Done, viewModel.dialog.value)
        assertEquals(Scan.Idle, controller.state.value.scan)
        coVerify(exactly = 3) { useCase(any()) }

        viewModel.dismiss()
        assertEquals(Dialog.Hidden, viewModel.dialog.value)
    }

    @Test
    fun `cancel at remove your card stops the sequence`() = runTest(dispatcher) {
        stepReturns(SatochipFactoryResetStep.Remaining(3))
        viewModel.request()
        viewModel.scan(controller)
        scanCard()
        assertEquals(Dialog.RemoveCard(3), viewModel.dialog.value)

        viewModel.dismiss()

        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertEquals(0, controller.requestCode)
        coVerify(exactly = 1) { useCase(any()) }
    }

    @Test
    fun `interrupted shows the reset stopped toast`() = runTest(dispatcher) {
        val events = controllerEvents()
        stepReturns(factoryResetStepFor(0xFFFF))
        viewModel.request()
        viewModel.scan(controller)
        scanCard()

        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertEquals(Event.Message(R.string.nc_satochip_reset_stopped), events.last())
        assertEquals(Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `unsupported firmware shows the unavailable dialog`() = runTest(dispatcher) {
        stepReturns(factoryResetStepFor(0x6D00))
        viewModel.request()
        viewModel.scan(controller)
        scanCard()

        assertEquals(Dialog.Unavailable, viewModel.dialog.value)
        viewModel.dismiss()
        assertEquals(Dialog.Hidden, viewModel.dialog.value)
    }

    @Test
    fun `another status word is a reset error`() = runTest(dispatcher) {
        val events = controllerEvents()
        stepReturns(factoryResetStepFor(0x6985))
        viewModel.request()
        viewModel.scan(controller)
        scanCard()

        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertEquals(Event.Message(R.string.nc_satochip_factory_reset_failed), events.last())
    }

    @Test
    fun `card lost uses the controller message`() = runTest(dispatcher) {
        val events = controllerEvents()
        coEvery { useCase(any()) } returns Result.failure(SatochipException.CardLost())
        viewModel.request()
        viewModel.scan(controller)
        scanCard()

        assertEquals(Dialog.Hidden, viewModel.dialog.value)
        assertEquals(Event.Message(R.string.nc_satochip_read_failed), events.last())
        assertEquals(Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `an unexpected failure shows the reset error`() = runTest(dispatcher) {
        val events = controllerEvents()
        coEvery { useCase(any()) } returns Result.failure(IllegalStateException("boom"))
        viewModel.request()
        viewModel.scan(controller)
        scanCard()

        assertEquals(Event.Message(R.string.nc_satochip_factory_reset_failed), events.last())
        assertEquals(Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `no new scan while a card command runs`() = runTest(dispatcher) {
        controller.start(REQUEST_SATOCHIP_FACTORY_RESET, requirePin = false)
        controller.onTagDiscovered()
        viewModel.request()

        viewModel.scan(controller)

        // The confirmation stays up: nothing was started.
        assertEquals(Dialog.Confirm, viewModel.dialog.value)
        assertTrue(controller.state.value.scan is Scan.InProgress)
    }
}
