package com.nunchuk.android.core.satochip.ui

import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcPasswordTextField
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.R
import com.nunchuk.android.core.satochip.SatochipPinValidator

internal const val SATOCHIP_PIN_FIELD_TAG = "satochip_pin_field"

/**
 * Renders the PIN dialogs of [controller] (Enter PIN, wrong PIN, PIN blocked). Put it in every
 * screen that starts a Satochip action. [onResetCard] is the "Reset card…" action of the blocked
 * dialog, shown only when the card can be factory reset.
 */
@Composable
fun SatochipNfcDialogs(
    controller: SatochipNfcController,
    onResetCard: (() -> Unit)? = null,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    when (val dialog = state.pinDialog) {
        SatochipNfcController.PinDialog.Hidden -> Unit
        is SatochipNfcController.PinDialog.Enter -> SatochipPinDialog(
            remainingAttempts = dialog.remainingAttempts,
            onConfirm = { controller.confirmPin(it) },
            onCancel = controller::cancelPin,
        )

        is SatochipNfcController.PinDialog.Blocked -> SatochipPinBlockedDialog(
            resetSupported = dialog.resetSupported,
            showResetAction = onResetCard != null,
            onClose = controller::dismissBlockedDialog,
            onResetCard = {
                controller.dismissBlockedDialog()
                onResetCard?.invoke()
            },
        )
    }
}

/** "Enter PIN" dialog. [remainingAttempts] (after a wrong PIN) shows the error above the field. */
@Composable
fun SatochipPinDialog(
    remainingAttempts: Int? = null,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(dismissOnClickOutside = false)) {
        ExcludeFromAutofill()
        SatochipPinDialogContent(remainingAttempts = remainingAttempts, onConfirm = onConfirm, onCancel = onCancel)
    }
}

/**
 * Keeps the autofill service away from this window: the card PIN field is a password field, so
 * Google Autofill offered the account's saved password for it and could save the card PIN.
 */
@Composable
internal fun ExcludeFromAutofill() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val view = LocalView.current
    DisposableEffect(view) {
        val root = view.rootView
        val previous = root.importantForAutofill
        root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        onDispose { root.importantForAutofill = previous }
    }
}

@Composable
internal fun SatochipPinDialogContent(
    remainingAttempts: Int? = null,
    initialPin: String = "",
    requestFocus: Boolean = true,
    onConfirm: (String) -> Unit = {},
    onCancel: () -> Unit = {},
) {
    // Not saveable: the PIN must not end up in the saved instance state.
    var pin by remember { mutableStateOf(initialPin) }
    val isValid = SatochipPinValidator.isValidPin(pin)
    val focusRequester = remember { FocusRequester() }
    SatochipDialogCard {
        SatochipDialogTitle(stringResource(R.string.nc_enter_pin))
        remainingAttempts?.let {
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                text = satochipIncorrectPinMessage(it),
                style = NunchukTheme.typography.body,
                color = colorResource(R.color.nc_orange_color),
                textAlign = TextAlign.Center,
            )
        }
        NcPasswordTextField(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .focusRequester(focusRequester)
                .testTag(SATOCHIP_PIN_FIELD_TAG),
            title = "",
            value = pin,
            singleLine = true,
            maxLines = 1,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (isValid) onConfirm(pin) }),
            // Kept as typed (or pasted): an overlong PIN disables Confirm rather than being cut.
            onValueChange = { pin = it },
        )
        SatochipDialogButtons(
            negativeText = stringResource(R.string.nc_text_cancel),
            onNegative = onCancel,
            positiveText = stringResource(R.string.nc_text_confirm),
            positiveEnabled = isValid,
            onPositive = { onConfirm(pin) },
        )
    }
    if (requestFocus) {
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }
}

/**
 * "PIN blocked". [resetSupported] (the card capability) picks the copy; "Reset card…" is offered
 * when the card supports it and [showResetAction], otherwise only "Close".
 */
@Composable
fun SatochipPinBlockedDialog(
    resetSupported: Boolean,
    showResetAction: Boolean = true,
    onClose: () -> Unit,
    onResetCard: () -> Unit = {},
) {
    Dialog(onDismissRequest = onClose) {
        SatochipPinBlockedDialogContent(
            resetSupported = resetSupported,
            showResetAction = showResetAction,
            onClose = onClose,
            onResetCard = onResetCard,
        )
    }
}

@Composable
internal fun SatochipPinBlockedDialogContent(
    resetSupported: Boolean,
    showResetAction: Boolean = true,
    onClose: () -> Unit = {},
    onResetCard: () -> Unit = {},
) {
    SatochipDialogCard {
        SatochipDialogTitle(stringResource(R.string.nc_satochip_pin_blocked))
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            text = stringResource(
                if (resetSupported) R.string.nc_satochip_pin_blocked_reset_desc else R.string.nc_satochip_pin_blocked_no_reset_desc
            ),
            style = NunchukTheme.typography.body,
            textAlign = TextAlign.Center,
        )
        if (resetSupported && showResetAction) {
            SatochipDialogButtons(
                negativeText = stringResource(R.string.nc_text_close),
                onNegative = onClose,
                positiveText = stringResource(R.string.nc_satochip_reset_card),
                onPositive = onResetCard,
            )
        } else {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                onClick = onClose,
            ) {
                Text(text = stringResource(R.string.nc_text_close))
            }
        }
    }
}

@Composable
private fun satochipIncorrectPinMessage(remainingAttempts: Int): String =
    if (remainingAttempts <= 1) {
        stringResource(R.string.nc_satochip_incorrect_pin_last_attempt)
    } else {
        stringResource(R.string.nc_satochip_incorrect_pin, remainingAttempts)
    }

@Composable
internal fun SatochipDialogCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .background(color = MaterialTheme.colorScheme.background, shape = RoundedCornerShape(24.dp))
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
internal fun SatochipDialogTitle(text: String) {
    Text(text = text, style = NunchukTheme.typography.title, fontWeight = FontWeight.Bold)
}

@Composable
internal fun SatochipDialogButtons(
    negativeText: String,
    onNegative: () -> Unit,
    positiveText: String,
    onPositive: () -> Unit,
    positiveEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        TextButton(modifier = Modifier.weight(1f), onClick = onNegative) {
            Text(
                text = negativeText,
                style = NunchukTheme.typography.title,
                color = MaterialTheme.colorScheme.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        }
        // Wraps its label, as in the design: "Reset card…" does not fit half the width.
        NcPrimaryDarkButton(
            modifier = Modifier
                .padding(start = 12.dp)
                .widthIn(min = 120.dp),
            enabled = positiveEnabled,
            onClick = onPositive,
        ) {
            Text(text = positiveText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@PreviewLightDark
@Composable
private fun SatochipPinDialogPreview() {
    NunchukTheme { SatochipPinDialogContent(initialPin = "123456", requestFocus = false) }
}

@PreviewLightDark
@Composable
private fun SatochipPinDialogIncorrectPreview() {
    NunchukTheme { SatochipPinDialogContent(remainingAttempts = 2, initialPin = "123456", requestFocus = false) }
}

@PreviewLightDark
@Composable
private fun SatochipPinDialogLastAttemptPreview() {
    NunchukTheme { SatochipPinDialogContent(remainingAttempts = 1, initialPin = "123456", requestFocus = false) }
}

@PreviewLightDark
@Composable
private fun SatochipPinBlockedResetPreview() {
    NunchukTheme { SatochipPinBlockedDialogContent(resetSupported = true) }
}

@PreviewLightDark
@Composable
private fun SatochipPinBlockedNoResetPreview() {
    NunchukTheme { SatochipPinBlockedDialogContent(resetSupported = false) }
}
