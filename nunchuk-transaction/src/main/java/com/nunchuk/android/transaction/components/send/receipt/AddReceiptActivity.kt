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

package com.nunchuk.android.transaction.components.send.receipt

import android.content.Context
import android.content.Intent
import android.nfc.tech.IsoDep
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.journeyapps.barcodescanner.ScanContract
import com.nunchuk.android.core.data.model.ClaimInheritanceTxParam
import com.nunchuk.android.core.data.model.RollOverWalletParam
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.data.model.isInheritanceClaimFlow
import com.nunchuk.android.core.data.model.isOffChainClaim
import com.nunchuk.android.core.constants.NativeErrorCode
import com.nunchuk.android.core.manager.ActivityManager
import com.nunchuk.android.core.matrix.SessionHolder
import com.nunchuk.android.core.nfc.BaseComposeNfcActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATSCARD_SWEEP_SLOT
import com.nunchuk.android.core.nfc.SweepType
import com.nunchuk.android.core.qr.startQRCodeScan
import com.nunchuk.android.core.util.InheritanceClaimTxDetailInfo
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.fromSATtoBTC
import com.nunchuk.android.core.util.isPendingSignatures
import com.nunchuk.android.core.util.isTaproot
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.core.wallet.WalletBottomSheetResult
import com.nunchuk.android.core.wallet.WalletComposeBottomSheet
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SatsCardSlot
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.defaultRate
import com.nunchuk.android.nav.args.AddReceiptArgs
import com.nunchuk.android.nav.args.AddReceiptType
import com.nunchuk.android.nav.args.ClaimTransactionArgs
import com.nunchuk.android.nav.args.FeeSettingArgs
import com.nunchuk.android.nav.args.FeeSettingStartDestination
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.share.satscard.SweepSatscardViewModel
import com.nunchuk.android.share.satscard.observerSweepSatscard
import com.nunchuk.android.transaction.R
import com.nunchuk.android.transaction.components.send.batchtransaction.BatchTransactionContent
import com.nunchuk.android.transaction.components.send.batchtransaction.BatchTransactionEvent
import com.nunchuk.android.transaction.components.send.batchtransaction.BatchTransactionViewModel
import com.nunchuk.android.transaction.components.send.batchtransaction.SelectAddressType
import com.nunchuk.android.transaction.components.send.confirmation.TaprootDraftTransaction
import com.nunchuk.android.transaction.components.send.confirmation.TransactionConfirmActivity
import com.nunchuk.android.transaction.components.send.confirmation.TransactionConfirmEvent
import com.nunchuk.android.transaction.components.send.confirmation.TransactionConfirmViewModel
import com.nunchuk.android.transaction.components.send.fee.EstimatedFeeEvent
import com.nunchuk.android.transaction.components.send.fee.EstimatedFeeViewModel
import com.nunchuk.android.transaction.components.utils.openTransactionDetailScreen
import com.nunchuk.android.transaction.components.utils.returnActiveRoom
import com.nunchuk.android.transaction.components.utils.showCreateTransactionError
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.widget.NCInfoDialog
import com.nunchuk.android.widget.NCInputDialog
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filter
import javax.inject.Inject


@AndroidEntryPoint
class AddReceiptActivity : BaseComposeNfcActivity() {

    @Inject
    lateinit var sessionHolder: SessionHolder

    private val args: AddReceiptArgs by lazy { AddReceiptArgs.fromBundle(intent.extras!!) }

    private val viewModel: AddReceiptViewModel by viewModels()
    private val estimateFeeViewModel: EstimatedFeeViewModel by viewModels()
    private val sweepSatscardViewModel: SweepSatscardViewModel by viewModels()
    private val transactionConfirmViewModel: TransactionConfirmViewModel by viewModels()
    private val batchTransactionViewModel: BatchTransactionViewModel by viewModels()

    private val qrLauncher = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { content ->
            viewModel.parseBtcUri(content)
        }
    }

    private val qrBatchLauncher = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { content ->
            batchTransactionViewModel.parseBtcUri(content)
        }
    }

    // Survives recreation (rotation, fold, resize) together with the restored NavHost back stack.
    private val flowState: AddReceiptFlowState by viewModels()
    private val selectAddressType get() = flowState.selectAddressType
    private val selectAddressName get() = flowState.selectAddressName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.init(args)

        supportFragmentManager.setFragmentResultListener(
            WalletComposeBottomSheet.TAG,
            this
        ) { _, bundle ->
            val result = bundle.parcelable<WalletBottomSheetResult>(WalletComposeBottomSheet.RESULT)
                ?: return@setFragmentResultListener
            if (args.type == AddReceiptType.BATCH) {
                if (result.walletId != null) {
                    batchTransactionViewModel.getFirstUnusedAddress(
                        walletId = result.walletId!!,
                        result.walletName.orEmpty()
                    )
                } else {
                    val interactingIndex = batchTransactionViewModel.getInteractingIndex()
                    if (interactingIndex != -1) {
                        batchTransactionViewModel.updateRecipient(
                            index = interactingIndex,
                            address = result.savedAddress?.address.orEmpty(),
                            selectAddressType = SelectAddressType.ADDRESS.ordinal,
                            selectAddressName = result.savedAddress?.label.orEmpty()
                        )
                    }
                }
            } else {
                if (result.walletId != null) {
                    viewModel.getFirstUnusedAddress(walletId = result.walletId!!)
                    selectAddressType.value = SelectAddressType.WALLET.ordinal
                    selectAddressName.value = result.walletName.orEmpty()
                } else {
                    viewModel.updateAddress(result.savedAddress?.address.orEmpty())
                    selectAddressType.value = SelectAddressType.ADDRESS.ordinal
                    selectAddressName.value = result.savedAddress?.label.orEmpty()
                }
            }
            supportFragmentManager.clearFragmentResult(WalletComposeBottomSheet.TAG)
        }
        transactionConfirmViewModel.init(
            walletId = args.walletId,
            txReceipts = listOf(
                TxReceipt(
                    address = args.address,
                    amount = args.outputAmount,
                    tokenAssetId = args.tokenAssetId,
                )
            ),
            subtractFeeFromAmount = args.subtractFeeFromAmount,
            // The signing-path picker counts the paths of the coins the spend will use.
            inputs = if (args.type == AddReceiptType.SELECT_PATH) args.inputs else emptyList(),
        )
        observerSweepSatscard(sweepSatscardViewModel, nfcViewModel) { args.walletId }
        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == REQUEST_SATSCARD_SWEEP_SLOT }) {
            sweepSatscardViewModel.init(
                viewModel.getAddReceiptState().address,
                estimateFeeViewModel.defaultRate
            )
            sweepSatscardViewModel.handleSweepBalance(
                IsoDep.get(it.tag),
                nfcViewModel.inputCvc.orEmpty(),
                args.slots.toList(),
                args.sweepType
            )
            nfcViewModel.clearScanInfo()
        }

        enableEdgeToEdge()
        setContent {
            val navController = rememberNavController()
            var draftTx by flowState.draftTx
            var dummySigningPaths by flowState.dummySigningPaths
            var selectingPaths by flowState.selectingPaths
            var timelockCoin by flowState.timelockCoin
            val state by viewModel.state.collectAsStateWithLifecycle()

            // After process death the restored back stack can sit on a step whose data (draft tx,
            // signing paths, timelock coin, the confirm view model's receipts) is gone. Return to
            // the first step, which recreates it; SELECT_PATH then re-runs its policy check below.
            LaunchedEffect(Unit) {
                if (flowState.consumeRestoredAfterProcessDeath()) {
                    navController.popBackStack(navController.graph.startDestinationId, false)
                }
            }

            LaunchedEffect(Unit) {
                transactionConfirmViewModel.event.collect {
                    if (it is TransactionConfirmEvent.DraftTaprootTransactionSuccess) {
                        hideLoading()
                        if (it.draftTransaction != null) {
                            draftTx = it.draftTransaction
                            navController.navigate(TaprootFeeSelection)
                        } else {
                            transactionConfirmViewModel.handleConfirmEvent()
                        }
                    } else if (it is TransactionConfirmEvent.ChooseSigningPathsSuccess) {
                        hideLoading()
                        navController.navigate(ChooseSigningPath)
                    } else if (it is TransactionConfirmEvent.ChooseSigningPolicy) {
                        hideLoading()
                        dummySigningPaths = it.result
                        navController.navigate(ChooseSigningPolicy(true)) {
                            popUpTo<ChooseSigningPolicy> {
                                inclusive = true
                            }
                        }
                    } else if (it is TransactionConfirmEvent.ShowTimeLockNotice) {
                        hideLoading()
                        timelockCoin = it.timeLockCoin
                        navController.navigate(TimelockNotice)
                    }
                }
            }

            // miniscript signing policy check
            if (args.type == AddReceiptType.SELECT_PATH) {
                LaunchedEffect(state.wallet) {
                    val wallet = state.wallet
                    // Once per flow: after recreation the restored back stack already holds the
                    // user's step, and re-running would pop it and re-check the policy.
                    if (wallet.id.isNotEmpty() && !flowState.signingPolicyChecked) {
                        flowState.signingPolicyChecked = true
                        if (wallet.addressType.isTaproot() && !state.isValueKeySetDisable) {
                            navController.navigate(ChooseSigningPath) {
                                popUpTo<ChooseSigningPolicy> {
                                    inclusive = true
                                }
                            }
                        } else if (!args.txId.isNullOrEmpty()) {
                            transactionConfirmViewModel.checkMiniscriptSigningPolicyTransaction(args.txId.orEmpty())
                        } else if (args.rollOverWalletParam != null) {
                            transactionConfirmViewModel.checkMiniscriptSigningPolicyRollOverTransaction(args.rollOverWalletParam!!)
                        } else if (args.separateAddresses) {
                            transactionConfirmViewModel.checkMiniscriptSigningPolicySeparateAddresses()
                        } else {
                            transactionConfirmViewModel.checkMiniscriptSigningPolicy(isSelectPath = true)
                        }
                    }
                }
            }

            val startDestination = when (args.type) {
                AddReceiptType.BATCH -> Batch
                AddReceiptType.ADD_RECEIPT -> Main
                AddReceiptType.SELECT_PATH -> ChooseSigningPolicy(false)
            }

            NavHost(
                navController = navController,
                startDestination = startDestination
            ) {
                composable<Main> {
                    val isWithdrawFlow = args.slots.isNotEmpty() || args.claimInheritanceTxParam.isInheritanceClaimFlow()
                    var event by remember { mutableStateOf<AddReceiptEvent?>(null) }
                    LaunchedEffect(Unit) {
                        viewModel.event.collect { event = it }
                    }

                    AddReceiptScreen(
                        state = state,
                        sweepType = args.sweepType,
                        isWithdrawFlow = isWithdrawFlow,
                        event = event,
                        selectAddressType = selectAddressType.value,
                        selectAddressName = selectAddressName.value,
                        onAddressChange = viewModel::handleReceiptChanged,
                        onPrivateNoteChange = viewModel::handlePrivateNoteChanged,
                        onCreateTransactionClick = {
                            transactionConfirmViewModel.setCustomizeTransaction(false)
                            val address = viewModel.getAddReceiptState().address
                            if (address.startsWith("bitcoin:", ignoreCase = true)) {
                                viewModel.parseBtcUriAndContinue(address)
                            } else {
                                viewModel.handleContinueEvent(true)
                            }
                        },
                        onCustomizeTransactionClick = {
                            transactionConfirmViewModel.setCustomizeTransaction(true)
                            viewModel.handleContinueEvent(false)
                        },
                        onScanClick = {
                            startQRCodeScan(qrLauncher)
                        },
                        onDropdownClick = {
                            val walletTypeFilter = if (args.tokenAssetId.isNotEmpty()) {
                                WalletComposeBottomSheet.FILTER_LIQUID_ONLY
                            } else {
                                WalletComposeBottomSheet.FILTER_NON_LIQUID
                            }
                            WalletComposeBottomSheet.show(
                                supportFragmentManager,
                                // For relative-timelock miniscript wallets, allow sending to a new
                                // unused address inside the same wallet to reset the timelock.
                                exclusiveAssistedWalletIds = if (state.hasRelativeTimelock) {
                                    arrayListOf()
                                } else {
                                    arrayListOf(args.walletId)
                                },
                                exclusiveAddresses = arrayListOf(viewModel.getAddReceiptState().address),
                                configArgs = WalletComposeBottomSheet.ConfigArgs(
                                    flags = WalletComposeBottomSheet.fromFlags(
                                        WalletComposeBottomSheet.SHOW_ADDRESS,
                                        walletTypeFilter,
                                    )
                                )
                            )
                        },
                        onClearSelection = {
                            viewModel.updateAddress("")
                            selectAddressType.value = SelectAddressType.NONE.ordinal
                            selectAddressName.value = ""
                        },
                        onBackClick = { finish() },
                        onEventHandled = { event = null },
                        onParseBtcUri = viewModel::parseBtcUri,
                    )
                }
                composable<Batch> {
                    val batchState by batchTransactionViewModel.state.collectAsStateWithLifecycle()
                    BatchTransactionContent(
                        recipientList = batchState.recipients,
                        note = batchState.note,
                        isEnableRemoveRecipient = batchTransactionViewModel.isEnableRemoveRecipient(),
                        onInputAmountChange = { index, amount ->
                            batchTransactionViewModel.updateRecipient(index, amount = amount)
                        },
                        onSwitchBtcAndCurrency = { index, isBtc ->
                            batchTransactionViewModel.updateRecipient(index, isBtc = isBtc)
                        },
                        onInputAddressChange = { index, address ->
                            batchTransactionViewModel.updateRecipient(index, address = address)
                        },
                        onScanClick = { index ->
                            batchTransactionViewModel.setInteractingIndex(index)
                            startQRCodeScan(qrBatchLauncher)
                        },
                        isEnableCreateTransaction = batchTransactionViewModel.isEnableCreateTransaction(),
                        onInputNoteChange = batchTransactionViewModel::updateNoteChange,
                        onAddRecipient = batchTransactionViewModel::addRecipient,
                        onRemoveRecipient = batchTransactionViewModel::removeRecipient,
                        onCreateTransactionClick = {
                            batchTransactionViewModel.createTransaction(false, args.availableAmount, it)
                        },
                        onDropdownClick = { index, selectAddressType ->
                            if (selectAddressType == SelectAddressType.NONE.ordinal) {
                                batchTransactionViewModel.setInteractingIndex(index)
                                WalletComposeBottomSheet.show(
                                    supportFragmentManager,
                                    exclusiveAssistedWalletIds = arrayListOf(args.walletId) + batchTransactionViewModel.getRecipients()
                                        .map { it.walletId },
                                    configArgs = WalletComposeBottomSheet.ConfigArgs(
                                        flags = WalletComposeBottomSheet.fromFlags(
                                            WalletComposeBottomSheet.SHOW_ADDRESS,
                                        )
                                    ),
                                    exclusiveAddresses = batchTransactionViewModel.getRecipients().map { it.address }
                                )
                            } else {
                                batchTransactionViewModel.updateRecipient(
                                    index = index,
                                    selectAddressType = SelectAddressType.NONE.ordinal,
                                    address = "",
                                    invalidAddress = false,
                                )
                                batchTransactionViewModel.setInteractingIndex(-1)
                            }
                        },
                        onCustomizeTransactionClick = {
                            batchTransactionViewModel.createTransaction(true, args.availableAmount, it)
                        },
                        onSendAllRemainingClick = {
                            batchTransactionViewModel.sendAllRemaining(args.availableAmount, it)
                        }
                    )
                }
                composable<TaprootFeeSelection> { entry ->
                    val confirmTransactionUiState by transactionConfirmViewModel.uiState.collectAsStateWithLifecycle()
                    val tx = draftTx
                    LaunchedEffect(tx) {
                        // Guard: the process-death reset above may already have popped this entry.
                        if (tx == null && navController.currentBackStackEntry?.id == entry.id) {
                            navController.popBackStack()
                        }
                    }
                    if (tx != null) {
                        FeeSelectionScreen(
                            isAutoFeeSelectionEnabled = confirmTransactionUiState.feeSelectionSetting.automaticFeeEnabled,
                            draftTx = tx,
                            signers = state.signers,
                            onFeeSettingsClick = {
                                navigator.openFeeSettingsScreen(
                                    this@AddReceiptActivity, args = FeeSettingArgs(
                                        destination = FeeSettingStartDestination.TAPROOT_FEE_SELECTION
                                    )
                                )
                            },
                            onContinue = { keySetIndex ->
                                transactionConfirmViewModel.handleConfirmEvent(keySetIndex = keySetIndex)
                            }
                        )
                    }
                }
                composable<ChooseSigningPath> {
                    val scriptNode = state.scriptNode
                    if (scriptNode != null) {
                        ChooseSigningPathScreen(
                            state = state,
                            onContinue = { isKeyPathSelected ->
                                if (args.type == AddReceiptType.SELECT_PATH) {
                                    if (isKeyPathSelected) {
                                        signingPathSelected(null)
                                    } else {
                                        transactionConfirmViewModel.checkMiniscriptSigningPolicyTransaction(
                                            args.txId.orEmpty()
                                        )
                                    }
                                } else {
                                    if (isKeyPathSelected) {
                                        transactionConfirmViewModel.draftMiniscriptTransaction()
                                    } else {
                                        transactionConfirmViewModel.checkMiniscriptSigningPolicy()
                                    }
                                }
                            },
                        )
                    }
                }
                composable<ChooseSigningPolicy> {
                    val route = it.toRoute<ChooseSigningPolicy>()
                    val scriptNode = state.scriptNode
                    if (scriptNode != null) {
                        SelectScriptPathPolicyScreen(
                            isSelectingPathEnabled = route.isSelectingModeEnabled,
                            scriptNode = scriptNode,
                            signers = state.signers,
                            signingPaths = if (route.isSelectingModeEnabled) dummySigningPaths else dummySigningPaths.filter { (path, _) ->
                                path in selectingPaths
                            },
                            subNodeFollowParents = state.subNodeFollowParents,
                            onContinue = { signingPaths ->
                                if (signingPaths.size == 1) {
                                    val signingPath = signingPaths.first()
                                    if (args.type == AddReceiptType.SELECT_PATH) {
                                        signingPathSelected(signingPath)
                                    } else {
                                        transactionConfirmViewModel.draftMiniscriptTransaction(
                                            signingPath = signingPath
                                        )
                                    }
                                } else if (signingPaths.isNotEmpty()) {
                                    selectingPaths = signingPaths
                                    navController.navigate(ChooseSigningPolicy(false))
                                }
                            }
                        )
                    }
                }
                composable<TimelockNotice> {
                    timelockCoin?.let { timelockCoin ->
                        TimelockNoticeScreen(
                            timelockCoin = timelockCoin,
                            walletId = args.walletId,
                            onContinue = { isSendAll, coins ->
                                if (!isSendAll && args.type == AddReceiptType.BATCH) {
                                    navigator.openInputAmountScreen(
                                        activityContext = this@AddReceiptActivity,
                                        walletId = args.walletId,
                                        availableAmount = coins
                                            .sumOf { it.amount.value }.toDouble().fromSATtoBTC(),
                                        inputs = coins
                                    )
                                } else {
                                    transactionConfirmViewModel.run {
                                        updateInputs(isSendAll, coins)
                                        handleConfirmEvent(
                                            keySetIndex = if (timelockCoin.signingPath != null) 1 else 0,
                                            signingPath = timelockCoin.signingPath
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        observer()
    }

    private fun observer() {
        flowObserver(estimateFeeViewModel.event, collector = ::handleEstimateFeeEvent)
        flowObserver(transactionConfirmViewModel.event, collector = ::handleCreateTransactionEvent)
        flowObserver(viewModel.event) { event ->
            when (event) {
                is AddReceiptEvent.AcceptedAddressEvent -> {
                    val isLiquid = viewModel.getAddReceiptState().wallet.walletType == WalletType.LIQUID
                    if (isLiquid && event.isCreateTransaction) {
                        createLiquidTransactionDirect()
                    } else if (isLiquid) {
                        openTransactionConfirmForLiquid()
                    } else if (event.isCreateTransaction || event.isMiniscript) {
                        estimateFeeViewModel.getEstimateFeeRates(false)
                    } else {
                        openEstimatedFeeScreen()
                    }
                }
                is AddReceiptEvent.Loading -> {
                    if (event.isLoading) showLoading() else hideLoading()
                }
                is AddReceiptEvent.ShowError -> {
                    NCToastMessage(this).showError(event.message)
                }
                is AddReceiptEvent.ParseBtcUriEvent -> {
                    selectAddressType.value = SelectAddressType.NONE.ordinal
                    selectAddressName.value = ""
                }
                is AddReceiptEvent.RequirePassphrase -> {
                    NCInputDialog(this).showDialog(
                        title = getString(R.string.nc_transaction_enter_passphrase),
                        errorMessage = event.errorMessage,
                        onConfirmed = { passphrase -> viewModel.sendPassphrase(passphrase) },
                        onCanceled = {
                            viewModel.updateAddress("")
                            selectAddressType.value = SelectAddressType.NONE.ordinal
                            selectAddressName.value = ""
                        },
                    )
                }
                else -> Unit
            }
        }
        flowObserver(batchTransactionViewModel.event) { event ->
            when (event) {
                is BatchTransactionEvent.Error -> NCToastMessage(this).showError(event.message)
                is BatchTransactionEvent.Loading -> if (event.loading) showLoading() else hideLoading()
                BatchTransactionEvent.InsufficientFundsEvent -> {
                    if (args.inputs.isNotEmpty()) {
                        NCToastMessage(this).showError(getString(R.string.nc_send_amount_too_large))
                    } else {
                        NCToastMessage(this).showError(getString(R.string.nc_transaction_insufficient_funds))
                    }
                }
                BatchTransactionEvent.InsufficientFundsLockedCoinEvent -> {
                    NCInfoDialog(this).showDialog(message = getString(R.string.nc_send_all_locked_coin_msg))
                }
                is BatchTransactionEvent.CheckAddressSuccess -> {
                    transactionConfirmViewModel.setCustomizeTransaction(event.isCustomTx)
                    if (event.isCustomTx && !event.isMiniscript) {
                        openEstimatedFeeScreen()
                    } else {
                        estimateFeeViewModel.getEstimateFeeRates(false)
                    }
                }
            }
        }
    }

    private fun signingPathSelected(signingPath: SigningPath?) {
        hideLoading()
        setResult(RESULT_OK, Intent().apply {
            putExtra(
                GlobalResultKey.SIGNING_PATH,
                signingPath
            )
        })
        finish()
    }

    private fun handleEstimateFeeEvent(event: EstimatedFeeEvent) {
        val state = viewModel.getAddReceiptState()
        if (event is EstimatedFeeEvent.GetFeeRateSuccess) {
            if (args.type == AddReceiptType.BATCH) {
                handleCreateTransaction(
                    txReceipts = batchTransactionViewModel.getTxReceiptList(),
                    subtractFeeFromAmount = batchTransactionViewModel.getSubtractFeeFromAmount(),
                    note = batchTransactionViewModel.getNote(),
                    state = state,
                    event = event
                )
            } else {
                val address = state.address
                val (finalAmount, subtractFeeFromAmount) = resolveOutputAmount(state.amount)
                handleCreateTransaction(
                    txReceipts = listOf(
                        TxReceipt(
                            address = address,
                            amount = finalAmount,
                            tokenAssetId = args.tokenAssetId,
                        )
                    ),
                    subtractFeeFromAmount = subtractFeeFromAmount,
                    note = state.privateNote,
                    state = state,
                    event = event
                )
            }
        } else if (event is EstimatedFeeEvent.EstimatedFeeErrorEvent) {
            showEventError(event.message)
        }
    }

    private fun handleCreateTransactionEvent(event: TransactionConfirmEvent) {
        when (event) {
            is TransactionConfirmEvent.CreateTxErrorEvent -> {
                val isLiquid =
                    viewModel.getAddReceiptState().wallet.walletType == WalletType.LIQUID
                // Liquid: not enough LBTC for fee -> open confirm screen with its banner instead of a toast.
                if (isLiquid && event.code == NativeErrorCode.COIN_SELECTION_ERROR) {
                    hideLoading()
                    openTransactionConfirmForLiquid()
                } else {
                    showCreateTransactionError(event.resolveMessage(this))
                }
            }
            is TransactionConfirmEvent.CreateTxSuccessEvent -> {
                hideLoading()
                if (transactionConfirmViewModel.isInheritanceClaimingFlow()) {
                    ActivityManager.popUntilRoot()
                    if (event.transaction.isPendingSignatures() && args.claimInheritanceTxParam.isOffChainClaim()) {
                        navigator.openClaimTransactionScreen(
                            activityContext = this,
                            args = ClaimTransactionArgs(
                                transaction = event.transaction,
                                masterSignerIds = args.claimInheritanceTxParam?.masterSignerIds.orEmpty(),
                                derivationPaths = args.claimInheritanceTxParam?.derivationPaths.orEmpty(),
                                magic = args.claimInheritanceTxParam?.magicalPhrase.orEmpty(),
                                registrationBsms = args.claimInheritanceTxParam?.registrationBsms.orEmpty(),
                            )
                        )
                    } else if (event.walletId.isNullOrEmpty()) {
                        navigator.openTransactionDetailsScreen(
                            activityContext = this,
                            walletId = "",
                            txId = event.transaction.txId,
                            transaction = event.transaction,
                            inheritanceClaimTxDetailInfo = InheritanceClaimTxDetailInfo(
                                changePos = event.transaction.changeIndex
                            )
                        )
                    } else {
                        navigator.openTransactionDetailsScreen(
                            activityContext = this,
                            walletId = event.walletId,
                            txId = event.transaction.txId,
                            inheritanceClaimTxDetailInfo = InheritanceClaimTxDetailInfo(
                                changePos = event.transaction.changeIndex,
                            )
                        )
                    }
                } else {
                    navigator.returnToMainScreen(this)
                    openTransactionDetailScreen(
                        event.transaction.txId,
                        args.walletId,
                        sessionHolder.getActiveRoomIdSafe(),
                    )
                }
            }

            is TransactionConfirmEvent.LoadingEvent -> showLoading(
                message = if (event.isClaimInheritance) getString(
                    R.string.nc_withdrawal_in_progress
                ) else null
            )

            is TransactionConfirmEvent.InitRoomTransactionError -> showCreateTransactionError(event.message)
            is TransactionConfirmEvent.InitRoomTransactionSuccess -> returnActiveRoom(event.roomId)
            is TransactionConfirmEvent.AssignTagEvent -> {}
            is TransactionConfirmEvent.AssignTagError -> {
                hideLoading()
                NCToastMessage(this).showError(event.message)
            }

            is TransactionConfirmEvent.AssignTagSuccess -> {
                hideLoading()
                NCToastMessage(this).showMessage(getString(R.string.nc_tags_assigned))
                openTransactionDetailScreen(
                    event.txId,
                    args.walletId,
                    sessionHolder.getActiveRoomIdSafe(),
                )
            }

            is TransactionConfirmEvent.CustomizeTransaction -> {
                openEstimatedFeeScreen(signingPath = event.signingPath)
            }

            is TransactionConfirmEvent.AutoSelectSigningPath -> signingPathSelected(event.signingPath)

            else -> {}
        }
    }

    /**
     * Amount and subtract-fee flag when a BIP21 URI scanned on this screen carries an amount.
     * Hardcoding the flag to false broke send-all-by-URI: the draft asked for balance + fee and
     * always failed with COIN_SELECTION_ERROR.
     */
    private fun resolveOutputAmount(uriAmount: Amount): Pair<Double, Boolean> =
        if (uriAmount.value > 0) {
            val finalAmount = uriAmount.pureBTC()
            // Sweep only if the user asked to send all and the URI wants the whole balance;
            // deriving it from the amount alone would silently underpay a matching invoice.
            finalAmount to (args.subtractFeeFromAmount && finalAmount >= args.availableAmount)
        } else {
            args.outputAmount to args.subtractFeeFromAmount
        }

    fun openEstimatedFeeScreen(
        signingPath: SigningPath? = null
    ) {
        if (args.type == AddReceiptType.BATCH) {
            navigator.openEstimatedFeeScreen(
                activityContext = this,
                walletId = args.walletId,
                availableAmount = args.availableAmount,
                txReceipts = batchTransactionViewModel.getTxReceiptList(),
                privateNote = batchTransactionViewModel.getNote(),
                subtractFeeFromAmount = batchTransactionViewModel.getSubtractFeeFromAmount(),
                sweepType = args.sweepType,
                slots = args.slots,
                inputs = args.inputs,
                claimInheritanceTxParam = args.claimInheritanceTxParam,
                signingPath = signingPath
            )
        } else {
            val state = viewModel.getAddReceiptState()
            val address = state.address
            val privateNote = state.privateNote
            val (finalAmount, subtractFeeFromAmount) = resolveOutputAmount(state.amount)
            navigator.openEstimatedFeeScreen(
                activityContext = this,
                walletId = args.walletId,
                availableAmount = args.availableAmount,
                txReceipts = listOf(
                    TxReceipt(
                        address = address,
                        amount = finalAmount,
                        tokenAssetId = args.tokenAssetId,
                    )
                ),
                privateNote = privateNote,
                subtractFeeFromAmount = subtractFeeFromAmount,
                sweepType = args.sweepType,
                slots = args.slots,
                inputs = args.inputs,
                claimInheritanceTxParam = args.claimInheritanceTxParam,
                signingPath = signingPath
            )
        }
    }

    private fun openTransactionConfirmForLiquid() {
        val state = viewModel.getAddReceiptState()
        val finalAmount = if (state.amount.value > 0) state.amount.pureBTC() else args.outputAmount
        val subtractFeeFromAmount =
            if (state.amount.value > 0) false else args.subtractFeeFromAmount
        TransactionConfirmActivity.start(
            activityContext = this,
            walletId = args.walletId,
            availableAmount = args.availableAmount,
            txReceipts = listOf(
                TxReceipt(
                    address = state.address,
                    amount = finalAmount,
                    tokenAssetId = args.tokenAssetId,
                )
            ),
            privateNote = state.privateNote,
            subtractFeeFromAmount = subtractFeeFromAmount,
            manualFeeRate = 0,
            sweepType = args.sweepType,
            slots = args.slots,
            claimInheritanceTxParam = args.claimInheritanceTxParam,
            inputs = args.inputs,
            signingPath = null,
            actionButtonText = "",
            antiFeeSniping = state.antiFeeSniping,
        )
    }

    private fun createLiquidTransactionDirect() {
        val state = viewModel.getAddReceiptState()
        val finalAmount = if (state.amount.value > 0) state.amount.pureBTC() else args.outputAmount
        val subtractFeeFromAmount =
            if (state.amount.value > 0) false else args.subtractFeeFromAmount
        transactionConfirmViewModel.init(
            walletId = args.walletId,
            txReceipts = listOf(
                TxReceipt(
                    address = state.address,
                    amount = finalAmount,
                    tokenAssetId = args.tokenAssetId,
                )
            ),
            subtractFeeFromAmount = subtractFeeFromAmount,
            privateNote = state.privateNote,
            manualFeeRate = -1,
            inputs = args.inputs,
            antiFeeSniping = state.antiFeeSniping,
        )
        transactionConfirmViewModel.handleConfirmEvent(true)
    }

    private fun handleCreateTransaction(
        txReceipts: List<TxReceipt>,
        subtractFeeFromAmount: Boolean,
        note: String,
        state: AddReceiptState,
        event: EstimatedFeeEvent.GetFeeRateSuccess
    ) {
        if (args.slots.isNotEmpty()) {
            startNfcFlow(REQUEST_SATSCARD_SWEEP_SLOT)
        } else {
            val manualFeeRate =
                if (transactionConfirmViewModel.isInheritanceClaimingFlow()) event.estimateFeeRates.priorityRate else event.estimateFeeRates.defaultRate
            transactionConfirmViewModel.init(
                walletId = args.walletId,
                txReceipts = txReceipts,
                subtractFeeFromAmount = subtractFeeFromAmount,
                privateNote = note,
                manualFeeRate = manualFeeRate,
                slots = args.slots,
                inputs = args.inputs,
                claimInheritanceTxParam = args.claimInheritanceTxParam,
                antiFeeSniping = viewModel.getAddReceiptState().antiFeeSniping,
            )
            if (state.scriptNode != null) {
                if (state.addressType.isTaproot() && !state.isValueKeySetDisable) {
                    transactionConfirmViewModel.checkMiniscriptSigningPaths()
                } else {
                    transactionConfirmViewModel.checkMiniscriptSigningPolicy()
                }
            } else if (state.addressType.isTaproot() && !state.isValueKeySetDisable) {
                transactionConfirmViewModel.checkShowTaprootDraftTransaction()
            } else {
                transactionConfirmViewModel.handleConfirmEvent(true)
            }
        }
    }

    private fun showEventError(message: String) {
        NCToastMessage(this).showError(message)
    }

    val availableAmount: Double
        get() = args.availableAmount

    companion object {

        fun selectMiniscriptSigningPath(
            activityContext: Context,
            launcher: ActivityResultLauncher<Intent>,
            walletId: String,
            txId: String?,
            outputAmount: Double,
            address: String = "",
            subtractFeeFromAmount: Boolean = false,
            rollOverWalletParam: RollOverWalletParam?,
            inputs: List<UnspentOutput> = emptyList(),
            separateAddresses: Boolean = false,
        ) {
            launcher.launch(
                Intent(activityContext, AddReceiptActivity::class.java).apply {
                    putExtras(
                        AddReceiptArgs(
                            walletId = walletId,
                            type = AddReceiptType.SELECT_PATH,
                            txId = txId,
                            outputAmount = outputAmount,
                            address = address,
                            subtractFeeFromAmount = subtractFeeFromAmount,
                            rollOverWalletParam = rollOverWalletParam,
                            inputs = inputs,
                            separateAddresses = separateAddresses,
                        ).buildBundle()
                    )
                }
            )
        }

        fun start(
            activityContext: Context,
            walletId: String,
            outputAmount: Double,
            availableAmount: Double,
            address: String = "",
            privateNote: String = "",
            subtractFeeFromAmount: Boolean = false,
            slots: List<SatsCardSlot> = emptyList(),
            sweepType: SweepType = SweepType.NONE,
            inputs: List<UnspentOutput> = emptyList(),
            claimInheritanceTxParam: ClaimInheritanceTxParam? = null,
            receiptType: AddReceiptType = AddReceiptType.ADD_RECEIPT,
            tokenAssetId: String = "",
        ) {
            val intent = Intent(activityContext, AddReceiptActivity::class.java).apply {
                putExtras(
                    AddReceiptArgs(
                        walletId = walletId,
                        outputAmount = outputAmount,
                        availableAmount = availableAmount,
                        subtractFeeFromAmount = subtractFeeFromAmount,
                        slots = slots,
                        address = address,
                        privateNote = privateNote,
                        sweepType = sweepType,
                        inputs = inputs,
                        claimInheritanceTxParam = claimInheritanceTxParam,
                        type = receiptType,
                        tokenAssetId = tokenAssetId,
                    ).buildBundle()
                )
            }
            activityContext.startActivity(intent)
        }
    }
}

/**
 * Flow state of [AddReceiptActivity] that must outlive activity recreation.
 *
 * The selected address survives process death. The draft tx, signing paths and timelock coin are
 * SDK results too large or not Parcelable to save; they live only as long as this instance, and
 * after process death [consumeRestoredAfterProcessDeath] sends the flow back to the step that
 * recomputes them.
 */
class AddReceiptFlowState(savedStateHandle: SavedStateHandle) : ViewModel() {
    val selectAddressType = savedStateHandle.savedMutableState(KEY_SELECT_ADDRESS_TYPE, SelectAddressType.NONE.ordinal)
    val selectAddressName = savedStateHandle.savedMutableState(KEY_SELECT_ADDRESS_NAME, "")
    val draftTx = mutableStateOf<TaprootDraftTransaction?>(null)
    val dummySigningPaths = mutableStateOf(emptyList<Pair<SigningPath, Amount>>())
    val selectingPaths = mutableStateOf<List<SigningPath>>(emptyList())
    val timelockCoin = mutableStateOf<TimelockCoin?>(null)

    // Not saved on purpose: after process death the policy check must run again to rebuild
    // dummySigningPaths.
    var signingPolicyChecked = false

    // The flag is in the saved state but this instance is new: the process was killed.
    private var restoredAfterProcessDeath = savedStateHandle.get<Boolean>(KEY_STARTED) == true

    init {
        savedStateHandle[KEY_STARTED] = true
    }

    /** True once if this flow was restored after process death. */
    fun consumeRestoredAfterProcessDeath(): Boolean =
        restoredAfterProcessDeath.also { restoredAfterProcessDeath = false }

    private companion object {
        const val KEY_STARTED = "AddReceiptFlowState.started"
        const val KEY_SELECT_ADDRESS_TYPE = "AddReceiptFlowState.selectAddressType"
        const val KEY_SELECT_ADDRESS_NAME = "AddReceiptFlowState.selectAddressName"
    }
}

/** A [MutableState] that writes every new value through to this handle under [key]. */
private fun <T> SavedStateHandle.savedMutableState(key: String, default: T): MutableState<T> {
    val state = mutableStateOf(get<T>(key) ?: default)
    val handle = this
    return object : MutableState<T> {
        override var value: T
            get() = state.value
            set(newValue) {
                state.value = newValue
                handle[key] = newValue
            }

        override fun component1(): T = value
        override fun component2(): (T) -> Unit = { value = it }
    }
}
