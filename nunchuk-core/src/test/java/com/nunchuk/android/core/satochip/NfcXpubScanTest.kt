package com.nunchuk.android.core.satochip

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Test

class NfcXpubScanTest {
    private val notCached = NCNativeException("-1009:[Card] has run out of XPUBs. Please top up.")

    @Test
    fun `an uncached xpub needs the scan of the key's card`() {
        assertEquals(NfcXpubScan.TAPSIGNER, nfcXpubScanFor(SignerType.NFC, notCached))
        assertEquals(NfcXpubScan.SATOCHIP, nfcXpubScanFor(SignerType.SATOCHIP_NFC, notCached))
    }

    @Test
    fun `other key types need no scan`() {
        for (type in listOf(SignerType.SOFTWARE, SignerType.HARDWARE, SignerType.AIRGAP, SignerType.COLDCARD_NFC, null)) {
            assertEquals(NfcXpubScan.NONE, nfcXpubScanFor(type, notCached))
        }
    }

    @Test
    fun `other errors need no scan`() {
        assertEquals(NfcXpubScan.NONE, nfcXpubScanFor(SignerType.SATOCHIP_NFC, NCNativeException("-1000:boom")))
        assertEquals(NfcXpubScan.NONE, nfcXpubScanFor(SignerType.NFC, NCNativeException("-1023:not supported")))
        assertEquals(NfcXpubScan.NONE, nfcXpubScanFor(SignerType.SATOCHIP_NFC, IllegalStateException("-1009")))
    }
}
