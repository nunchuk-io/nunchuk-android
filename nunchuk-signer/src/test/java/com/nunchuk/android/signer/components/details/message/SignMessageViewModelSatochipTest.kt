package com.nunchuk.android.signer.components.details.message

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.SignSatochipMessageUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.signer.GetHealthCheckPathUseCase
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
class SignMessageViewModelSatochipTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val signSatochipMessage = mockk<SignSatochipMessageUseCase>()
    private val getHealthCheckPath = mockk<GetHealthCheckPathUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { getHealthCheckPath.invoke(Unit) } returns Result.success("m/45h/0h/0h/1/0")
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SignMessageViewModel(
        getHealthCheckPathUseCase = getHealthCheckPath,
        isValidDerivationPathUseCase = mockk(relaxed = true),
        signMessageByTapSignerUseCase = mockk(relaxed = true),
        signSatochipMessageUseCase = signSatochipMessage,
        signMessageBySoftwareKeyUseCase = mockk(relaxed = true),
        getTrezorSignMessagePathUseCase = mockk(relaxed = true),
        getTrezorSignMessageDeeplinkUseCase = mockk(relaxed = true),
        getSignedMessageUseCase = mockk(relaxed = true),
        getBitBoxSignMessagePathUseCase = mockk(relaxed = true),
        getBitBoxSignedMessageUseCase = mockk(relaxed = true),
        parseTrezorSignMessageResponseUseCase = mockk(relaxed = true),
        createShareFileUseCase = mockk(relaxed = true),
        savedStateHandle = SavedStateHandle(
            mapOf("master_signer_id" to XFP, "signer_type" to SignerType.SATOCHIP_NFC)
        ),
        getMasterSignerUseCase = mockk(relaxed = true),
        getRemoteSignerUseCase = mockk(relaxed = true),
        sendSignerPassphraseUseCase = mockk(relaxed = true),
        ioDispatcher = dispatcher,
        saveLocalFileUseCase = mockk(relaxed = true),
    )

    private fun TestScope.events(vm: SignMessageViewModel): List<SignMessageEvent> {
        val events = mutableListOf<SignMessageEvent>()
        backgroundScope.launch(dispatcher) { vm.event.collect { events += it } }
        return events
    }

    private fun scan() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onTagDiscovered()
    }

    @Test
    fun `success shows the address and signature of the message at the path`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val data = slot<SignSatochipMessageUseCase.Data>()
        val signed = SignedMessage(address = "bc1qaddress", signature = "SIG=", rfc2440 = "block")
        coEvery { signSatochipMessage.invoke(capture(data)) } returns Result.success(signed)
        vm.saveMessage(" hello world ", "m/45h/0h/0h/1/0")
        scan()

        vm.signMessageBySatochip(isoDep, controller)

        assertEquals("1234", data.captured.pin)
        assertEquals(XFP, data.captured.masterId)
        assertEquals("hello world", data.captured.message)
        assertEquals("m/45h/0h/0h/1/0", data.captured.path)
        assertEquals(signed, vm.state.value.signedMessage)
        assertEquals(listOf(SignMessageEvent.SignSuccess), events)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `incorrect PIN asks for it again and shows nothing`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { signSatochipMessage.invoke(any()) } returns Result.failure(SatochipException.IncorrectPin(3))
        vm.saveMessage("hello", "m/45h/0h/0h/1/0")
        scan()

        vm.signMessageBySatochip(isoDep, controller)

        assertEquals(PinDialog.Enter(remainingAttempts = 3), controller.state.value.pinDialog)
        assertNull(vm.state.value.signedMessage)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `card lost is left to the controller toast`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { signSatochipMessage.invoke(any()) } returns Result.failure(SatochipException.CardLost())
        vm.saveMessage("hello", "m/45h/0h/0h/1/0")
        scan()

        vm.signMessageBySatochip(isoDep, controller)

        assertNull(vm.state.value.signedMessage)
        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `another card shows the wrong-card message`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { signSatochipMessage.invoke(any()) } returns Result.failure(SatochipException.WrongCard())
        vm.saveMessage("hello", "m/45h/0h/0h/1/0")
        scan()

        vm.signMessageBySatochip(isoDep, controller)

        assertEquals(listOf(SignMessageEvent.ShowErrorRes(CoreR.string.nc_satochip_wrong_card)), events)
    }

    @Test
    fun `a scan without a PIN never reaches the card`() = runTest(dispatcher) {
        val vm = viewModel()
        controller.start(REQUEST, requirePin = false)
        controller.onTagDiscovered()

        vm.signMessageBySatochip(isoDep, controller)

        coVerify(exactly = 0) { signSatochipMessage.invoke(any()) }
    }

    private companion object {
        const val XFP = "79eb35f4"
        const val REQUEST = 21
    }
}
