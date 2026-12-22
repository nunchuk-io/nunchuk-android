package com.nunchuk.android.wallet.components.coin.search

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NunchukThemeContent
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.type.CoinStatus
import com.nunchuk.android.wallet.components.coin.component.SelectCoinCreateTransactionBottomBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the Customize coin selection on reused coins (AR-03k, light and dark) to
 * `build/reused-coin-screens/` and checks the address checkboxes and the bottom bar.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w375dp-h812dp-xxhdpi")
class ReusedCoinSelectionScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/reused-coin-screens").apply { mkdirs() }

    private val addrA = "tb1qa0000000000000000000000000000000009m2d"
    private val addrB = "tb1qb0000000000000000000000000000000007h3p"
    private val addrC = "tb1qc0000000000000000000000000000000004f7k"
    private val a1 = coin("a1", addrA, 500_000, 1_795_538_400, isChange = true)
    private val b1 = coin("b1", addrB, 200_000, 1_789_928_100)
    private val c1 = coin("c1", addrC, 450_000, 1_796_134_440, tags = setOf(1, 2), memo = "Withdrawal from Kraken")
    private val c2 = coin("c2", addrC, 300_000, 1_796_000_000)
    private val coins = listOf(a1, b1, c1, c2)
    private val scope = ReusedCoinScope(coins = coins, spentFromAddresses = listOf(addrA, addrB))
    private val tags = mapOf(
        1 to CoinTag(id = 1, name = "#kraken", color = "#B4DCFF"),
        2 to CoinTag(id = 2, name = "#kyc", color = "#FFD95A"),
    )

    @Composable
    private fun Selection(
        initial: Set<UnspentOutput>,
        skipMinimumAmount: Boolean,
        amount: Amount,
        onSelection: (Set<UnspentOutput>) -> Unit = {},
        onUse: () -> Unit = {},
    ) {
        var selected by remember { mutableStateOf(initial) }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ReusedCoinGroupedList(
                    coins = coins,
                    scope = scope,
                    selectedCoins = selected,
                    tags = tags,
                    reusedAddresses = coins.mapTo(HashSet()) { it.address },
                    onToggleAddress = { group -> selected = selected.toggleGroup(group).also(onSelection) },
                    onSelectCoin = { coin, isSelected ->
                        selected = selected.toggleCoin(coin, isSelected).also(onSelection)
                    },
                )
            }
            SelectCoinCreateTransactionBottomBar(
                amount = amount,
                selectedCoin = selected,
                skipMinimumAmount = skipMinimumAmount,
                onUseCoinClicked = onUse,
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

    @Test
    fun groupedSelectionLight() = groupedSelection(isDark = false)

    @Test
    fun groupedSelectionDark() = groupedSelection(isDark = true)

    private fun groupedSelection(isDark: Boolean) {
        render("ar-03k-grouped", isDark) {
            Selection(initial = setOf(a1, c1), skipMinimumAmount = true, amount = Amount(1_450_000))
        }
        compose.onAllNodesWithText("Spent from").assertCountEquals(2)
        compose.onNodeWithText("Never spent from").assertExists()
        // Like every coin list except the Reused addresses screen, each coin carries the "Reused" badge.
        compose.onAllNodesWithText("Reused", useUnmergedTree = true).assertCountEquals(coins.size)
        compose.onAllNodesWithText("Please select at least", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Use selected coins").assertIsEnabled()
    }

    @Test
    fun tickingAddressesAndCoins() {
        var selection = emptySet<UnspentOutput>()
        var used = 0
        render("ar-03k-toggle", isDark = false) {
            Selection(
                initial = setOf(a1, c1),
                skipMinimumAmount = true,
                amount = Amount(1_450_000),
                onSelection = { selection = it },
                onUse = { used++ },
            )
        }
        // Toggleables in order: header A, a1, header B, b1, header C, c1, ...
        val toggles = compose.onAllNodes(isToggleable())
        toggles[4].assertIsDisplayed().performClick() // partial address C -> all of C
        assertEquals(setOf(a1, c1, c2), selection)
        toggles[0].performClick() // full address A -> cleared
        assertEquals(setOf(c1, c2), selection)
        toggles[3].performClick() // single coin b1 -> its address becomes full
        assertEquals(setOf(b1, c1, c2), selection)
        toggles[2].assertIsOn()
        toggles[5].performClick() // untick c1 -> address C partial
        assertEquals(setOf(b1, c2), selection)
        toggles[4].assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
        compose.onNodeWithText("500,000 sat selected", substring = true).assertExists()
        compose.onNodeWithText("Use selected coins").performClick()
        assertEquals(1, used)
    }

    @Test
    fun emptySelectionDisablesUse() {
        render("ar-03k-empty", isDark = false) {
            Selection(initial = emptySet(), skipMinimumAmount = true, amount = Amount(1_450_000))
        }
        compose.onNodeWithText("Use selected coins").assertIsNotEnabled()
    }

    @Test
    fun normalModeKeepsMinimumAmount() {
        render("normal-customize-bottom-bar", isDark = false) {
            Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                SelectCoinCreateTransactionBottomBar(amount = Amount(1_000_000), selectedCoin = setOf(b1))
            }
        }
        compose.onNodeWithText("Please select at least", substring = true).assertExists()
        compose.onNodeWithText("Use selected coins").assertIsNotEnabled()
    }

    private fun coin(
        txid: String,
        address: String,
        amount: Long,
        time: Long,
        isChange: Boolean = false,
        tags: Set<Int> = emptySet(),
        memo: String = "",
    ) = UnspentOutput(
        txid = txid,
        vout = 0,
        address = address,
        amount = Amount(amount),
        time = time,
        isChange = isChange,
        tags = tags,
        memo = memo,
        status = CoinStatus.CONFIRMED,
    )
}
