package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.domain.membership.DownloadWalletForClaimUseCase
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.KeyOrigin
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.inheritance.ClaimDownloadWalletResult
import com.nunchuk.android.model.inheritance.ClaimValidKey
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.membership.GetAddedKeysForInheritanceUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** CLM-KCe/KCf: download-wallet says the accepted keys claim with another number of keys. */
@OptIn(ExperimentalCoroutinesApi::class)
class ClaimSwitchKeyCountTest {
    private val downloadWallet = mockk<DownloadWalletForClaimUseCase>()
    private val getAddedKeys = mockk<GetAddedKeysForInheritanceUseCase>()
    private val mapper = mockk<SingleSignerMapper>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)

    @Before
    fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `switching from 1 to 2 keys keeps the key and asks for one more, without another download`() {
        downloadReturns(valid = listOf(A), counts = listOf(2))
        val vm = viewModel(claim(chosen = 1))

        vm.addSigner(signer(A))
        assertEquals(2, vm.uiState.value.switchKeyCountPrompt?.keyCount)
        assertEquals(ClaimInheritanceEvent.ReturnToKeyCollection, vm.uiState.value.event)
        assertEquals(false, vm.uiState.value.isLoading)

        vm.switchKeyCount()
        assertNull(vm.uiState.value.switchKeyCountPrompt)
        assertEquals(setOf(signer(A)), vm.claimData.value.signers)
        assertEquals(2, vm.claimData.value.requiredKeyCount)
        assertEquals(ClaimInheritanceEvent.AddMoreSigners, vm.uiState.value.event)
        coVerify(exactly = 1) { downloadWallet(any()) }
    }

    @Test
    fun `switching to 1 key goes on with the account the plan asked for`() {
        downloadReturns(valid = listOf(A, B), counts = listOf(1), origins = listOf(KeyOrigin(B, path(2))))
        val vm = viewModel(claim(chosen = 2, signer(A)))

        vm.addSigner(signer(B))
        vm.switchKeyCount()

        assertEquals(1, vm.claimData.value.requiredKeyCount)
        assertEquals(AddAccountPrompt(account = 2, device = signer(B)), vm.uiState.value.addAccountPrompt)
    }

    @Test
    fun `cancel drops only the latest key and keeps the chosen count`() {
        downloadReturns(valid = listOf(A, B), counts = listOf(1))
        val vm = viewModel(claim(chosen = 2, signer(A)))

        vm.addSigner(signer(B))
        vm.onSwitchKeyCountDismissed()

        assertNull(vm.uiState.value.switchKeyCountPrompt)
        assertEquals(setOf(signer(A)), vm.claimData.value.signers)
        assertEquals(2, vm.claimData.value.requiredKeyCount)
    }

    @Test
    fun `no question when the chosen count fits, the counts are absent or a key was rejected`() {
        listOf(
            Triple(listOf(A, B), listOf(2, 3), false),
            Triple(listOf(A, B), emptyList(), false),
            Triple(listOf(A), listOf(1), true),
        ).forEach { (valid, counts, rejected) ->
            downloadReturns(valid = valid, counts = counts)
            val vm = viewModel(claim(chosen = 2, signer(A)))

            vm.addSigner(signer(B))

            assertNull(vm.uiState.value.switchKeyCountPrompt)
            assertEquals(ClaimInheritanceEvent.AddAnotherKey(rejectedKey = rejected), vm.uiState.value.event)
        }
    }

    @Test
    fun `the question and its keys survive process death`() {
        downloadReturns(valid = listOf(A), counts = listOf(2))
        val state = SavedStateHandle(mapOf("claim_data" to claim(chosen = 1)))
        viewModel(state).addSigner(signer(A))

        val restored = viewModel(state)
        assertEquals(2, restored.uiState.value.switchKeyCountPrompt?.keyCount)
        restored.switchKeyCount()
        assertEquals(setOf(signer(A)), restored.claimData.value.signers)

        assertNull(viewModel(state).uiState.value.switchKeyCountPrompt)
    }

    @Test
    fun `a desktop key that arrives during the question is added after the answer`() {
        val desktopKey = mockk<SingleSigner>()
        coEvery { mapper(desktopKey) } returns signer(B)
        coEvery { getAddedKeys(any()) } returns Result.success(mapOf("request" to desktopKey))
        downloadReturns(valid = listOf(A), counts = listOf(3))
        val vm = viewModel(claim(chosen = 1))
        vm.addSigner(signer(A))

        vm.checkRequestedAddDesktopKey()
        assertEquals(emptySet<SignerModel>(), vm.claimData.value.signers)

        vm.switchKeyCount()
        assertEquals(setOf(signer(A), signer(B)), vm.claimData.value.signers)

        // Handled once.
        vm.checkRequestedAddDesktopKey()
        assertEquals(setOf(signer(A), signer(B)), vm.claimData.value.signers)
    }

    @Test
    fun `a desktop key the heir cancelled is not read again after process death`() {
        val desktopKey = mockk<SingleSigner>()
        coEvery { mapper(desktopKey) } returns signer(A)
        coEvery { getAddedKeys(any()) } returns Result.success(mapOf("request" to desktopKey))
        downloadReturns(valid = listOf(A), counts = listOf(2))
        val state = SavedStateHandle(mapOf("claim_data" to claim(chosen = 1)))
        viewModel(state).checkRequestedAddDesktopKey()

        val restored = viewModel(state)
        restored.checkRequestedAddDesktopKey()
        restored.onSwitchKeyCountDismissed()

        assertNull(restored.uiState.value.switchKeyCountPrompt)
        assertEquals(emptySet<SignerModel>(), restored.claimData.value.signers)
        coVerify(exactly = 1) { downloadWallet(any()) }
    }

    @Test
    fun `a key that comes in during the question waits for the answer, its own duplicate is dropped`() {
        coEvery { getAddedKeys(any()) } returns Result.success(emptyMap())
        downloadReturns(valid = listOf(A), counts = listOf(3))
        val vm = viewModel(claim(chosen = 1))
        vm.addSigner(signer(A))

        vm.addSigner(signer(A))
        vm.addSigner(signer(B))
        assertEquals(emptySet<SignerModel>(), vm.claimData.value.signers)

        vm.switchKeyCount()
        assertEquals(setOf(signer(A), signer(B)), vm.claimData.value.signers)
        assertEquals(ClaimInheritanceEvent.AddMoreSigners, vm.uiState.value.event)
        coVerify(exactly = 1) { downloadWallet(any()) }
    }

    @Test
    fun `a Satochip account resolved during the question waits for the answer`() {
        val master = signer(B).copy(type = SignerType.SATOCHIP_NFC, isMasterSigner = true, derivationPath = "")
        val accountModel = signer(B).copy(type = SignerType.SATOCHIP_NFC)
        val account = mockk<SingleSigner>()
        val resolved = CompletableDeferred<SatochipKeyResolver.Outcome>()
        coEvery { mapper(account) } returns accountModel
        coEvery { resolver.resolve(any(), any(), any(), any()) } coAnswers { resolved.await() }
        coEvery { getAddedKeys(any()) } returns Result.success(emptyMap())
        downloadReturns(valid = listOf(A), counts = listOf(3))
        val vm = viewModel(claim(chosen = 1))

        vm.addSigner(master)
        vm.addSigner(signer(A))
        resolved.complete(SatochipKeyResolver.Outcome.Resolved(account))
        assertEquals(emptySet<SignerModel>(), vm.claimData.value.signers)

        vm.switchKeyCount()
        assertEquals(setOf(signer(A), accountModel), vm.claimData.value.signers)
    }

    private fun downloadReturns(valid: List<String>, counts: List<Int>, origins: List<KeyOrigin> = emptyList()) {
        coEvery { downloadWallet(any()) } returns Result.success(
            ClaimDownloadWalletResult.MoreKeysNeeded(
                validKeys = valid.map { ClaimValidKey(xfp = it, derivationPath = path(0), xpub = "") },
                keyOrigins = origins,
                compatibleKeyCounts = counts,
            )
        )
    }

    private fun path(account: Int) = "m/48'/0'/$account'/2'"

    private fun signer(xfp: String) = SignerModel(
        id = xfp, name = xfp, derivationPath = path(0), fingerPrint = xfp,
        type = SignerType.AIRGAP, isMasterSigner = false,
    )

    private fun claim(chosen: Int, vararg signers: SignerModel) = ClaimData(
        magic = "magic",
        walletType = WalletType.MINISCRIPT,
        signers = linkedSetOf(*signers),
        requiredKeyCounts = listOf(1, 2, 3),
        requiredKeyCount = chosen,
    )

    private fun viewModel(claimData: ClaimData) = viewModel(SavedStateHandle(mapOf("claim_data" to claimData)))

    private fun viewModel(state: SavedStateHandle) = ClaimInheritanceViewModel(
        createSoftwareSignerUseCase = mockk(relaxed = true),
        getDefaultSignerFromMasterSignerUseCase = mockk(relaxed = true),
        downloadWalletForClaimUseCase = downloadWallet,
        getInheritanceClaimStateUseCase = mockk(relaxed = true),
        getMasterFingerprintUseCase = mockk(relaxed = true),
        deleteMasterSignerUseCase = mockk(relaxed = true),
        singleSignerMapper = mapper,
        getClaimingWalletUseCase = mockk(relaxed = true),
        parseWalletDescriptorUseCase = mockk(relaxed = true),
        getAddedKeysForInheritanceUseCase = getAddedKeys,
        deletePendingRequestsByMagicUseCase = mockk(relaxed = true),
        getClaimSigningChallengeUseCase = mockk(relaxed = true),
        getSignerFromMasterSignerUseCase = mockk(relaxed = true),
        satochipKeyResolver = resolver,
        savedStateHandle = state,
    )

    private companion object {
        const val A = "aaaaaaaa"
        const val B = "bbbbbbbb"
    }
}
