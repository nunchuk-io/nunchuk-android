package com.nunchuk.android.core.satochip.ui

import com.nunchuk.android.core.R
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.satochipKeyErrorMessageRes
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Event
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Scan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SatochipActionTest {
    private val controller = SatochipNfcController()

    private fun nextMessage(): Event? = runBlocking {
        withTimeoutOrNull(100) { controller.event.first { it is Event.Message } }
    }

    private fun scanWithPin(pin: String = "1234") {
        controller.start(REQUEST)
        controller.confirmPin(pin)
        controller.onTagDiscovered()
    }

    @Test
    fun `success runs the use case with the PIN and ends the action`() = runBlocking {
        scanWithPin("abcd1234")
        var usedPin: String? = null

        val result = controller.runSatochipAction { pin -> usedPin = pin; Result.success("signed") }

        assertEquals(SatochipActionResult.Success("signed"), result)
        assertEquals("abcd1234", usedPin)
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertNull(controller.pin)
    }

    @Test
    fun `incorrect PIN is handled by asking for it again`() = runBlocking {
        scanWithPin()

        val result = controller.runSatochipAction<String> { Result.failure(SatochipException.IncorrectPin(2)) }

        assertSame(SatochipActionResult.Handled, result)
        assertEquals(PinDialog.Enter(remainingAttempts = 2), controller.state.value.pinDialog)
        assertEquals(REQUEST, controller.requestCode)
    }

    @Test
    fun `card lost is handled with the read-failed toast`() = runBlocking {
        scanWithPin()

        val result = controller.runSatochipAction<String> { Result.failure(SatochipException.CardLost()) }

        assertSame(SatochipActionResult.Handled, result)
        assertEquals(Event.Message(R.string.nc_satochip_read_failed), nextMessage())
        assertEquals(Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `blocked PIN is handled with the blocked dialog`() = runBlocking {
        scanWithPin()

        val result = controller.runSatochipAction<String> { Result.failure(SatochipException.PinBlocked(true)) }

        assertSame(SatochipActionResult.Handled, result)
        assertEquals(PinDialog.Blocked(resetSupported = true), controller.state.value.pinDialog)
    }

    @Test
    fun `wrong card is left to the screen with a localized message`() = runBlocking {
        scanWithPin()
        val error = SatochipException.WrongCard()

        val result = controller.runSatochipAction<String> { Result.failure(error) }

        assertEquals(SatochipActionResult.Failed(error, R.string.nc_satochip_wrong_card), result)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `other errors are left to the screen without a message`() = runBlocking {
        scanWithPin()
        val error = IllegalStateException("native failure")

        val result = controller.runSatochipAction<String> { Result.failure(error) }

        assertEquals(SatochipActionResult.Failed(error, null), result)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `a scan without a PIN never reaches the card`() = runBlocking {
        controller.start(REQUEST, requirePin = false)
        controller.onTagDiscovered()
        var called = false

        val result = controller.runSatochipAction { called = true; Result.success(Unit) }

        assertSame(SatochipActionResult.Handled, result)
        assertFalse(called)
        assertEquals(Event.Message(R.string.nc_satochip_read_failed), nextMessage())
    }

    @Test
    fun `key errors map to their messages`() {
        assertEquals(R.string.nc_satochip_wrong_card, SatochipException.WrongCard().satochipKeyErrorMessageRes())
        assertEquals(R.string.nc_satochip_not_seeded, SatochipException.NotSeeded().satochipKeyErrorMessageRes())
        assertEquals(R.string.nc_satochip_card_reset, SatochipException.CardReset().satochipKeyErrorMessageRes())
        assertEquals(
            R.string.nc_satochip_taproot_not_supported,
            SatochipException.TaprootNotSupported(multisig = false).satochipKeyErrorMessageRes(),
        )
        assertEquals(
            R.string.nc_satochip_taproot_multisig_not_supported,
            SatochipException.TaprootNotSupported(multisig = true).satochipKeyErrorMessageRes(),
        )
        assertEquals(R.string.nc_satochip_read_failed, SatochipException.CardLost().satochipKeyErrorMessageRes())
        assertNull(RuntimeException().satochipKeyErrorMessageRes())
    }

    private companion object {
        const val REQUEST = 20
    }
}
