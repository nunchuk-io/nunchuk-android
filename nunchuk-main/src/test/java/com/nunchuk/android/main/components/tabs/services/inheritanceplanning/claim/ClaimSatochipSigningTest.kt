package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.main.R as MainR
import com.nunchuk.android.core.data.model.membership.SigningChallengeMessage
import com.nunchuk.android.core.domain.satochip.SignSatochipMessageUseCase
import com.nunchuk.android.core.domain.satochip.SignSatochipPsbtUseCase
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signing.SigningDevice
import com.nunchuk.android.core.signing.SigningMethod
import com.nunchuk.android.core.signing.profile
import com.nunchuk.android.core.signing.signingDevice
import com.nunchuk.android.core.util.TrezorCallbackHolder
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.verifymessage.VerifyInheritanceMessageEvent
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.verifymessage.VerifyInheritanceMessageViewModel
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.nav.args.ClaimTransactionArgs
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.transaction.DecodeTxUseCase
import com.nunchuk.android.usecase.signer.GetRemoteOrMasterSignerUseCase
import com.nunchuk.android.usecase.ValueFromAmountUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The claim signs with a Satochip: the challenge message and the claiming PSBT. */
@OptIn(ExperimentalCoroutinesApi::class)
class ClaimSatochipSigningTest {
    private val isoDep = mockk<IsoDep>()
    private val signMessage = mockk<SignSatochipMessageUseCase>()
    private val signPsbt = mockk<SignSatochipPsbtUseCase>()
    private val satochip = SignerModel(
        id = XFP, name = "Satochip", derivationPath = PATH, fingerPrint = XFP,
        type = SignerType.SATOCHIP_NFC, isMasterSigner = false,
    )

    @Before
    fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a Satochip signs the claim through the Satochip method, for the message and the PSBT`() {
        val profile = satochip.signingDevice().profile()
        assertEquals(SigningDevice.SATOCHIP, satochip.signingDevice())
        assertEquals(SigningMethod.Satochip, profile.message)
        assertEquals(SigningMethod.Satochip, profile.psbt)
    }

    @Test
    fun `the challenge is signed at the key's path by the card that holds it`() {
        val data = slot<SignSatochipMessageUseCase.Data>()
        val signed = SignedMessage(address = "tb1q", signature = "SIG=", rfc2440 = "")
        coEvery { signMessage(capture(data)) } returns Result.success(signed)
        val controller = controllerWithPin()
        val vm = messageViewModel()

        vm.signMessageBySatochip(isoDep, controller)

        assertEquals(PIN, data.captured.pin)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(PATH, data.captured.path)
        assertEquals(CHALLENGE, data.captured.message)
        assertEquals(signed, vm.state.value.signedMessage)
        assertNull(controller.pin)
    }

    @Test
    fun `another card is refused with the wrong-card message, nothing signed`() {
        coEvery { signMessage(any()) } returns Result.failure(SatochipException.WrongCard())
        val vm = messageViewModel()
        val events = mutableListOf<VerifyInheritanceMessageEvent>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }

        vm.signMessageBySatochip(isoDep, controllerWithPin())

        assertNull(vm.state.value.signedMessage)
        assertEquals(
            listOf(VerifyInheritanceMessageEvent.ShowError(UiText.resource(CoreR.string.nc_satochip_wrong_card))),
            events,
        )
    }

    @Test
    fun `the claiming PSBT is signed against the claim keys and checked for the chosen card`() {
        val data = slot<SignSatochipPsbtUseCase.Data>()
        coEvery { signPsbt(capture(data)) } returns Result.success("signed-psbt")
        val vm = transactionViewModel()

        vm.requestSignBySatochip(satochip)
        vm.signSatochipPsbt(isoDep, controllerWithPin())

        assertEquals(PIN, data.captured.pin)
        assertEquals("unsigned-psbt", data.captured.psbt)
        assertEquals(XFP, data.captured.expectedXfp)
        assertEquals(listOf(XFP), data.captured.wallet.signers.map { it.masterFingerprint })
        assertEquals(1, data.captured.wallet.totalRequireSigns)
        coVerify { decodeTx(match { it.psbt == "signed-psbt" }) }
        assertEquals(mapOf(XFP to true), vm.state.value.transaction.signers)
    }

    @Test
    fun `a PSBT the card returned without its signature shows an error`() {
        coEvery { signPsbt(any()) } returns Result.success("unchanged-psbt")
        coEvery { decodeTx(any()) } returns Result.success(Transaction(psbt = "unchanged-psbt"))
        val vm = transactionViewModel(decodeSigned = false)
        val events = mutableListOf<ClaimTransactionEvent>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }

        vm.requestSignBySatochip(satochip)
        vm.signSatochipPsbt(isoDep, controllerWithPin())

        assertEquals(
            listOf(ClaimTransactionEvent.ShowError(UiText.resource(MainR.string.nc_main_invalid_signature_try_again))),
            events,
        )
    }

    @Test
    fun `without the claim keys the card is not signed with`() {
        val vm = transactionViewModel(loadSigners = false)
        val events = mutableListOf<ClaimTransactionEvent>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }
        val controller = controllerWithPin()

        vm.requestSignBySatochip(satochip)
        vm.signSatochipPsbt(isoDep, controller)

        coVerify(exactly = 0) { signPsbt(any()) }
        assertNull(controller.pin)
        assertEquals(
            listOf(ClaimTransactionEvent.ShowError(UiText.resource(MainR.string.nc_main_invalid_signature_try_again))),
            events,
        )
    }

    @Test
    fun `a wrong PIN signs nothing and keeps the dialog`() {
        coEvery { signPsbt(any()) } returns Result.failure(SatochipException.IncorrectPin(2))
        val vm = transactionViewModel()
        val controller = controllerWithPin()

        vm.requestSignBySatochip(satochip)
        vm.signSatochipPsbt(isoDep, controller)

        coVerify(exactly = 0) { decodeTx(any()) }
        assertTrue(controller.state.value.pinDialog !is SatochipNfcController.PinDialog.Hidden)
    }

    private val decodeTx = mockk<DecodeTxUseCase>()

    private fun controllerWithPin() = SatochipNfcController().apply {
        start(REQUEST_CODE)
        confirmPin(PIN)
    }

    private fun messageViewModel() = VerifyInheritanceMessageViewModel(
        signMessageByTapSignerUseCase = mockk(relaxed = true),
        signMessageBySoftwareKeyUseCase = mockk(relaxed = true),
        signSatochipMessageUseCase = signMessage,
        getMasterSignerUseCase = mockk(relaxed = true),
        sendSignerPassphraseUseCase = mockk(relaxed = true),
        getInheritanceClaimStateUseCase = mockk(relaxed = true),
        payloadCodec = mockk(relaxed = true),
        createShareFileUseCase = mockk(relaxed = true),
        saveLocalFileUseCase = mockk(relaxed = true),
        sendDataToMk4UseCase = mockk(relaxed = true),
        extractMessageSignatureUseCase = mockk(relaxed = true),
        extractColdcardSignatureFromRecordsUseCase = mockk(relaxed = true),
        getRemoteOrMasterSignerUseCase = mockk(relaxed = true),
        getBitBoxSignMessagePathUseCase = mockk(relaxed = true),
        getTrezorSignMessageDeeplinkUseCase = mockk(relaxed = true),
        parseTrezorSignMessageResponseUseCase = mockk(relaxed = true),
        trezorCallbackHolder = TrezorCallbackHolder(),
        applicationContext = mockk(relaxed = true),
        ioDispatcher = Dispatchers.Unconfined,
        signer = satochip,
        challenge = SigningChallengeMessage(id = "challenge-id", message = CHALLENGE),
    )

    private fun transactionViewModel(
        decodeSigned: Boolean = true,
        loadSigners: Boolean = true,
    ): ClaimTransactionViewModel {
        val account = SingleSigner(
            name = "Satochip", masterFingerprint = XFP, masterSignerId = XFP,
            derivationPath = PATH, xpub = "tpub", type = SignerType.SATOCHIP_NFC,
        )
        val getSigner = mockk<GetRemoteOrMasterSignerUseCase>()
        coEvery { getSigner(any()) } returns
            if (loadSigners) Result.success(account) else Result.failure(IllegalStateException("offline"))
        val mapper = mockk<SingleSignerMapper>()
        coEvery { mapper(account) } returns satochip
        val valueFromAmount = mockk<ValueFromAmountUseCase>()
        coEvery { valueFromAmount(any()) } returns Result.success("0")
        if (decodeSigned) {
            coEvery { decodeTx(any()) } returns Result.success(Transaction(psbt = "signed-psbt", signers = mapOf(XFP to true)))
        }
        return ClaimTransactionViewModel(
            getRemoteOrMasterSignerUseCase = getSigner,
            singleSignerMapper = mapper,
            signSoftwarePsbtUseCase = mockk(relaxed = true),
            signTapSignerPsbtUseCase = mockk(relaxed = true),
            signSatochipPsbtUseCase = signPsbt,
            getMasterSignerUseCase = mockk(relaxed = true),
            sendSignerPassphraseUseCase = mockk(relaxed = true),
            inheritanceClaimingClaimUseCase = mockk {
                // A relaxed Result holds a plain Object: reading it throws, and the uncaught
                // exception fails whichever test runs next.
                coEvery { this@mockk(any()) } returns Result.failure(IllegalStateException())
            },
            createShareFileUseCase = mockk(relaxed = true),
            saveLocalFileUseCase = mockk(relaxed = true),
            exportRawPsbtToMk4UseCase = mockk(relaxed = true),
            getPsbtFromMk4UseCase = mockk(relaxed = true),
            decodeTxUseCase = decodeTx,
            valueFromAmountUseCase = valueFromAmount,
            getBlockchainExplorerUrlUseCase = mockk(relaxed = true),
            parseWalletDescriptorUseCase = mockk(relaxed = true),
            getTrezorSignTransactionDeeplinkUseCase = mockk(relaxed = true),
            parseTrezorSignTransactionResponseUseCase = mockk(relaxed = true),
            trezorCallbackHolder = TrezorCallbackHolder(),
            applicationContext = mockk(relaxed = true),
            ioDispatcher = Dispatchers.Unconfined,
            savedStateHandle = SavedStateHandle(),
            args = ClaimTransactionArgs(
                transaction = Transaction(psbt = "unsigned-psbt", subAmount = Amount(), feeRate = Amount(), fee = Amount()),
                masterSignerIds = listOf(XFP),
                derivationPaths = listOf(PATH),
                magic = "magic",
            ),
        )
    }

    private companion object {
        const val XFP = "73c5da0a"
        const val PATH = "m/48h/1h/2h/2h"
        const val PIN = "123456"
        const val CHALLENGE = "claim challenge"
        const val REQUEST_CODE = 20
    }
}
