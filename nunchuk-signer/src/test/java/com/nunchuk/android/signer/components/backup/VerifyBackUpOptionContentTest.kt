package com.nunchuk.android.signer.components.backup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.nunchuk.android.core.appearance.ThemeEntrypoint
import com.nunchuk.android.model.ThemeMode
import com.nunchuk.android.signer.R
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VerifyBackUpOptionContentTest {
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
    @Config(qualifiers = "w375dp-h812dp")
    fun `every option can be picked in portrait`() = pickLastOption()

    @Test
    @Config(qualifiers = "w812dp-h375dp-land")
    fun `every option can be picked in a short window`() = pickLastOption()

    private fun pickLastOption() {
        var picked: BackUpOption? = null
        compose.setContent {
            VerifyBackUpOptionContent(options = BACKUP_OPTIONS, onContinueClicked = { picked = it })
        }

        compose.onNodeWithText(compose.activity.getString(R.string.nc_skip_verification))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.nc_text_continue))
            .performScrollTo()
            .performClick()

        assertEquals(BackUpOptionType.SKIP, picked?.type)
    }
}
