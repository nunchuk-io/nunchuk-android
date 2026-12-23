package com.nunchuk.android.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * A [Column] that fills the available height when its content fits and scrolls when it does not.
 *
 * Children can keep using `Modifier.weight(...)` (e.g. a `Spacer(Modifier.weight(1f))` that pushes
 * a footer to the bottom) and centred/bottom arrangements: while the content fits, the column is at
 * least as tall as the viewport, so the layout looks the same as a plain full-height [Column]. In a
 * short window (landscape phone, split screen, IME open) the weights collapse to zero and the
 * content scrolls instead of being clipped.
 *
 * [modifier] applies to the viewport (put `padding(innerPadding)` here); [contentModifier] applies to
 * the scrolling column (put horizontal padding here).
 */
@Composable
fun NcScrollableColumn(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val minHeight = if (constraints.hasBoundedHeight) maxHeight else Dp.Unspecified
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .heightIn(min = minHeight)
                .then(contentModifier),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}
