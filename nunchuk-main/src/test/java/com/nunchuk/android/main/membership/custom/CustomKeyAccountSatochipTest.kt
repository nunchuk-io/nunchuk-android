package com.nunchuk.android.main.membership.custom

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.key.SatochipKeyResolver
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Custom key account for a Satochip: in an on-chain timelock slot the index goes back to the key
 * list; elsewhere the account is resolved from the key (cached) or read off the card.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomKeyAccountSatochipTest {
    private val getCurrentSignerIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val getCurrentIndexFromMasterSigner = mockk<GetCurrentIndexFromMasterSignerUseCase>()
    private val getSignerFromMasterSigner = mockk<GetSignerFromMasterSignerUseCase>()
    private val getChainSetting = mockk<GetChainSettingFlowUseCase>()
    private val resolver = mockk<SatochipKeyResolver>(relaxed = true)
    private val account = SingleSigner(
        name = "Satochip",
        masterFingerprint = XFP,
        masterSignerId = XFP,
        derivationPath = "m/48h/1h/5h/2h",
        xpub = "tpubAccount5",
        type = SignerType.SATOCHIP_NFC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { getCurrentSignerIndex(any()) } returns Result.success(1)
        coEvery { getCurrentIndexFromMasterSigner(any()) } returns Result.success(1)
        coEvery { getSignerFromMasterSigner(any()) } returns Result.failure(IllegalStateException("not cached"))
        every { getChainSetting(Unit) } returns flowOf(Result.success(Chain.TESTNET))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an on-chain Satochip returns the picked index without a lookup`() {
        val events = events(viewModel(SignerType.SATOCHIP_NFC, OnChainAddSignerParam(keyIndex = 1)))

        events.second.checkSignerIndex(5)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.OpenScanTapSigner(5)), events.first)
        coVerify(exactly = 0) { getSignerFromMasterSigner(any()) }
        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), any()) }
    }

    @Test
    fun `a cached Satochip account resolves at the picked index with no scan`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null, isMultisig = true))

        events.second.checkSignerIndex(5)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.CheckSigner(account)), events.first)
        assertEquals(5, events.second.getNewIndex())
        coVerify { resolver.resolve(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 5) }
        coVerify(exactly = 0) { getSignerFromMasterSigner(any()) }
    }

    @Test
    fun `a single-sig wallet resolves the single-sig account`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null, isMultisig = false))

        events.second.checkSignerIndex(2)

        coVerify { resolver.resolve(XFP, WalletType.SINGLE_SIG, AddressType.NATIVE_SEGWIT, 2) }
    }

    @Test
    fun `an uncached Satochip account asks for the card, then the scan returns it`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val isoDep = mockk<IsoDep>()
        val controller = SatochipNfcController()
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Resolved(account)
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null))

        events.second.checkSignerIndex(5)
        events.second.onSatochipCardScanned(isoDep, controller)

        assertEquals(
            listOf(
                CustomKeyAccountFragmentEvent.RequestSatochipXpub,
                CustomKeyAccountFragmentEvent.CheckSigner(account),
            ),
            events.first,
        )
    }

    @Test
    fun `another card is refused with the wrong-card message`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val isoDep = mockk<IsoDep>()
        val controller = SatochipNfcController()
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns
            SatochipKeyResolver.Outcome.Failed("wrong card", CoreR.string.nc_satochip_wrong_card)
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null))

        events.second.checkSignerIndex(5)
        events.second.onSatochipCardScanned(isoDep, controller)

        assertEquals(
            CustomKeyAccountFragmentEvent.ShowError("wrong card", CoreR.string.nc_satochip_wrong_card),
            events.first.last(),
        )
    }

    @Test
    fun `a wrong PIN shows nothing more, and cancel drops the request`() {
        coEvery { resolver.resolve(any(), any(), any(), any()) } returns SatochipKeyResolver.Outcome.NeedsCardScan
        val isoDep = mockk<IsoDep>()
        val controller = SatochipNfcController()
        coEvery { resolver.resolveAfterScan(isoDep, controller) } returns SatochipKeyResolver.Outcome.Handled
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null))

        events.second.checkSignerIndex(5)
        events.second.onSatochipCardScanned(isoDep, controller)
        events.second.cancelSatochipXpub()

        assertEquals(listOf(CustomKeyAccountFragmentEvent.RequestSatochipXpub), events.first)
        verify { resolver.cancel() }
    }

    @Test
    fun `a TAPSIGNER still returns the picked index`() {
        val events = events(viewModel(SignerType.NFC, OnChainAddSignerParam(keyIndex = 1)))

        events.second.checkSignerIndex(3)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.OpenScanTapSigner(3)), events.first)
    }

    @Test
    fun `other master keys keep the account lookup and never use the Satochip resolver`() {
        for (type in listOf(SignerType.SOFTWARE, SignerType.PORTAL_NFC, SignerType.AIRGAP)) {
            val events = events(viewModel(type, onChainParam = null))

            events.second.checkSignerIndex(4)

            assertEquals("$type", listOf(CustomKeyAccountFragmentEvent.CheckSigner(null)), events.first)
        }
        coVerify(exactly = 3) { getSignerFromMasterSigner(any()) }
        coVerify(exactly = 0) { resolver.resolve(any(), any(), any(), any()) }
    }

    private fun events(vm: CustomKeyAccountFragmentViewModel): Pair<List<CustomKeyAccountFragmentEvent>, CustomKeyAccountFragmentViewModel> {
        val events = mutableListOf<CustomKeyAccountFragmentEvent>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }
        return events to vm
    }

    private fun viewModel(
        type: SignerType,
        onChainParam: OnChainAddSignerParam?,
        isMultisig: Boolean = true,
    ) = CustomKeyAccountFragmentViewModel(
        getCurrentIndexFromMasterSignerUseCase = getCurrentIndexFromMasterSigner,
        getCurrentSignerIndexUseCase = getCurrentSignerIndex,
        getSignerFromMasterSignerUseCase = getSignerFromMasterSigner,
        getChainSettingFlowUseCase = getChainSetting,
        satochipKeyResolver = resolver,
        savedStateHandle = SavedStateHandle(
            mapOf(
                "signer" to SignerModel(
                    id = XFP, name = "Satochip", derivationPath = "", fingerPrint = XFP, type = type,
                    isMasterSigner = true,
                ),
                "onChainAddSignerParam" to onChainParam,
                "is_multisig_wallet" to isMultisig,
            )
        ),
    )

    private companion object {
        const val XFP = "73c5da0a"
    }
}
