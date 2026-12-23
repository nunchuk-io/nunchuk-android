package com.nunchuk.android.wallet.components.config

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.NcModalBottomSheet
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.wallet.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExportEncryptedDescriptorSheet(
    onDismiss: () -> Unit,
    onExport: () -> Unit,
) {
    NcModalBottomSheet(onDismissRequest = onDismiss) {
        ExportEncryptedDescriptorContent(onExport = onExport)
    }
}

@Composable
private fun ExportEncryptedDescriptorContent(onExport: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.nc_encrypted_descriptor),
            style = NunchukTheme.typography.title,
        )
        Text(
            text = stringResource(R.string.nc_encrypted_descriptor_what),
            style = NunchukTheme.typography.body,
        )
        Text(
            text = stringResource(R.string.nc_encrypted_descriptor_who),
            style = NunchukTheme.typography.body,
        )
        NcPrimaryDarkButton(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            onClick = onExport,
        ) {
            Text(text = stringResource(R.string.nc_encrypted_descriptor_export))
        }
    }
}

@PreviewLightDark
@Composable
private fun ExportEncryptedDescriptorContentPreview() {
    NunchukTheme {
        Surface { ExportEncryptedDescriptorContent() }
    }
}
