package com.nunchuk.android.compose.miniscript

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.nunchuk.android.core.R
import com.nunchuk.android.core.appearance.ThemeEntrypoint
import com.nunchuk.android.model.ThemeMode
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w375dp-h812dp")
class EditTimelockContentTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        // NunchukTheme reads the theme mode from the Hilt graph, which a unit test has none of.
        val entrypoint = mockk<ThemeEntrypoint>()
        every { entrypoint.provideThemeManager().mode } returns MutableStateFlow(ThemeMode.Light)
        mockkStatic(EntryPointAccessors::class)
        every { EntryPointAccessors.fromApplication(any(), ThemeEntrypoint::class.java) } returns entrypoint
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun `a typed block height survives recreation`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { EditTimelockContent() }
        click(R.string.nc_miniscript_block_height)
        compose.onNodeWithText(DEFAULT_BLOCKS).performScrollTo().performTextReplacement("10000")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("10,000").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `changing the unit still sets its default`() {
        compose.setContent { EditTimelockContent() }

        click(R.string.nc_miniscript_block_height)

        compose.onNodeWithText(DEFAULT_BLOCKS).performScrollTo().assertIsDisplayed()
    }

    private fun click(textId: Int) =
        compose.onNodeWithText(compose.activity.getString(textId)).performScrollTo().performClick()

    private companion object {
        const val DEFAULT_BLOCKS = "4,320"
    }
}
