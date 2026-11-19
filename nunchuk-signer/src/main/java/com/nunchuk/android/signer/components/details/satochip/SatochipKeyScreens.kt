package com.nunchuk.android.signer.components.details.satochip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NcHintMessage
import com.nunchuk.android.compose.NcPasswordTextField
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcScaffold
import com.nunchuk.android.compose.NcTextField
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.messageRes
import com.nunchuk.android.core.util.ClickAbleText
import com.nunchuk.android.signer.components.details.satochip.SatochipKeyViewModel.ChangePinError
import com.nunchuk.android.core.R as CoreR

internal const val SATOCHIP_CURRENT_PIN_TAG = "satochip_current_pin"
internal const val SATOCHIP_NEW_PIN_TAG = "satochip_new_pin"
internal const val SATOCHIP_CONFIRM_NEW_PIN_TAG = "satochip_confirm_new_pin"
internal const val SATOCHIP_LABEL_FIELD_TAG = "satochip_card_label"

/**
 * "Change PIN". [onConfirm] returns the form error, or null when the scan started. The
 * fields are not saveable: the PINs never reach the saved instance state.
 */
@Composable
internal fun SatochipChangePinScreen(
    onBack: () -> Unit = {},
    onConfirm: (current: String, new: String, confirm: String) -> ChangePinError? = { _, _, _ -> null },
) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<ChangePinError?>(null) }
    SatochipKeyScaffold(
        title = stringResource(CoreR.string.nc_satochip_change_pin),
        isBack = true,
        onBack = onBack,
        buttonText = stringResource(CoreR.string.nc_satochip_confirm_pin_change),
        buttonEnabled = current.isNotEmpty() && new.isNotEmpty() && confirm.isNotEmpty(),
        onButtonClick = { error = onConfirm(current, new, confirm) },
    ) {
        Text(
            text = stringResource(CoreR.string.nc_satochip_change_pin_desc),
            style = NunchukTheme.typography.body,
        )
        PinField(
            tag = SATOCHIP_CURRENT_PIN_TAG,
            title = stringResource(CoreR.string.nc_satochip_current_pin),
            value = current,
            error = stringResource(CoreR.string.nc_satochip_pin_invalid).takeIf { error == ChangePinError.CURRENT_INVALID },
            imeAction = ImeAction.Next,
            onValueChange = { current = it; error = null },
        )
        PinField(
            tag = SATOCHIP_NEW_PIN_TAG,
            title = stringResource(CoreR.string.nc_satochip_new_pin),
            value = new,
            error = stringResource(CoreR.string.nc_satochip_pin_invalid).takeIf { error == ChangePinError.NEW_INVALID },
            imeAction = ImeAction.Next,
            onValueChange = { new = it; error = null },
        )
        PinField(
            tag = SATOCHIP_CONFIRM_NEW_PIN_TAG,
            title = stringResource(CoreR.string.nc_satochip_confirm_new_pin),
            value = confirm,
            error = stringResource(CoreR.string.nc_satochip_pin_mismatch).takeIf { error == ChangePinError.MISMATCH },
            imeAction = ImeAction.Done,
            onValueChange = { confirm = it; error = null },
        )
        NcHintMessage(messages = listOf(ClickAbleText(stringResource(CoreR.string.nc_satochip_pin_attempt_hint))))
    }
}

@Composable
private fun PinField(
    tag: String,
    title: String,
    value: String,
    error: String?,
    imeAction: ImeAction,
    onValueChange: (String) -> Unit,
) {
    NcPasswordTextField(
        modifier = Modifier.testTag(tag),
        title = title,
        value = value,
        singleLine = true,
        maxLines = 1,
        error = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        onValueChange = onValueChange,
    )
}

/**
 * "Change label": the label read from the card, editable. [onSave] returns the inline error, or
 * null when the save scan started. The label is limited to 64 UTF-8 bytes on the card.
 */
@Composable
internal fun SatochipChangeLabelScreen(
    label: String,
    onClose: () -> Unit = {},
    onSave: (String) -> SatochipPinValidator.LabelError? = { null },
) {
    // The label is not a secret: the draft survives recreation, unlike the PIN fields.
    var value by rememberSaveable(label) { mutableStateOf(label) }
    var error by remember { mutableStateOf<SatochipPinValidator.LabelError?>(null) }
    SatochipKeyScaffold(
        title = stringResource(CoreR.string.nc_satochip_change_label),
        isBack = false,
        onBack = onClose,
        buttonText = stringResource(CoreR.string.nc_satochip_save_label),
        buttonEnabled = true,
        onButtonClick = { error = onSave(value) },
    ) {
        NcTextField(
            modifier = Modifier.testTag(SATOCHIP_LABEL_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_card_label),
            value = value,
            minLines = 2,
            error = error?.let { stringResource(it.messageRes()) },
            onValueChange = { value = it; error = null },
        )
        Text(
            text = stringResource(CoreR.string.nc_satochip_card_label_note),
            style = NunchukTheme.typography.body,
        )
    }
}

@Composable
private fun SatochipKeyScaffold(
    title: String,
    isBack: Boolean,
    onBack: () -> Unit,
    buttonText: String,
    buttonEnabled: Boolean,
    onButtonClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    NcScaffold(
        modifier = Modifier
            .navigationBarsPadding()
            .imePadding(),
        topBar = {
            NcTopAppBar(modifier = Modifier.statusBarsPadding(), title = title, textStyle = NunchukTheme.typography.titleLarge, isBack = isBack, onBackPress = onBack)
        },
        bottomBar = {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                enabled = buttonEnabled,
                onClick = onButtonClick,
            ) {
                Text(text = buttonText)
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@PreviewLightDark
@Composable
private fun SatochipChangePinScreenPreview() {
    NunchukTheme { SatochipChangePinScreen() }
}

@PreviewLightDark
@Composable
private fun SatochipChangeLabelScreenPreview() {
    NunchukTheme { SatochipChangeLabelScreen(label = "My Satochip") }
}
