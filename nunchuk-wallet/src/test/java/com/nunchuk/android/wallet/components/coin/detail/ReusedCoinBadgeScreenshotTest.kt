package com.nunchuk.android.wallet.components.coin.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.compose.coin.MODE_VIEW_ONLY
import com.nunchuk.android.compose.coin.PreviewCoinCard
import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.type.CoinStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the "Reused" badge on the coin card (AR-00) and in Coin details (AR-00c), light and
 * dark, to build/reused-coin-screens, and checks which coins get it and that badges wrap.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-xxhdpi")
class ReusedCoinBadgeScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/reused-coin-screens").apply { mkdirs() }

    private val reused = "tb1qreused0000000000000000000000000000009m2d"
    private val tags = mapOf(
        1 to CoinTag(id = 1, name = "#kraken", color = "#B4DCFF"),
        2 to CoinTag(id = 2, name = "#kyc", color = "#FDD95C"),
    )
    private val coins = listOf(
        coin("a", "tb1qfresh", 100_000, 1_796_800_000),
        coin("b", reused, 450_000, 1_796_200_000, tags = setOf(1, 2), memo = "Withdrawal from Kraken"),
        coin("c", reused, 500_000, 1_795_538_400, isChange = true, isLocked = true, scheduled = true),
        coin("d", reused, 300_000, 1_791_000_000),
        coin("e", reused, 200_000, 1_789_000_000),
    )
    private val worstCase = coins[2]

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

    @Composable
    private fun CoinList() {
        Column(Modifier.fillMaxSize()) {
            coins.forEach { coin ->
                PreviewCoinCard(output = coin, tags = tags, isReused = coin.isOnReusedAddress(setOf(reused)))
            }
        }
    }

    @Test
    fun viewCoinsLight() = viewCoins(isDark = false)

    @Test
    fun viewCoinsDark() = viewCoins(isDark = true)

    private fun viewCoins(isDark: Boolean) {
        render("ar-00-view-coins", isDark) { CoinList() }
        // Every coin on the reused address, and only those, gets the badge.
        compose.onAllNodesWithText("Reused").assertCountEquals(4)
        // Worst case on one line at 375dp: Change, Reused, lock, schedule after the amount.
        val change = compose.onNodeWithText("Change", useUnmergedTree = true).getBoundsInRoot()
        val badges = compose.onAllNodesWithText("Reused", useUnmergedTree = true)
        val worstReused = badges[1].getBoundsInRoot()
        assertEquals(change.top.value, worstReused.top.value, 2f)
        assertTrue(worstReused.left > change.right)
        val lock = compose.onNodeWithContentDescription("Lock", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(lock.left > worstReused.right)
    }

    @Test
    fun cardBadgesWrapWhenNarrow() {
        render("card-narrow-wrap", isDark = false) {
            PreviewCoinCard(modifier = Modifier.width(240.dp), output = worstCase, tags = tags, isReused = true)
        }
        val amount = compose.onNodeWithText("500,000", substring = true, useUnmergedTree = true).getBoundsInRoot()
        val lock = compose.onNodeWithContentDescription("Lock", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("badges wrap below the amount", lock.top >= amount.bottom)
    }

    @Test
    fun viewOnlyCardKeepsTheBadgeButHidesChange() {
        render("card-view-only", isDark = false) {
            PreviewCoinCard(output = worstCase, tags = tags, isReused = true, mode = MODE_VIEW_ONLY)
        }
        compose.onAllNodesWithText("Reused").assertCountEquals(1)
        compose.onAllNodesWithText("Change").assertCountEquals(0)
    }

    @Test
    fun coinDetailsLight() = coinDetails(isDark = false)

    @Test
    fun coinDetailsDark() = coinDetails(isDark = true)

    private fun coinDetails(isDark: Boolean) {
        render("ar-00c-coin-details", isDark) { CoinDetailContent(output = worstCase, isReused = true) }
        val change = compose.onNodeWithText("Change", useUnmergedTree = true).getBoundsInRoot()
        val reusedBadge = compose.onNodeWithText("Reused address", useUnmergedTree = true).getBoundsInRoot()
        val locked = compose.onNodeWithText("Locked", useUnmergedTree = true).getBoundsInRoot()
        val scheduled = compose.onNodeWithText("Scheduled transaction", useUnmergedTree = true).getBoundsInRoot()
        // Change, Reused address, Locked on the first line; Scheduled transaction wraps to the second.
        assertEquals(change.top.value, reusedBadge.top.value, 2f)
        assertEquals(change.top.value, locked.top.value, 2f)
        assertTrue(reusedBadge.left > change.right && locked.left > reusedBadge.right)
        assertTrue("scheduled badge wraps", scheduled.top > change.bottom)
    }

    @Test
    fun coinDetailsWithoutReuseHasNoBadge() {
        render("coin-details-not-reused", isDark = false) { CoinDetailContent(output = worstCase, isReused = false) }
        compose.onAllNodesWithText("Reused address").assertCountEquals(0)
        compose.onNodeWithText("Locked").assertExists()
    }

    private fun coin(
        txid: String,
        address: String,
        amount: Long,
        time: Long,
        isChange: Boolean = false,
        isLocked: Boolean = false,
        scheduled: Boolean = false,
        tags: Set<Int> = emptySet(),
        memo: String = "",
    ) = UnspentOutput(
        txid = txid,
        vout = 0,
        address = address,
        amount = Amount(amount),
        time = time,
        isChange = isChange,
        isLocked = isLocked,
        scheduleTime = if (scheduled) 1_795_538_400_000L else 0L,
        tags = tags,
        memo = memo,
        // UnspentOutput defaults to SPENT, which never gets the badge.
        status = CoinStatus.CONFIRMED,
    )
}
