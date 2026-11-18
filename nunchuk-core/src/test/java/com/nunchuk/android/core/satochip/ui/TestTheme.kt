package com.nunchuk.android.core.satochip.ui

import androidx.compose.runtime.Composable
import com.nunchuk.android.compose.NunchukThemeContent

/** `NunchukTheme` reads the theme mode through Hilt, which Robolectric tests do not set up. */
@Composable
internal fun TestTheme(isDark: Boolean = false, content: @Composable () -> Unit) =
    NunchukThemeContent(isDark = isDark, content = content)
