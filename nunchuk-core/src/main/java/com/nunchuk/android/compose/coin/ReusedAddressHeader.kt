package com.nunchuk.android.compose.coin

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.controlActivated
import com.nunchuk.android.compose.controlDefault
import com.nunchuk.android.compose.controlTextPrimary
import com.nunchuk.android.compose.lightGray
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.R
import com.nunchuk.android.core.util.truncatedAddress

/**
 * Grey header above the coins of one reused address: short address, "Spent from" / "Never spent
 * from" and, when [checkState] is set, a tri-state checkbox that selects or clears the address.
 */
@Composable
fun ReusedAddressHeader(
    address: String,
    isSpentFrom: Boolean,
    modifier: Modifier = Modifier,
    checkState: ToggleableState? = null,
    onToggle: () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.lightGray)
            .then(
                // The whole row is the checkbox, so a screen reader reads the address with it.
                if (checkState != null) {
                    Modifier.triStateToggleable(state = checkState, role = Role.Checkbox, onClick = onToggle)
                } else {
                    Modifier
                }
            )
            .padding(start = 16.dp, end = if (checkState == null) 16.dp else 0.dp)
            .then(
                // With a checkbox the row is as tall as the design's select header and the box
                // takes the same 48dp slot as the coin checkboxes below, so the two line up.
                if (checkState == null) Modifier.padding(vertical = 12.dp) else Modifier.heightIn(min = 56.dp)
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = address.truncatedAddress(),
            style = NunchukTheme.typography.titleSmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(
                    if (isSpentFrom) R.string.nc_address_reuse_spent_from
                    else R.string.nc_address_reuse_never_spent_from
                ),
                style = NunchukTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.textPrimary,
            )
            if (checkState != null) {
                TriStateCheckbox(
                    modifier = Modifier.minimumInteractiveComponentSize(),
                    state = checkState,
                    onClick = null,
                    colors = CheckboxDefaults.colors(
                        uncheckedColor = MaterialTheme.colorScheme.controlDefault,
                        checkedColor = MaterialTheme.colorScheme.controlActivated,
                        checkmarkColor = MaterialTheme.colorScheme.controlTextPrimary,
                    ),
                )
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun ReusedAddressHeaderPreview() {
    NunchukTheme {
        Column {
            ReusedAddressHeader(address = "bc1qxyz0000000000000000000009m2d", isSpentFrom = true)
            ReusedAddressHeader(
                address = "bc1qxyz000000000000000000000007h3p",
                isSpentFrom = true,
                checkState = ToggleableState.On,
            )
            ReusedAddressHeader(
                address = "bc1qxyz000000000000000000000004f7k",
                isSpentFrom = false,
                checkState = ToggleableState.Indeterminate,
            )
        }
    }
}
