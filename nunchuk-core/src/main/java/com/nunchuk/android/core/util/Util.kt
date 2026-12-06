/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.core.util

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.util.Linkify
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import com.nunchuk.android.core.R
import com.nunchuk.android.core.domain.data.CURRENT_DISPLAY_UNIT_TYPE
import com.nunchuk.android.core.domain.data.SAT
import com.nunchuk.android.core.manager.ActivityManager
import com.nunchuk.android.core.network.UNKNOWN_ERROR
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.type.Chain
import com.nunchuk.android.utils.CrashlyticsReporter
import java.io.File
import java.io.InputStream
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

fun Throwable.readableMessage() = message ?: UNKNOWN_ERROR

fun Exception.messageOrUnknownError() = message.orUnknownError()

fun String?.orUnknownError() = this ?: UNKNOWN_ERROR

fun Throwable.nativeErrorCode(): Int {
    if (this is NCNativeException) {
        val errorCode = this.message.split(":")[0]
        if (errorCode.toIntOrNull() != null) {
            return errorCode.toInt()
        }
    }
    return -1
}

fun String.isValidCvc() = length in MIN_CVC_LENGTH..MAX_CVC_LENGTH

const val MAX_NOTE_LENGTH = 280

const val MAX_CVC_LENGTH = 32
const val MIN_CVC_LENGTH = 6

const val CHAIN_CODE_LENGTH = 64

// Snapshot state so composables reading the rate recompose when a new price arrives
// (e.g. after switching local currency, the fetch finishes after the screen has resumed).
var BTC_CURRENCY_EXCHANGE_RATE by mutableDoubleStateOf(45000.0)

var USDT_CURRENCY_EXCHANGE_RATE by mutableDoubleStateOf(1.0)

const val TWITTER_LINK = "https://twitter.com/nunchuk_io"
const val CONTACT_EMAIL = "contact@nunchuk.io"

const val SATOSHI_BTC_EXCHANGE_RATE = 0.00000001
const val BTC_SATOSHI_EXCHANGE_RATE = 100000000

const val NFC_CARD_TIMEOUT = 5000
const val NFC_DEFAULT_NAME = "NFC Key"
const val HARDWARE_KEY_NAME = "Hardware key"
const val DEFAULT_KEY_NAME = "Key"

const val ONE_HOUR_TO_SECONDS = 60 * 60

private const val MULTI_SIG_SIGNER_PATH_PREFIX = "m/48h"
private const val SINGLE_SIG_SIGNER_PATH_PREFIX = "m/84h"
const val COLDCARD_GUIDE_URL = "https://coldcard.com/docs/quick"
const val JADE_GUIDE_URL = "https://help.blockstream.com/hc/en-us/articles/19629901272345-Set-up-Jade"
const val COLDCARD_DEFAULT_KEY_NAME = "COLDCARD"
const val SATOCHIP_DEFAULT_KEY_NAME = "Satochip"
const val INHERITANCE_KEY_NAME_EXT = "inh."
const val TAPSIGNER_DEFAULT_KEY_NAME = "TAPSIGNER"

const val SUPPORT_ROOM_USER_ID = "@support:nunchuk.io"
const val SUPPORT_ROOM_TYPE = "io.nunchuk.support"
const val GROUP_CHAT_ROOM_TYPE = "io.nunchuk.premium"
const val ROOM_RETENTION = "m.room.retention"
const val SUPPORT_TEST_NET_ROOM_TYPE = "io.nunchuk.support.testnet"
const val RENEW_ACCOUNT_LINK = "https://nunchuk.io/my-account"

const val DEFAULT_COLDCARD_WALLET_NAME = "My COLDCARD wallet"
const val DELAY_DYNAMIC_QR = 1000L

const val LOW_DENSITY = 50
const val MEDIUM_DENSITY = 100
const val HIGH_DENSITY = 200
const val ULTRA_DENSITY = 1000

const val USD_CURRENCY = "USD"

var LOCAL_CURRENCY = USD_CURRENCY

fun getCurrencyLocale(): Locale = try {
    val locales = android.content.res.Resources.getSystem().configuration.locales
    if (locales.isEmpty) Locale.US else locales[0]
} catch (_: Exception) {
    Locale.US
}

fun getLocaleForCurrencyUnit(currencyUnit: String): Locale =
    if (currencyUnit == "BTC" || currencyUnit == "sat") Locale.US else getCurrencyLocale()

fun Int.densityToLevel(): Float = when (this) {
    LOW_DENSITY -> 0f
    MEDIUM_DENSITY -> 1f
    HIGH_DENSITY -> 2f
    else -> 3f
}

fun Int.toBBQRDensity(): Int = when (this) {
    LOW_DENSITY -> 3
    MEDIUM_DENSITY -> 10
    HIGH_DENSITY -> 27
    else -> 40
}

fun Double.formatRoundDecimal(): String {
    val df = DecimalFormat("#.##", java.text.DecimalFormatSymbols(Locale.US))
    return df.format(this)
}

fun String.fixAfterDecimal(count: Int = 2, locale: Locale = Locale.US): String {
    val decimalSeparator = java.text.DecimalFormatSymbols(locale).decimalSeparator
    val decimalIndex = indexOf(decimalSeparator)
    return if (decimalIndex > 0) {
        substring(0, minOf(length, decimalIndex + count + 1))
    } else {
        this
    }
}

fun Double.roundDecimal(): Double = formatRoundDecimal().toDoubleOrNull() ?: 0.0

fun Long.formatDate(): String =
    SimpleDateFormat("MM/dd/yyyy 'at' hh:mm aaa", Locale.US).format(Date(this * 1000))

fun Transaction.getFormatDate(): String =
    if (blockTime <= 0) "--/--/--" else (blockTime).formatDate()

fun Long.getBtcFormatDate(): String = if (this <= 0) "--/--/--" else (this).formatDate()

fun String.fromMxcUriToMatrixDownloadUrl(): String {
    if (this.isEmpty()) return ""
    if (this.startsWith("http")) return this
    // Sample: https://matrix.nunchuk.io/_matrix/media/r0/download/nunchuk.io/occyhYuhbbpkHNbJLZwwdtuf
    val contentUriInfo = this.removePrefix("mxc://").split("/")

    val serverName = if (contentUriInfo.isEmpty()) "" else contentUriInfo[0]
    val mediaId = if (contentUriInfo.isEmpty()) "" else contentUriInfo[1]
    return BASE_DOWNLOAD_URL_MATRIX.plus(serverName).plus("/").plus(mediaId)
}

internal const val BASE_DOWNLOAD_URL_MATRIX = "https://matrix.nunchuk.io/_matrix/media/r0/download/"

fun InputStream.saveToFile(file: String) = try {
    use { input ->
        File(file).outputStream().use { output ->
            input.copyTo(output)
        }
    }
} catch (t: Throwable) {
    CrashlyticsReporter.recordException(t)
    0
}

fun TextView.linkify(textToLink: String, url: String) {
    val pattern = Pattern.compile(textToLink)
    Linkify.addLinks(this, pattern, url, { _, _, _ -> true }, { _, _ -> "" })
}

fun Context.copyToClipboard(label: String, text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip =
        ClipData.newPlainText(label, text)
    clipboard.setPrimaryClip(clip)
}

private const val SENSITIVE_CLIP_CLEAR_DELAY_MS = 60_000L
private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"

/**
 * Copies a secret (xprv, recovery phrase, …): the clip is flagged sensitive so the system
 * clipboard preview and keyboard suggestions hide it, and it is cleared after a short delay.
 */
fun Context.copySensitiveToClipboard(label: String, text: String) {
    val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text).apply {
        description.extras = PersistableBundle().apply {
            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClipDescription.EXTRA_IS_SENSITIVE
            } else {
                EXTRA_IS_SENSITIVE_COMPAT
            }
            putBoolean(key, true)
        }
    }
    clipboard.setPrimaryClip(clip)
    val application = applicationContext as Application
    Handler(Looper.getMainLooper()).postDelayed({
        if (!clipboard.clearIfStillHolds(text)) {
            SensitiveClipClearer(application, clipboard, text).start()
        }
    }, SENSITIVE_CLIP_CLEAR_DELAY_MS)
}

/**
 * From Android 10 the clipboard is readable only while an app window has input focus, so
 * whether the user has copied something else since is unknown until then. Focus can return
 * without any lifecycle change (e.g. closing the notification shade), so the check runs on
 * window focus of whichever activity is resumed, and stays armed until the clip is read.
 */
private class SensitiveClipClearer(
    private val application: Application,
    private val clipboard: ClipboardManager,
    private val text: String,
) : Application.ActivityLifecycleCallbacks, ViewTreeObserver.OnWindowFocusChangeListener {
    private var attached: Activity? = null

    fun start() {
        application.registerActivityLifecycleCallbacks(this)
        @Suppress("DEPRECATION")
        ActivityManager.peek()?.takeIf { !it.isFinishing && !it.isDestroyed }?.let(::attach)
    }

    override fun onActivityResumed(activity: Activity) = attach(activity)

    override fun onActivityPaused(activity: Activity) {
        if (activity == attached) detach()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) return
        // Clipboard access follows window focus after a short delay; recheck once before
        // reading a null as an empty clipboard.
        if (clipboard.clearIfStillHolds(text)) {
            finish()
        } else {
            attached?.window?.decorView?.postDelayed({
                val activity = attached ?: return@postDelayed
                if (clipboard.clearIfStillHolds(text) || activity.hasWindowFocus()) finish()
            }, FOCUS_SETTLE_DELAY_MS)
        }
    }

    private fun attach(activity: Activity) {
        if (activity == attached) return
        detach()
        attached = activity
        activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(this)
        if (activity.hasWindowFocus()) onWindowFocusChanged(true)
    }

    private fun detach() {
        attached?.window?.decorView?.viewTreeObserver?.let {
            if (it.isAlive) it.removeOnWindowFocusChangeListener(this)
        }
        attached = null
    }

    private fun finish() {
        detach()
        application.unregisterActivityLifecycleCallbacks(this)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        if (activity == attached) detach()
    }

    private companion object {
        const val FOCUS_SETTLE_DELAY_MS = 200L
    }
}

/** Clears the clipboard if it still holds [text]; false when the clipboard cannot be read. */
private fun ClipboardManager.clearIfStillHolds(text: String): Boolean {
    val clip = runCatching { primaryClip }.getOrNull() ?: return false
    if (clip.itemCount > 0 && clip.getItemAt(0).text?.toString() == text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clearPrimaryClip()
        } else {
            setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
    return true
}

fun Context.getTextBtcUnit() = when (CURRENT_DISPLAY_UNIT_TYPE) {
    SAT -> getString(R.string.nc_currency_sat)
    else -> getString(R.string.nc_currency_btc)
}

val String.isTestNetSigner: Boolean
    get() = split("/").getOrNull(2) == "1h"

/**
 * The path's coin type is [chain]'s (`0h` mainnet, `1h` otherwise); a path without one matches. A key
 * imported with the other network's coin type is rejected by the server as KEY_ORIGIN_MISMATCH.
 */
fun String.matchesChain(chain: Chain): Boolean {
    val coinType = replace('\'', 'h').split("/").getOrNull(2) ?: return true
    return coinType == if (chain == Chain.MAIN) "0h" else "1h"
}

/**
 * Account of a BIP-48 multisig path (`m/48h/0h/<account>h/2h`), or null when the path is not one
 * ([isRecommendedMultiSigPath]) or carries no account. Accepts both the `h` and `'` hardened
 * markers.
 */
val String.multiSigAccountIndex: Int?
    get() = replace('\'', 'h')
        .takeIf { it.isNotEmpty() && it.isRecommendedMultiSigPath }
        ?.split("/")?.getOrNull(3)?.trimEnd('h')?.toIntOrNull()

val String.isRecommendedMultiSigPath: Boolean
    get() = isEmpty() || this.startsWith("m/48h") && this.endsWith("2h")

val String.isRecommendedSingleSigPath: Boolean
    get() = this.startsWith(SINGLE_SIG_SIGNER_PATH_PREFIX) && this.endsWith("0h")

val String.isValidPathForAssistedWallet: Boolean
    get() = this.startsWith(MULTI_SIG_SIGNER_PATH_PREFIX)

val Long.formatMMMddyyyyDate: String
    get() = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date(this))

val Long.formatddMMMyyyyDate: String
    get() = SimpleDateFormat("ddMMMyyyy", Locale.US).format(Date(this))

fun String.toDoubleOrZero(): Double {
    return toDoubleOrNull() ?: 0.0
}
