package com.nunchuk.android.transaction.components.details

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.SignSatochipTransactionUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.Scan
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.transaction.components.details.TransactionDetailsEvent.SignTransactionSuccess
import com.nunchuk.android.transaction.components.details.TransactionDetailsEvent.TransactionError
import com.nunchuk.android.usecase.UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.slot
import kotlinx.coroutines.CoroutineDispatcher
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailsViewModelSatochipTest {
    // Main is not a TestDispatcher: runTest would share its scheduler and spin the ViewModel's
    // `while (true) { …; delay(60s) }` refresh loop forever. Unconfined runs the code under test eagerly.
    private val dispatcher = Dispatchers.Unconfined
    private val signSatochip = mockk<SignSatochipTransactionUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /**
     * The ViewModel has ~60 collaborators; only the Satochip use case matters here, so every other
     * one is a relaxed mock. The ids are set directly instead of through `init`, which would start
     * loading the wallet, coins and members.
     */
    private fun viewModel(roomId: String = ""): TransactionDetailsViewModel {
        val constructor = TransactionDetailsViewModel::class.java.declaredConstructors.single()
        constructor.isAccessible = true
        val params = constructor.parameterTypes.map { type ->
            when {
                type == SignSatochipTransactionUseCase::class.java -> signSatochip
                type == SavedStateHandle::class.java -> SavedStateHandle()
                CoroutineDispatcher::class.java.isAssignableFrom(type) -> dispatcher
                else -> mockkClass(type.kotlin, relaxed = true).also(::failResultUseCase)
            }
        }
        val vm = constructor.newInstance(*params.toTypedArray()) as TransactionDetailsViewModel
        vm.setField("walletId", WALLET_ID)
        vm.setField("txId", TX_ID)
        vm.setField("roomId", roomId)
        return vm
    }

    /** A relaxed mock cannot build a `Result`; the background loads just fail. */
    @Suppress("UNCHECKED_CAST")
    private fun failResultUseCase(mock: Any) {
        if (mock is UseCase<*, *>) {
            coEvery { (mock as UseCase<Any?, Any?>).invoke(any()) } returns Result.failure(IllegalStateException("not stubbed"))
        }
    }

    private fun Any.setField(name: String, value: Any) {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    private fun TestScope.events(vm: TransactionDetailsViewModel): List<TransactionDetailsEvent> {
        val events = mutableListOf<TransactionDetailsEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.event.collect { events += it } }
        return events
    }

    private fun scan() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onTagDiscovered()
    }

    @Test
    fun `success shows the signed transaction and the signed toast`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = events(vm)
        val signed = mockk<Transaction>(relaxed = true)
        val data = slot<SignSatochipTransactionUseCase.Data>()
        coEvery { signSatochip.invoke(capture(data)) } answers {
            data.captured.onProgress(50)
            Result.success(signed)
        }
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertEquals("1234", data.captured.pin)
        assertEquals(WALLET_ID, data.captured.walletId)
        assertEquals(TX_ID, data.captured.txId)
        assertSame(signed, vm.state.value.transaction)
        assertEquals(listOf(SignTransactionSuccess()), events)
        assertEquals(Scan.Idle, controller.state.value.scan)
    }

    @Test
    fun `signing passes the tapped key so another card of the wallet is refused`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val data = slot<SignSatochipTransactionUseCase.Data>()
        coEvery { signSatochip.invoke(capture(data)) } returns Result.failure(SatochipException.WrongCard())
        vm.setCurrentSigner(SignerModel(id = "s1", name = "Satochip #2", derivationPath = "m/48h/0h/0h/2h", fingerPrint = "6e816a15", type = SignerType.SATOCHIP_NFC, isMasterSigner = true))
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertEquals("6e816a15", data.captured.expectedXfp)
    }

    @Test
    fun `incorrect PIN asks for it again and keeps the transaction`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = events(vm)
        val before = vm.state.value.transaction
        coEvery { signSatochip.invoke(any()) } returns Result.failure(SatochipException.IncorrectPin(4))
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertEquals(PinDialog.Enter(remainingAttempts = 4), controller.state.value.pinDialog)
        assertSame(before, vm.state.value.transaction)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `card lost is left to the controller toast`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { signSatochip.invoke(any()) } returns Result.failure(SatochipException.CardLost())
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `a card that is not in the wallet shows the wrong-card message`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = events(vm)
        val error = SatochipException.WrongCard()
        coEvery { signSatochip.invoke(any()) } returns Result.failure(error)
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertEquals(
            listOf(TransactionError(message = error.message.orEmpty(), messageRes = CoreR.string.nc_satochip_wrong_card)),
            events,
        )
    }

    @Test
    fun `a native error shows its message`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { signSatochip.invoke(any()) } returns Result.failure(IllegalStateException("Invalid PSBT"))
        scan()

        vm.handleSignBySatochip(isoDep, controller)

        assertEquals(listOf(TransactionError(message = "Invalid PSBT")), events)
    }

    @Test
    fun `a shared chat-room transaction has no Satochip path`() {
        assertTrue(viewModel().canSignBySatochip())
        assertFalse(viewModel(roomId = "!room:server").canSignBySatochip())
        coVerify(exactly = 0) { signSatochip.invoke(any()) }
    }

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val TX_ID = "tx-1"
        const val REQUEST = 20
    }
}
