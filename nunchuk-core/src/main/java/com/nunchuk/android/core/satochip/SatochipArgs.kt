package com.nunchuk.android.core.satochip

import android.content.Intent
import android.os.Parcelable
import com.nunchuk.android.utils.parcelable
import kotlinx.parcelize.Parcelize

/** What the Satochip screen was opened for. */
enum class SatochipFlow {
    /** Add a card as a key: intro, status scan, then the setup or seeded-card path. */
    ADD,

    /** Set the card up again after its seed was reset (resumes at the seed source). */
    SETUP_RESUME,
}

/**
 * Status of a card the caller already scanned (the Home "Tap NFC" shortcut), so the router can
 * continue without the intro and the status scan.
 */
@Parcelize
data class SatochipScannedStatus(
    val setupDone: Boolean,
    val seeded: Boolean,
) : Parcelable

/**
 * Arguments of the Satochip add-key screen.
 *
 * @property returnResult hand the key back to the caller (`GlobalResultKey.EXTRA_SIGNER`) instead of
 * opening Key Info, as the membership callers of the TAPSIGNER flow expect.
 * @property isAssisted an assisted wallet's key (passphrase copy of the setup path).
 * @property walletId / [groupId] the free wallet or free group wallet the key is added to, if any.
 */
@Parcelize
data class SatochipArgs(
    val flow: SatochipFlow = SatochipFlow.ADD,
    val returnResult: Boolean = false,
    val isAssisted: Boolean = false,
    val walletId: String = "",
    val groupId: String = "",
    val scannedStatus: SatochipScannedStatus? = null,
) : Parcelable {
    fun putTo(intent: Intent): Intent = intent.putExtra(EXTRA_ARGS, this)

    companion object {
        const val EXTRA_ARGS = "EXTRA_SATOCHIP_ARGS"

        fun from(intent: Intent): SatochipArgs = intent.parcelable(EXTRA_ARGS) ?: SatochipArgs()

        /** Set up a card that was just factory reset: starts at Set up PIN, without the intro and status scan. */
        fun afterFactoryReset(): SatochipArgs =
            SatochipArgs(scannedStatus = SatochipScannedStatus(setupDone = false, seeded = false))

        /** Set up a seed again on a card whose seed was reset (the PIN is kept). */
        fun afterSeedReset(): SatochipArgs = SatochipArgs(flow = SatochipFlow.SETUP_RESUME)
    }
}
