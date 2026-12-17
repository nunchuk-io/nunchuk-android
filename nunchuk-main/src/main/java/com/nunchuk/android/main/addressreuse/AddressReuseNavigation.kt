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

@Serializable
internal data object SeparateSummaryRoute

@Serializable
internal data object SeparateReviewRoute

@Serializable
internal data object SeparateBroadcastRoute

/** Move to separate addresses: summary → (signing path, fee screen in the host) → review → broadcast. */
internal fun NavGraphBuilder.separateAddresses(
    viewModel: AddressReuseViewModel,
    onSummaryContinue: () -> Unit,
    onReviewConfirmed: () -> Unit,
) {
    composable<SeparateSummaryRoute> {
        SeparateSummaryScreen(viewModel = viewModel, onContinueClicked = onSummaryContinue)
    }
    composable<SeparateReviewRoute> {
        SeparateReviewScreen(viewModel = viewModel, onConfirmClicked = onReviewConfirmed)
    }
    composable<SeparateBroadcastRoute> {
        SeparateBroadcastScreen(viewModel = viewModel)
    }
}
