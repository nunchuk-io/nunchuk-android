package com.nunchuk.android.signer.components.details.satochip

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.satochip.SatochipPinValidator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1400dp")
class SatochipKeyScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun field(tag: String): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))))

    private fun type(tag: String, text: String) {
        compose.onNode(hasTestTag(tag)).performClick()
        field(tag).performTextInput(text)
    }

    // region Change PIN

    private fun setChangePin(onConfirm: (String, String, String) -> SatochipKeyViewModel.ChangePinError?) {
        compose.setContent {
            NunchukThemeContent(isDark = false) { SatochipChangePinScreen(onConfirm = onConfirm) }
        }
    }

    @Test
    fun changePinShowsTheDesignCopy() {
        setChangePin { _, _, _ -> null }
        compose.onNodeWithText("Change PIN").assertIsDisplayed()
        compose.onNodeWithText("Enter your current PIN and choose a new 4–16 character PIN.").assertIsDisplayed()
        compose.onNodeWithText("Current PIN").assertIsDisplayed()
        compose.onNodeWithText("New PIN").assertIsDisplayed()
        compose.onNodeWithText("Confirm new PIN").assertIsDisplayed()
        compose.onNodeWithText(
            "Too many incorrect PIN attempts will block this card. Keep your PIN and recovery backup safe.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Confirm PIN change").assertIsDisplayed()
    }

    @Test
    fun confirmNeedsAllFieldsAndShowsTheErrors() {
        var submitted: Triple<String, String, String>? = null
        setChangePin { current, new, confirm ->
            submitted = Triple(current, new, confirm)
            SatochipKeyViewModel.validateChangePin(current, new, confirm)
        }
        compose.onNodeWithText("Confirm PIN change").assertIsNotEnabled()

        type(SATOCHIP_CURRENT_PIN_TAG, "1234")
        type(SATOCHIP_NEW_PIN_TAG, "abcd1234")
        compose.onNodeWithText("Confirm PIN change").assertIsNotEnabled()
        type(SATOCHIP_CONFIRM_NEW_PIN_TAG, "abcd123")
        compose.onNodeWithText("Confirm PIN change").assertIsEnabled().performClick()

        assertEquals(Triple("1234", "abcd1234", "abcd123"), submitted)
        compose.onNodeWithText("PINs don’t match.").assertIsDisplayed()

        // Editing clears the error; a valid form is submitted.
        type(SATOCHIP_CONFIRM_NEW_PIN_TAG, "4")
        compose.onAllNodes(hasText("PINs don’t match.")).assertCountEquals(0)
        compose.onNodeWithText("Confirm PIN change").performClick()
        assertEquals(Triple("1234", "abcd1234", "abcd1234"), submitted)
    }

    @Test
    fun anInvalidCurrentPinIsShownOnItsField() {
        setChangePin { current, new, confirm -> SatochipKeyViewModel.validateChangePin(current, new, confirm) }
        type(SATOCHIP_CURRENT_PIN_TAG, "12")
        type(SATOCHIP_NEW_PIN_TAG, "abcd1234")
        type(SATOCHIP_CONFIRM_NEW_PIN_TAG, "abcd1234")
        compose.onNodeWithText("Confirm PIN change").performClick()

        compose.onNodeWithText("Use 4–16 characters", substring = true).assertIsDisplayed()
    }

    // endregion

    // region Change label

    @Test
    fun changeLabelIsPrefilledAndShowsTheNote() {
        compose.setContent {
            NunchukThemeContent(isDark = false) { SatochipChangeLabelScreen(label = "My Satochip") }
        }
        compose.onNodeWithText("Change label").assertIsDisplayed()
        compose.onNodeWithText("Card label").assertIsDisplayed()
        compose.onNodeWithText("My Satochip").assertIsDisplayed()
        compose.onNodeWithText("This label is stored on your card. It does not change the key name in Nunchuk.").assertIsDisplayed()
        compose.onNodeWithText("Save label").assertIsEnabled()
    }

    @Test
    fun aLabelOver64BytesShowsTheInlineError() {
        var saved: String? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipChangeLabelScreen(label = "My Satochip") {
                    saved = it
                    SatochipPinValidator.validateLabel(it)
                }
            }
        }
        field(SATOCHIP_LABEL_FIELD_TAG).performTextClearance()
        field(SATOCHIP_LABEL_FIELD_TAG).performTextInput("é".repeat(33))
        compose.onNodeWithText("Save label").performClick()

        assertEquals("é".repeat(33), saved)
        compose.onNodeWithText("Label is too long.").assertIsDisplayed()

        field(SATOCHIP_LABEL_FIELD_TAG).performTextClearance()
        field(SATOCHIP_LABEL_FIELD_TAG).performTextInput("Card A")
        compose.onAllNodes(hasText("Label is too long.")).assertCountEquals(0)
        compose.onNodeWithText("Save label").performClick()
        assertEquals("Card A", saved)
    }

    @Test
    fun theLabelDraftSurvivesRecreation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            NunchukThemeContent(isDark = false) { SatochipChangeLabelScreen(label = "My Satochip") }
        }
        field(SATOCHIP_LABEL_FIELD_TAG).performTextClearance()
        field(SATOCHIP_LABEL_FIELD_TAG).performTextInput("Card A")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Card A").assertIsDisplayed()
    }

    // endregion
}
