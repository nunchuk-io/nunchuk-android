package com.nunchuk.android.main.membership.authentication

import android.app.Application
import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.FlowUseCase
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.ParseWalletDescriptorUseCase
import com.nunchuk.android.core.domain.satochip.SignSatochipPsbtUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.model.SignatureFlowType
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.VerificationType
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.byzantine.DummyTransactionUpdate
import com.nunchuk.android.model.byzantine.SignInDummyTransactionUpdate
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.TransactionStatus
import com.nunchuk.android.usecase.UseCase
import com.nunchuk.android.usecase.byzantine.UpdateDummyTransactionSignInUseCase
import com.nunchuk.android.usecase.byzantine.UpdateGroupDummyTransactionUseCase
import com.nunchuk.android.usecase.membership.GetDummyTransactionSignatureUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.slot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalletAuthenticationViewModelSatochipTest {
    private val dispatcher = Dispatchers.Unconfined
    private val signPsbt = mockk<SignSatochipPsbtUseCase>()
    private val getSignature = mockk<GetDummyTransactionSignatureUseCase>()
    private val getWallet = mockk<GetWalletDetail2UseCase>()
    private val parseDescriptor = mockk<ParseWalletDescriptorUseCase>()
    private val uploadGroup = mockk<UpdateGroupDummyTransactionUseCase>()
    private val uploadSignIn = mockk<UpdateDummyTransactionSignInUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val loadedWallet = Wallet(id = WALLET_ID, name = "Loaded")
    private val bsmsWallet = Wallet(id = "bsms", name = "From BSMS")
    private val satochip = SingleSigner(
        name = "My Satochip",
        masterFingerprint = XFP,
        derivationPath = "m/48h/0h/0h/2h",
        type = SignerType.SATOCHIP_NFC,
        masterSignerId = XFP,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { getWallet(any()) } returns Result.failure(IllegalStateException("no local wallet"))
        coEvery { getWallet(WALLET_ID) } returns Result.success(loadedWallet)
        coEvery { parseDescriptor(any()) } returns Result.success(bsmsWallet)
        coEvery { getSignature(any()) } returns Result.success(SIGNATURE)
        coEvery { uploadGroup(any()) } returns Result.success(DummyTransactionUpdate(TransactionStatus.PENDING_SIGNATURES, 1))
        coEvery { uploadSignIn(any()) } returns Result.success(
            SignInDummyTransactionUpdate(TransactionStatus.PENDING_SIGNATURES, 1, "user", "token", "device")
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    // region onSignerSelect

    @Test
    fun `selecting a Satochip key asks for the PIN scan`() = runTest {
        val vm = assistedViewModel()
        val events = vm.collectEvents(this)

        vm.onSignerSelect(satochip.toModel()).join()

        assertEquals(listOf(WalletAuthenticationEvent.ScanSatochip), events)
        assertSame(satochip, vm.getInteractSingleSigner())
    }

    @Test
    fun `a wallet-less flow that is not sign-in cannot sign with Satochip`() = runTest {
        val vm = viewModel(walletId = "", dummyTransactionId = "dt", signatureFlowType = SignatureFlowType.NONE)
        vm.prepare(psbt = PSBT)
        val events = vm.collectEvents(this)

        vm.onSignerSelect(satochip.toModel()).join()

        assertEquals(listOf(WalletAuthenticationEvent.CanNotSignHardwareKey), events)
    }

    @Test
    fun `no dummy transaction to sign asks no PIN`() = runTest {
        val vm = assistedViewModel(psbt = "")
        val events = vm.collectEvents(this)

        vm.onSignerSelect(satochip.toModel()).join()

        assertEquals(listOf(WalletAuthenticationEvent.CanNotSignDummyTx), events)
    }

    // endregion

    // region handleSignSatochip

    @Test
    fun `signs the dummy psbt with the loaded wallet and uploads the signature`() = runTest {
        val vm = assistedViewModel()
        val data = slot<SignSatochipPsbtUseCase.Data>()
        coEvery { signPsbt(capture(data)) } returns Result.success(SIGNED_PSBT)
        vm.selectSatochip()
        val events = vm.collectEvents(this)

        vm.handleSignSatochip(isoDep, controller)

        assertEquals("123456", data.captured.pin)
        assertSame(loadedWallet, data.captured.wallet)
        assertEquals(PSBT, data.captured.psbt)
        assertEquals(XFP, data.captured.expectedXfp)
        coVerify { getSignature(GetDummyTransactionSignatureUseCase.Param(satochip, SIGNED_PSBT)) }
        coVerify {
            uploadGroup(
                UpdateGroupDummyTransactionUseCase.Param(
                    signatures = mapOf(XFP to SIGNATURE),
                    walletId = WALLET_ID,
                    groupId = GROUP_ID,
                    transactionId = DUMMY_TX_ID,
                )
            )
        }
        assertEquals(mapOf(XFP to SIGNATURE), vm.state.value.signatures)
        assertTrue(events.any { it is WalletAuthenticationEvent.UploadSignatureSuccess })
        assertEquals(SatochipNfcController.State(), controller.state.value)
        assertEquals(null, controller.pin)
    }

    @Test
    fun `sign-in signs with the wallet parsed from the BSMS and uploads for sign-in`() = runTest {
        val vm = viewModel(walletId = "", dummyTransactionId = DUMMY_TX_ID, signatureFlowType = SignatureFlowType.SIGN_IN)
        vm.prepare(psbt = PSBT, walletDescriptor = "bsms-descriptor")
        val data = slot<SignSatochipPsbtUseCase.Data>()
        coEvery { signPsbt(capture(data)) } returns Result.success(SIGNED_PSBT)
        val events = vm.collectEvents(this)

        vm.onSignerSelect(satochip.toModel()).join()
        assertEquals(listOf(WalletAuthenticationEvent.ScanSatochip), events)
        controller.start(REQUEST_CODE)
        controller.confirmPin("123456")
        vm.handleSignSatochip(isoDep, controller)

        assertSame(bsmsWallet, data.captured.wallet)
        coVerify(exactly = 0) { getWallet(any()) }
        coVerify { parseDescriptor("bsms-descriptor") }
        coVerify {
            uploadSignIn(
                UpdateDummyTransactionSignInUseCase.Param(
                    signatures = mapOf(XFP to SIGNATURE),
                    transactionId = DUMMY_TX_ID,
                )
            )
        }
        coVerify(exactly = 0) { uploadGroup(any()) }
    }

    @Test
    fun `incorrect PIN asks for it again and uploads nothing`() = runTest {
        val vm = assistedViewModel()
        coEvery { signPsbt(any()) } returns Result.failure(SatochipException.IncorrectPin(2))
        vm.selectSatochip()
        val events = vm.collectEvents(this)

        vm.handleSignSatochip(isoDep, controller)

        assertEquals(PinDialog.Enter(remainingAttempts = 2), controller.state.value.pinDialog)
        assertTrue(events.isEmpty())
        coVerify(exactly = 0) { getSignature(any()) }
        coVerify(exactly = 0) { uploadGroup(any()) }
    }

    @Test
    fun `wrong card shows the localized message`() = runTest {
        val vm = assistedViewModel()
        coEvery { signPsbt(any()) } returns Result.failure(SatochipException.WrongCard())
        vm.selectSatochip()
        val events = vm.collectEvents(this)

        vm.handleSignSatochip(isoDep, controller)

        val error = events.single() as WalletAuthenticationEvent.ShowError
        assertEquals(CoreR.string.nc_satochip_wrong_card, error.messageRes)
        coVerify(exactly = 0) { uploadGroup(any()) }
    }

    @Test
    fun `a native error shows its message`() = runTest {
        val vm = assistedViewModel()
        coEvery { signPsbt(any()) } returns Result.failure(IllegalStateException("boom"))
        vm.selectSatochip()
        val events = vm.collectEvents(this)

        vm.handleSignSatochip(isoDep, controller)

        assertEquals(listOf(WalletAuthenticationEvent.ShowError(message = "boom")), events)
    }

    @Test
    fun `a card that left no signature for the key cannot sign`() = runTest {
        val vm = assistedViewModel()
        coEvery { signPsbt(any()) } returns Result.success(SIGNED_PSBT)
        coEvery { getSignature(any()) } returns Result.success("")
        vm.selectSatochip()
        val events = vm.collectEvents(this)

        vm.handleSignSatochip(isoDep, controller)

        assertEquals(listOf(WalletAuthenticationEvent.CanNotSignDummyTx), events)
        coVerify(exactly = 0) { uploadGroup(any()) }
    }

    @Test
    fun `a scan without a PIN never reaches the card`() = runTest {
        val vm = assistedViewModel()
        vm.onSignerSelect(satochip.toModel()).join()

        vm.handleSignSatochip(isoDep, controller)

        coVerify(exactly = 0) { signPsbt(any()) }
    }

    // endregion

    private fun assistedViewModel(psbt: String = PSBT) =
        viewModel(walletId = WALLET_ID, dummyTransactionId = DUMMY_TX_ID, signatureFlowType = SignatureFlowType.NONE)
            .also { it.prepare(psbt = psbt) }

    /** Selects the Satochip key and confirms its PIN, as the fragment does before the scan. */
    private suspend fun WalletAuthenticationViewModel.selectSatochip() {
        onSignerSelect(satochip.toModel()).join()
        controller.start(REQUEST_CODE)
        controller.confirmPin("123456")
    }

    private fun WalletAuthenticationViewModel.collectEvents(scope: TestScope): MutableList<WalletAuthenticationEvent> {
        val events = mutableListOf<WalletAuthenticationEvent>()
        scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) { event.collect(events::add) }
        return events
    }

    /**
     * The ViewModel has ~40 collaborators; only the signing ones matter here, so every other one is
     * a relaxed mock whose loads fail. The dummy transaction and the wallet's keys are set directly
     * instead of through the server loads `init` starts.
     */
    private fun viewModel(
        walletId: String,
        dummyTransactionId: String,
        signatureFlowType: SignatureFlowType,
    ): WalletAuthenticationViewModel {
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "wallet_id" to walletId,
                "user_data" to "",
                "required_signatures" to 2,
                "type" to VerificationType.SIGN_DUMMY_TX,
                "group_id" to GROUP_ID,
                "dummy_transaction_id" to dummyTransactionId,
                "signature_flow_type" to signatureFlowType,
            )
        )
        val overrides: Map<Class<*>, Any> = mapOf(
            SignSatochipPsbtUseCase::class.java to signPsbt,
            GetDummyTransactionSignatureUseCase::class.java to getSignature,
            GetWalletDetail2UseCase::class.java to getWallet,
            ParseWalletDescriptorUseCase::class.java to parseDescriptor,
            UpdateGroupDummyTransactionUseCase::class.java to uploadGroup,
            UpdateDummyTransactionSignInUseCase::class.java to uploadSignIn,
            SavedStateHandle::class.java to savedStateHandle,
            Application::class.java to mockk<Application>(relaxed = true),
        )
        val constructor = WalletAuthenticationViewModel::class.java.declaredConstructors.single()
        val params = constructor.parameterTypes.map { type ->
            overrides[type] ?: when {
                CoroutineDispatcher::class.java.isAssignableFrom(type) -> dispatcher
                else -> mockkClass(type.kotlin, relaxed = true).also(::stubFailingUseCase)
            }
        }
        return constructor.newInstance(*params.toTypedArray()) as WalletAuthenticationViewModel
    }

    private fun WalletAuthenticationViewModel.prepare(psbt: String, walletDescriptor: String = "") {
        @Suppress("UNCHECKED_CAST")
        (field("dataToSign") as MutableStateFlow<String>).value = psbt
        setField("walletDescriptor", walletDescriptor)
        @Suppress("UNCHECKED_CAST")
        (field("_state") as MutableStateFlow<WalletAuthenticationState>).update {
            it.copy(singleSigners = listOf(satochip), walletSigner = listOf(satochip.toModel()))
        }
    }

    /** A relaxed mock cannot build a `Result` or a `Flow`; the background loads just fail. */
    @Suppress("UNCHECKED_CAST")
    private fun stubFailingUseCase(mock: Any) {
        when (mock) {
            is UseCase<*, *> -> coEvery { (mock as UseCase<Any?, Any?>).invoke(any()) } returns
                Result.failure(IllegalStateException("not stubbed"))

            is FlowUseCase<*, *> -> every { (mock as FlowUseCase<Any?, Any?>).invoke(any()) } returns emptyFlow()
        }
    }

    private fun Any.field(name: String): Any? =
        javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)

    private fun Any.setField(name: String, value: Any?) {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    private companion object {
        const val WALLET_ID = "wallet-1"
        const val GROUP_ID = "group-1"
        const val DUMMY_TX_ID = "dummy-1"
        const val XFP = "a1b2c3d4"
        const val PSBT = "cHNidP8B"
        const val SIGNED_PSBT = "cHNidP8B-signed"
        const val SIGNATURE = "3044"
        const val REQUEST_CODE = 20
    }
}
