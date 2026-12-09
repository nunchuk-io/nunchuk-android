package com.nunchuk.android.main.addressreuse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.coin.MODE_VIEW_DETAIL
import com.nunchuk.android.compose.coin.PreviewCoinCard
import com.nunchuk.android.compose.lightGray
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.compose.textSecondary
import com.nunchuk.android.core.util.truncatedAddress
import com.nunchuk.android.main.R
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.type.CoinStatus

@Composable
internal fun ReusedAddressesScreen(
    viewModel: AddressReuseViewModel,
    onClose: () -> Unit,
    onViewCoinDetail: (UnspentOutput) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReusedAddressesContent(
        state = state,
        onClose = onClose,
        onViewCoinDetail = onViewCoinDetail,
        onMoveClicked = viewModel::onMoveClicked,
        onDismissClicked = viewModel::onDismissClicked,
        onRetry = viewModel::loadReusedAddresses,
    )
    if (state.showMoveOptions) {
        MoveCoinsOptionSheet(
            onConsolidateClicked = viewModel::onConsolidateSelected,
            onSeparateClicked = viewModel::onSeparateSelected,
            onDismiss = viewModel::onMoveOptionsDismissed,
        )
    }
}

@Composable
internal fun ReusedAddressesContent(
    state: AddressReuseUiState,
    onClose: () -> Unit = {},
    onViewCoinDetail: (UnspentOutput) -> Unit = {},
    onMoveClicked: () -> Unit = {},
    onDismissClicked: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    Scaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcTopAppBar(
                title = stringResource(R.string.nc_address_reuse_title),
                textStyle = NunchukTheme.typography.titleLarge,
                isBack = false,
                onBackPress = onClose,
            )
        },
        bottomBar = {
            ReusedAddressesActions(
                state = state,
                onMoveClicked = onMoveClicked,
                onDismissClicked = onDismissClicked,
            )
        },
    ) { innerPadding ->
        when {
            state.loadError != null && state.addresses.isEmpty() -> ReusedAddressesLoadError(
                modifier = Modifier.padding(innerPadding),
                message = state.loadError,
                onRetry = onRetry,
            )

            state.isEmpty -> NoReusedAddresses(Modifier.padding(innerPadding))
            state.addresses.isNotEmpty() -> ReusedAddressList(
                modifier = Modifier.padding(innerPadding),
                state = state,
                onViewCoinDetail = onViewCoinDetail,
            )
        }
    }
}

@Composable
private fun ReusedAddressesActions(
    state: AddressReuseUiState,
    onMoveClicked: () -> Unit,
    onDismissClicked: () -> Unit,
) {
    if (!state.showMove) return
    Column(modifier = Modifier.padding(16.dp)) {
        NcPrimaryDarkButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = onMoveClicked,
        ) {
            Text(
                text = stringResource(
                    if (state.intro == ReusedAddressesIntro.MULTIPLE_ADDRESSES) {
                        R.string.nc_address_reuse_move_to_new_addresses
                    } else {
                        R.string.nc_address_reuse_move_to_new_address
                    }
                )
            )
        }
        if (state.showDismiss) {
            TextButton(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth(),
                onClick = onDismissClicked,
            ) {
                Text(
                    text = stringResource(R.string.nc_address_reuse_dismiss),
                    style = NunchukTheme.typography.title,
                    color = MaterialTheme.colorScheme.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun ReusedAddressList(
    modifier: Modifier,
    state: AddressReuseUiState,
    onViewCoinDetail: (UnspentOutput) -> Unit,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = "intro") {
            Text(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                text = stringResource(
                    when (state.intro) {
                        ReusedAddressesIntro.SINGLE_COIN -> R.string.nc_address_reuse_intro_single_coin
                        ReusedAddressesIntro.SINGLE_ADDRESS -> R.string.nc_address_reuse_intro_single_address
                        else -> R.string.nc_address_reuse_intro_multiple
                    }
                ),
                style = NunchukTheme.typography.body,
            )
        }
        state.addresses.forEach { address ->
            item(key = "address-${address.address}") {
                ReusedAddressHeader(address)
            }
            items(
                items = address.unspentOutputs,
                key = { "coin-${it.txid}:${it.vout}" },
            ) { output ->
                PreviewCoinCard(
                    output = output,
                    tags = state.tags,
                    mode = MODE_VIEW_DETAIL,
                    onViewCoinDetail = onViewCoinDetail,
                )
            }
        }
    }
}

@Composable
private fun ReusedAddressHeader(address: ReusedAddress) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.lightGray)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = address.address.truncatedAddress(),
            style = NunchukTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(
                if (address.hasSpent) R.string.nc_address_reuse_spent_from
                else R.string.nc_address_reuse_never_spent_from
            ),
            style = NunchukTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.textPrimary,
        )
    }
}

@Composable
private fun NoReusedAddresses(modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                modifier = Modifier.size(56.dp),
                painter = painterResource(R.drawable.ic_check_circle_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.textPrimary,
            )
            Text(
                modifier = Modifier.padding(top = 16.dp),
                text = stringResource(R.string.nc_address_reuse_empty_title),
                style = NunchukTheme.typography.title,
                textAlign = TextAlign.Center,
            )
            Text(
                modifier = Modifier.padding(top = 4.dp),
                text = stringResource(R.string.nc_address_reuse_empty_desc),
                style = NunchukTheme.typography.body,
                color = MaterialTheme.colorScheme.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ReusedAddressesLoadError(modifier: Modifier, message: String, onRetry: () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = NunchukTheme.typography.body,
                color = MaterialTheme.colorScheme.textSecondary,
                textAlign = TextAlign.Center,
            )
            TextButton(modifier = Modifier.padding(top = 8.dp), onClick = onRetry) {
                Text(
                    text = stringResource(R.string.nc_try_again),
                    style = NunchukTheme.typography.title,
                    color = MaterialTheme.colorScheme.textPrimary,
                )
            }
        }
    }
}

private fun previewCoin(amount: Long, time: Long, isChange: Boolean = false, isLocked: Boolean = false) =
    UnspentOutput(
        txid = "tx$amount",
        amount = Amount(amount),
        time = time,
        isChange = isChange,
        isLocked = isLocked,
        status = CoinStatus.CONFIRMED,
    )

internal val previewAddresses = listOf(
    ReusedAddress(
        address = "bc1qqx5e8fsd0j3ml7wk2tz9vyh4cgnr6pa8dq3ukx7m0s5le2ht9wfj49m2d",
        unspentOutputs = listOf(previewCoin(500_000, 1_795_538_400, isChange = true)),
        hasSpent = true,
    ),
    ReusedAddress(
        address = "bc1qw4ng8kd2fz6x0lq9hy3mr7ctp5ves8ja2ku0dx6gn3wl9tq7fmz44f7k",
        unspentOutputs = listOf(
            previewCoin(450_000, 1_796_206_440).copy(memo = "Withdrawal", tags = setOf(1)),
            previewCoin(300_000, 1_791_190_920, isLocked = true),
        ),
        hasSpent = false,
    ),
)

internal val previewTags = mapOf(1 to CoinTag(id = 1, name = "#kraken", color = "#B4DCFF"))

@PreviewLightDark
@Composable
private fun ReusedAddressesMultiplePreview() {
    NunchukTheme {
        ReusedAddressesContent(state = AddressReuseUiState(addresses = previewAddresses, tags = previewTags, isLoaded = true))
    }
}

@PreviewLightDark
@Composable
private fun ReusedAddressesSingleAddressPreview() {
    NunchukTheme {
        ReusedAddressesContent(state = AddressReuseUiState(addresses = previewAddresses.drop(1), isLoaded = true))
    }
}

@PreviewLightDark
@Composable
private fun ReusedAddressesSingleCoinPreview() {
    NunchukTheme {
        ReusedAddressesContent(state = AddressReuseUiState(addresses = previewAddresses.take(1), isLoaded = true))
    }
}

@PreviewLightDark
@Composable
private fun ReusedAddressesDismissedPreview() {
    NunchukTheme {
        ReusedAddressesContent(
            state = AddressReuseUiState(addresses = previewAddresses, isDismissed = true, isLoaded = true)
        )
    }
}

@PreviewLightDark
@Composable
private fun ReusedAddressesLoadErrorPreview() {
    NunchukTheme {
        ReusedAddressesContent(state = AddressReuseUiState(isLoaded = true, loadError = "Something went wrong"))
    }
}

@PreviewLightDark
@Composable
private fun NoReusedAddressesPreview() {
    NunchukTheme {
        ReusedAddressesContent(state = AddressReuseUiState(isLoaded = true))
    }
}
