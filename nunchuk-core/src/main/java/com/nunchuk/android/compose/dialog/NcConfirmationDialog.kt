package com.nunchuk.android.compose.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nunchuk.android.compose.NcOutlineButton
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcSpannedText
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.SpanIndicator
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.R

@Composable
fun NcConfirmationDialog(
    message: String,
    title: String = stringResource(id = R.string.nc_confirmation),
    positiveButtonText: String = stringResource(id = R.string.nc_text_yes),
    negativeButtonText: String = stringResource(id = R.string.nc_text_no),
    isPositiveButtonWrapContent: Boolean = false,
    isNegativeButtonOutlined: Boolean = false,
    onPositiveClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.background,
                    shape = RoundedCornerShape(24.dp)
                )
                .fillMaxWidth()
                .padding(24.dp),
        ) {
            Text(
                modifier = Modifier.align(CenterHorizontally),
                text = title,
                style = NunchukTheme.typography.title,
                fontWeight = FontWeight.Bold
            )
            NcSpannedText(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth(),
                text = message,
                baseStyle = NunchukTheme.typography.body,
                textAlign = TextAlign.Center,
                styles = mapOf(SpanIndicator('B') to SpanStyle(fontWeight = FontWeight.Bold))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
            ) {
                if (isNegativeButtonOutlined) {
                    NcOutlineButton(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp),
                        onClick = onDismiss
                    ) {
                        Text(text = negativeButtonText)
                    }
                } else {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    ) {
                        Text(
                            text = negativeButtonText,
                            style = NunchukTheme.typography.title,
                            color = MaterialTheme.colorScheme.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                NcPrimaryDarkButton(
                    modifier = if (isPositiveButtonWrapContent) {
                        Modifier.padding(start = 12.dp)
                    } else {
                        Modifier.weight(1f)
                    },
                    onClick = onPositiveClick
                ) {
                    Text(
                        text = positiveButtonText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun NcDialogPreview() {
    NunchukTheme {
        NcConfirmationDialog(
            message = "Are you sure you want to delete this recurring payment?",
            onPositiveClick = {},
            onDismiss = {}
        )
    }
}
