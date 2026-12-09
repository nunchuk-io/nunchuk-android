package com.nunchuk.android.main.addressreuse

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.nunchuk.android.model.UnspentOutput
import kotlinx.serialization.Serializable

@Serializable
internal data object ReusedAddressesRoute

internal fun NavGraphBuilder.reusedAddresses(
    viewModel: AddressReuseViewModel,
    onClose: () -> Unit,
    onViewCoinDetail: (UnspentOutput) -> Unit,
) {
    composable<ReusedAddressesRoute> {
        ReusedAddressesScreen(
            viewModel = viewModel,
            onClose = onClose,
            onViewCoinDetail = onViewCoinDetail,
        )
    }
}
