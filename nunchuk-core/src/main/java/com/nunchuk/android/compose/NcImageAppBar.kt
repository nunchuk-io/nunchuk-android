/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

@file:OptIn(ExperimentalMaterial3Api::class)

package com.nunchuk.android.compose

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.nunchuk.android.core.R
import androidx.compose.ui.res.stringResource

@Composable
fun NcImageAppBar(
    modifier: Modifier = Modifier,
    @DrawableRes backgroundRes: Int,
    @DrawableRes backIconRes: Int = R.drawable.ic_back,
    onClosedClicked: (() -> Unit)? = null,
    title: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    contentScale: ContentScale = ContentScale.Crop,
    titleStyle: TextStyle = NunchukTheme.typography.titleSmall,
) {
    val onBackPressOwner = LocalOnBackPressedDispatcherOwner.current
    val defaultClosedClick = {
        onBackPressOwner?.onBackPressedDispatcher?.onBackPressed()
        Unit
    }
    val onClick = onClosedClicked ?: defaultClosedClick
    val imageMaxHeight = heroImageMaxHeight()
    Column(modifier = modifier) {
        Box {
            Image(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = imageMaxHeight),
                painter = painterResource(id = backgroundRes),
                contentScale = contentScale,
                contentDescription = stringResource(R.string.nc_cd_background),
            )
            CenterAlignedTopAppBar(title = {
                if (title != null) {
                    Text(
                        textAlign = TextAlign.Center,
                        text = title,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        style = titleStyle
                    )
                }
            }, navigationIcon = {
                IconButton(onClick = onClick) {
                    NcIcon(
                        painter = painterResource(id = backIconRes),
                        contentDescription = stringResource(R.string.nc_cd_back_icon)
                    )
                }
            }, actions = {
                CompositionLocalProvider(LocalContentColor provides colorResource(id = R.color.nc_text_primary)) {
                    actions()
                }
            },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent)
            )
        }
    }
}

@Preview
@Composable
fun NcImageAppBarPreview() {
    NcImageAppBar(
        backgroundRes = R.drawable.nc_bg_tap_signer_chip,
        title = "Est. time remaining: xx minutes",
    )
}

/**
 * Max height for a full-width hero illustration. The image scales with the window width, so in a
 * landscape window (phone rotated, tablet, desktop) it would grow taller than the window and push
 * every other element off-screen. Cap it to a share of the window height there; in portrait the
 * cap is [Dp.Unspecified] so the image keeps its natural size.
 */
@Composable
fun heroImageMaxHeight(fraction: Float = 0.35f): Dp {
    val configuration = LocalConfiguration.current
    val heightDp = configuration.screenHeightDp
    val widthDp = configuration.screenWidthDp
    return if (heightDp in 1..<widthDp) (heightDp * fraction).dp else Dp.Unspecified
}
