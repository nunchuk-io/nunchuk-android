package com.nunchuk.android.core.satochip.virtual

import android.app.Activity
import android.app.AlertDialog
import android.nfc.Tag
import android.widget.Toast
import com.nunchuk.android.core.R
import com.nunchuk.android.core.satochip.ui.SatochipScanShortcut
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * "Use virtual card" on the Satochip scan prompt: picks the card state (this card, a new blank
 * card, a seeded test card, or a reset), then completes the scan with the [VirtualSatochipTag].
 */
internal class VirtualSatochipShortcut @Inject constructor(
    private val card: VirtualSatochipCard,
) : SatochipScanShortcut {

    /** A card reset is running: no other chooser action until it ends. */
    private val busy = AtomicBoolean(false)

    override fun label(activity: Activity): String = activity.getString(R.string.nc_virtual_satochip_use)

    override fun onClick(activity: Activity, complete: (Tag) -> Unit) {
        if (busy.get()) return
        val options = arrayOf(
            activity.getString(R.string.nc_virtual_satochip_use_current, describe(activity)),
            activity.getString(R.string.nc_virtual_satochip_use_blank),
            activity.getString(R.string.nc_virtual_satochip_use_seeded),
            activity.getString(R.string.nc_virtual_satochip_reset),
        )
        AlertDialog.Builder(activity)
            .setTitle(R.string.nc_virtual_satochip_title)
            .setItems(options) { _, which ->
                // A reset started from an earlier chooser may still be running.
                if (busy.get()) return@setItems
                when (which) {
                    0 -> scan(activity, complete)
                    1 -> inBackground(activity, card::resetToBlank) { scan(activity, complete) }
                    2 -> inBackground(activity, card::resetToSeeded) { scan(activity, complete) }
                    else -> inBackground(activity, card::resetToBlank) {
                        Toast.makeText(activity, R.string.nc_virtual_satochip_reset_done, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    /** Card writes (PBKDF2 for the seeded card, a synchronous prefs commit) stay off the main thread. */
    private fun inBackground(activity: Activity, work: () -> Unit, then: () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        Thread {
            val result = runCatching(work)
            activity.runOnUiThread {
                busy.set(false)
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { then() }.onFailure {
                    Timber.e(it, "Virtual Satochip: cannot reset the card")
                    Toast.makeText(activity, it.message, Toast.LENGTH_LONG).show()
                }
            }
        }.apply { name = "virtual-satochip" }.start()
    }

    private fun scan(activity: Activity, complete: (Tag) -> Unit) {
        val tag = runCatching { VirtualSatochipTag.create() }.getOrElse {
            Timber.e(it, "Virtual Satochip: cannot build the virtual tag")
            Toast.makeText(activity, it.message, Toast.LENGTH_LONG).show()
            return
        }
        complete(tag)
    }

    private fun describe(activity: Activity): String {
        val state = card.state
        return when {
            state.resetScansLeft > 0 -> activity.getString(R.string.nc_virtual_satochip_state_resetting)
            !state.setupDone -> activity.getString(R.string.nc_virtual_satochip_state_blank)
            !state.seeded -> activity.getString(R.string.nc_virtual_satochip_state_unseeded, state.remaining)
            else -> activity.getString(R.string.nc_virtual_satochip_state_seeded, state.remaining)
        }
    }
}
