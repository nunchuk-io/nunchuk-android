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

package com.nunchuk.android.main.membership.authentication.dummytx

import android.app.Activity
import android.content.Intent
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.navArgs
import androidx.viewbinding.ViewBinding
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.core.base.BaseShareSaveFileFragment
import com.nunchuk.android.core.bitbox.BitBoxSignPsbtSheet
import com.nunchuk.android.core.domain.data.SignTransaction
import com.nunchuk.android.core.domain.membership.TargetAction
import com.nunchuk.android.core.ledger.LedgerSignPsbtSheet
import com.nunchuk.android.core.nfc.BaseNfcActivity
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.ui.SatochipNfcDialogs
import com.nunchuk.android.core.nfc.BasePortalActivity
import com.nunchuk.android.core.nfc.NfcActionListener
import com.nunchuk.android.core.nfc.NfcViewModel
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.sheet.BottomSheetOption
import com.nunchuk.android.core.sheet.BottomSheetOptionListener
import com.nunchuk.android.core.sheet.SheetOption
import com.nunchuk.android.core.sheet.SheetOptionType
import com.nunchuk.android.core.util.TrezorCallbackHolder
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.hideLoading
import com.nunchuk.android.core.util.isAirgapTag
import com.nunchuk.android.core.util.isColdCard
import com.nunchuk.android.core.util.openTrezorSuiteLink
import com.nunchuk.android.core.util.showOrHideLoading
import com.nunchuk.android.core.util.showOrHideNfcLoading
import com.nunchuk.android.core.util.showSuccess
import com.nunchuk.android.core.util.showWarning
import com.nunchuk.android.main.R
import com.nunchuk.android.main.membership.MembershipActivity
import com.nunchuk.android.main.membership.authentication.WalletAuthenticationActivityArgs
import com.nunchuk.android.main.membership.authentication.WalletAuthenticationEvent
import com.nunchuk.android.main.membership.authentication.WalletAuthenticationViewModel
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.SignatureFlowType
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.byzantine.DummyTransactionType
import com.nunchuk.android.model.byzantine.isInheritanceFlow
import com.nunchuk.android.nav.args.MembershipArgs
import com.nunchuk.android.share.model.SignFlowType
import com.nunchuk.android.share.model.TransactionOption
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.transaction.components.details.TransactionDetailView
import com.nunchuk.android.transaction.components.details.TransactionDetailsState
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.utils.NotificationUtils
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.widget.NCInputDialog
import com.nunchuk.android.widget.NCToastMessage
import com.nunchuk.android.widget.NCWarningDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class DummyTransactionDetailsFragment : BaseShareSaveFileFragment<ViewBinding>(),
    BottomSheetOptionListener {

    @Inject
    lateinit var pushEventManager: PushEventManager

    @Inject
    lateinit var trezorCallbackHolder: TrezorCallbackHolder

    private val viewModel: DummyTransactionDetailsViewModel by viewModels()
    private val walletAuthenticationViewModel: WalletAuthenticationViewModel by activityViewModels()
    private val nfcViewModel: NfcViewModel by activityViewModels()
    private var openTrezorSuiteDeeplink: String? by mutableStateOf(null)

    /**
     * In-app hardware key + dummy tx PSBT the user tapped "Sign" for; non-null shows that key
     * type's sheet.
     */
    private var hardwareSignRequest: WalletAuthenticationEvent.RequestSignHardwareKey? by mutableStateOf(
        null
    )
    /**
     * The airgap sign flow and the more menu open the same export/import bottom sheet, so remember
     * which one did: the more menu never offers the NFC method because it has no target key.
     */
    private var isAirgapSignFlowMenu = false

    private val importFileLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                viewModel.importTransactionViaFile(walletAuthenticationViewModel.getWalletId(), it)
            }
        }

    private val importTxLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val data = it.data
            if (data != null && it.resultCode == Activity.RESULT_OK) {
                val transaction = data.parcelable<Transaction>(GlobalResultKey.TRANSACTION_EXTRA)
                    ?: return@registerForActivityResult
                walletAuthenticationViewModel.handleImportAirgapTransaction(transaction)
            }
        }

    override fun initializeBinding(
        inflater: LayoutInflater,
        container: ViewGroup?,
    ): ViewBinding = ViewBinding {
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val walletAuthenticationUiState by walletAuthenticationViewModel.state.collectAsStateWithLifecycle()
                val miniscriptUiState by viewModel.miniscriptState.collectAsStateWithLifecycle()

                val transaction = walletAuthenticationUiState.transaction
                if (transaction != null) {
                    NunchukTheme {
                        TransactionDetailView(
                            isDummyTx = true,
                            walletId = viewModel.args.walletId,
                            txId = "",
                            state = TransactionDetailsState(
                                transaction = transaction.copy(
                                    signers = walletAuthenticationUiState.signatures.mapValues { true },
                                    // fake number of required signatures
                                    m = walletAuthenticationUiState.pendingSignature + walletAuthenticationUiState.signatures.size
                                ),
                                signers = walletAuthenticationUiState.walletSigner,
                                enabledSigners = walletAuthenticationUiState.enabledSigners
                            ),
                            miniscriptUiState = miniscriptUiState.copy(
                                signedSigners = walletAuthenticationUiState.signatures.mapValues { true }
                            ),
                            onSignClick = {
                                walletAuthenticationViewModel.onSignerSelect(it)
                            },
                            onShowMore = { handleMenuMore() }
                        )

                        SatochipNfcDialogs(
                            nfcViewModel = nfcViewModel,
                            onSetUpCard = { navigator.openSatochipScreen(requireActivity(), SatochipArgs.afterFactoryReset()) },
                        )

                        if (openTrezorSuiteDeeplink != null) {
                            NcConfirmationDialog(
                                title = stringResource(id = com.nunchuk.android.core.R.string.nc_confirmation),
                                message = stringResource(id = com.nunchuk.android.core.R.string.nc_trezor_open_suite_continue_signing_message),
                                positiveButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_trezor_open_suite),
                                negativeButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_cancel),
                                isPositiveButtonWrapContent = true,
                                onPositiveClick = {
                                    openTrezorSuiteDeeplink?.let(requireActivity()::openTrezorSuiteLink)
                                    openTrezorSuiteDeeplink = null
                                },
                                onDismiss = {
                                    openTrezorSuiteDeeplink = null
                                }
                            )
                        }

                        // Ledger and BitBox sign the dummy tx PSBT in-app; the signature is
                        // extracted from the PSBT they hand back. Signing in via digital signature
                        // has no local wallet to look the policy up by id, so the event carries
                        // the wallet parsed from the BSMS instead.
                        hardwareSignRequest?.let { request ->
                            val onDismiss = { hardwareSignRequest = null }
                            val onSignSuccess = { signedPsbt: String ->
                                walletAuthenticationViewModel.handleHardwareSignedPsbt(signedPsbt)
                            }
                            val walletId = walletAuthenticationViewModel.getWalletId()
                            when (request.tag) {
                                SignerTag.BITBOX -> if (request.wallet != null) {
                                    BitBoxSignPsbtSheet(
                                        wallet = request.wallet,
                                        psbt = request.psbt,
                                        masterFingerprint = request.fingerprint,
                                        onDismiss = onDismiss,
                                        onSignSuccess = onSignSuccess,
                                    )
                                } else {
                                    BitBoxSignPsbtSheet(
                                        walletId = walletId,
                                        psbt = request.psbt,
                                        masterFingerprint = request.fingerprint,
                                        onDismiss = onDismiss,
                                        onSignSuccess = onSignSuccess,
                                    )
                                }

                                else -> if (request.wallet != null) {
                                    LedgerSignPsbtSheet(
                                        wallet = request.wallet,
                                        psbt = request.psbt,
                                        masterFingerprint = request.fingerprint,
                                        onDismiss = onDismiss,
                                        onSignSuccess = onSignSuccess,
                                    )
                                } else {
                                    LedgerSignPsbtSheet(
                                        walletId = walletId,
                                        psbt = request.psbt,
                                        masterFingerprint = request.fingerprint,
                                        onDismiss = onDismiss,
                                        onSignSuccess = onSignSuccess,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observeEvent()
    }

    override fun onOptionClicked(option: SheetOption) {
        super.onOptionClicked(option)
        when (option.type) {
            TransactionOption.EXPORT_TRANSACTION.ordinal -> showExportTransactionOptions(
                allowNfc = isAirgapSignFlowMenu && isColdCardSignerSelected()
            )

            TransactionOption.IMPORT_TRANSACTION.ordinal -> showImportTransactionOptions(
                allowNfc = isAirgapSignFlowMenu && isColdCardSignerSelected()
            )
            SheetOptionType.TYPE_EXPORT_QR -> openExportTransactionScreen(false)
            SheetOptionType.TYPE_EXPORT_BBQR -> openExportTransactionScreen(true)
            SheetOptionType.TYPE_EXPORT_FILE -> showSaveShareOption()
            SheetOptionType.EXPORT_TX_TO_Mk4 -> (requireActivity() as NfcActionListener).startNfcFlow(
                BaseNfcActivity.REQUEST_MK4_EXPORT_TRANSACTION
            )

            SheetOptionType.TYPE_IMPORT_QR -> openImportTransactionScreen()
            SheetOptionType.TYPE_IMPORT_FILE -> importFileLauncher.launch("*/*")
            SheetOptionType.IMPORT_TX_FROM_Mk4 -> (requireActivity() as NfcActionListener).startNfcFlow(
                BaseNfcActivity.REQUEST_MK4_IMPORT_SIGNATURE
            )
            SheetOptionType.TYPE_FORCE_SYNC_DUMMY_TX -> walletAuthenticationViewModel.uploadSignaturesFromLocalIfNeeded(
                true
            )
        }
    }

    override fun shareFile() {
        super.shareFile()
        viewModel.exportTransactionToFile(
            walletAuthenticationViewModel.getDataToSign()
        )
    }

    override fun saveFileToLocal() {
        super.saveFileToLocal()
        viewModel.saveLocalFile(
            walletAuthenticationViewModel.getDataToSign()
        )
    }

    private fun observeEvent() {
        flowObserver(walletAuthenticationViewModel.state.filter { it.transaction != null }) {
            viewModel.loadWallet(it.transaction!!, it.enabledSigners)
        }
        flowObserver(viewModel.event) {
            when (it) {
                is DummyTransactionDetailEvent.ExportToFileSuccess -> shareTransactionFile(it.filePath)
                is DummyTransactionDetailEvent.ImportTransactionSuccess -> walletAuthenticationViewModel.handleImportAirgapTransaction(
                    it.transaction ?: return@flowObserver
                )

                is DummyTransactionDetailEvent.LoadingEvent -> showOrHideLoading(it.isLoading)
                is DummyTransactionDetailEvent.TransactionError -> showError(it.error)
                is DummyTransactionDetailEvent.SaveLocalFile -> showSaveFileState(it.isSuccess)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            walletAuthenticationViewModel.event.flowWithLifecycle(viewLifecycleOwner.lifecycle)
                .collect { event ->
                    when (event) {
                        is WalletAuthenticationEvent.SignDummyTxSuccess -> {
                            if (isOpenGroupDashboard()) {
                                openGroupDashboard()
                            } else {
                                requireActivity().setResult(Activity.RESULT_OK, Intent().apply {
                                    putExtra(
                                        GlobalResultKey.SIGNATURE_EXTRA,
                                        HashMap(event.signatures)
                                    )
                                    putExtras(walletAuthenticationViewModel.getDummyTransactionExtra())
                                })
                                requireActivity().finish()
                            }
                        }

                        is WalletAuthenticationEvent.ScanTapSigner -> (requireActivity() as NfcActionListener).startNfcFlow(
                            BaseNfcActivity.REQUEST_NFC_SIGN_TRANSACTION
                        )

                        is WalletAuthenticationEvent.ScanSatochip -> nfcViewModel.satochip.start(
                            BaseNfcActivity.REQUEST_SATOCHIP_SIGN_TX
                        )

                        WalletAuthenticationEvent.ScanColdCard -> (requireActivity() as NfcActionListener).startNfcFlow(
                            BaseNfcActivity.REQUEST_MK4_EXPORT_TRANSACTION
                        )

                        is WalletAuthenticationEvent.ProcessFailure -> showError(event.message)
                        WalletAuthenticationEvent.GenerateColdcardHealthMessagesSuccess -> (requireActivity() as NfcActionListener).startNfcFlow(
                            BaseNfcActivity.REQUEST_MK4_IMPORT_SIGNATURE
                        )

                        is WalletAuthenticationEvent.NfcLoading -> showOrHideNfcLoading(
                            event.isLoading,
                            event.isColdCard
                        )

                        WalletAuthenticationEvent.ShowAirgapOption -> handleMenuMore(
                            isAirgapSignFlow = true
                        )
                        WalletAuthenticationEvent.ExportTransactionToColdcardSuccess -> handleExportToColdcardSuccess()
                        WalletAuthenticationEvent.CanNotSignDummyTx -> showError(getString(R.string.nc_can_not_sign_please_try_again))
                        WalletAuthenticationEvent.CanNotSignHardwareKey -> showError(getString(R.string.nc_use_desktop_app_to_sign))
                        is WalletAuthenticationEvent.ShowOpenTrezorSuiteConfirmation -> {
                            openTrezorSuiteDeeplink = event.deeplink
                        }
                        is WalletAuthenticationEvent.UploadSignatureSuccess -> openGroupDashboard()

                        is WalletAuthenticationEvent.ForceSyncSuccess -> if (event.isSuccess) showSuccess(
                            getString(R.string.nc_transaction_updated)
                        )
                        else showError(getString(R.string.nc_transaction_not_updated))

                        WalletAuthenticationEvent.PromptPassphrase -> NCInputDialog(requireActivity()).showDialog(
                            title = getString(com.nunchuk.android.transaction.R.string.nc_transaction_enter_passphrase),
                            onConfirmed = {
                                walletAuthenticationViewModel.handlePassphrase(it)
                            }
                        )

                        is WalletAuthenticationEvent.RequestSignPortal -> {
                            (requireActivity() as BasePortalActivity<*>).handlePortalAction(
                                SignTransaction(fingerPrint = event.fingerprint, psbt = event.psbt)
                            )
                        }

                        is WalletAuthenticationEvent.RequestSignHardwareKey -> {
                            hardwareSignRequest = event
                        }

                        is WalletAuthenticationEvent.NoInternetConnectionToSign -> showWarning(
                            getString(R.string.nc_no_internet_connection_sign_dummy_tx)
                        )

                        is WalletAuthenticationEvent.NoInternetConnectionForceSync -> showError(
                            getString(R.string.nc_no_internet_connection_force_sync)
                        )

                        is WalletAuthenticationEvent.SignFailed -> {
                            if (!nfcViewModel.handleNfcError(event.e)) {
                                handleSignedFailed(event.singleSigner)
                            }
                        }

                        is WalletAuthenticationEvent.Loading,
                        is WalletAuthenticationEvent.FinalizeDummyTxSuccess,
                        is WalletAuthenticationEvent.ShowError,
                            -> Unit

                        is WalletAuthenticationEvent.SignInSuccess -> {
                            hideLoading()
                            if (NotificationUtils.areNotificationsEnabled(requireContext()).not()) {
                                navigator.openTurnNotificationScreen(requireActivity())
                            } else {
                                navigator.openMainScreen(requireActivity(), isClearTask = true)
                            }
                            requireActivity().finish()
                        }

                        WalletAuthenticationEvent.NoSignatureDetected -> showWarning(getString(R.string.nc_no_new_signatures_detected))
                    }
                }
        }

        flowObserver(trezorCallbackHolder.callbackUri.filterNotNull()) { callbackUri ->
            if (walletAuthenticationViewModel.handleTrezorCallback(callbackUri)) {
                trezorCallbackHolder.clear(callbackUri)
            }
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_NFC_SIGN_TRANSACTION }) { info ->
            walletAuthenticationViewModel.getInteractSingleSigner()?.let {
                walletAuthenticationViewModel.handleTapSignerSignCheckMessage(
                    it,
                    info,
                    nfcViewModel.inputCvc.orEmpty()
                )
            }
            nfcViewModel.clearScanInfo()
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_SATOCHIP_SIGN_TX }) {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            if (isoDep == null) {
                nfcViewModel.satochip.onFailure(SatochipException.NotSatochip())
            } else {
                walletAuthenticationViewModel.handleSignSatochip(isoDep, nfcViewModel.satochip)
            }
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_MK4_EXPORT_TRANSACTION }) { scanInfo ->
            walletAuthenticationViewModel.handleExportTransactionToMk4(
                Ndef.get(scanInfo.tag) ?: return@flowObserver
            )
            nfcViewModel.clearScanInfo()
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_MK4_IMPORT_SIGNATURE }) {
            walletAuthenticationViewModel.getInteractSingleSigner()?.let { signer ->
                walletAuthenticationViewModel.generateSignatureFromColdCardPsbt(signer, it.records)
            }
            nfcViewModel.clearScanInfo()
        }
    }

    private fun isOpenGroupDashboard(): Boolean {
        val args by requireActivity().navArgs<WalletAuthenticationActivityArgs>()
        return !args.dummyTransactionId.isNullOrEmpty() && args.action != TargetAction.CLAIM_KEY.name
                && walletAuthenticationViewModel.getDummyTransactionType().isInheritanceFlow().not()
                && walletAuthenticationViewModel.getDummyTransactionType() != DummyTransactionType.KEY_RECOVERY_REQUEST
                && walletAuthenticationViewModel.getDummyTransactionType() != DummyTransactionType.CHANGE_EMAIL
    }

    private fun openGroupDashboard(message: String = walletAuthenticationViewModel.signedSuccessMessage) {
        val args by requireActivity().navArgs<WalletAuthenticationActivityArgs>()
        // Clear the task down to MainActivity first, then stack the dashboard on top.
        navigator.returnToMainScreen(requireActivity())
        navigator.openGroupDashboardScreen(
            activityContext = requireActivity(),
            groupId = args.groupId.orEmpty(),
            walletId = args.walletId,
            message = message,
            isFreeGroupWallet = args.signatureFlowType == SignatureFlowType.FREE_GROUP_WALLET
        )
    }

    private fun handleSignedFailed(singleSigner: SingleSigner) {
        val activityArgs: WalletAuthenticationActivityArgs by requireActivity().navArgs()
        if (activityArgs.action == TargetAction.CLAIM_KEY.name
            && (singleSigner.type == SignerType.COLDCARD_NFC
                    || (singleSigner.type == SignerType.HARDWARE && singleSigner.tags.contains(
                SignerTag.COLDCARD
            )) || singleSigner.type == SignerType.AIRGAP
                    || (singleSigner.type == SignerType.HARDWARE && singleSigner.tags.any { it.isAirgapTag }))
        ) {
            NCWarningDialog(requireActivity())
                .showDialog(
                    title = getString(R.string.nc_text_info),
                    message = getString(R.string.nc_claim_key_failed),
                    btnPositive = getString(R.string.nc_try_signing_again),
                    btnNegative = getString(R.string.nc_register_wallet),
                    btnNeutral = getString(R.string.nc_text_do_this_later),
                    onPositiveClick = {},
                    onNegativeClick = {
                        lifecycleScope.launch {
                            pushEventManager.push(PushEvent.DismissGroupWalletCreatedAlert)
                        }
                        startActivity(
                            MembershipActivity.openRegisterWalletIntent(
                                activity = requireActivity(),
                                args = MembershipArgs(
                                    groupStep = MembershipStage.REGISTER_WALLET,
                                    walletId = activityArgs.walletId,
                                    groupId = activityArgs.groupId.orEmpty()
                                )
                            )
                        )
                    },
                    onNeutralClick = {
                        openGroupDashboard("")
                    },
                )
        }
    }

    private fun shareTransactionFile(filePath: String) {
        controller.shareFile(filePath)
    }

    private fun handleExportToColdcardSuccess() {
        (requireActivity() as NfcActionListener).startNfcFlow(BaseNfcActivity.REQUEST_MK4_IMPORT_SIGNATURE)
        showSuccess(getString(com.nunchuk.android.transaction.R.string.nc_transaction_exported))
    }

    private fun handleMenuMore(isAirgapSignFlow: Boolean = false) {
        isAirgapSignFlowMenu = isAirgapSignFlow
        val args by requireActivity().navArgs<WalletAuthenticationActivityArgs>()
        val options = mutableListOf(
            SheetOption(
                type = TransactionOption.IMPORT_TRANSACTION.ordinal,
                resId = R.drawable.ic_import,
                label = getString(R.string.nc_transaction_import_signature),
            ),
            SheetOption(
                type = TransactionOption.EXPORT_TRANSACTION.ordinal,
                resId = R.drawable.ic_export,
                label = getString(R.string.nc_transaction_export_transaction),
            ),
        )
        if (!args.dummyTransactionId.isNullOrEmpty()) {
            options.add(
                SheetOption(
                    type = SheetOptionType.TYPE_FORCE_SYNC_DUMMY_TX,
                    resId = R.drawable.ic_sync,
                    label = getString(R.string.nc_transaction_force_sync),
                )
            )
        }
        BottomSheetOption.newInstance(options).show(childFragmentManager, "BottomSheetOption")
    }

    private fun openExportTransactionScreen(isBBQR: Boolean) {
        navigator.openExportTransactionScreen(
            launcher = importTxLauncher,
            activityContext = requireActivity(),
            txToSign = walletAuthenticationViewModel.getDataToSign(),
            walletId = walletAuthenticationViewModel.getWalletId(),
            signFlowType = SignFlowType.NormalDummy,
            isBBQR = isBBQR
        )
    }

    private fun openImportTransactionScreen() {
        navigator.openImportTransactionScreen(
            launcher = importTxLauncher,
            activityContext = requireActivity(),
            walletId = walletAuthenticationViewModel.getWalletId(),
            signFlowType = SignFlowType.NormalDummy
        )
    }

    private fun showExportTransactionOptions(allowNfc: Boolean) {
        val options = mutableListOf(
            SheetOption(
                type = SheetOptionType.TYPE_EXPORT_QR,
                resId = com.nunchuk.android.transaction.R.drawable.ic_qr,
                label = getString(com.nunchuk.android.transaction.R.string.nc_export_via_qr),
            ),
            SheetOption(
                type = SheetOptionType.TYPE_EXPORT_BBQR,
                resId = com.nunchuk.android.transaction.R.drawable.ic_qr,
                label = getString(com.nunchuk.android.transaction.R.string.nc_export_via_bbqr),
            ),
            SheetOption(
                type = SheetOptionType.TYPE_EXPORT_FILE,
                resId = com.nunchuk.android.transaction.R.drawable.ic_export,
                label = getString(com.nunchuk.android.transaction.R.string.nc_export_via_file),
            ),
        )
        if (allowNfc) {
            options.add(
                SheetOption(
                    type = SheetOptionType.EXPORT_TX_TO_Mk4,
                    resId = com.nunchuk.android.core.R.drawable.ic_nfc_card,
                    label = getString(com.nunchuk.android.core.R.string.nc_export_via_nfc),
                )
            )
        }
        BottomSheetOption.newInstance(options).show(childFragmentManager, "BottomSheetOption")
    }

    private fun showImportTransactionOptions(allowNfc: Boolean) {
        val options = mutableListOf(
            SheetOption(
                type = SheetOptionType.TYPE_IMPORT_QR,
                resId = com.nunchuk.android.transaction.R.drawable.ic_qr,
                label = getString(com.nunchuk.android.transaction.R.string.nc_import_via_qr),
            ),
            SheetOption(
                type = SheetOptionType.TYPE_IMPORT_FILE,
                resId = com.nunchuk.android.transaction.R.drawable.ic_import,
                label = getString(com.nunchuk.android.transaction.R.string.nc_import_via_file),
            ),
        )
        if (allowNfc) {
            options.add(
                SheetOption(
                    type = SheetOptionType.IMPORT_TX_FROM_Mk4,
                    resId = com.nunchuk.android.core.R.drawable.ic_nfc_card,
                    label = getString(com.nunchuk.android.core.R.string.nc_import_via_nfc),
                )
            )
        }
        BottomSheetOption.newInstance(options).show(childFragmentManager, "BottomSheetOption")
    }

    /**
     * An airgapped COLDCARD lands on the airgap export/import menu, so the NFC method has to be
     * offered alongside QR and file once the user has picked that key to sign with.
     */
    private fun isColdCardSignerSelected() =
        walletAuthenticationViewModel.getInteractSingleSigner()?.isColdCard == true

    private fun showError(message: String) {
        hideLoading()
        NCToastMessage(requireActivity()).showError(message)
    }
}
