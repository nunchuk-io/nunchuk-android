package com.nunchuk.android.main.membership.key

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Satochip key of an assisted slot: cached account → no scan; otherwise one card scan. */
class SatochipKeyResolverTest {
    private val getMasterSigner = mockk<GetMasterSignerUseCase>()
    private val getUnusedSigner = mockk<GetUnusedSignerFromMasterSignerV2UseCase>()
    private val getSignerByIndex = mockk<GetSignerFromMasterSignerByIndexUseCase>()
    private val getCurrentSignerIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val resolver = SatochipKeyResolver(
        getMasterSignerUseCase = getMasterSigner,
        getUnusedSignerFromMasterSignerV2UseCase = getUnusedSigner,
        getSignerFromMasterSignerByIndexUseCase = getSignerByIndex,
        getCurrentSignerIndexUseCase = getCurrentSignerIndex,
        getSatochipSignerUseCase = getSatochipSigner,
    )

    private val satochip = MasterSigner(id = XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val notCached = NCNativeException("-1009:has run out of XPUBs. Please top up.")
    private val account = SingleSigner(
        name = "Satochip",
        masterFingerprint = XFP,
        masterSignerId = XFP,
        derivationPath = "m/48h/1h/2h/2h",
        xpub = "tpubAccount",
        type = SignerType.SATOCHIP_NFC,
    )

    @Before
    fun setUp() {
        coEvery { getMasterSigner(XFP) } returns Result.success(satochip)
        coEvery { getCurrentSignerIndex(any()) } returns Result.success(1)
    }

    @Test
    fun `a cached account resolves without a card scan`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.success(account)

        val outcome = resolver.resolve(XFP)

        assertEquals(SatochipKeyResolver.Outcome.Resolved(account), outcome)
        assertNull(resolver.pendingRequest)
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `a cached account at a given index resolves without a card scan`() = runTest {
        val params = slot<GetSignerFromMasterSignerByIndexUseCase.Param>()
        coEvery { getSignerByIndex(capture(params)) } returns Result.success(account)

        val outcome = resolver.resolve(XFP, index = 2)

        assertEquals(SatochipKeyResolver.Outcome.Resolved(account), outcome)
        assertEquals(GetSignerFromMasterSignerByIndexUseCase.Param(XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 2), params.captured)
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `an uncached account is read off the card at the next unused account`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.failure(notCached)
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(account)

        assertEquals(SatochipKeyResolver.Outcome.NeedsCardScan, resolver.resolve(XFP))
        val request = requireNotNull(resolver.pendingRequest)
        assertEquals(2, request.index)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        val outcome = resolver.resolveAfterScan(isoDep, controller)

        assertEquals(SatochipKeyResolver.Outcome.Resolved(account), outcome)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(PIN, data.captured.pin)
        assertEquals(2, data.captured.index)
        assertEquals(WalletType.MULTI_SIG, data.captured.walletType)
        assertEquals(AddressType.NATIVE_SEGWIT, data.captured.addressType)
        assertNull(data.captured.path)
        assertNull(resolver.pendingRequest)
        // The scan ended: the PIN is wiped.
        assertNull(controller.pin)
    }

    @Test
    fun `an uncached account at a given index scans that index`() = runTest {
        coEvery { getSignerByIndex(any()) } returns Result.failure(notCached)

        assertEquals(SatochipKeyResolver.Outcome.NeedsCardScan, resolver.resolve(XFP, index = 0))
        assertEquals(0, resolver.pendingRequest?.index)
        coVerify(exactly = 0) { getCurrentSignerIndex(any()) }
    }

    @Test
    fun `another card is refused with the wrong-card message`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.failure(notCached)
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.WrongCard())
        resolver.resolve(XFP)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        val outcome = resolver.resolveAfterScan(isoDep, controller)

        assertTrue(outcome is SatochipKeyResolver.Outcome.Failed)
        assertEquals(CoreR.string.nc_satochip_wrong_card, (outcome as SatochipKeyResolver.Outcome.Failed).messageRes)
        assertNull(resolver.pendingRequest)
    }

    @Test
    fun `a wrong PIN keeps the request for the rescan`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.failure(notCached)
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.IncorrectPin(remaining = 4))
        resolver.resolve(XFP)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        val outcome = resolver.resolveAfterScan(isoDep, controller)

        assertEquals(SatochipKeyResolver.Outcome.Handled, outcome)
        assertNotNull(resolver.pendingRequest)
    }

    @Test
    fun `any other error is shown with no scan`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.failure(NCNativeException("-1000:boom"))

        val outcome = resolver.resolve(XFP)

        assertEquals(SatochipKeyResolver.Outcome.Failed("-1000:boom"), outcome)
        assertNull(resolver.pendingRequest)
    }

    @Test
    fun `a key that is not a Satochip is refused`() = runTest {
        coEvery { getMasterSigner(XFP) } returns Result.success(satochip.copy(type = SignerType.NFC))

        assertTrue(resolver.resolve(XFP) is SatochipKeyResolver.Outcome.Failed)
        coVerify(exactly = 0) { getUnusedSigner(any()) }
    }

    @Test
    fun `a scan with no request waiting ends as handled`() = runTest {
        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)

        assertEquals(SatochipKeyResolver.Outcome.Handled, resolver.resolveAfterScan(isoDep, controller))
        coVerify(exactly = 0) { getSatochipSigner(any()) }
        assertNull(controller.pin)
    }

    @Test
    fun `cancel drops the waiting request`() = runTest {
        coEvery { getUnusedSigner(any()) } returns Result.failure(notCached)
        resolver.resolve(XFP)

        resolver.cancel()

        assertNull(resolver.pendingRequest)
    }

    private companion object {
        const val XFP = "73c5da0a"
        const val PIN = "123456"
    }
}
