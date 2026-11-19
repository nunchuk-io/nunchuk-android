package com.nunchuk.android.core.satochip.ui

import android.nfc.tech.IsoDep
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.core.R
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_FACTORY_RESET
import com.nunchuk.android.core.nfc.NfcViewModel
import com.nunchuk.android.core.satochip.SatochipException
import kotlinx.coroutines.flow.filter

/**
 * The Satochip PIN dialogs of [nfcViewModel] plus the factory-reset flow behind "Reset card…" of
 * the blocked dialog. Use it in every screen that runs a Satochip action. [onSetUpCard] is the
 * "Set up card" action after a completed reset (open the Satochip setup at Set up PIN).
 * [factoryReset] can also be started from elsewhere with [SatochipFactoryResetViewModel.request].
 */
@Composable
fun SatochipNfcDialogs(
    nfcViewModel: NfcViewModel,
    onSetUpCard: () -> Unit,
    factoryReset: SatochipFactoryResetViewModel = hiltViewModel(),
) {
    SatochipNfcDialogs(controller = nfcViewModel.satochip, onResetCard = factoryReset::request)
    SatochipFactoryResetDialogs(nfcViewModel = nfcViewModel, viewModel = factoryReset, onSetUpCard = onSetUpCard)
}

/** The factory-reset dialogs, and the handling of its scans. */
@Composable
fun SatochipFactoryResetDialogs(
    nfcViewModel: NfcViewModel,
    viewModel: SatochipFactoryResetViewModel,
    onSetUpCard: () -> Unit,
) {
    val controller = nfcViewModel.satochip
    LaunchedEffect(nfcViewModel, viewModel) {
        nfcViewModel.nfcScanInfo.filter { it.requestCode == REQUEST_SATOCHIP_FACTORY_RESET }.collect {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            if (isoDep == null) {
                controller.onFailure(SatochipException.NotSatochip())
            } else {
                viewModel.onScanned(isoDep, controller)
            }
        }
    }
    val dialog by viewModel.dialog.collectAsStateWithLifecycle()
    SatochipFactoryResetDialog(
        dialog = dialog,
        onScan = { viewModel.scan(controller) },
        onDismiss = viewModel::dismiss,
        onSetUpCard = {
            viewModel.dismiss()
            onSetUpCard()
        },
    )
}

@Composable
internal fun SatochipFactoryResetDialog(
    dialog: SatochipFactoryResetViewModel.Dialog,
    onScan: () -> Unit,
    onDismiss: () -> Unit,
    onSetUpCard: () -> Unit,
) {
    if (dialog == SatochipFactoryResetViewModel.Dialog.Hidden) return
    // Outside taps do not dismiss: a stray tap must not drop a reset half-way.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(dismissOnClickOutside = false)) {
        SatochipFactoryResetDialogContent(dialog, onScan, onDismiss, onSetUpCard)
    }
}

@Composable
internal fun SatochipFactoryResetDialogContent(
    dialog: SatochipFactoryResetViewModel.Dialog,
    onScan: () -> Unit = {},
    onDismiss: () -> Unit = {},
    onSetUpCard: () -> Unit = {},
) {
    when (dialog) {
        SatochipFactoryResetViewModel.Dialog.Hidden -> Unit
        SatochipFactoryResetViewModel.Dialog.Confirm -> SatochipMessageDialogContent(
            title = stringResource(R.string.nc_satochip_factory_reset_title),
            message = stringResource(R.string.nc_satochip_factory_reset_desc),
            negativeText = stringResource(R.string.nc_text_cancel),
            onNegative = onDismiss,
            positiveText = stringResource(R.string.nc_satochip_reset_card_confirm),
            onPositive = onScan,
        )

        is SatochipFactoryResetViewModel.Dialog.RemoveCard -> SatochipMessageDialogContent(
            title = stringResource(R.string.nc_satochip_remove_card_title),
            message = pluralStringResource(R.plurals.nc_satochip_remove_card_desc, dialog.remaining, dialog.remaining),
            negativeText = stringResource(R.string.nc_text_cancel),
            onNegative = onDismiss,
            positiveText = stringResource(R.string.nc_text_continue),
            onPositive = onScan,
        )

        SatochipFactoryResetViewModel.Dialog.Done -> SatochipMessageDialogContent(
            title = stringResource(R.string.nc_satochip_card_reset_title),
            message = stringResource(R.string.nc_satochip_card_reset_desc),
            negativeText = stringResource(R.string.nc_text_close),
            onNegative = onDismiss,
            positiveText = stringResource(R.string.nc_satochip_set_up_card),
            onPositive = onSetUpCard,
        )

        SatochipFactoryResetViewModel.Dialog.Unavailable -> SatochipMessageDialogContent(
            title = stringResource(R.string.nc_satochip_factory_reset_unavailable_title),
            message = stringResource(R.string.nc_satochip_factory_reset_unavailable_desc),
            negativeText = null,
            onNegative = onDismiss,
        )
    }
}

/** "Reset seed?" confirmation of a key's menu. */
@Composable
fun SatochipResetSeedConfirmDialog(onCancel: () -> Unit, onReset: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        SatochipResetSeedConfirmDialogContent(onCancel = onCancel, onReset = onReset)
    }
}

@Composable
internal fun SatochipResetSeedConfirmDialogContent(onCancel: () -> Unit = {}, onReset: () -> Unit = {}) {
    SatochipMessageDialogContent(
        title = stringResource(R.string.nc_satochip_reset_seed_title),
        message = stringResource(R.string.nc_satochip_reset_seed_desc),
        negativeText = stringResource(R.string.nc_text_cancel),
        onNegative = onCancel,
        positiveText = stringResource(R.string.nc_satochip_reset_seed),
        onPositive = onReset,
    )
}

/** "Seed reset": the seed was erased; [onSetUpSeed] sets a seed up again on the same card. */
@Composable
fun SatochipSeedResetDialog(onClose: () -> Unit, onSetUpSeed: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(dismissOnClickOutside = false)) {
        SatochipSeedResetDialogContent(onClose = onClose, onSetUpSeed = onSetUpSeed)
    }
}

@Composable
internal fun SatochipSeedResetDialogContent(onClose: () -> Unit = {}, onSetUpSeed: () -> Unit = {}) {
    SatochipMessageDialogContent(
        title = stringResource(R.string.nc_satochip_seed_reset_title),
        message = stringResource(R.string.nc_satochip_seed_reset_desc),
        negativeText = stringResource(R.string.nc_text_close),
        onNegative = onClose,
        positiveText = stringResource(R.string.nc_satochip_set_up_seed),
        onPositive = onSetUpSeed,
    )
}

/**
 * Title, message and either two buttons (text [negativeText] + dark [positiveText]) or, with
 * [negativeText] null, a single full-width "Close" that calls [onNegative].
 */
@Composable
private fun SatochipMessageDialogContent(
    title: String,
    message: String,
    negativeText: String?,
    onNegative: () -> Unit,
    positiveText: String = "",
    onPositive: () -> Unit = {},
) {
    SatochipDialogCard {
        SatochipDialogTitle(title)
        // The message scrolls when it does not fit (small screen, large text); the buttons stay visible.
        Text(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .fillMaxWidth()
                .padding(top = 12.dp),
            text = message,
            style = NunchukTheme.typography.body,
            textAlign = TextAlign.Center,
        )
        if (negativeText != null) {
            SatochipDialogButtons(
                negativeText = negativeText,
                onNegative = onNegative,
                positiveText = positiveText,
                onPositive = onPositive,
            )
        } else {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                onClick = onNegative,
            ) {
                Text(text = stringResource(R.string.nc_text_close))
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun SatochipResetSeedConfirmPreview() {
    NunchukTheme { SatochipResetSeedConfirmDialogContent() }
}

@PreviewLightDark
@Composable
private fun SatochipSeedResetPreview() {
    NunchukTheme { SatochipSeedResetDialogContent() }
}

@PreviewLightDark
@Composable
private fun SatochipFactoryResetConfirmPreview() {
    NunchukTheme { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Confirm) }
}

@PreviewLightDark
@Composable
private fun SatochipFactoryResetRemoveCardPreview() {
    NunchukTheme { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.RemoveCard(2)) }
}

@PreviewLightDark
@Composable
private fun SatochipFactoryResetDonePreview() {
    NunchukTheme { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Done) }
}

@PreviewLightDark
@Composable
private fun SatochipFactoryResetUnavailablePreview() {
    NunchukTheme { SatochipFactoryResetDialogContent(SatochipFactoryResetViewModel.Dialog.Unavailable) }
}
