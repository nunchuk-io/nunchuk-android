package com.nunchuk.android.main.addressreuse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.model.Amount
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the "Move to separate addresses" screens (summary, review, broadcast assisted and free) to
 * `build/address-reuse-screens/` for comparison with the design, and checks their copy and CTAs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-xxhdpi")
class SeparateAddressesScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/address-reuse-screens").apply { mkdirs() }

    private fun render(name: String, isDark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            NunchukThemeContent(isDark = isDark) {
                Surface(color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.waitForIdle()
        val view = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(outDir, "$name${if (isDark) "-dark" else ""}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun summary() {
        var continued = 0
        render("ar-03e-separate-summary") {
            SeparateSummaryContent(summary = previewSeparateSummary, onContinueClicked = { continued++ })
        }
        compose.onNodeWithText("Coin control").assertIsDisplayed()
        compose.onNodeWithText("Move to separate addresses").assertIsDisplayed()
        compose.onNodeWithText("Required transactions").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Total estimated fees").assertIsDisplayed()
        compose.onNodeWithText("2,600 sat").assertIsDisplayed()
        compose.onNodeWithText(
            "Coins with very small values (e.g., below the dust limit) may still require consolidation."
        ).assertIsDisplayed()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1, continued)
    }

    @Test
    fun summaryDark() {
        render("ar-03e-separate-summary", isDark = true) { SeparateSummaryContent(summary = previewSeparateSummary) }
    }

    @Test
    fun summaryWithoutDraftDisablesContinue() {
        render("ar-03e-separate-summary-loading") { SeparateSummaryContent(summary = null) }
        compose.onNodeWithText("Continue").assertIsNotEnabled()
    }

    @Test
    fun review() {
        var confirmed = 0
        render("ar-03b-review-transactions") {
            SeparateReviewContent(
                transactions = previewSeparateRows,
                totalFee = Amount(2_600),
                onConfirmClicked = { confirmed++ },
            )
        }
        compose.onNodeWithText("Review transactions").assertIsDisplayed()
        compose.onNodeWithText("The following transactions will be created.").assertIsDisplayed()
        compose.onNodeWithText(previewSeparateRows[0].address).assertIsDisplayed()
        compose.onNodeWithText(previewSeparateRows[1].address).assertIsDisplayed()
        compose.onNodeWithText("748,500 sat").assertIsDisplayed()
        compose.onNodeWithText("1,100 sat").assertIsDisplayed()
        compose.onNodeWithText("Total fee: 2,600 sat").assertIsDisplayed()
        compose.onNodeWithText("Confirm and create transactions").performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun reviewDark() {
        render("ar-03b-review-transactions", isDark = true) {
            SeparateReviewContent(transactions = previewSeparateRows, totalFee = Amount(2_600))
        }
    }

    @Test
    fun broadcastAssisted() {
        var toggled: Boolean? = null
        var continued = 0
        render("ar-03h-before-you-continue") {
            SeparateBroadcastContent(
                state = SeparateUiState(isAssisted = true),
                onRandomizeBroadcastChanged = { toggled = it },
                onContinueClicked = { continued++ },
            )
        }
        compose.onNodeWithText("Before you continue").assertIsDisplayed()
        compose.onNodeWithText("Automatically randomize broadcast").assertIsDisplayed()
        compose.onNodeWithText("Broadcast transactions within:").assertIsDisplayed()
        compose.onNodeWithText("4 days").assertIsDisplayed()
        compose.onNodeWithText(
            "Broadcasting the transactions at the same time might allow someone to link those transactions and damage your privacy."
        ).assertIsDisplayed()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1, continued)
        assertEquals(null, toggled)
    }

    @Test
    fun broadcastAssistedDark() {
        render("ar-03h-before-you-continue", isDark = true) {
            SeparateBroadcastContent(state = SeparateUiState(isAssisted = true))
        }
    }

    @Test
    fun broadcastFree() {
        render("ar-03h-free-before-you-continue") {
            SeparateBroadcastContent(state = SeparateUiState(isAssisted = false))
        }
        compose.onNodeWithText("Before you continue").assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodesWithTextCount("Automatically randomize broadcast"),
        )
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
