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
import com.nunchuk.android.signer.components.details.satochip.SatochipChangeLabelScreen
import com.nunchuk.android.signer.components.details.satochip.SatochipChangePinScreen
import com.nunchuk.android.signer.components.name.SetKeyNameScreen
import com.nunchuk.android.signer.satochip.setup.SatochipAttemptLimitDialog
import com.nunchuk.android.signer.satochip.setup.SatochipBackupSeedScreen
import com.nunchuk.android.signer.satochip.setup.SatochipImportSeedScreen
import com.nunchuk.android.signer.satochip.setup.SatochipPassphraseScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSeedLengthScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSeedSourceScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSetupPinScreen
import com.nunchuk.android.signer.satochip.setup.SatochipVerifySeedScreen
import com.nunchuk.android.signer.satochip.setup.SeedWordQuestion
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
    @Test fun changePin() = capture("change-pin") { SatochipChangePinScreen() }
    @Test fun changePinDark() = capture("change-pin", isDark = true) { SatochipChangePinScreen() }
    @Test fun changeLabel() = capture("change-label") { SatochipChangeLabelScreen(label = "My Satochip") }
    @Test fun changeLabelDark() = capture("change-label", isDark = true) { SatochipChangeLabelScreen(label = "My Satochip") }
    @Test fun introDark() = capture("intro", isDark = true) { SatochipIntroScreen() }
    @Test fun name() = capture("name") { SetKeyNameScreen(defaultName = "Satochip") }
    @Test fun nameDark() = capture("name", isDark = true) { SetKeyNameScreen(defaultName = "Satochip") }

    // Setup of a blank / unseeded card (T10)
    private val words = listOf(
        "legal", "winner", "thank", "year", "wave", "sausage", "worth", "useful", "legal", "winner", "thank", "yellow",
    )
    private val questions = listOf(
        SeedWordQuestion(3, listOf("thank", "wave", "legal"), "thank"),
        SeedWordQuestion(7, listOf("winner", "worth", "useful"), "worth"),
        SeedWordQuestion(11, listOf("year", "yellow", "thank"), "thank"),
    )

    @Test fun setupPin() = capture("setup-pin") { SatochipSetupPinScreen() }
    @Test fun setupPinDark() = capture("setup-pin", isDark = true) { SatochipSetupPinScreen() }
    @Test fun setupPinFilled() = capture("setup-pin-filled") {
        SatochipSetupPinScreen(initialPin = "abcd1234", initialConfirm = "abcd123")
    }
    @Test fun attemptLimit() = capture("attempt-limit", dialog = true) {
        SatochipAttemptLimitDialog(selected = 5, onDone = {})
    }
    @Test fun attemptLimitDark() = capture("attempt-limit", isDark = true, dialog = true) {
        SatochipAttemptLimitDialog(selected = 5, onDone = {})
    }
    @Test fun seedSource() = capture("seed-source") { SatochipSeedSourceScreen() }
    @Test fun seedSourceDark() = capture("seed-source", isDark = true) { SatochipSeedSourceScreen() }
    @Test fun seedLength() = capture("seed-length") { SatochipSeedLengthScreen() }
    @Test fun seedLengthDark() = capture("seed-length", isDark = true) { SatochipSeedLengthScreen() }
    @Test fun backup() = capture("backup-seed") { SatochipBackupSeedScreen(words) }
    @Test fun backupDark() = capture("backup-seed", isDark = true) { SatochipBackupSeedScreen(words) }
    @Test fun backup24() = capture("backup-seed-24") { SatochipBackupSeedScreen((1..24).map { "word$it" }) }
    @Test fun verify() = capture("verify-seed") { SatochipVerifySeedScreen(questions, mapOf(3 to "thank")) }
    @Test fun verifyDark() = capture("verify-seed", isDark = true) { SatochipVerifySeedScreen(questions, mapOf(3 to "thank")) }
    @Test fun import() = capture("import-seed") { SatochipImportSeedScreen() }
    @Test fun importDark() = capture("import-seed", isDark = true) { SatochipImportSeedScreen() }
    @Test fun passphrase() = capture("passphrase") { SatochipPassphraseScreen() }
    @Test fun passphraseDark() = capture("passphrase", isDark = true) { SatochipPassphraseScreen() }
    @Test fun passphraseAssisted() = capture("passphrase-assisted") { SatochipPassphraseScreen(isAssisted = true) }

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
