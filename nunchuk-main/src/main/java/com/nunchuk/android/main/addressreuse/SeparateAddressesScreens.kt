package com.nunchuk.android.main.addressreuse

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.HighlightMessageType
import com.nunchuk.android.compose.NcHintMessage
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcSpannedText
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.SpanIndicator
import com.nunchuk.android.compose.whisper
import com.nunchuk.android.core.util.ClickAbleText
import com.nunchuk.android.core.util.getBTCAmount
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.main.R
import com.nunchuk.android.main.rollover.RequiredTransactionsSummaryCard
import com.nunchuk.android.main.rollover.broadcast.RandomizeBroadcastCard
import com.nunchuk.android.main.rollover.preview.PreviewTransactionRow
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.usecase.addressreuse.SeparateTransactionsSummary

// Move to separate addresses: summary, review, before you continue.

@Composable
internal fun SeparateSummaryScreen(viewModel: AddressReuseViewModel, onContinueClicked: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.ensureSeparateDrafts() }
    SeparateSummaryContent(summary = state.separate.summary, onContinueClicked = onContinueClicked)
}

@Composable
internal fun SeparateSummaryContent(
    summary: SeparateTransactionsSummary?,
    onContinueClicked: () -> Unit = {},
) {
    Scaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcTopAppBar(
                title = stringResource(R.string.nc_coin_control),
                textStyle = NunchukTheme.typography.titleLarge,
            )
        },
        bottomBar = {
            Column(modifier = Modifier.padding(16.dp)) {
                NcHintMessage(
                    modifier = Modifier.fillMaxWidth(),
                    messages = listOf(ClickAbleText(content = stringResource(R.string.nc_coins_dust_limit_warning))),
                    type = HighlightMessageType.WARNING,
                )
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth(),
                    enabled = summary != null,
                    onClick = onContinueClicked,
                ) {
                    Text(text = stringResource(R.string.nc_continue))
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Image(painter = painterResource(R.drawable.ic_circle_coin_control), contentDescription = null)
            }
            Text(
                modifier = Modifier.padding(top = 16.dp),
                text = stringResource(R.string.nc_address_reuse_separate),
                style = NunchukTheme.typography.titleLarge,
            )
            Text(
                modifier = Modifier.padding(top = 16.dp),
                text = stringResource(R.string.nc_address_reuse_separate_summary_desc),
                style = NunchukTheme.typography.body,
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 24.dp),
                color = MaterialTheme.colorScheme.whisper,
                thickness = 1.dp,
            )
            if (summary != null) {
                RequiredTransactionsSummaryCard(numOfTxs = summary.count, totalFee = summary.totalFee)
            }
        }
    }
}

@Composable
internal fun SeparateReviewScreen(viewModel: AddressReuseViewModel, onConfirmClicked: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.ensureSeparateDrafts() }
    SeparateReviewContent(
        transactions = state.separate.transactions,
        totalFee = state.separate.summary?.totalFee ?: Amount.ZER0,
        onConfirmClicked = onConfirmClicked,
    )
}

@Composable
internal fun SeparateReviewContent(
    transactions: List<SeparateTransactionRow>,
    totalFee: Amount,
    onConfirmClicked: () -> Unit = {},
) {
    Scaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcTopAppBar(
                title = stringResource(R.string.nc_address_reuse_review_transactions),
                textStyle = NunchukTheme.typography.titleLarge,
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.nc_main_rollover_total_fee, totalFee.pureBTC().getBTCAmount()),
                    style = NunchukTheme.typography.titleSmall,
                )
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth(),
                    enabled = transactions.isNotEmpty(),
                    onClick = onConfirmClicked,
                ) {
                    Text(text = stringResource(R.string.nc_confirm_create_transactions))
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            item(key = "intro") {
                Text(
                    modifier = Modifier.padding(top = 16.dp),
                    text = stringResource(R.string.nc_main_rollover_following_transactions_created),
                    style = NunchukTheme.typography.body,
                )
            }
            itemsIndexed(transactions, key = { index, row -> "$index-${row.address}" }) { _, row ->
                Column {
                    PreviewTransactionRow(
                        address = row.address,
                        amount = row.amount,
                        fee = row.fee,
                        tags = row.tags,
                    )
                    HorizontalDivider(modifier = Modifier.padding(top = 24.dp))
                }
            }
        }
    }
}

@Composable
internal fun SeparateBroadcastScreen(viewModel: AddressReuseViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.ensureSeparateDrafts() }
    SeparateBroadcastContent(
        state = state.separate,
        canContinue = state.separate.summary != null || viewModel.hasPendingUpload,
        onRandomizeBroadcastChanged = viewModel::onRandomizeBroadcastChanged,
        onDaysChanged = viewModel::onBroadcastDaysChanged,
        onContinueClicked = viewModel::createSeparateTransactions,
    )
}

@Composable
internal fun SeparateBroadcastContent(
    state: SeparateUiState,
    canContinue: Boolean = true,
    onRandomizeBroadcastChanged: (Boolean) -> Unit = {},
    onDaysChanged: (Int) -> Unit = {},
    onContinueClicked: () -> Unit = {},
) {
    Scaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcTopAppBar(
                title = stringResource(R.string.nc_main_rollover_before_you_continue),
                textStyle = NunchukTheme.typography.titleLarge,
            )
        },
        bottomBar = {
            Column(modifier = Modifier.padding(16.dp)) {
                NcHintMessage(
                    modifier = Modifier.fillMaxWidth(),
                    messages = listOf(
                        ClickAbleText(content = stringResource(R.string.nc_address_reuse_broadcast_privacy_warning))
                    ),
                    type = HighlightMessageType.WARNING,
                )
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth(),
                    enabled = canContinue,
                    onClick = onContinueClicked,
                ) {
                    Text(text = stringResource(R.string.nc_text_continue))
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Image(painter = painterResource(R.drawable.ic_circle_notification), contentDescription = null)
            }
            NcSpannedText(
                modifier = Modifier.padding(top = 16.dp),
                text = stringResource(R.string.nc_address_reuse_broadcast_notification),
                baseStyle = NunchukTheme.typography.body,
                styles = mapOf(SpanIndicator('A') to SpanStyle(fontWeight = FontWeight.Bold)),
            )
            if (state.isAssisted) {
                RandomizeBroadcastCard(
                    modifier = Modifier.padding(top = 24.dp),
                    randomizeBroadcast = state.randomizeBroadcast,
                    days = state.days,
                    onRandomizeBroadcastChanged = onRandomizeBroadcastChanged,
                    onDaysChanged = onDaysChanged,
                )
            }
        }
    }
}

internal val previewSeparateRows = listOf(
    SeparateTransactionRow(
        address = "bc1qqx5e8fsd0j3ml7wk2tz9vyh4cgnr6pa8dq3ukx7m0s5le2ht9wfj4vny6r",
        amount = Amount(748_500),
        fee = Amount(1_500),
        tags = mapOf(
            1 to CoinTag(id = 1, name = "#kraken", color = "#A7F0BA"),
            2 to CoinTag(id = 2, name = "#kyc", color = "#FDEBD2"),
        ),
    ),
    SeparateTransactionRow(
        address = "bc1qw4ng8kd2fz6x0lq9hy3mr7ctp5ves8ja2ku0dx6gn3wl9tq7fmz4hr8cy5",
        amount = Amount(498_900),
        fee = Amount(1_100),
    ),
)

internal val previewSeparateSummary = SeparateTransactionsSummary(
    count = 2,
    totalFee = Amount(2_600),
    totalAmount = Amount(1_250_000),
)

@PreviewLightDark
@Composable
private fun SeparateSummaryPreview() {
    NunchukTheme { SeparateSummaryContent(summary = previewSeparateSummary) }
}

@PreviewLightDark
@Composable
private fun SeparateReviewPreview() {
    NunchukTheme { SeparateReviewContent(transactions = previewSeparateRows, totalFee = Amount(2_600)) }
}

@PreviewLightDark
@Composable
private fun SeparateBroadcastAssistedPreview() {
    NunchukTheme { SeparateBroadcastContent(state = SeparateUiState(isAssisted = true)) }
}

@PreviewLightDark
@Composable
private fun SeparateBroadcastFreePreview() {
    NunchukTheme { SeparateBroadcastContent(state = SeparateUiState(isAssisted = false)) }
}
