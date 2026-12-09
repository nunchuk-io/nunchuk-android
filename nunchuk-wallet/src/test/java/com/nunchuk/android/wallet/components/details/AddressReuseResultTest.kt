package com.nunchuk.android.wallet.components.details

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_DISMISSED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AddressReuseResultTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `created transactions show the AR-04 toast`() {
        val data = Intent().putExtra(EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT, 2)
        assertEquals("Created 2 transactions. Sign them to move your coins.", addressReuseResultMessage(context, data))
    }

    @Test
    fun `one created transaction uses the singular copy`() {
        val data = Intent().putExtra(EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT, 1)
        assertEquals("Created 1 transaction. Sign it to move your coins.", addressReuseResultMessage(context, data))
    }

    @Test
    fun `a dismissed warning shows the AR-05 toast`() {
        val data = Intent().putExtra(EXTRA_ADDRESS_REUSE_DISMISSED, true)
        assertEquals(
            "Warning dismissed. To check again, go to Wallet config > More > Check for reused addresses.",
            addressReuseResultMessage(context, data),
        )
    }

    @Test
    fun `no extras means no toast`() {
        assertNull(addressReuseResultMessage(context, Intent()))
        assertNull(addressReuseResultMessage(context, null))
    }
}
