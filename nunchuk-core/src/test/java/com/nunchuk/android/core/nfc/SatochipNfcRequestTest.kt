package com.nunchuk.android.core.nfc

import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_MK4_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_PORTAL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_CHANGE_PIN
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_FACTORY_RESET
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_HEALTH_CHECK
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_LABEL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_RESET_SEED
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_SIGN_MESSAGE
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_SIGN_TX
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_INIT
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_STATUS
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import android.nfc.NfcAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipNfcRequestTest {

    private val satochipRequests = listOf(
        REQUEST_SATOCHIP_ADD_KEY,
        REQUEST_SATOCHIP_SIGN_TX,
        REQUEST_SATOCHIP_SIGN_MESSAGE,
        REQUEST_SATOCHIP_HEALTH_CHECK,
        REQUEST_SATOCHIP_TOP_UP,
        REQUEST_SATOCHIP_CHANGE_PIN,
        REQUEST_SATOCHIP_LABEL,
        REQUEST_SATOCHIP_RESET_SEED,
        REQUEST_SATOCHIP_FACTORY_RESET,
        REQUEST_SATOCHIP_STATUS,
        REQUEST_SATOCHIP_INIT,
    )

    @Test
    fun `Satochip request codes are unique and do not reuse existing ones`() {
        assertEquals(satochipRequests.size, satochipRequests.toSet().size)
        assertTrue(satochipRequests.all { it > REQUEST_PORTAL })
    }

    @Test
    fun `Satochip requests use reader mode and never ask for a CVC`() {
        satochipRequests.forEach {
            assertTrue(isSatochipRequest(it))
            assertTrue(usesReaderMode(it))
            assertFalse(shouldShowInputCvcFirst(it))
            assertFalse(isMk4Request(it))
        }
    }

    @Test
    fun `other requests are unchanged`() {
        assertFalse(isSatochipRequest(REQUEST_NFC_ADD_KEY))
        assertTrue(usesReaderMode(REQUEST_NFC_ADD_KEY))
        assertTrue(shouldShowInputCvcFirst(REQUEST_NFC_ADD_KEY))
        assertFalse(usesReaderMode(REQUEST_MK4_ADD_KEY))
        assertFalse(usesReaderMode(REQUEST_PORTAL))
    }

    @Test
    fun `only Satochip scans mute the platform tag sound`() {
        val mute = NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        satochipRequests.forEach { assertEquals(mute, NfcDiscoveryDelegate.readerFlags(it) and mute) }
        assertEquals(0, NfcDiscoveryDelegate.readerFlags(REQUEST_NFC_ADD_KEY) and mute)
        assertEquals(
            NfcDiscoveryDelegate.readerFlags(REQUEST_NFC_ADD_KEY),
            NfcDiscoveryDelegate.readerFlags(REQUEST_SATOCHIP_SIGN_TX) and mute.inv(),
        )
    }
}
