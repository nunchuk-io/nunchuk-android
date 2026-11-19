package com.nunchuk.android.core.satochip.ui

import com.nunchuk.android.core.R
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Event
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Scan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipNfcControllerTest {
    private val controller = SatochipNfcController()

    private fun nextEvent(): Event? = runBlocking { withTimeoutOrNull(100) { controller.event.first() } }

    @Test
    fun `start asks for the PIN, confirm stores it and requests a scan`() {
        controller.start(REQUEST)
        assertEquals(PinDialog.Enter(), controller.state.value.pinDialog)

        assertTrue(controller.confirmPin("abc123"))

        assertEquals("abc123", controller.pin)
        assertEquals(SatochipNfcController.State(scan = Scan.Waiting), controller.state.value)
        assertEquals(Event.StartScan(REQUEST), nextEvent())
    }

    @Test
    fun `start with a PIN from a form scans right away`() {
        assertTrue(controller.start(REQUEST, pin = "1234"))

        assertEquals("1234", controller.pin)
        assertEquals(REQUEST, controller.requestCode)
        assertEquals(SatochipNfcController.State(scan = Scan.Waiting), controller.state.value)
        assertEquals(Event.StartScan(REQUEST), nextEvent())
    }

    @Test
    fun `start with an invalid PIN or while a command runs does nothing`() {
        assertFalse(controller.start(REQUEST, pin = "12"))
        assertEquals(SatochipNfcController.State(), controller.state.value)

        controller.start(REQUEST, pin = "1234")
        nextEvent()
        controller.onTagDiscovered()
        assertFalse(controller.start(REQUEST + 1, pin = "5678"))
        assertEquals("1234", controller.pin)
        assertEquals(REQUEST, controller.requestCode)
    }

    @Test
    fun `a wrong PIN from a form asks for it again in the dialog`() {
        controller.start(REQUEST, pin = "1234")
        controller.onTagDiscovered()

        assertTrue(controller.onFailure(SatochipException.IncorrectPin(3)))

        assertEquals(PinDialog.Enter(remainingAttempts = 3), controller.state.value.pinDialog)
        assertNull(controller.pin)
        assertTrue(controller.confirmPin("4321"))
        assertEquals("4321", controller.pin)
    }

    @Test
    fun `an invalid PIN is not accepted`() {
        controller.start(REQUEST)

        assertFalse(controller.confirmPin("abc"))
        assertFalse(controller.confirmPin("a".repeat(17)))
        assertFalse(controller.confirmPin("piné123"))

        assertNull(controller.pin)
        assertEquals(PinDialog.Enter(), controller.state.value.pinDialog)
        assertNull(nextEvent())
    }

    @Test
    fun `start without PIN scans right away`() {
        controller.start(REQUEST, requirePin = false)

        assertEquals(Scan.Waiting, controller.state.value.scan)
        assertEquals(Event.StartScan(REQUEST), nextEvent())
    }

    @Test
    fun `progress is shown only while a command runs and is clamped`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onProgress(40)
        assertEquals(Scan.Waiting, controller.state.value.scan)

        controller.onTagDiscovered()
        assertEquals(Scan.InProgress(0), controller.state.value.scan)
        controller.onProgress(50)
        assertEquals(Scan.InProgress(50), controller.state.value.scan)
        controller.onProgress(150)
        assertEquals(Scan.InProgress(100), controller.state.value.scan)

        controller.onSuccess()
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertNull(controller.pin)
        assertEquals(0, controller.requestCode)
    }

    @Test
    fun `a wrong PIN asks again with the remaining attempts and rescans the same action`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        nextEvent()
        controller.onTagDiscovered()

        assertTrue(controller.onFailure(SatochipException.IncorrectPin(2)))

        assertEquals(SatochipNfcController.State(pinDialog = PinDialog.Enter(remainingAttempts = 2)), controller.state.value)
        assertNull(controller.pin)
        controller.confirmPin("5678")
        assertEquals(Event.StartScan(REQUEST), nextEvent())
    }

    @Test
    fun `a blocked PIN shows the blocked dialog with the reset capability`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onTagDiscovered()

        assertTrue(controller.onFailure(SatochipException.PinBlocked(resetSupported = false)))

        assertEquals(SatochipNfcController.State(pinDialog = PinDialog.Blocked(false)), controller.state.value)
        assertNull(controller.pin)
        controller.dismissBlockedDialog()
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `card lost and 2FA become toasts`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        nextEvent()
        controller.onTagDiscovered()

        assertTrue(controller.onFailure(SatochipException.CardLost()))
        assertEquals(Event.Message(R.string.nc_satochip_read_failed), nextEvent())
        assertEquals(SatochipNfcController.State(), controller.state.value)

        controller.start(REQUEST, requirePin = false)
        nextEvent()
        assertTrue(controller.onFailure(SatochipException.TwoFactorUnsupported()))
        assertEquals(Event.Message(R.string.nc_satochip_2fa_unsupported), nextEvent())
    }

    @Test
    fun `other errors are left to the caller`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        nextEvent()
        controller.onTagDiscovered()

        assertFalse(controller.onFailure(SatochipException.WrongCard()))

        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertNull(controller.pin)
        assertNull(nextEvent())
    }

    @Test
    fun `cancelling the scan dialog ends a waiting action but not a running command`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onTagDiscovered()
        controller.onScanCancelled()
        assertEquals(Scan.InProgress(0), controller.state.value.scan)

        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onScanCancelled()
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertNull(controller.pin)
    }

    @Test
    fun `no new action starts while a card command runs`() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        nextEvent()
        controller.onTagDiscovered()

        assertFalse(controller.start(21))

        assertEquals(Scan.InProgress(0), controller.state.value.scan)
        assertEquals(REQUEST, controller.requestCode)
        assertEquals("1234", controller.pin)
        controller.onSuccess()
        assertTrue(controller.start(21))
    }

    @Test
    fun `cancelling the PIN dialog clears the action`() {
        controller.start(REQUEST)
        controller.cancelPin()

        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertFalse(controller.confirmPin("1234"))
    }

    private companion object {
        const val REQUEST = 20
    }
}
