package com.nunchuk.android.signer.satochip.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.satochip.SatochipPinValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1400dp")
class SatochipSetupScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun setPinScreen(onContinue: (String, String) -> SatochipPinValidator.PinError?) {
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                var retries by remember { mutableIntStateOf(5) }
                SatochipSetupPinScreen(retries = retries, onRetriesSelected = { retries = it }, onContinue = onContinue)
            }
        }
    }

    private fun typeInto(tag: String, text: String) {
        compose.onNode(hasTestTag(tag)).performClick()
        compose.onAllNodesWithSetText(tag).performTextInput(text)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithSetText(tag: String) =
        onNode(hasSetTextAction() and (hasTestTag(tag) or androidx.compose.ui.test.hasAnyAncestor(hasTestTag(tag))))

    // PIN form

    @Test
    fun pinFormShowsTheDesignCopy() {
        setPinScreen { _, _ -> null }
        compose.onNodeWithText("Set up PIN").assertIsDisplayed()
        compose.onNodeWithText("Choose a 4–16 character PIN to unlock your Satochip and approve signing.").assertIsDisplayed()
        compose.onNodeWithText("PIN").assertIsDisplayed()
        compose.onNodeWithText("Confirm PIN").assertIsDisplayed()
        compose.onNodeWithText("PIN attempt limit").assertIsDisplayed()
        compose.onNodeWithText("5 attempts ›").assertIsDisplayed()
        compose.onNodeWithText("Too many incorrect PIN attempts will block this card.", substring = true).assertIsDisplayed()
    }

    @Test
    fun continueNeedsBothFieldsAndShowsTheMismatchError() {
        var submitted: Pair<String, String>? = null
        setPinScreen { pin, confirm ->
            submitted = pin to confirm
            SatochipPinValidator.validate(pin, confirm)
        }
        compose.onNodeWithText("Continue").assertIsNotEnabled()

        typeInto(SATOCHIP_PIN_FIELD_TAG, "abcd1234")
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        typeInto(SATOCHIP_CONFIRM_PIN_FIELD_TAG, "abcd123")
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        assertEquals("abcd1234" to "abcd123", submitted)
        compose.onNodeWithText("PINs don’t match.").assertIsDisplayed()

        // Typing again clears the error.
        typeInto(SATOCHIP_CONFIRM_PIN_FIELD_TAG, "4")
        compose.onNodeWithText("PINs don’t match.").assertDoesNotExist()
    }

    @Test
    fun anInvalidPinShowsTheRuleUnderThePinField() {
        setPinScreen { pin, confirm -> SatochipPinValidator.validate(pin, confirm) }
        typeInto(SATOCHIP_PIN_FIELD_TAG, "abc")
        typeInto(SATOCHIP_CONFIRM_PIN_FIELD_TAG, "abc")
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Use 4–16 characters", substring = true).assertIsDisplayed()
        compose.onNodeWithText("PINs don’t match.").assertDoesNotExist()
    }

    @Test
    fun attemptLimitDialogChangesTheLimit() {
        setPinScreen { _, _ -> null }
        compose.onNodeWithTag(SATOCHIP_ATTEMPT_LIMIT_TAG).performClick()
        compose.onNodeWithText("Choose how many incorrect attempts will block the card.").assertIsDisplayed()
        compose.onNodeWithText("3 attempts").assertIsDisplayed()
        compose.onNodeWithText("5 attempts (default)").assertIsDisplayed()
        compose.onNodeWithText("10 attempts").performClick()
        compose.onNodeWithText("Done").performClick()

        compose.onNodeWithText("10 attempts ›").assertIsDisplayed()
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    // Passphrase form

    private fun setPassphraseScreen(
        isAssisted: Boolean = false,
        onSkip: () -> Unit = {},
        onSubmit: (String, String) -> SatochipSetupViewModel.PassphraseError?,
    ) {
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipPassphraseScreen(isAssisted = isAssisted, onSkip = onSkip, onSubmit = onSubmit)
            }
        }
    }

    @Test
    fun passphraseFormShowsTheNormalCopy() {
        setPassphraseScreen { _, _ -> null }
        compose.onAllNodesWithText("Set passphrase").assertCountEquals(2)
        compose.onNodeWithText("Passphrase adds another layer of security to your key.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("I don’t need a passphrase").assertIsDisplayed()
        compose.onNodeWithText("Only use this if you are an advanced user", substring = true).assertDoesNotExist()
    }

    @Test
    fun assistedPassphraseFormShowsTheAssistedCopy() {
        setPassphraseScreen(isAssisted = true) { _, _ -> null }
        compose.onNodeWithText("Set passphrase (optional)").assertIsDisplayed()
        compose.onNodeWithText("Only use this if you are an advanced user", substring = true).assertIsDisplayed()
        compose.onNodeWithText("A passphrase adds another optional layer", substring = true).assertIsDisplayed()
    }

    @Test
    fun skippingNeedsNoPassphrase() {
        var skipped = false
        setPassphraseScreen(onSkip = { skipped = true }) { _, _ -> null }
        compose.onNodeWithText("I don’t need a passphrase").performClick()
        assertTrue(skipped)
    }

    @Test
    fun setPassphraseShowsMismatchAndUnsupportedCharacterErrors() {
        var submitted: Pair<String, String>? = null
        setPassphraseScreen { pp, confirm ->
            submitted = pp to confirm
            SatochipSetupViewModel.validatePassphrase(pp, confirm)
        }
        val setButton = compose.onNode(
            androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Set passphrase"),
        )
        setButton.assertIsNotEnabled()

        typeInto(SATOCHIP_PASSPHRASE_FIELD_TAG, "abc")
        typeInto(SATOCHIP_CONFIRM_PASSPHRASE_FIELD_TAG, "abd")
        setButton.assertIsEnabled().performClick()
        assertEquals("abc" to "abd", submitted)
        compose.onNodeWithText("Passphrases don’t match.").assertIsDisplayed()

        typeInto(SATOCHIP_PASSPHRASE_FIELD_TAG, "😀")
        setButton.performClick()
        compose.onNodeWithText("Passphrase contains unsupported characters.").assertIsDisplayed()
        compose.onNodeWithText("Passphrases don’t match.").assertDoesNotExist()
    }

    @Test
    fun matchingPassphraseIsSubmitted() {
        var submitted: Pair<String, String>? = null
        setPassphraseScreen { pp, confirm ->
            submitted = pp to confirm
            SatochipSetupViewModel.validatePassphrase(pp, confirm)
        }
        typeInto(SATOCHIP_PASSPHRASE_FIELD_TAG, "ñandú")
        typeInto(SATOCHIP_CONFIRM_PASSPHRASE_FIELD_TAG, "ñandú")
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Set passphrase"))
            .performClick()
        assertEquals("ñandú" to "ñandú", submitted)
        assertNull(SatochipSetupViewModel.validatePassphrase("ñandú", "ñandú"))
    }

    // Other screens

    @Test
    fun verifyScreenEnablesContinueOnlyWithEveryWordChosen() {
        val questions = listOf(
            SeedWordQuestion(3, listOf("thank", "wave", "legal"), "thank"),
            SeedWordQuestion(7, listOf("winner", "worth", "useful"), "worth"),
        )
        var selections by androidx.compose.runtime.mutableStateOf(mapOf<Int, String>())
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipVerifySeedScreen(questions, selections, onSelect = { p, w -> selections = selections + (p to w) })
            }
        }
        compose.onNodeWithText("Word #3").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("wave").performClick()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("useful").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled()
        assertEquals(mapOf(3 to "wave", 7 to "useful"), selections)
    }

    @Test
    fun importScreenHandsOverTheTypedPhrase() {
        var imported: String? = null
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                var phrase by remember { androidx.compose.runtime.mutableStateOf("") }
                SatochipImportSeedScreen(phrase = phrase, onPhraseChange = { phrase = it }, onContinue = { imported = it })
            }
        }
        compose.onNodeWithText("Please enter the seed phrase.").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        typeInto(SATOCHIP_SEED_FIELD_TAG, "abandon ability")
        compose.onNodeWithText("Continue").performClick()
        assertEquals("abandon ability", imported)
    }

    @Test
    fun importScreenShowsTheInvalidSeedErrorInline() {
        compose.setContent {
            NunchukThemeContent(isDark = false) {
                SatochipImportSeedScreen(phrase = "exampl", showInvalidError = true)
            }
        }
        compose.onNodeWithText("Invalid seed phrase").assertIsDisplayed()
    }
}
