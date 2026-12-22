package com.nunchuk.android.main.addressreuse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.domain.data.BTC_AND_FIXED_PRECISION
import com.nunchuk.android.core.domain.data.CURRENT_DISPLAY_UNIT_TYPE
import com.nunchuk.android.core.domain.data.SAT
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.UnspentOutput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the reused-address list variants (light and dark) to `build/address-reuse-screens/` for
 * comparison with the design, and checks the CTAs each variant shows.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-xxhdpi")
class ReusedAddressesScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val defaultDisplayUnit = CURRENT_DISPLAY_UNIT_TYPE

    @Before
    fun setUp() {
        CURRENT_DISPLAY_UNIT_TYPE = SAT
    }

    @After
    fun tearDown() {
        CURRENT_DISPLAY_UNIT_TYPE = defaultDisplayUnit
    }

    private val outDir = File("build/address-reuse-screens").apply { mkdirs() }

    private fun capture(
        name: String,
        state: AddressReuseUiState,
        isDark: Boolean = false,
        onViewCoinDetail: (UnspentOutput) -> Unit = {},
        onDismissClicked: () -> Unit = {},
    ) {
        render(name, isDark) {
            ReusedAddressesContent(
                state = state,
                onViewCoinDetail = onViewCoinDetail,
                onDismissClicked = onDismissClicked,
            )
        }
    }

    private fun render(name: String, isDark: Boolean, content: @Composable () -> Unit) {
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

    private val multiple = AddressReuseUiState(addresses = previewAddresses, tags = previewTags, isLoaded = true)
    private val singleAddress = AddressReuseUiState(addresses = previewAddresses.drop(1), isLoaded = true)
    private val singleCoin = AddressReuseUiState(addresses = previewAddresses.take(1), isLoaded = true)

    @Test
    fun multipleAddresses() {
        var dismissed = 0
        capture("multiple-addresses", multiple, onDismissClicked = { dismissed++ })
        compose.onNodeWithText("These coins (1,250,000 sat total) are on addresses that received bitcoin more than once.").assertIsDisplayed()
        compose.onNodeWithText("Spent from").assertIsDisplayed()
        compose.onNodeWithText("Never spent from").assertIsDisplayed()
        compose.onNodeWithText("Move to new addresses").assertIsDisplayed()
        compose.onNodeWithText("Dismiss warning, I understand the risk").performClick()
        assertEquals(1, dismissed)
    }

    @Test fun multipleAddressesDark() = capture("multiple-addresses", multiple, isDark = true)

    @Test
    fun singleAddress() {
        capture("single-address", singleAddress)
        compose.onNodeWithText("These coins (750,000 sat total) are on an address that received bitcoin more than once.").assertIsDisplayed()
        compose.onNodeWithText("Move to a new address").assertIsDisplayed()
    }

    @Test
    fun introTotalFollowsBtcDisplayUnit() {
        CURRENT_DISPLAY_UNIT_TYPE = BTC_AND_FIXED_PRECISION
        val address = previewAddresses[1]
        val coins = List(5) { address.unspentOutputs.last().copy(vout = it, amount = Amount(1_000_000)) }
        capture("single-address-btc", singleAddress.copy(addresses = listOf(address.copy(unspentOutputs = coins))))
        compose.onNodeWithText("These coins (0.05000000 BTC total) are on an address that received bitcoin more than once.")
            .assertIsDisplayed()
    }

    @Test fun singleAddressDark() = capture("single-address", singleAddress, isDark = true)

    @Test
    fun timelockedCoinsShowNoTimeline() {
        // A miniscript wallet with an absolute timelock: every coin carries timelocks.
        val timelocked = previewAddresses.drop(1).map { address ->
            address.copy(unspentOutputs = address.unspentOutputs.map { it.copy(timelocks = listOf(1_943_000_000L)) })
        }
        capture("timelocked-coins", AddressReuseUiState(addresses = timelocked, isLoaded = true))
        compose.onAllNodesWithText("Timelock timeline", substring = true).assertCountEquals(0)
    }

    @Test
    fun singleCoin() {
        capture("single-coin", singleCoin)
        compose.onNodeWithText("This coin is on an address you’ve already spent from.").assertIsDisplayed()
    }

    @Test
    fun dismissedHidesDismiss() {
        capture("dismissed", multiple.copy(isDismissed = true))
        compose.onNodeWithText("Move to new addresses").assertIsDisplayed()
        compose.onAllNodesWithText("Dismiss warning, I understand the risk").assertCountEquals(0)
    }

    @Test
    fun empty() {
        capture("empty", AddressReuseUiState(isLoaded = true))
        compose.onNodeWithText("No reused addresses").assertIsDisplayed()
        compose.onAllNodesWithText("Move to new addresses").assertCountEquals(0)
    }

    @Test fun emptyDark() = capture("empty", AddressReuseUiState(isLoaded = true), isDark = true)

    /** AR-02L: the list with a locked coin, under the app's unlock prompt that Move shows. */
    @Test
    fun unlockPrompt() = renderUnlockPrompt(isDark = false)

    @Test
    fun unlockPromptDark() = renderUnlockPrompt(isDark = true)

    private fun renderUnlockPrompt(isDark: Boolean) {
        compose.activity.setTheme(com.nunchuk.android.widget.R.style.NunchukTheme)
        assertTrue(multiple.addresses.flatMap { it.unspentOutputs }.any { it.isLocked })
        compose.setContent {
            NunchukThemeContent(isDark = isDark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ReusedAddressesContent(state = multiple)
                }
            }
        }
        compose.waitForIdle()
        var yes = 0
        val dialog = compose.activity.showUnlockCoinsPrompt(onYes = { yes++ })
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        val content = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        content.draw(canvas)
        // The window dim the platform draws behind a dialog.
        canvas.drawColor(android.graphics.Color.argb(0x99, 0, 0, 0))
        val decor = dialog.window!!.decorView
        decor.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(content.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(content.height, android.view.View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, content.width, content.height)
        decor.draw(canvas)
        File(outDir, "unlock-prompt${if (isDark) "-dark" else ""}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val title = decor.findViewById<android.widget.TextView>(com.nunchuk.android.widget.R.id.title)
        val message = decor.findViewById<android.widget.TextView>(com.nunchuk.android.widget.R.id.message)
        assertEquals("Confirmation", title.text.toString())
        assertEquals(
            "The selected coins include locked coins. Would you like to unlock them to create the transaction?",
            message.text.toString(),
        )
        assertEquals("No", decor.findViewById<android.widget.TextView>(com.nunchuk.android.widget.R.id.btnNo).text.toString())
        decor.findViewById<android.view.View>(com.nunchuk.android.widget.R.id.btnYes).performClick()
        assertEquals(1, yes)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun loadError() {
        capture("load-error", AddressReuseUiState(isLoaded = true, loadError = "Something went wrong"))
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.onAllNodesWithText("No reused addresses").assertCountEquals(0)
    }

    @Test
    fun moveOptionSheet() {
        var consolidate = 0
        var separate = 0
        render("move-options", isDark = false) {
            MoveCoinsOptionContent(onConsolidateClicked = { consolidate++ }, onSeparateClicked = { separate++ })
        }
        compose.onNodeWithText("Select how to move the coins").assertIsDisplayed()
        compose.onNodeWithText("Lower fee, fewer transactions.").assertIsDisplayed()
        compose.onNodeWithText("More private. One migration transaction per reused address.").assertIsDisplayed()
        compose.onAllNodesWithText("Recommended").assertCountEquals(0)
        compose.onNodeWithText("Consolidate into 1 address").performClick()
        compose.onNodeWithText("Move to separate addresses").performClick()
        assertEquals(1, consolidate)
        assertEquals(1, separate)
    }

    @Test
    fun moveOptionSheetDark() = render("move-options", isDark = true) { MoveCoinsOptionContent() }
}
