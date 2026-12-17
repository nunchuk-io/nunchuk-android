package com.nunchuk.android.wallet.components.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.wallet.R

/** Warns that some coins sit on reused addresses; "View coins" opens the reused-address list. */
@Composable
internal fun AddressReuseWarningBanner(
    isVisible: Boolean,
    onViewCoins: () -> Unit,
) {
    if (!isVisible) return
    BannerBase(
        iconRes = R.drawable.ic_warning_outline,
        tint = BannerTint.Beeswax,
        text = stringResource(R.string.nc_address_reuse_banner),
        actionLabel = stringResource(R.string.nc_view_coins),
        onClick = onViewCoins,
    )
}

@PreviewLightDark
@Composable
private fun AddressReuseWarningBannerPreview() {
    NunchukTheme {
        AddressReuseWarningBanner(isVisible = true, onViewCoins = {})
    }
}
