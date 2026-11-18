package com.nunchuk.android.signer.satochip

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.signer.components.name.SetKeyNameScreen
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SatochipScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val nameField get() = compose.onNode(hasSetTextAction())

    @Test
    fun keyNameIsCutTo20CharactersAndTheCounterFollows() {
        var saved: String? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) { SetKeyNameScreen(defaultName = "Satochip", onContinue = { saved = it }) }
        }
        compose.onNodeWithText("Name your key").assertIsDisplayed()
        compose.onNodeWithText("8/20").assertIsDisplayed()

        nameField.performTextReplacement("a".repeat(25))
        nameField.assertTextContains("a".repeat(20))
        compose.onNodeWithText("20/20").assertIsDisplayed()

        compose.onNodeWithText("Continue").performClick()
        assertEquals("a".repeat(20), saved)
    }

    @Test
    fun typingPastTheLimitKeepsTheFirst20Characters() {
        var saved: String? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) { SetKeyNameScreen(defaultName = "", onContinue = { saved = it }) }
        }
        nameField.performTextInput("Satochip card of mine")
        compose.onNodeWithText("Continue").performClick()
        assertEquals("Satochip card of min", saved)
    }

    @Test
    fun anEmptyNameCannotBeSaved() {
        compose.setContent {
            NunchukThemeContent(isDark = false) { SetKeyNameScreen(defaultName = "Satochip") }
        }
        nameField.performTextClearance()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
    }

    @Test
    fun introShowsTheCopyAndContinueStartsTheScan() {
        var continued = false
        compose.setContent {
            NunchukThemeContent(isDark = false) { SatochipIntroScreen(onContinue = { continued = true }) }
        }
        compose.onNodeWithText("Add Satochip").assertIsDisplayed()
        compose.onNodeWithText("Satochip is an NFC smart card", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Continue").performClick()
        assertTrue(continued)
    }

    @Test
    fun typeChangeDialogShowsTheUppercaseXfpAndTheSoftwareWarning() {
        var answer: Boolean? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipTypeChangeDialog(
                    typeChange = SatochipLocalMatch.DifferentType(
                        "abcd1234", "Hot", SignerType.SOFTWARE, isSoftware = true, isMasterSigner = true,
                    ),
                    onYes = { answer = true },
                    onNo = { answer = false },
                )
            }
        }
        compose.onNodeWithText("Info").assertIsDisplayed()
        compose.onNodeWithText("This key (ABCD1234) already exists", substring = true).assertIsDisplayed()
        compose.onNodeWithText("This action will delete the software key from this device.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("No").performClick()
        assertEquals(false, answer)
    }

    @Test
    fun typeChangeDialogForAHardwareKeyHasNoSoftwareWarning() {
        var answer: Boolean? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipTypeChangeDialog(
                    typeChange = SatochipLocalMatch.DifferentType(
                        "abcd1234", "Tap", SignerType.NFC, isSoftware = false, isMasterSigner = true,
                    ),
                    onYes = { answer = true },
                    onNo = { answer = false },
                )
            }
        }
        compose.onNodeWithText("delete the software key", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(true, answer)
    }
}
