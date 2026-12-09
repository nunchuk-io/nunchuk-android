package com.nunchuk.android.wallet.components.details

import android.content.Context
import android.content.Intent
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_DISMISSED
import com.nunchuk.android.wallet.R

/**
 * The success toast for a RESULT_OK of the address-reuse flow: warning dismissed or
 * transactions created by "Move to separate addresses". Null when there is nothing to say.
 */
fun addressReuseResultMessage(context: Context, data: Intent?): String? {
    if (data == null) return null
    val createdCount = data.getIntExtra(EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT, 0)
    return when {
        createdCount > 0 -> context.resources.getQuantityString(
            R.plurals.nc_address_reuse_transactions_created, createdCount, createdCount
        )

        data.getBooleanExtra(EXTRA_ADDRESS_REUSE_DISMISSED, false) ->
            context.getString(R.string.nc_address_reuse_warning_dismissed)

        else -> null
    }
}
