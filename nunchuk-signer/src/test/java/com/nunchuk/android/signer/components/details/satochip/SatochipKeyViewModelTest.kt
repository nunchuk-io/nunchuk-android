package com.nunchuk.android.signer.components.details.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.ChangeSatochipPinUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipLabelUseCase
import com.nunchuk.android.core.domain.satochip.ResetSatochipSeedUseCase
import com.nunchuk.android.core.domain.satochip.SetSatochipLabelUseCase
import com.nunchuk.android.core.domain.satochip.TopUpSatochipXpubUseCase
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_CHANGE_PIN
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_LABEL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_RESET_SEED
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Scan
import com.nunchuk.android.signer.components.details.satochip.SatochipKeyViewModel.ChangePinError
import com.nunchuk.android.signer.components.details.satochip.SatochipKeyViewModel.Event
import com.nunchuk.android.signer.components.details.satochip.SatochipKeyViewModel.ResetSeedDialog
import com.nunchuk.android.signer.components.details.satochip.SatochipKeyViewModel.Screen
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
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
class SatochipKeyViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val topUp = mockk<TopUpSatochipXpubUseCase>()
    private val changePin = mockk<ChangeSatochipPinUseCase>()
    private val getLabel = mockk<GetSatochipLabelUseCase>()
    private val setLabel = mockk<SetSatochipLabelUseCase>()
    private val resetSeed = mockk<ResetSatochipSeedUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SatochipKeyViewModel(topUp, changePin, getLabel, setLabel, resetSeed)

    private fun TestScope.events(vm: SatochipKeyViewModel): List<Event> {
        val events = mutableListOf<Event>()
        backgroundScope.launch(dispatcher) { vm.event.collect { events += it } }
        return events
    }

    private fun scanWithDialogPin(requestCode: Int, pin: String = PIN) {
        controller.start(requestCode)
        controller.confirmPin(pin)
        controller.onTagDiscovered()
    }

    // region Change PIN form validation

    @Test
    fun `change PIN form validation`() {
        assertNull(SatochipKeyViewModel.validateChangePin("1234", "abcd1234", "abcd1234"))
        assertEquals(ChangePinError.CURRENT_INVALID, SatochipKeyViewModel.validateChangePin("12", "abcd1234", "abcd1234"))
        assertEquals(ChangePinError.CURRENT_INVALID, SatochipKeyViewModel.validateChangePin("pïn1", "abcd1234", "abcd1234"))
        assertEquals(ChangePinError.NEW_INVALID, SatochipKeyViewModel.validateChangePin("1234", "123", "123"))
        assertEquals(ChangePinError.NEW_INVALID, SatochipKeyViewModel.validateChangePin("1234", "1".repeat(17), "1".repeat(17)))
        assertEquals(ChangePinError.NEW_INVALID, SatochipKeyViewModel.validateChangePin("1234", "abcdé", "abcdé"))
        assertEquals(ChangePinError.MISMATCH, SatochipKeyViewModel.validateChangePin("1234", "abcd1234", "abcd123"))
        assertNull(SatochipKeyViewModel.validateChangePin("1234", "1".repeat(16), "1".repeat(16)))
    }

    @Test
    fun `an invalid form starts no scan`() {
        val vm = viewModel()
        vm.openChangePin()

        assertEquals(ChangePinError.MISMATCH, vm.confirmChangePin(controller, PIN, "abcd1234", "abcd"))

        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertEquals(0, controller.requestCode)
    }

    // endregion

    // region Change PIN

    @Test
    fun `change PIN scans with the current PIN and sends the new one`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val data = slot<ChangeSatochipPinUseCase.Data>()
        coEvery { changePin.invoke(capture(data)) } returns Result.success(Unit)
        vm.openChangePin()
        assertEquals(Screen.ChangePin, vm.screen.value)

        assertNull(vm.confirmChangePin(controller, PIN, NEW_PIN, NEW_PIN))
        assertEquals(REQUEST_SATOCHIP_CHANGE_PIN, controller.requestCode)
        assertEquals(Scan.Waiting, controller.state.value.scan)
        controller.onTagDiscovered()
        vm.changePin(isoDep, controller, XFP)

        assertEquals(PIN, data.captured.pin)
        assertEquals(NEW_PIN, data.captured.newPin)
        assertEquals(XFP, data.captured.expectedXfp)
        assertEquals(Screen.None, vm.screen.value)
        assertEquals(listOf(Event.Success(CoreR.string.nc_satochip_pin_changed)), events)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `a wrong current PIN shows the incorrect-PIN dialog and keeps the form`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { changePin.invoke(any()) } returns Result.failure(SatochipException.IncorrectPin(2))
        vm.openChangePin()
        vm.confirmChangePin(controller, PIN, NEW_PIN, NEW_PIN)
        controller.onTagDiscovered()

        vm.changePin(isoDep, controller, XFP)

        assertEquals(PinDialog.Enter(remainingAttempts = 2), controller.state.value.pinDialog)
        assertEquals(Screen.ChangePin, vm.screen.value)
        assertTrue(events.isEmpty())

        // The PIN entered in the dialog is the current PIN of the retry; the new PIN is kept.
        val data = slot<ChangeSatochipPinUseCase.Data>()
        coEvery { changePin.invoke(capture(data)) } returns Result.success(Unit)
        controller.confirmPin("4321")
        controller.onTagDiscovered()
        vm.changePin(isoDep, controller, XFP)
        assertEquals("4321", data.captured.pin)
        assertEquals(NEW_PIN, data.captured.newPin)
        assertEquals(Screen.None, vm.screen.value)
    }

    @Test
    fun `a blocked PIN shows the blocked dialog`() = runTest(dispatcher) {
        val vm = viewModel()
        coEvery { changePin.invoke(any()) } returns Result.failure(SatochipException.PinBlocked(true))
        vm.openChangePin()
        vm.confirmChangePin(controller, PIN, NEW_PIN, NEW_PIN)
        controller.onTagDiscovered()

        vm.changePin(isoDep, controller, XFP)

        assertEquals(PinDialog.Blocked(resetSupported = true), controller.state.value.pinDialog)
    }

    @Test
    fun `another card reports the wrong-card message`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { changePin.invoke(any()) } returns Result.failure(SatochipException.WrongCard())
        vm.openChangePin()
        vm.confirmChangePin(controller, PIN, NEW_PIN, NEW_PIN)
        controller.onTagDiscovered()

        vm.changePin(isoDep, controller, XFP)

        assertEquals(listOf(Event.Error(CoreR.string.nc_satochip_wrong_card, null)), events)
        assertEquals(Screen.ChangePin, vm.screen.value)
    }

    @Test
    fun `a change-PIN scan without a pending form never reaches the card`() = runTest(dispatcher) {
        val vm = viewModel()
        scanWithDialogPin(REQUEST_SATOCHIP_CHANGE_PIN)

        vm.changePin(isoDep, controller, XFP)

        coVerify(exactly = 0) { changePin.invoke(any()) }
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    // endregion

    // region Top up

    @Test
    fun `top up reports success with progress`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val data = slot<TopUpSatochipXpubUseCase.Data>()
        coEvery { topUp.invoke(capture(data)) } answers {
            data.captured.onProgress(50)
            assertEquals(Scan.InProgress(50), controller.state.value.scan)
            Result.success(Unit)
        }
        scanWithDialogPin(REQUEST_SATOCHIP_TOP_UP)

        vm.topUp(isoDep, controller, XFP)

        assertEquals(PIN, data.captured.pin)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(listOf(Event.Success(CoreR.string.nc_satochip_xpubs_topped_up)), events)
    }

    @Test
    fun `top up failure shows the native message`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { topUp.invoke(any()) } returns Result.failure(IllegalStateException("boom"))
        scanWithDialogPin(REQUEST_SATOCHIP_TOP_UP)

        vm.topUp(isoDep, controller, XFP)

        assertEquals(listOf(Event.Error(null, "boom")), events)
    }

    // endregion

    // region Change label

    @Test
    fun `label scan reads the label, then the save scan reuses the PIN`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val read = slot<GetSatochipLabelUseCase.Data>()
        coEvery { getLabel.invoke(capture(read)) } returns Result.success("My Satochip")
        scanWithDialogPin(REQUEST_SATOCHIP_LABEL)

        vm.onLabelScanned(isoDep, controller, XFP)

        assertEquals(XFP, read.captured.expectedXfp)
        assertEquals(Screen.ChangeLabel("My Satochip"), vm.screen.value)
        assertTrue(events.isEmpty())

        val write = slot<SetSatochipLabelUseCase.Data>()
        coEvery { setLabel.invoke(capture(write)) } returns Result.success(Unit)
        assertNull(vm.confirmLabel(controller, "Card A"))
        // No PIN dialog: the scan starts with the PIN that read the label.
        assertEquals(PinDialog.Hidden, controller.state.value.pinDialog)
        assertEquals(Scan.Waiting, controller.state.value.scan)
        controller.onTagDiscovered()
        vm.onLabelScanned(isoDep, controller, XFP)

        assertEquals(PIN, write.captured.pin)
        assertEquals("Card A", write.captured.label)
        assertEquals(XFP, write.captured.expectedXfp)
        assertEquals(Screen.None, vm.screen.value)
        assertEquals(listOf(Event.Success(CoreR.string.nc_satochip_label_changed)), events)
    }

    @Test
    fun `label over 64 UTF-8 bytes is rejected inline`() = runTest(dispatcher) {
        val vm = viewModel()
        coEvery { getLabel.invoke(any()) } returns Result.success("")
        scanWithDialogPin(REQUEST_SATOCHIP_LABEL)
        vm.onLabelScanned(isoDep, controller, XFP)

        assertEquals(SatochipPinValidator.LabelError.TOO_LONG, vm.confirmLabel(controller, "é".repeat(33)))
        assertEquals(SatochipPinValidator.LabelError.RESERVED, vm.confirmLabel(controller, "(none)"))
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertNull(vm.confirmLabel(controller, "é".repeat(32)))
        assertEquals(Scan.Waiting, controller.state.value.scan)
    }

    @Test
    fun `unreadable label shows its message and opens no screen`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { getLabel.invoke(any()) } returns Result.failure(SatochipException.LabelUnreadable())
        scanWithDialogPin(REQUEST_SATOCHIP_LABEL)

        vm.onLabelScanned(isoDep, controller, XFP)

        assertEquals(Screen.None, vm.screen.value)
        assertEquals(listOf(Event.Error(CoreR.string.nc_satochip_label_unreadable, null)), events)
    }

    @Test
    fun `closing the label screen drops the pending label, so the next scan reads again`() = runTest(dispatcher) {
        val vm = viewModel()
        coEvery { getLabel.invoke(any()) } returns Result.success("Old")
        scanWithDialogPin(REQUEST_SATOCHIP_LABEL)
        vm.onLabelScanned(isoDep, controller, XFP)
        vm.confirmLabel(controller, "New")
        controller.onScanCancelled()

        vm.closeScreen()
        scanWithDialogPin(REQUEST_SATOCHIP_LABEL)
        vm.onLabelScanned(isoDep, controller, XFP)

        coVerify(exactly = 2) { getLabel.invoke(any()) }
        coVerify(exactly = 0) { setLabel.invoke(any()) }
    }

    // endregion

    // region Reset seed

    @Test
    fun `reset seed asks to confirm, then the PIN, then erases the key's card and shows Seed reset`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val data = slot<ResetSatochipSeedUseCase.Data>()
        coEvery { resetSeed.invoke(capture(data)) } returns Result.success(Unit)

        vm.requestResetSeed()
        assertEquals(ResetSeedDialog.CONFIRM, vm.resetSeedDialog.value)
        vm.confirmResetSeed(controller)
        assertEquals(ResetSeedDialog.HIDDEN, vm.resetSeedDialog.value)
        assertEquals(REQUEST_SATOCHIP_RESET_SEED, controller.requestCode)
        assertEquals(PinDialog.Enter(), controller.state.value.pinDialog)

        controller.confirmPin(PIN)
        controller.onTagDiscovered()
        vm.resetSeed(isoDep, controller, XFP)

        assertEquals(PIN, data.captured.pin)
        assertEquals(XFP, data.captured.expectedXfp)
        assertEquals(ResetSeedDialog.DONE, vm.resetSeedDialog.value)
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertTrue(events.isEmpty())

        vm.dismissResetSeed()
        assertEquals(ResetSeedDialog.HIDDEN, vm.resetSeedDialog.value)
    }

    @Test
    fun `cancel at the reset seed confirmation starts nothing`() {
        val vm = viewModel()
        vm.requestResetSeed()
        vm.dismissResetSeed()
        assertEquals(ResetSeedDialog.HIDDEN, vm.resetSeedDialog.value)
        assertEquals(0, controller.requestCode)
    }

    @Test
    fun `reset seed on another card shows the wrong card message`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { resetSeed.invoke(any()) } returns Result.failure(SatochipException.WrongCard())
        vm.requestResetSeed()
        vm.confirmResetSeed(controller)
        controller.confirmPin(PIN)
        controller.onTagDiscovered()

        vm.resetSeed(isoDep, controller, XFP)

        assertEquals(ResetSeedDialog.HIDDEN, vm.resetSeedDialog.value)
        assertEquals(listOf(Event.Error(CoreR.string.nc_satochip_wrong_card, null)), events)
    }

    @Test
    fun `reset seed with a wrong PIN asks again, a blocked PIN shows the blocked dialog`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { resetSeed.invoke(any()) } returns Result.failure(SatochipException.IncorrectPin(1))
        vm.confirmResetSeed(controller)
        controller.confirmPin(PIN)
        controller.onTagDiscovered()
        vm.resetSeed(isoDep, controller, XFP)
        assertEquals(PinDialog.Enter(remainingAttempts = 1), controller.state.value.pinDialog)

        coEvery { resetSeed.invoke(any()) } returns Result.failure(SatochipException.PinBlocked(resetSupported = true))
        controller.confirmPin(PIN)
        controller.onTagDiscovered()
        vm.resetSeed(isoDep, controller, XFP)

        assertEquals(PinDialog.Blocked(resetSupported = true), controller.state.value.pinDialog)
        assertEquals(ResetSeedDialog.HIDDEN, vm.resetSeedDialog.value)
        assertTrue(events.isEmpty())
    }

    // endregion

    private companion object {
        const val XFP = "73c5da0a"
        const val PIN = "1234"
        const val NEW_PIN = "abcd1234"
    }
}
