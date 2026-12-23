package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.KeyOrigin
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A Satochip added to a claim: its master key becomes the plan's account (cached or by one scan). */
@OptIn(ExperimentalCoroutinesApi::class)
class ClaimInheritanceSatochipTest {
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val mapper = mockk<SingleSignerMapper>()
    private val isoDep = mockk<IsoDep>()
    private val controller = SatochipNfcController()

    private val master = SignerModel(
        id = XFP, name = "Satochip", derivationPath = "", fingerPrint = XFP,
        type = SignerType.SATOCHIP_NFC, isMasterSigner = true,
    )
    private val account = SingleSigner(
        name = "Satochip", masterFingerprint = XFP, masterSignerId = XFP,
        derivationPath = PATH_2, xpub = "tpubAccount2", type = SignerType.SATOCHIP_NFC,
    )
    private val accountModel = SignerModel(
        id = XFP, name = "Satochip", derivationPath = PATH_2, fingerPrint = XFP,
        type = SignerType.SATOCHIP_NFC, isMasterSigner = false, xpub = "tpubAccount2",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { mapper(account) } returns accountModel
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a cached Satochip account at the plan's account is added and signs the challenge next`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val vm = viewModel()

        vm.addSigner(master)

        coVerify { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 2) }
        assertEquals(setOf(accountModel), vm.claimData.value.signers)
        assertEquals(ClaimInheritanceEvent.SignMessage(accountModel), vm.uiState.value.event)
    }

    @Test
    fun `an uncached account asks for the card, and the scan adds it`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val vm = viewModel()

        vm.addSigner(master)
        assertTrue(vm.uiState.value.requestSatochipXpub)
        assertTrue(vm.claimData.value.signers.isEmpty())
        vm.onSatochipXpubRequestHandled()
        assertFalse(vm.uiState.value.requestSatochipXpub)

        vm.onSatochipCardScanned(isoDep, controller)

        assertEquals(setOf(accountModel), vm.claimData.value.signers)
        assertEquals(ClaimInheritanceEvent.SignMessage(accountModel), vm.uiState.value.event)
    }

    @Test
    fun `another card is refused and nothing is added`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val vm = viewModel()

        vm.addSigner(master)
        vm.onSatochipCardScanned(isoDep, controller)

        assertTrue(vm.claimData.value.signers.isEmpty())
        assertEquals(
            ClaimInheritanceEvent.KeyNotAdded(UiText.resource(CoreR.string.nc_satochip_wrong_card)),
            vm.uiState.value.event,
        )
    }

    @Test
    fun `a wrong PIN keeps waiting for the rescan`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Handled
        val vm = viewModel()

        vm.addSigner(master)
        vm.onSatochipXpubRequestHandled()
        // A wrong PIN puts the PIN dialog back up.
        controller.start(REQUEST_CODE)
        vm.onSatochipCardScanned(isoDep, controller)

        assertTrue(vm.claimData.value.signers.isEmpty())
        assertEquals(null, vm.uiState.value.event)
        assertFalse(vm.uiState.value.isLoading)
        verify(exactly = 0) { resolver.cancel() }
    }

    @Test
    fun `a lost card ends the action and returns to adding keys`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Handled
        val vm = viewModel()

        vm.addSigner(master)
        vm.onSatochipCardScanned(isoDep, controller)

        verify { resolver.cancel() }
        assertEquals(ClaimInheritanceEvent.AddMoreSigners, vm.uiState.value.event)
    }

    @Test
    fun `cancelling the PIN or the scan while the card is awaited returns to adding keys`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val vm = viewModel()

        vm.addSigner(master)
        vm.onSatochipXpubRequestHandled()
        vm.onSatochipActionEnded()

        verify { resolver.cancel() }
        assertEquals(ClaimInheritanceEvent.AddMoreSigners, vm.uiState.value.event)
    }

    @Test
    fun `the Satochip dialogs closing does nothing when no account is awaited`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val vm = viewModel()

        vm.onSatochipActionEnded()
        vm.addSigner(master)
        vm.onSatochipActionEnded()

        verify(exactly = 0) { resolver.cancel() }
        assertEquals(ClaimInheritanceEvent.SignMessage(accountModel), vm.uiState.value.event)
    }

    @Test
    fun `an on-chain claim adds the Satochip at the account download-wallet asked for`() {
        val account1 = account.copy(derivationPath = PATH_1)
        val account1Model = accountModel.copy(derivationPath = PATH_1)
        coEvery { mapper(account1) } returns account1Model
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account1)
        val vm = viewModel(
            ClaimData(
                magic = "magic",
                walletType = WalletType.MINISCRIPT,
                keyOrigins = listOf(KeyOrigin(XFP, PATH_0), KeyOrigin(XFP, PATH_1)),
                pendingKeyOrigins = listOf(KeyOrigin(XFP, PATH_1)),
            )
        )

        vm.addSigner(master)

        coVerify { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) }
        assertTrue(vm.claimData.value.signers.contains(account1Model))
    }

    @Test
    fun `cancelling the prompt returns to adding keys`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val vm = viewModel()

        vm.addSigner(master)
        vm.cancelSatochipXpub()

        verify { resolver.cancel() }
        assertEquals(ClaimInheritanceEvent.AddMoreSigners, vm.uiState.value.event)
    }

    @Test
    fun `CLM-16 for a Satochip reads the requested account off the same card`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val vm = viewModel()

        vm.addSatochipAccount(XFP, 1)

        coVerify { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1) }
        assertTrue(vm.uiState.value.requestSatochipXpub)
    }

    @Test
    fun `a Satochip account (not a master key) and other key types skip the resolver`() {
        val vm = viewModel()

        vm.addSigner(accountModel)

        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), any()) }
        assertEquals(setOf(accountModel), vm.claimData.value.signers)
    }

    private fun viewModel(
        claimData: ClaimData = ClaimData(
            magic = "magic",
            walletType = WalletType.MULTI_SIG,
            // An off-chain plan whose Satochip key sits at account 2.
            keyOrigins = listOf(KeyOrigin(XFP, PATH_2)),
        ),
    ) = ClaimInheritanceViewModel(
        createSoftwareSignerUseCase = mockk(relaxed = true),
        getDefaultSignerFromMasterSignerUseCase = mockk(relaxed = true),
        downloadWalletForClaimUseCase = mockk {
            // A relaxed Result holds a plain Object: reading it throws, and the uncaught
            // exception fails whichever test runs next.
            coEvery { this@mockk(any()) } returns Result.failure(IllegalStateException())
        },
        getInheritanceClaimStateUseCase = mockk(relaxed = true),
        getMasterFingerprintUseCase = mockk(relaxed = true),
        deleteMasterSignerUseCase = mockk(relaxed = true),
        singleSignerMapper = mapper,
        getClaimingWalletUseCase = mockk(relaxed = true),
        parseWalletDescriptorUseCase = mockk(relaxed = true),
        getAddedKeysForInheritanceUseCase = mockk(relaxed = true),
        deletePendingRequestsByMagicUseCase = mockk(relaxed = true),
        getClaimSigningChallengeUseCase = mockk(relaxed = true),
        getSignerFromMasterSignerUseCase = mockk(relaxed = true),
        satochipKeyResolver = resolver,
        savedStateHandle = SavedStateHandle(mapOf("claim_data" to claimData)),
    )

    private companion object {
        const val XFP = "73c5da0a"
        const val PATH_0 = "m/48h/1h/0h/2h"
        const val PATH_1 = "m/48h/1h/1h/2h"
        const val PATH_2 = "m/48h/1h/2h/2h"
        const val REQUEST_CODE = 1
    }
}
