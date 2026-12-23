package com.nunchuk.android.wallet.personal.components.recover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.wallet.personal.R

/** Where opening an encrypted descriptor (BIP-138) stands. */
sealed interface Bip138RecoveryState {
    data class Opening(val checkedKeys: Int = 0, val totalKeys: Int = 0) : Bip138RecoveryState {
        /** 1-based number of the key being tried, for "Trying key n of total". */
        val currentKey: Int get() = (checkedKeys + 1).coerceAtMost(totalKeys)
    }

    data object NoMatchingKey : Bip138RecoveryState
    data class Recovered(val walletId: String) : Bip138RecoveryState
}

@Composable
internal fun Bip138RecoveryDialog(
    state: Bip138RecoveryState?,
    onCancel: () -> Unit,
    onAddKey: () -> Unit,
) {
    when (state) {
        is Bip138RecoveryState.Opening -> Dialog(
            onDismissRequest = onCancel,
            properties = DialogProperties(dismissOnClickOutside = false),
        ) {
            OpeningBackupContent(state = state, onCancel = onCancel)
        }

        Bip138RecoveryState.NoMatchingKey -> NcConfirmationDialog(
            title = stringResource(R.string.nc_encrypted_descriptor_cannot_open),
            message = stringResource(R.string.nc_encrypted_descriptor_no_key),
            positiveButtonText = stringResource(R.string.nc_add_key),
            negativeButtonText = stringResource(R.string.nc_cancel),
            isNegativeButtonOutlined = true,
            onPositiveClick = onAddKey,
            onDismiss = onCancel,
        )

        is Bip138RecoveryState.Recovered, null -> Unit
    }
}

@Composable
private fun OpeningBackupContent(
    state: Bip138RecoveryState.Opening,
    onCancel: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .background(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(12.dp),
            )
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.nc_encrypted_descriptor_opening),
            style = NunchukTheme.typography.title,
        )
        val barModifier = Modifier
            .padding(top = 24.dp)
            .clip(RoundedCornerShape(24.dp))
            .height(8.dp)
            .fillMaxWidth()
        val barColor = MaterialTheme.colorScheme.textPrimary
        val trackColor = colorResource(id = R.color.nc_bg_mid_gray)
        if (state.totalKeys > 0) {
            LinearProgressIndicator(
                progress = { state.currentKey.toFloat() / state.totalKeys },
                modifier = barModifier,
                color = barColor,
                trackColor = trackColor,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Text(
                modifier = Modifier.padding(top = 12.dp),
                text = stringResource(
                    R.string.nc_encrypted_descriptor_trying_key,
                    state.currentKey,
                    state.totalKeys,
                ),
                style = NunchukTheme.typography.body,
            )
        } else {
            LinearProgressIndicator(modifier = barModifier, color = barColor, trackColor = trackColor)
        }
        TextButton(
            modifier = Modifier
                .padding(top = 16.dp)
                .fillMaxWidth(),
            onClick = onCancel,
        ) {
            Text(
                text = stringResource(R.string.nc_cancel),
                style = NunchukTheme.typography.title,
                color = MaterialTheme.colorScheme.textPrimary,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun OpeningBackupContentPreview() {
    NunchukTheme {
        OpeningBackupContent(state = Bip138RecoveryState.Opening(checkedKeys = 1, totalKeys = 4))
    }
}
