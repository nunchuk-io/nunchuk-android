package com.nunchuk.android.core.satochip.ui

import android.app.Activity
import android.nfc.Tag

/**
 * An extra action on the Satochip "Ready to scan" prompt, present only when a build type binds
 * one (none does in release). It completes the scan without the NFC reader: the tag it passes to
 * `complete` goes through the same path as a scanned card, and is then opened by the
 * `SatochipCardConnector` bound for that build type.
 */
interface SatochipScanShortcut {
    /** Label of the action button. */
    fun label(activity: Activity): String

    /** The button was tapped. Call [complete] with the tag to scan, or never to keep waiting. */
    fun onClick(activity: Activity, complete: (Tag) -> Unit)
}
