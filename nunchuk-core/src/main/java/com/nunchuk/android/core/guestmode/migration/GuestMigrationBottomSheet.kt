/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2026 Nunchuk                                             *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.core.guestmode.migration

import android.content.res.Resources
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcSecondaryButton
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.R
import com.nunchuk.android.core.base.BaseComposeBottomSheet
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.material3.MaterialTheme

/**
 * "Migrate Guest wallets and keys?" (Figma GM-01). Shown once after the first sign-in to an empty
 * account, and from Account settings. Posts [REQUEST_KEY] to the showing FragmentManager after a
 * successful migration.
 */
@AndroidEntryPoint
class GuestMigrationBottomSheet : BaseComposeBottomSheet() {

    private val viewModel: GuestMigrationViewModel by viewModels()

    private val info by lazy {
        GuestMigrationInfo(
            walletCount = requireArguments().getInt(ARG_WALLET_COUNT),
            keyCount = requireArguments().getInt(ARG_KEY_COUNT),
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            GuestMigrationContent(
                info = info,
                isMigrating = state.isMigrating,
                onMigrateAndDelete = { viewModel.migrate(keep = false) },
                onMigrateAndKeep = { viewModel.migrate(keep = true) },
                onNotNow = ::dismissAllowingStateLoss,
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        flowObserver(viewModel.state) { isCancelable = !it.isMigrating }
        flowObserver(viewModel.event) { event ->
            when (event) {
                is GuestMigrationEvent.Migrated -> {
                    val message = getString(
                        if (event.keep) R.string.nc_guest_migration_success_keep
                        else R.string.nc_guest_migration_success_delete,
                        info.describe(resources),
                    )
                    NCToastMessage(requireActivity()).show(message)
                    setFragmentResult(REQUEST_KEY, Bundle())
                    dismissAllowingStateLoss()
                }

                is GuestMigrationEvent.Error -> NCToastMessage(requireActivity()).showError(event.message)
            }
        }
    }

    // A swipe or tap outside must not collapse the sheet mid-migration.
    override fun onCollapsed() {
        if (!viewModel.state.value.isMigrating) super.onCollapsed()
    }

    override fun onHidden() {
        if (!viewModel.state.value.isMigrating) super.onHidden()
    }

    companion object {
        const val REQUEST_KEY = "GuestMigrationBottomSheet"
        private const val TAG = "GuestMigrationBottomSheet"
        private const val ARG_WALLET_COUNT = "wallet_count"
        private const val ARG_KEY_COUNT = "key_count"

        fun show(fragmentManager: FragmentManager, info: GuestMigrationInfo) {
            if (fragmentManager.findFragmentByTag(TAG) != null) return
            GuestMigrationBottomSheet().apply {
                arguments = bundleOf(
                    ARG_WALLET_COUNT to info.walletCount,
                    ARG_KEY_COUNT to info.keyCount,
                )
            }.show(fragmentManager, TAG)
        }
    }
}

/** "2 wallets and 3 keys", "1 wallet", "3 keys": a zero count is left out. */
fun GuestMigrationInfo.describe(resources: Resources): String {
    val wallets = walletCount.takeIf { it > 0 }
        ?.let { resources.getQuantityString(R.plurals.nc_guest_migration_wallets, it, it) }
    val keys = keyCount.takeIf { it > 0 }
        ?.let { resources.getQuantityString(R.plurals.nc_guest_migration_keys, it, it) }
    return if (wallets != null && keys != null) {
        resources.getString(R.string.nc_guest_migration_wallets_and_keys, wallets, keys)
    } else {
        wallets ?: keys.orEmpty()
    }
}

@Composable
private fun GuestMigrationContent(
    info: GuestMigrationInfo,
    isMigrating: Boolean = false,
    onMigrateAndDelete: () -> Unit = {},
    onMigrateAndKeep: () -> Unit = {},
    onNotNow: () -> Unit = {},
) {
    NunchukTheme {
        val resources = LocalContext.current.resources
        Column(
            modifier = Modifier
                .nestedScroll(rememberNestedScrollInteropConnection())
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                modifier = Modifier.fillMaxWidth(),
                text = stringResource(R.string.nc_guest_migration_title),
                style = NunchukTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.nc_guest_migration_desc, info.describe(resources)),
                style = NunchukTheme.typography.body,
            )
            NcPrimaryDarkButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !isMigrating,
                onClick = onMigrateAndDelete,
            ) {
                Text(text = stringResource(R.string.nc_guest_migration_migrate_and_delete))
            }
            NcSecondaryButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !isMigrating,
                onClick = onMigrateAndKeep,
            ) {
                Text(text = stringResource(R.string.nc_guest_migration_migrate_and_keep))
            }
            TextButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !isMigrating,
                onClick = onNotNow,
            ) {
                Text(
                    text = stringResource(R.string.nc_guest_migration_not_now),
                    style = NunchukTheme.typography.title,
                    color = MaterialTheme.colorScheme.textPrimary,
                )
            }
        }
        if (isMigrating) NcLoadingDialog()
    }
}

@PreviewLightDark
@Composable
private fun GuestMigrationContentPreview() {
    GuestMigrationContent(info = GuestMigrationInfo(walletCount = 2, keyCount = 3))
}
