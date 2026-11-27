package com.nunchuk.android.signer.components.details.exportxpub.exporter

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipXpubExporterTest {
    private val getCached = mockk<GetSignerFromMasterSignerUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val exporter = SatochipXpubExporter(getCached, getSatochipSigner)
    private val request = XpubRequest(masterSignerId = XFP, masterFingerprint = XFP, derivationPath = "", path = PATH)
    private val signer = SingleSigner(
        masterFingerprint = XFP,
        derivationPath = PATH,
        xpub = "tpubXYZ",
        type = SignerType.SATOCHIP_NFC,
    )

    @Test
    fun `only Satochip master keys use it`() {
        assertTrue(exporter.supports(XpubKey(SignerType.SATOCHIP_NFC, emptyList(), isMasterSigner = true)))
        assertFalse(exporter.supports(XpubKey(SignerType.SATOCHIP_NFC, emptyList(), isMasterSigner = false)))
        assertFalse(exporter.supports(XpubKey(SignerType.NFC, emptyList(), isMasterSigner = true)))
        assertTrue(exporter.selectsAccount)
    }

    @Test
    fun `a cached path exports without a scan`() = runTest {
        coEvery { getCached(any()) } returns Result.success(signer)

        assertEquals(XpubStep.Done(signer.descriptor), exporter.export(request))
        coVerify(exactly = 0) { getSatochipSigner(any()) }
    }

    @Test
    fun `an uncached path asks for a Satochip scan`() = runTest {
        coEvery { getCached(any()) } returns Result.failure(NCNativeException("-1009:run out of XPUBs"))

        assertEquals(XpubStep.NeedInput(XpubAction.SatochipTap), exporter.export(request))
    }

    @Test
    fun `other errors fail the export`() = runTest {
        val error = NCNativeException("-1024:Invalid path")
        coEvery { getCached(any()) } returns Result.failure(error)

        assertSame(error, (exporter.export(request) as XpubStep.Failed).error)
    }

    @Test
    fun `the scan reads the path with the PIN`() = runTest {
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(signer)
        val progress = mutableListOf<Int>()

        val step = exporter.resume(request, XpubInput.Satochip(mockk<IsoDep>(), PIN, progress::add))

        assertEquals(XpubStep.Done(signer.descriptor), step)
        assertEquals(PATH, data.captured.path)
        assertEquals(XFP, data.captured.masterId)
        assertEquals(PIN, data.captured.pin)
        data.captured.onProgress(50)
        assertEquals(listOf(50), progress)
    }

    @Test
    fun `another card fails the scan`() = runTest {
        val error = SatochipException.WrongCard()
        coEvery { getSatochipSigner(any()) } returns Result.failure(error)

        assertSame(error, (exporter.resume(request, XpubInput.Satochip(mockk(), PIN) {}) as XpubStep.Failed).error)
    }

    private companion object {
        const val XFP = "73c5da0a"
        const val PATH = "m/48h/1h/3h/2h"
        const val PIN = "123456"
    }
}
