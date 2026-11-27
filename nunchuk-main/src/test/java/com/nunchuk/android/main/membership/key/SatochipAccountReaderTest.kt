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
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Account 1 of an on-chain timelock slot, read off the Satochip that gave account 0. */
class SatochipAccountReaderTest {
    private val getMasterSigner = mockk<GetMasterSignerUseCase>()
    private val getSignerByIndex = mockk<GetSignerFromMasterSignerByIndexUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val reader = SatochipAccountReader(
        SatochipKeyResolver(
            getMasterSignerUseCase = getMasterSigner,
            getUnusedSignerFromMasterSignerV2UseCase = mockk(),
            getSignerFromMasterSignerByIndexUseCase = getSignerByIndex,
            getCurrentSignerIndexUseCase = mockk(),
            getSatochipSignerUseCase = getSatochipSigner,
        )
    )

    private val notCached = NCNativeException("-1009:has run out of XPUBs. Please top up.")
    private val account1 = SingleSigner(
        name = "Satochip",
        masterFingerprint = SLOT_XFP,
        masterSignerId = SLOT_XFP,
        derivationPath = "m/48h/1h/1h/2h",
        xpub = "tpubAccount1",
        type = SignerType.SATOCHIP_NFC,
    )
    private val read = mutableListOf<SingleSigner>()

    @Before
    fun setUp() {
        coEvery { getMasterSigner(SLOT_XFP) } returns
            Result.success(MasterSigner(id = SLOT_XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC))
    }

    @Test
    fun `a cached account 1 is handed over with no card scan`() = runTest {
        val params = slot<GetSignerFromMasterSignerByIndexUseCase.Param>()
        coEvery { getSignerByIndex(capture(params)) } returns Result.success(account1)

        val outcome = reader.read(SLOT_XFP, account = 1) { read += it }

        assertEquals(SatochipKeyResolver.Outcome.Resolved(account1), outcome)
        assertEquals(listOf(account1), read)
        assertEquals(
            GetSignerFromMasterSignerByIndexUseCase.Param(SLOT_XFP, WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1),
            params.captured,
        )
        assertFalse(reader.isWaitingForScan)
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `an uncached account 1 is read off the slot's card at index 1`() = runTest {
        coEvery { getSignerByIndex(any()) } returns Result.failure(notCached)
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(account1)

        assertEquals(SatochipKeyResolver.Outcome.NeedsCardScan, reader.read(SLOT_XFP, account = 1) { read += it })
        assertTrue(reader.isWaitingForScan)
        assertTrue(read.isEmpty())

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        val outcome = reader.readAfterScan(isoDep, controller)

        assertEquals(SatochipKeyResolver.Outcome.Resolved(account1), outcome)
        assertEquals(listOf(account1), read)
        // The card must be the one holding the slot's first key.
        assertEquals(SLOT_XFP, data.captured.masterId)
        assertEquals(1, data.captured.index)
        assertEquals(WalletType.MULTI_SIG, data.captured.walletType)
        assertFalse(reader.isWaitingForScan)
    }

    @Test
    fun `another card is refused with the wrong-card message and nothing is read`() = runTest {
        coEvery { getSignerByIndex(any()) } returns Result.failure(notCached)
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.WrongCard())
        reader.read(SLOT_XFP, account = 1) { read += it }

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        val outcome = reader.readAfterScan(isoDep, controller)

        assertTrue(outcome is SatochipKeyResolver.Outcome.Failed)
        assertEquals(CoreR.string.nc_satochip_wrong_card, (outcome as SatochipKeyResolver.Outcome.Failed).messageRes)
        assertTrue(read.isEmpty())
        assertFalse(reader.isWaitingForScan)
    }

    @Test
    fun `a wrong PIN keeps the account waiting for the rescan`() = runTest {
        coEvery { getSignerByIndex(any()) } returns Result.failure(notCached)
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.IncorrectPin(remaining = 4))
        reader.read(SLOT_XFP, account = 1) { read += it }

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)

        assertEquals(SatochipKeyResolver.Outcome.Handled, reader.readAfterScan(isoDep, controller))
        assertTrue(reader.isWaitingForScan)
    }

    @Test
    fun `cancel drops the waiting account and a later scan reads nothing`() = runTest {
        coEvery { getSignerByIndex(any()) } returns Result.failure(notCached)
        reader.read(SLOT_XFP, account = 1) { read += it }

        reader.cancel()
        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)

        assertEquals(SatochipKeyResolver.Outcome.Handled, reader.readAfterScan(isoDep, controller))
        assertTrue(read.isEmpty())
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    private companion object {
        const val SLOT_XFP = "73c5da0a"
        const val PIN = "123456"
    }
}
