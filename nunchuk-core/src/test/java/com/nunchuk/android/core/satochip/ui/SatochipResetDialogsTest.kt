package com.nunchuk.android.core.satochip.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nunchuk.android.core.satochip.ui.SatochipFactoryResetViewModel.Dialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SatochipResetDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val clicks = mutableListOf<String>()

    private fun factoryReset(dialog: Dialog) = compose.setContent {
        TestTheme {
            SatochipFactoryResetDialogContent(
                dialog = dialog,
                onScan = { clicks += "scan" },
                onDismiss = { clicks += "dismiss" },
                onSetUpCard = { clicks += "setUp" },
            )
        }
    }

    @Test
    fun resetSeedConfirmation() {
        compose.setContent {
            TestTheme { SatochipResetSeedConfirmDialogContent(onCancel = { clicks += "cancel" }, onReset = { clicks += "reset" }) }
        }
        compose.onNodeWithText("Reset seed?").assertIsDisplayed()
        compose.onNodeWithText(
            "This erases the seed and derived keys from your Satochip. Your PIN and card label stay unchanged.",
            substring = true,
        ).assertIsDisplayed()
        compose.onNodeWithText("Make sure you have your backup.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Reset seed").performClick()
        assertEquals(listOf("cancel", "reset"), clicks)
    }

    @Test
    fun seedReset() {
        compose.setContent {
            TestTheme { SatochipSeedResetDialogContent(onClose = { clicks += "close" }, onSetUpSeed = { clicks += "setUp" }) }
        }
        compose.onNodeWithText("Seed reset").assertIsDisplayed()
        compose.onNodeWithText("The seed has been erased from your card. Your PIN is unchanged.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Set up a seed before using the card again.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Set up seed").performClick()
        assertEquals(listOf("close", "setUp"), clicks)
    }

    @Test
    fun factoryResetConfirmation() {
        factoryReset(Dialog.Confirm)
        compose.onNodeWithText("Factory reset Satochip?").assertIsDisplayed()
        compose.onNodeWithText("This permanently erases the seed, imported keys, PIN and all card settings.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Reset card").performClick()
        assertEquals(listOf("dismiss", "scan"), clicks)
    }

    @Test
    fun removeCardShowsTheRemainingScans() {
        factoryReset(Dialog.RemoveCard(2))
        compose.onNodeWithText("Remove your card").assertIsDisplayed()
        compose.onNodeWithText("2 reset scans remaining.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Then tap Continue to scan again.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("dismiss", "scan"), clicks)
    }

    @Test
    fun removeCardSingular() {
        factoryReset(Dialog.RemoveCard(1))
        compose.onNodeWithText("1 reset scan remaining.", substring = true).assertIsDisplayed()
    }

    @Test
    fun cardReset() {
        factoryReset(Dialog.Done)
        compose.onNodeWithText("Card reset").assertIsDisplayed()
        compose.onNodeWithText("Your Satochip is ready to set up again.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Set up card").performClick()
        assertEquals(listOf("dismiss", "setUp"), clicks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h480dp", fontScale = 2f)
    fun theButtonsStayVisibleOnASmallScreenWithLargeText() {
        compose.setContent {
            TestTheme { SatochipResetSeedConfirmDialog(onCancel = { clicks += "cancel" }, onReset = { clicks += "reset" }) }
        }
        compose.onNodeWithText("Reset seed").assertIsDisplayed().performClick()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        assertEquals(listOf("reset"), clicks)
    }

    @Test
    fun unavailable() {
        factoryReset(Dialog.Unavailable)
        compose.onNodeWithText("Factory reset is unavailable").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("dismiss"), clicks)
    }
}
