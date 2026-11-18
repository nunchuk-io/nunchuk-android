package com.nunchuk.android.signer.satochip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NcImageAppBar
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcScaffold
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.signer.R
import com.nunchuk.android.type.SignerType
import java.util.Locale
import com.nunchuk.android.core.R as CoreR

internal const val SATOCHIP_INTRO_CONTINUE_TAG = "satochip_intro_continue"

/** "Add Satochip": where the card goes, then Continue starts the status scan. */
@Composable
internal fun SatochipIntroScreen(
    onBack: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    NcScaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcImageAppBar(
                backgroundRes = R.drawable.nc_bg_satochip_nfc_placement,
                onClosedClicked = onBack,
                contentScale = ContentScale.FillWidth,
            )
        },
        bottomBar = {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                onClick = onContinue,
            ) {
                Text(text = stringResource(CoreR.string.nc_text_continue))
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(CoreR.string.nc_satochip_add_title),
                style = NunchukTheme.typography.heading,
            )
            Text(
                text = stringResource(CoreR.string.nc_satochip_add_desc),
                style = NunchukTheme.typography.body,
            )
        }
    }
}

/**
 * The card still needs a PIN ([needsPin]) or a seed. The setup of such a card is not available yet,
 * so this only says so; the setup screens replace it.
 */
@Composable
internal fun SatochipSetupPendingScreen(
    needsPin: Boolean,
    onClose: () -> Unit = {},
) {
    NcScaffold(
        modifier = Modifier.navigationBarsPadding(),
        topBar = {
            NcTopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = "",
                onBackPress = onClose,
            )
        },
        bottomBar = {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                onClick = onClose,
            ) {
                Text(text = stringResource(CoreR.string.nc_text_close))
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(CoreR.string.nc_satochip_needs_setup_title),
                style = NunchukTheme.typography.heading,
            )
            Text(
                text = stringResource(
                    if (needsPin) CoreR.string.nc_satochip_needs_pin_desc else CoreR.string.nc_satochip_needs_seed_desc
                ),
                style = NunchukTheme.typography.body,
            )
        }
    }
}

/**
 * "This key (XFP) already exists. Do you want to change the key type?", with the bold
 * software-key warning when the existing key is a software key.
 */
@Composable
internal fun SatochipTypeChangeDialog(
    typeChange: SatochipLocalMatch.DifferentType,
    onYes: () -> Unit,
    onNo: () -> Unit,
) {
    val messageRes = if (typeChange.isSoftware) {
        CoreR.string.nc_existing_key_is_software_key_delete_key
    } else {
        CoreR.string.nc_existing_key_change_key_type
    }
    NcConfirmationDialog(
        title = stringResource(R.string.nc_info),
        message = stringResource(messageRes, typeChange.xfp.uppercase(Locale.ROOT)),
        positiveButtonText = stringResource(CoreR.string.nc_text_yes),
        negativeButtonText = stringResource(CoreR.string.nc_text_no),
        onPositiveClick = onYes,
        onDismiss = onNo,
    )
}

@PreviewLightDark
@Composable
private fun SatochipIntroScreenPreview() {
    NunchukTheme {
        SatochipIntroScreen()
    }
}

@PreviewLightDark
@Composable
private fun SatochipSetupPendingScreenPreview() {
    NunchukTheme {
        SatochipSetupPendingScreen(needsPin = true)
    }
}

@PreviewLightDark
@Composable
private fun SatochipTypeChangeDialogPreview() {
    NunchukTheme {
        SatochipTypeChangeDialog(
            typeChange = SatochipLocalMatch.DifferentType(
                xfp = "abcd1234",
                existingName = "Key",
                existingType = SignerType.NFC,
                isSoftware = false,
                isMasterSigner = true,
            ),
            onYes = {},
            onNo = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun SatochipTypeChangeSoftwareDialogPreview() {
    NunchukTheme {
        SatochipTypeChangeDialog(
            typeChange = SatochipLocalMatch.DifferentType(
                xfp = "abcd1234",
                existingName = "Key",
                existingType = SignerType.SOFTWARE,
                isSoftware = true,
                isMasterSigner = true,
            ),
            onYes = {},
            onNo = {},
        )
    }
}
