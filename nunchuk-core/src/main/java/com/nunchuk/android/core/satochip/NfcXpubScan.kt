package com.nunchuk.android.core.satochip

import com.nunchuk.android.core.constants.NativeErrorCode
import com.nunchuk.android.core.util.nativeErrorCode
import com.nunchuk.android.type.SignerType

/** The card scan a master key needs before the app can use an account or path it hasn't cached. */
enum class NfcXpubScan {
    /** TAPSIGNER: CVC, then a TAPSIGNER scan. */
    TAPSIGNER,

    /** Satochip: the "New XPUB needed" prompt, PIN, then one Satochip scan. */
    SATOCHIP,

    /** No scan helps: show the error. */
    NONE,
}

/**
 * Which scan a key of [type] needs after [error] from reading one of its accounts or paths. Only
 * [NativeErrorCode.XPUB_NOT_CACHED] can be fixed by a scan, and only for the NFC keys that cache
 * xpubs on the phone.
 */
fun nfcXpubScanFor(type: SignerType?, error: Throwable): NfcXpubScan {
    if (error.nativeErrorCode() != NativeErrorCode.XPUB_NOT_CACHED) return NfcXpubScan.NONE
    return when (type) {
        SignerType.NFC -> NfcXpubScan.TAPSIGNER
        SignerType.SATOCHIP_NFC -> NfcXpubScan.SATOCHIP
        else -> NfcXpubScan.NONE
    }
}
