package com.nunchuk.android.main.addressreuse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.textSecondary
import com.nunchuk.android.main.R
import kotlinx.coroutines.launch

/** How the coins on reused addresses are moved (AR-03), shown when they sit on 2+ addresses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveCoinsOptionSheet(
    onConsolidateClicked: () -> Unit,
    onSeparateClicked: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }
    ModalBottomSheet(
        containerColor = MaterialTheme.colorScheme.background,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
    ) {
        MoveCoinsOptionContent(
            onConsolidateClicked = { hideThen(onConsolidateClicked) },
            onSeparateClicked = { hideThen(onSeparateClicked) },
        )
    }
}

@Composable
internal fun MoveCoinsOptionContent(
    onConsolidateClicked: () -> Unit = {},
    onSeparateClicked: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            text = stringResource(R.string.nc_address_reuse_move_options_title),
            style = NunchukTheme.typography.title,
        )
        MoveCoinsOption(
            title = stringResource(R.string.nc_address_reuse_consolidate),
            description = stringResource(R.string.nc_address_reuse_consolidate_desc),
            onClick = onConsolidateClicked,
        )
        MoveCoinsOption(
            title = stringResource(R.string.nc_address_reuse_separate),
            description = stringResource(R.string.nc_address_reuse_separate_desc),
            onClick = onSeparateClicked,
        )
    }
}

@Composable
private fun MoveCoinsOption(title: String, description: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(text = title, style = NunchukTheme.typography.body)
        Text(
            modifier = Modifier.padding(top = 4.dp),
            text = description,
            style = NunchukTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.textSecondary,
        )
    }
}

@PreviewLightDark
@Composable
private fun MoveCoinsOptionContentPreview() {
    NunchukTheme {
        MoveCoinsOptionContent()
    }
}
