package com.nunchuk.android.signer.satochip

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.signer.components.name.SetKeyNameScreen
import com.nunchuk.android.type.SignerType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * Renders the Satochip add-key screens (light and dark) to PNG files in `build/satochip-screens/`,
 * for comparison with the design. Asserts nothing beyond rendering.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-xxhdpi")
class SatochipScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/satochip-screens").apply { mkdirs() }

    private fun capture(name: String, isDark: Boolean = false, dialog: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { NunchukThemeContent(isDark = isDark, content = content) }
        compose.waitForIdle()
        val view: View = if (dialog) {
            requireNotNull(ShadowDialog.getLatestDialog()?.window).decorView
        } else {
            compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        if (dialog) bitmap.eraseColor(android.graphics.Color.rgb(0x51, 0x57, 0x61))
        view.draw(Canvas(bitmap))
        File(outDir, "$name${if (isDark) "-dark" else ""}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private val hardwareTypeChange = SatochipLocalMatch.DifferentType(
        "abcd1234", "Tap", SignerType.NFC, isSoftware = false, isMasterSigner = true,
    )
    private val softwareTypeChange = hardwareTypeChange.copy(existingType = SignerType.SOFTWARE, isSoftware = true)

    @Test fun intro() = capture("intro") { SatochipIntroScreen() }
    @Test fun introDark() = capture("intro", isDark = true) { SatochipIntroScreen() }
    @Test fun name() = capture("name") { SetKeyNameScreen(defaultName = "Satochip") }
    @Test fun nameDark() = capture("name", isDark = true) { SetKeyNameScreen(defaultName = "Satochip") }
    @Test fun setupPending() = capture("setup-pending") { SatochipSetupPendingScreen(needsPin = true) }

    @Test fun typeChange() = capture("type-change", dialog = true) {
        SatochipTypeChangeDialog(hardwareTypeChange, onYes = {}, onNo = {})
    }

    @Test fun typeChangeSoftware() = capture("type-change-software", dialog = true) {
        SatochipTypeChangeDialog(softwareTypeChange, onYes = {}, onNo = {})
    }

    @Test fun typeChangeSoftwareDark() = capture("type-change-software", isDark = true, dialog = true) {
        SatochipTypeChangeDialog(softwareTypeChange, onYes = {}, onNo = {})
    }
}
