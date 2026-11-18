package com.nunchuk.android.signer.components.details

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.SatochipHealthCheckUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipNfcController.PinDialog
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.HealthCheckHistoryUseCase
import com.nunchuk.android.usecase.membership.GetAssistedKeysUseCase
import com.nunchuk.android.usecase.signer.GetEffectiveSeedPhraseDelayUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignerInfoViewModelSatochipTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val healthCheck = mockk<SatochipHealthCheckUseCase>()
    private val getMasterSigner = mockk<GetMasterSignerUseCase>()
    private val healthCheckHistory = mockk<HealthCheckHistoryUseCase>()
    private val getEffectiveDelay = mockk<GetEffectiveSeedPhraseDelayUseCase>()
    private val getAssistedKeys = mockk<GetAssistedKeysUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()
    private val masterSigner = MasterSigner(id = XFP, name = "My Satochip", type = SignerType.SATOCHIP_NFC)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { getMasterSigner.invoke(XFP) } returns Result.success(masterSigner)
        coEvery { healthCheckHistory.invoke(any()) } returns Result.success(emptyList())
        coEvery { getEffectiveDelay.invoke(Unit) } returns Result.success(0)
        every { getAssistedKeys.invoke(Unit) } returns flowOf(Result.success(emptySet()))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SignerInfoViewModel(
        getMasterSignerUseCase = getMasterSigner,
        getRemoteSignerUseCase = mockk(relaxed = true),
        deleteMasterSignerUseCase = mockk(relaxed = true),
        deleteRemoteSignerUseCase = mockk(relaxed = true),
        updateMasterSignerUseCase = mockk(relaxed = true),
        updateRemoteSignerUseCase = mockk(relaxed = true),
        healthCheckMasterSignerUseCase = mockk(relaxed = true),
        getTrezorSignMessageDeeplinkUseCase = mockk(relaxed = true),
        parseTrezorSignMessageResponseUseCase = mockk(relaxed = true),
        healthCheckSingleSignerUseCase = mockk(relaxed = true),
        sendSignerPassphraseUseCase = mockk(relaxed = true),
        getTapSignerBackupUseCase = mockk(relaxed = true),
        healthCheckTapSignerUseCase = mockk(relaxed = true),
        satochipHealthCheckUseCase = healthCheck,
        topUpXpubTapSignerUseCase = mockk(relaxed = true),
        cardIdManager = mockk(relaxed = true),
        generateColdCardHealthCheckMessageUseCase = mockk(relaxed = true),
        healthCheckColdCardUseCase = mockk(relaxed = true),
        updateServerKeyNameUseCase = mockk(relaxed = true),
        updateExistingKeyUseCase = mockk(relaxed = true),
        healthCheckHistoryUseCase = healthCheckHistory,
        accountManager = mockk(relaxed = true),
        checkAssistedSignerExistenceHelper = mockk(relaxed = true),
        assistedWalletManager = mockk(relaxed = true),
        keyHealthCheckUseCase = mockk(relaxed = true),
        saveLocalFileUseCase = mockk(relaxed = true),
        saveSeedPhraseViewTimestampUseCase = mockk(relaxed = true),
        getSeedPhraseViewTimestampUseCase = mockk(relaxed = true),
        hasSignerMnemonicUseCase = mockk(relaxed = true),
        hasSignerMasterXprvUseCase = mockk(relaxed = true),
        clearSignerPassphraseUseCase = mockk(relaxed = true),
        getEffectiveSeedPhraseDelayUseCase = getEffectiveDelay,
        savedStateHandle = SavedStateHandle(
            mapOf(
                "id" to XFP,
                "masterFingerprint" to XFP,
                "name" to "My Satochip",
                "is_master_signer" to true,
                "signer_type" to SignerType.SATOCHIP_NFC,
            )
        ),
        getAssistedKeysUseCase = getAssistedKeys,
    )

    private fun TestScope.events(vm: SignerInfoViewModel): List<SignerInfoEvent> {
        val events = mutableListOf<SignerInfoEvent>()
        backgroundScope.launch(dispatcher) { vm.event.collect { events += it } }
        return events
    }

    private fun scan() {
        controller.start(REQUEST)
        controller.confirmPin("1234")
        controller.onTagDiscovered()
    }

    private fun result(status: HealthStatus) =
        Result.success(SatochipHealthCheckUseCase.Result(status, mockk<SingleSigner>(), "msg", "sig"))

    @Test
    fun `a healthy card reports success`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        val data = slot<SatochipHealthCheckUseCase.Data>()
        coEvery { healthCheck.invoke(capture(data)) } returns result(HealthStatus.SUCCESS)
        scan()

        vm.healthCheckSatochip(isoDep, controller, masterSigner)

        assertEquals("1234", data.captured.pin)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(listOf(SignerInfoEvent.HealthCheckSuccessEvent), events)
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `a failed verification reports the health-check error`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { healthCheck.invoke(any()) } returns result(HealthStatus.SIGNATURE_INVALID)
        scan()

        vm.healthCheckSatochip(isoDep, controller, masterSigner)

        assertEquals(listOf(SignerInfoEvent.HealthCheckErrorEvent()), events)
    }

    @Test
    fun `incorrect PIN asks for it again and reports nothing`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { healthCheck.invoke(any()) } returns Result.failure(SatochipException.IncorrectPin(1))
        scan()

        vm.healthCheckSatochip(isoDep, controller, masterSigner)

        assertEquals(PinDialog.Enter(remainingAttempts = 1), controller.state.value.pinDialog)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `card lost is left to the controller toast`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { healthCheck.invoke(any()) } returns Result.failure(SatochipException.CardLost())
        scan()

        vm.healthCheckSatochip(isoDep, controller, masterSigner)

        assertTrue(events.isEmpty())
        assertEquals(SatochipNfcController.State(), controller.state.value)
    }

    @Test
    fun `another card reports the wrong-card message`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        coEvery { healthCheck.invoke(any()) } returns Result.failure(SatochipException.WrongCard())
        scan()

        vm.healthCheckSatochip(isoDep, controller, masterSigner)

        assertEquals(listOf(SignerInfoEvent.HealthCheckErrorEvent(messageRes = CoreR.string.nc_satochip_wrong_card)), events)
    }

    private companion object {
        const val XFP = "79eb35f4"
        const val REQUEST = 22
    }
}
