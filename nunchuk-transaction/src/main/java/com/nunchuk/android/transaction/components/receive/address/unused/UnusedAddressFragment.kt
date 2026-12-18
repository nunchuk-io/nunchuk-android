/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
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

package com.nunchuk.android.transaction.components.receive.address.unused

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.viewbinding.ViewBinding
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.core.base.BaseFragment
import com.nunchuk.android.core.domain.data.VerifyAddress
import com.nunchuk.android.core.bitbox.BitBoxVerifyAddressSheet
import com.nunchuk.android.core.ledger.LedgerVerifyAddressSheet
import com.nunchuk.android.core.nfc.BasePortalActivity
import com.nunchuk.android.core.share.IntentSharingController
import com.nunchuk.android.core.sheet.BottomSheetOption
import com.nunchuk.android.core.sheet.BottomSheetOptionListener
import com.nunchuk.android.core.sheet.SheetOption
import com.nunchuk.android.core.sheet.SheetOptionType
import com.nunchuk.android.core.util.TextUtils
import com.nunchuk.android.core.util.TrezorCallbackHolder
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.openTrezorSuiteLink
import com.nunchuk.android.transaction.R
import com.nunchuk.android.transaction.components.receive.ReceiveTransactionActivity
import com.nunchuk.android.transaction.components.receive.TabCountChangeListener
import com.nunchuk.android.transaction.components.receive.address.AddressFragmentArgs
import com.nunchuk.android.transaction.components.receive.address.AddressTab
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.widget.NCToastMessage
import com.nunchuk.android.widget.NCWarningVerticalDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import javax.inject.Inject

@AndroidEntryPoint
internal class UnusedAddressFragment : BaseFragment<ViewBinding>(),
    BottomSheetOptionListener {

    @Inject
    lateinit var textUtils: TextUtils

    private val controller: IntentSharingController by lazy {
        IntentSharingController.from(requireActivity())
    }

    private val args: AddressFragmentArgs by lazy { AddressFragmentArgs.deserializeFrom(arguments) }

    private val viewModel: UnusedAddressViewModel by viewModels()

    private var currentPage: Int
        get() = viewModel.currentPage
        set(value) {
            viewModel.currentPage = value
        }

    @Inject
    lateinit var trezorCallbackHolder: TrezorCallbackHolder

    override fun initializeBinding(
        inflater: LayoutInflater,
        container: ViewGroup?
    ): ViewBinding = ViewBinding {
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setContent {
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Held by the ViewModel so an open verify sheet survives a configuration change.
                val openTrezorSuiteDeeplink by viewModel.openTrezorSuiteDeeplink.collectAsStateWithLifecycle()
                val ledgerVerifyAddress by viewModel.ledgerVerifyAddress.collectAsStateWithLifecycle()
                val bitBoxVerifyAddress by viewModel.bitBoxVerifyAddress.collectAsStateWithLifecycle()

                NunchukTheme {
                    UnusedAddressContent(
                        addresses = state.addresses,
                        isLiquidWallet = state.isLiquidWallet,
                        onAddressClick = ::copyAddress,
                        onGenerateAddressClick = viewModel::generateAddress,
                        onShareClick = ::handleShareAddress,
                        onCopyClick = ::handleCopyAddress,
                        onCopyAddress = ::copyAddress,
                        onMoreClick = ::showMoreOptions,
                        onPageChanged = { page -> currentPage = page },
                    )

                    if (openTrezorSuiteDeeplink != null) {
                        NcConfirmationDialog(
                            title = stringResource(id = com.nunchuk.android.core.R.string.nc_confirmation),
                            message = stringResource(id = R.string.nc_open_trezor_suite_verify_message),
                            positiveButtonText = stringResource(id = R.string.nc_open_trezor_suite),
                            negativeButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_cancel),
                            isPositiveButtonWrapContent = true,
                            onPositiveClick = {
                                openTrezorSuiteDeeplink?.let(requireActivity()::openTrezorSuiteLink)
                                viewModel.setOpenTrezorSuiteDeeplink(null)
                            },
                            onDismiss = {
                                viewModel.setOpenTrezorSuiteDeeplink(null)
                            }
                        )
                    }

                    ledgerVerifyAddress?.let { address ->
                        LedgerVerifyAddressSheet(
                            walletId = args.walletId,
                            address = address,
                            onDismiss = { viewModel.setLedgerVerifyAddress(null) },
                            onResult = ::showAddressVerificationResult,
                        )
                    }

                    bitBoxVerifyAddress?.let { address ->
                        BitBoxVerifyAddressSheet(
                            walletId = args.walletId,
                            address = address,
                            onDismiss = { viewModel.setBitBoxVerifyAddress(null) },
                            onResult = ::showAddressVerificationResult,
                        )
                    }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observeEvent()
        viewModel.init(args.walletId)
    }

    private fun observeEvent() {
        flowObserver(viewModel.event) { event ->
            when (event) {
                is UnusedAddressEvent.GetAddressPathSuccessEvent -> {
                    copyDerivationPath(event.address)
                }

                is UnusedAddressEvent.MarkAddressAsUsedSuccessEvent -> {
                    NCToastMessage(requireActivity()).showMessage(getString(R.string.nc_address_marked_as_used))
                    (requireActivity() as? ReceiveTransactionActivity)?.switchToUsedTab(AddressTab.USED)
                }

                is UnusedAddressEvent.GenerateAddressErrorEvent -> {
                    activity?.let { NCToastMessage(it).showError(event.message) }
                }

                is UnusedAddressEvent.ShowOpenTrezorSuiteConfirmationEvent -> {
                    viewModel.setOpenTrezorSuiteDeeplink(event.deeplink)
                }

                is UnusedAddressEvent.VerifyAddressErrorEvent -> {
                    activity?.let { NCToastMessage(it).showError(event.messageRes?.let { res -> getString(res) } ?: event.message) }
                }

                UnusedAddressEvent.VerifyAddressSuccessEvent -> {
                    NCToastMessage(requireActivity()).showMessage(getString(R.string.nc_address_successfully_verified))
                }
            }
        }

        flowObserver(trezorCallbackHolder.callbackUri.filterNotNull()) { callbackUri ->
            if (viewModel.handleTrezorCallback(callbackUri)) {
                trezorCallbackHolder.clear(callbackUri)
            }
        }

        flowObserver(viewModel.state) { state ->
            (requireActivity() as TabCountChangeListener).onChange(
                AddressTab.UNUSED,
                state.addresses.size,
            )
        }
    }

    private fun getCurrentAddress(): String? {
        val addresses = viewModel.state.value.addresses
        return addresses.getOrNull(currentPage)
    }

    private fun copyAddress(address: String) {
        textUtils.copyText(text = address)
        NCToastMessage(requireActivity()).showMessage(getString(R.string.nc_address_copy_to_clipboard))
    }

    private fun showAddressVerificationResult(isMatch: Boolean) {
        val activity = activity ?: return
        if (isMatch) {
            NCToastMessage(activity).showMessage(getString(R.string.nc_address_successfully_verified))
        } else {
            NCToastMessage(activity).showError(getString(R.string.nc_ledger_address_verification_failed))
        }
    }

    private fun copyDerivationPath(address: String) {
        textUtils.copyText(text = address)
        NCToastMessage(requireActivity()).showMessage(getString(R.string.nc_address_derivation_path_have_been_copied))
    }

    private fun handleShareAddress() {
        getCurrentAddress()?.let(controller::shareText)
    }

    private fun handleCopyAddress() {
        getCurrentAddress()?.let(::copyAddress)
    }

    /**
     * Verifies [address] with the wallet's Trezor key. Each key asks Suite for its own path, so
     * when the wallet holds several, the user picks the one on the device they are using.
     */
    private fun verifyAddressByTrezor(address: String) {
        val signers = viewModel.trezorSigners()
        when {
            signers.isEmpty() -> Unit
            signers.size == 1 -> viewModel.requestVerifyAddressByTrezor(address, signers.first())
            else -> {
                val options = signers.map { signer ->
                    SheetOption(
                        type = SheetOptionType.TYPE_SELECT_TREZOR_SIGNER,
                        label = "${signer.name} (${signer.masterFingerprint.uppercase()}) · ${signer.derivationPath}",
                        id = listOf(signer.masterFingerprint, signer.derivationPath, address)
                            .joinToString(TREZOR_OPTION_ID_SEPARATOR),
                    )
                }
                BottomSheetOption.newInstance(
                    options = options,
                    title = getString(R.string.nc_select_trezor_key_to_verify),
                ).show(childFragmentManager, "SelectTrezorSigner")
            }
        }
    }

    private fun showMoreOptions() {
        val options = mutableListOf(
            SheetOption(
                type = SheetOptionType.TYPE_MARK_ADDRESS_AS_USED,
                resId = R.drawable.ic_mark_address,
                label = getString(R.string.nc_mark_address_as_used),
            )
        )
        if (!viewModel.isLiquidWallet()) {
            // A multisig can hold several of these at once, so offer one row per device the
            // wallet actually has instead of the first match: a 3/5 holding both a Ledger and a
            // BitBox was only ever offered the Ledger.
            val deviceOptions = buildList {
                if (viewModel.isTrezorWallet()) {
                    add(SignerTag.TREZOR to R.string.nc_verify_address_via_trezor_suite)
                }
                if (viewModel.isLedgerWallet()) {
                    add(SignerTag.LEDGER to R.string.nc_verify_address_via_ledger)
                }
                if (viewModel.isBitBoxWallet()) {
                    add(SignerTag.BITBOX to R.string.nc_verify_address_via_bitbox)
                }
            }
            if (deviceOptions.isEmpty()) {
                // Portal carries no tag to detect, so it stays the fallback it has always been.
                options.add(
                    SheetOption(
                        type = SheetOptionType.TYPE_VERIFY_ADDRESS_DEVICE,
                        resId = R.drawable.ic_visibility,
                        label = getString(R.string.nc_verify_address_via_portal),
                    )
                )
            } else {
                deviceOptions.forEach { (tag, labelRes) ->
                    options.add(
                        SheetOption(
                            type = SheetOptionType.TYPE_VERIFY_ADDRESS_DEVICE,
                            resId = R.drawable.ic_visibility,
                            label = getString(labelRes),
                            id = tag.name,
                        )
                    )
                }
            }
        }
        if (viewModel.isSingleSignWallet()) {
            options.add(
                SheetOption(
                    type = SheetOptionType.TYPE_ADDRESS_DERIVATION_PATH,
                    resId = R.drawable.ic_copy,
                    label = getString(R.string.nc_copy_address_derivation_path),
                )
            )
        }
        if (options.isEmpty()) return
        BottomSheetOption.newInstance(options).show(childFragmentManager, "BottomSheetOption")
    }

    override fun onOptionClicked(option: SheetOption) {
        when (option.type) {
            SheetOptionType.TYPE_VERIFY_ADDRESS_DEVICE -> {
                viewLifecycleOwner.lifecycleScope.launch {
                    val address = getCurrentAddress().orEmpty()
                    if (address.isNotBlank()) {
                        when (option.id) {
                            SignerTag.TREZOR.name -> verifyAddressByTrezor(address)
                            // The sheet resolves the address index itself, on the device session.
                            SignerTag.LEDGER.name -> viewModel.setLedgerVerifyAddress(address)
                            SignerTag.BITBOX.name -> viewModel.setBitBoxVerifyAddress(address)
                            else -> {
                                val index = viewModel.getAddressIndex(address)
                                if (index != -1) {
                                    (requireActivity() as BasePortalActivity<*>).handlePortalAction(
                                        VerifyAddress(
                                            address = address,
                                            index = index
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SheetOptionType.TYPE_SELECT_TREZOR_SIGNER -> {
                // The id carries the address and the key, so the choice survives the sheet being
                // restored after the fragment is recreated.
                val (xfp, path, address) = option.id?.split(TREZOR_OPTION_ID_SEPARATOR)
                    ?.takeIf { it.size == 3 } ?: return
                val signer = viewModel.trezorSigners()
                    .firstOrNull { it.masterFingerprint == xfp && it.derivationPath == path }
                if (signer != null) {
                    viewModel.requestVerifyAddressByTrezor(address, signer)
                }
            }

            SheetOptionType.TYPE_ADDRESS_DERIVATION_PATH -> {
                viewModel.getAddressPath(getCurrentAddress().orEmpty())
            }

            SheetOptionType.TYPE_MARK_ADDRESS_AS_USED -> {
                showMarkAddressAsUsedDialog()
            }

            else -> {}
        }
    }

    private fun showMarkAddressAsUsedDialog() {
        NCWarningVerticalDialog(requireActivity()).showDialog(
            title = getString(R.string.nc_confirmation),
            message = getString(R.string.nc_mark_address_as_used_message),
            btnYes = getString(R.string.nc_text_continue),
            btnNo = getString(R.string.nc_text_cancel),
            onYesClick = {
                viewModel.markAddressAsUsed(getCurrentAddress().orEmpty())
            }
        )
    }

    companion object {
        private const val TREZOR_OPTION_ID_SEPARATOR = "|"

        fun newInstance(walletId: String) = UnusedAddressFragment().apply {
            arguments = AddressFragmentArgs(walletId = walletId).buildBundle()
        }
    }
}
