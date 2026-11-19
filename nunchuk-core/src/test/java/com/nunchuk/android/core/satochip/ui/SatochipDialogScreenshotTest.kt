package com.nunchuk.android.core.satochip.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible
import com.nunchuk.android.core.R
import com.nunchuk.android.core.databinding.NfcScanDialogBinding
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders every Satochip dialog state (light and dark) and the scan dialog to PNG files in
 * `build/satochip-dialogs/`, for comparison with the design. Asserts nothing beyond rendering.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SatochipDialogScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/satochip-dialogs").apply { mkdirs() }

    private fun capture(name: String, isDark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            TestTheme(isDark = isDark) {
                Box(Modifier.background(Color(0xFF545B66)).padding(24.dp)) {
                    Box(Modifier.width(300.dp)) { content() }
                }
            }
        }
        compose.waitForIdle()
        val root = compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(outDir, "$name${if (isDark) "-dark" else ""}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun enterPin() = capture("pin-enter") { SatochipPinDialogContent(initialPin = "123456", requestFocus = false) }
    @Test fun enterPinDark() = capture("pin-enter", isDark = true) { SatochipPinDialogContent(initialPin = "123456", requestFocus = false) }
    @Test fun enterPinEmpty() = capture("pin-enter-empty") { SatochipPinDialogContent(requestFocus = false) }
    @Test fun incorrectPin() = capture("pin-incorrect-2") { SatochipPinDialogContent(remainingAttempts = 2, initialPin = "123456", requestFocus = false) }
    @Test fun incorrectPinDark() = capture("pin-incorrect-2", isDark = true) { SatochipPinDialogContent(remainingAttempts = 2, initialPin = "123456", requestFocus = false) }
    @Test fun lastAttempt() = capture("pin-last-attempt") { SatochipPinDialogContent(remainingAttempts = 1, initialPin = "123456", requestFocus = false) }
    @Test fun lastAttemptDark() = capture("pin-last-attempt", isDark = true) { SatochipPinDialogContent(remainingAttempts = 1, initialPin = "123456", requestFocus = false) }
    @Test fun blockedReset() = capture("pin-blocked-reset") { SatochipPinBlockedDialogContent(resetSupported = true) }
    @Test fun blockedResetDark() = capture("pin-blocked-reset", isDark = true) { SatochipPinBlockedDialogContent(resetSupported = true) }
    @Test fun blockedNoReset() = capture("pin-blocked-no-reset") { SatochipPinBlockedDialogContent(resetSupported = false) }
    @Test fun blockedNoResetDark() = capture("pin-blocked-no-reset", isDark = true) { SatochipPinBlockedDialogContent(resetSupported = false) }
    @Test fun resetSeedConfirm() = capture("reset-seed-confirm") { SatochipResetSeedConfirmDialogContent() }
    @Test fun resetSeedConfirmDark() = capture("reset-seed-confirm", isDark = true) { SatochipResetSeedConfirmDialogContent() }
    @Test fun seedReset() = capture("seed-reset") { SatochipSeedResetDialogContent() }
    @Test fun seedResetDark() = capture("seed-reset", isDark = true) { SatochipSeedResetDialogContent() }
    @Test fun factoryResetConfirm() = capture("factory-reset-confirm") { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Confirm) }
    @Test fun factoryResetConfirmDark() = capture("factory-reset-confirm", isDark = true) { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Confirm) }
    @Test fun factoryResetRemoveCard() = capture("factory-reset-remove-card") { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.RemoveCard(2)) }
    @Test fun factoryResetRemoveCardDark() = capture("factory-reset-remove-card", isDark = true) { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.RemoveCard(2)) }
    @Test fun factoryResetDone() = capture("factory-reset-done") { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Done) }
    @Test fun factoryResetDoneDark() = capture("factory-reset-done", isDark = true) { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Done) }
    @Test fun factoryResetUnavailable() = capture("factory-reset-unavailable") { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Unavailable) }
    @Test fun factoryResetUnavailableDark() = capture("factory-reset-unavailable", isDark = true) { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Unavailable) }

    @Test
    fun scanDialogStates() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val context = ContextThemeWrapper(activity, com.google.android.material.R.style.Theme_MaterialComponents_Light_NoActionBar)
        fun render(name: String, message: String) {
            val binding = NfcScanDialogBinding.inflate(LayoutInflater.from(context))
            binding.hint.isVisible = false
            binding.message.text = message
            val root = binding.root
            val width = 1080
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1300, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val bitmap = Bitmap.createBitmap(root.measuredWidth, root.measuredHeight, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        render("scan-ready", context.getString(R.string.nc_satochip_hold_near_nfc))
        render("scan-progress-50", context.getString(R.string.nc_satochip_command_in_progress, 50))
    }
}
