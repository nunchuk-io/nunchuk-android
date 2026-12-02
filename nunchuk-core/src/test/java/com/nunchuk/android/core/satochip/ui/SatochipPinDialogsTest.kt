package com.nunchuk.android.core.satochip.ui

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.nunchuk.android.core.satochip.SatochipException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SatochipPinDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val pinField get() = compose.onNode(hasSetTextAction())

    @Test
    fun confirmIsEnabledOnlyForA4To16CharacterAsciiPin() {
        var confirmed: String? = null
        compose.setContent {
            TestTheme { SatochipPinDialog(onConfirm = { confirmed = it }, onCancel = {}) }
        }
        compose.onNodeWithText("Enter PIN").assertIsDisplayed()
        val confirm = compose.onNodeWithText("Confirm")
        confirm.assertIsNotEnabled()

        pinField.performTextInput("abc")
        confirm.assertIsNotEnabled()

        pinField.performTextReplacement("abcé")
        confirm.assertIsNotEnabled()

        pinField.performTextReplacement("Ab1!")
        confirm.assertIsEnabled()

        pinField.performTextReplacement("a".repeat(16))
        confirm.assertIsEnabled()
        confirm.performClick()
        assertEquals("a".repeat(16), confirmed)
    }

    @Test
    fun pinLongerThan16CharactersDisablesConfirm() {
        compose.setContent {
            TestTheme { SatochipPinDialog(onConfirm = {}, onCancel = {}) }
        }
        pinField.performTextInput("a".repeat(16))
        compose.onNodeWithText("Confirm").assertIsEnabled()
        pinField.performTextReplacement("a".repeat(17))
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
    }

    @Test
    fun cancelInvokesCallback() {
        var cancelled = false
        compose.setContent {
            TestTheme { SatochipPinDialog(onConfirm = {}, onCancel = { cancelled = true }) }
        }
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun showsRemainingAttemptsForTwo() {
        compose.setContent {
            TestTheme { SatochipPinDialog(remainingAttempts = 2, onConfirm = {}, onCancel = {}) }
        }
        compose.onNodeWithText("Incorrect PIN. 2 attempts remaining.").assertIsDisplayed()
    }

    @Test
    fun showsLastAttemptWarningForOne() {
        compose.setContent {
            TestTheme { SatochipPinDialog(remainingAttempts = 1, onConfirm = {}, onCancel = {}) }
        }
        compose.onNodeWithText(
            "Incorrect PIN. 1 attempt remaining.\n\nAnother incorrect PIN will block this card."
        ).assertIsDisplayed()
    }

    @Test
    fun blockedWithResetOffersResetCard() {
        var reset = false
        var closed = false
        compose.setContent {
            TestTheme {
                SatochipPinBlockedDialog(resetSupported = true, onClose = { closed = true }, onResetCard = { reset = true })
            }
        }
        compose.onNodeWithText("PIN blocked").assertIsDisplayed()
        compose.onNodeWithText("You can factory reset it", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Reset card…").performClick()
        assertTrue(reset)
        compose.onNodeWithText("Close").performClick()
        assertTrue(closed)
    }

    @Test
    fun blockedWithoutResetShowsOnlyClose() {
        compose.setContent {
            TestTheme { SatochipPinBlockedDialog(resetSupported = false, onClose = {}) }
        }
        compose.onNodeWithText("Factory reset is unavailable for this card.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Recover the key on another device", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNodeWithText("Reset card…").assertDoesNotExist()
    }

    @Test
    fun controllerDialogsFollowTheActionState() {
        val controller = SatochipNfcController()
        var resetRequested = false
        compose.setContent {
            TestTheme { SatochipNfcDialogs(controller, onResetCard = { resetRequested = true }) }
        }
        compose.onNodeWithText("Enter PIN").assertDoesNotExist()

        controller.start(requestCode = 20)
        compose.onNodeWithText("Enter PIN").assertIsDisplayed()
        pinField.performTextInput("123456")
        compose.onNodeWithText("Confirm").performClick()
        compose.onNodeWithText("Enter PIN").assertDoesNotExist()
        assertEquals("123456", controller.pin)

        controller.onTagDiscovered()
        controller.onFailure(SatochipException.IncorrectPin(2))
        compose.onNodeWithText("Incorrect PIN. 2 attempts remaining.").assertIsDisplayed()

        controller.onFailure(SatochipException.PinBlocked(resetSupported = true))
        compose.onNodeWithText("Reset card…").performClick()
        assertTrue(resetRequested)
        compose.onNodeWithText("PIN blocked").assertDoesNotExist()
    }

    @Test
    fun resetCardIsHiddenWhenTheScreenHasNoResetAction() {
        val controller = SatochipNfcController()
        compose.setContent { TestTheme { SatochipNfcDialogs(controller) } }

        controller.start(requestCode = 20)
        controller.onFailure(SatochipException.PinBlocked(resetSupported = true))

        compose.onNodeWithText("You can factory reset it", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNodeWithText("Reset card…").assertDoesNotExist()
    }

    @Test
    fun excludeFromAutofillMarksTheWindowAndRestoresItOnDispose() {
        var show by mutableStateOf(true)
        lateinit var root: View
        compose.setContent {
            root = LocalView.current.rootView
            if (show) ExcludeFromAutofill()
        }
        compose.runOnIdle {
            assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, root.importantForAutofill)
            show = false
        }
        compose.runOnIdle { assertEquals(View.IMPORTANT_FOR_AUTOFILL_AUTO, root.importantForAutofill) }
    }
}
