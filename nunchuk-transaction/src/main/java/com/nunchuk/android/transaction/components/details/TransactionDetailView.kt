package com.nunchuk.android.transaction.components.details

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentEnforcement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.nunchuk.android.compose.CosignStatusView
import com.nunchuk.android.compose.NcIcon
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcScaffold
import com.nunchuk.android.compose.NcSwitch
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.backgroundMidGray
import com.nunchuk.android.compose.coin.MODE_VIEW_ONLY
import com.nunchuk.android.compose.coin.PreviewCoinCard
import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.compose.fillPink
import com.nunchuk.android.compose.lightGray
import com.nunchuk.android.compose.miniscript.ScriptMode
import com.nunchuk.android.compose.miniscript.ScriptNodeData
import com.nunchuk.android.compose.miniscript.ScriptNodeTree
import com.nunchuk.android.compose.signer.TransactionSignerView
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.miniscript.MiniscriptUtil
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.util.InheritanceClaimTxDetailInfo
import com.nunchuk.android.core.util.canBroadCast
import com.nunchuk.android.core.util.changeOutputsByVout
import com.nunchuk.android.core.util.getBTCAmount
import com.nunchuk.android.core.util.getLbtcAmount
import com.nunchuk.android.core.util.getUsdtTokenAmount
import com.nunchuk.android.core.util.getFormatDate
import com.nunchuk.android.core.util.getPendingSignatures
import com.nunchuk.android.core.util.hadBroadcast
import com.nunchuk.android.core.util.isPendingSignatures
import com.nunchuk.android.core.util.isRejected
import com.nunchuk.android.core.util.isTaproot
import com.nunchuk.android.core.util.isValueKeySetDisable
import com.nunchuk.android.core.util.signDone
import com.nunchuk.android.core.util.truncatedAddress
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.TxOutput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.byzantine.isKeyHolderLimited
import com.nunchuk.android.model.byzantine.isObserver
import com.nunchuk.android.model.transaction.ServerTransaction
import com.nunchuk.android.model.transaction.ServerTransactionType
import com.nunchuk.android.transaction.R
import com.nunchuk.android.transaction.components.details.view.AmountView
import com.nunchuk.android.transaction.components.details.view.ChangeAddressView
import com.nunchuk.android.transaction.components.details.view.InspectAddressBottomSheet
import com.nunchuk.android.transaction.components.details.view.PendingSignatureStatusView
import com.nunchuk.android.transaction.components.details.view.TimeLockUtilView
import com.nunchuk.android.transaction.components.details.view.TransactionOutputItem
import com.nunchuk.android.type.TransactionStatus
import com.nunchuk.android.utils.formatByHour
import com.nunchuk.android.utils.simpleWeekDayYearFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailView(
    isDummyTx: Boolean = false,
    isInheritanceClaim: Boolean = false,
    inheritanceClaimTxDetailInfo: InheritanceClaimTxDetailInfo? = null,
    walletId: String,
    txId: String,
    state: TransactionDetailsState = TransactionDetailsState(),
    miniscriptUiState: TransactionMiniscriptUiState = TransactionMiniscriptUiState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    isShowRetryButton: Boolean = false,
    onRetryClick: () -> Unit = {},
    onShowMore: () -> Unit = {},
    onSignClick: (SignerModel) -> Unit = {},
    onBroadcastClick: () -> Unit = {},
    onViewOnBlockExplorer: () -> Unit = {},
    onManageCoinClick: () -> Unit = {},
    onEditNote: () -> Unit = {},
    onEditChangeCoin: (UnspentOutput) -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onPreimageSuccess: (String) -> Unit = {},
    onSetPendingSignNodeId: (String) -> Unit = {}
) {
    var showDetail by rememberSaveable { mutableStateOf(false) }
    var showInputCoin by rememberSaveable { mutableStateOf(false) }
    var inspectAddress by rememberSaveable { mutableStateOf<String?>(null) }
    val isValueKeySetDisable = state.wallet.isValueKeySetDisable
    var isExpanded by rememberSaveable(isValueKeySetDisable) { mutableStateOf(isValueKeySetDisable) }
    var preImageScriptMode by rememberSaveable { mutableStateOf<ScriptNode?>(null) }
    val preimageBottomSheetState = rememberModalBottomSheetState()
    val isClaimTransaction = inheritanceClaimTxDetailInfo != null || isInheritanceClaim
    val transaction =
        if (inheritanceClaimTxDetailInfo != null) state.transaction.copy(changeIndex = inheritanceClaimTxDetailInfo.changePos) else state.transaction
    val outputs = when {
        transaction.isReceive -> transaction.receiveOutputs
        // Inheritance-claim transactions carry no per-output change flag, only a change position
        // (transaction.changeIndex); the change output is listed under "Change address" instead.
        isClaimTransaction ->
            transaction.outputs.filterIndexed { index, output -> index != transaction.changeIndex && !output.isChange }

        else -> transaction.outputs.filter { !it.isChange }
    }
    // Only outputs leaving the wallet count toward the amount shown in the header.
    val amountOutputs = if (transaction.isReceive) {
        transaction.receiveOutputs
    } else transaction.outputs.filter { !it.isReceive }
    // The index in outputs is the vout.
    val changeOutputs = remember(transaction, isClaimTransaction) {
        transaction.changeOutputsByVout(useChangeIndex = isClaimTransaction)
    }
    val signerMap by remember(state.signers) {
        derivedStateOf {
            state.signers.associateBy { it.fingerPrint }
        }
    }
    val hasChange: Boolean = changeOutputs.isNotEmpty()
    val keySetMap = remember(state.transaction, state.defaultKeySetIndex) {
        transaction.keySetStatus.withIndex().associate { it.index to it.value }
    }
    val addressType = state.wallet.addressType
    val firstKeySet = if (!isValueKeySetDisable) keySetMap[state.defaultKeySetIndex] else null
    val isMiniscriptTaprootSingleKeyPathTransaction =
        addressType.isTaproot() && miniscriptUiState.isMiniscriptWallet && state.defaultKeySetIndex == 0 && state.wallet.totalRequireSigns == 1

    val signedSigner = remember(transaction.signedSigner) {
        transaction.signedSigner.map { it.toModel() }.toSet()
    }

    NcScaffold(
        modifier = Modifier.systemBarsPadding(),
        snackState = snackbarHostState,
        topBar = {
            NcTopAppBar(
                title = stringResource(R.string.nc_transaction_details),
                textStyle = NunchukTheme.typography.titleLarge,
                isBack = false,
                actions = {
                    IconButton(onClick = onShowMore) {
                        NcIcon(
                            painter = painterResource(id = R.drawable.ic_more),
                            contentDescription = stringResource(R.string.nc_transaction_back),
                        )
                    }
                }
            )
        },
        bottomBar = {
            TransactionDetailBottomBar(
                transaction = transaction,
                inheritanceClaimTxDetailInfo = inheritanceClaimTxDetailInfo,
                state = state,
                miniscriptUiState = miniscriptUiState,
                isShowRetryButton = isShowRetryButton,
                onRetryClick = onRetryClick,
                onBroadcastClick = onBroadcastClick,
                onViewOnBlockExplorer = onViewOnBlockExplorer
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            item {
                TransactionHeader(
                    isDummyTx = isDummyTx,
                    inheritanceClaimTxDetailInfo = inheritanceClaimTxDetailInfo,
                    isTimelockedActive = miniscriptUiState.isTimelockedActive,
                    transaction = state.transaction,
                    serverTransaction = state.serverTransaction,
                    allTxCoins = state.coins,
                    outputs = outputs,
                    amountOutputs = amountOutputs,
                    userRole = state.userRole,
                    showDetail = showDetail,
                    onShowDetails = { showDetail = !showDetail },
                    onManageCoinClick = onManageCoinClick,
                    isLiquid = state.isLiquidWallet,
                    usdtAssetId = state.usdtAssetId,
                )
            }

            if (showDetail) {
                item {
                    Text(
                        text = if (state.transaction.isReceive)
                            stringResource(R.string.nc_transaction_receive_at)
                        else stringResource(R.string.nc_transaction_send_to),
                        style = NunchukTheme.typography.titleSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(color = MaterialTheme.colorScheme.backgroundMidGray)
                            .padding(16.dp),
                    )
                }

                itemsIndexed(outputs) { index, output ->
                    TransactionOutputItem(
                        savedAddresses = state.savedAddress,
                        output = output,
                        onCopyText = onCopyText,
                        onInspectAddress = { inspectAddress = it },
                        hideFiatCurrency = state.hideFiatCurrency,
                        usdtAssetId = state.usdtAssetId,
                    )

                    if (!transaction.isReceive || index < outputs.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.backgroundMidGray,
                            thickness = 1.dp
                        )
                    }
                }

                if (!transaction.isReceive) {
                    item {
                        TransactionEstimateFee(
                            modifier = Modifier.padding(top = 24.dp),
                            fee = transaction.fee,
                            hideFiatCurrency = state.hideFiatCurrency,
                            isLiquid = state.isLiquidWallet,
                            lbtcAssetId = state.lbtcAssetId,
                            usdtAssetId = state.usdtAssetId,
                        )
                    }

                    if (!state.isLiquidWallet) {
                        item {
                            TransactionTotalAmount(
                                modifier = Modifier.padding(top = 16.dp),
                                total = transaction.totalAmount,
                                fee = transaction.fee,
                                outputs = outputs,
                                hideFiatCurrency = state.hideFiatCurrency,
                                isLiquid = state.isLiquidWallet,
                                lbtcAssetId = state.lbtcAssetId,
                                usdtAssetId = state.usdtAssetId,
                            )
                        }
                    }
                }

                if (hasChange) {
                    item {
                        Box(
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .fillMaxWidth()
                                .background(color = MaterialTheme.colorScheme.backgroundMidGray)
                                .padding(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.nc_transaction_change_address),
                                style = NunchukTheme.typography.titleSmall,
                            )
                        }
                    }

                    items(changeOutputs, key = { (vout, _) -> "change-$vout" }) { (vout, txOutput) ->
                        val coin = state.coins.find { it.vout == vout }
                        ChangeAddressView(
                            txOutput = txOutput,
                            output = coin,
                            tags = state.tags,
                            onCopyText = onCopyText,
                            onInspectAddress = { inspectAddress = it },
                            hideFiatCurrency = state.hideFiatCurrency,
                            usdtAssetId = state.usdtAssetId,
                            onClick = coin?.let { changeCoin -> { onEditChangeCoin(changeCoin) } },
                        )
                    }
                }

                if (txId.isNotEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .padding(top = if (transaction.isReceive) 0.dp else 16.dp)
                                .fillMaxWidth()
                                .background(color = MaterialTheme.colorScheme.backgroundMidGray)
                                .padding(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.nc_transaction_note),
                                style = NunchukTheme.typography.titleSmall,
                            )

                            Text(
                                text = stringResource(R.string.nc_edit),
                                style = NunchukTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clickable(onClick = onEditNote),
                            )
                        }
                    }

                    item {
                        Text(
                            text = transaction.memo,
                            style = NunchukTheme.typography.body,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                        )
                    }
                } else {
                    item {
                        Spacer(modifier = Modifier.padding(bottom = 16.dp))
                    }
                }

                if (!state.isLiquidWallet && state.txInputCoins.isNotEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(color = MaterialTheme.colorScheme.backgroundMidGray)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.nc_show_input_coins),
                                style = NunchukTheme.typography.titleSmall,
                                modifier = Modifier.align(Alignment.CenterStart),
                            )
                            CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
                                NcSwitch(
                                    checked = showInputCoin,
                                    onCheckedChange = { showInputCoin = it },
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                )
                            }
                        }
                    }

                }
                if (showInputCoin) {
                    items(
                        state.txInputCoins.take(30),
                        key = { "${it.txid} - ${it.vout}" },
                    ) { input ->
                        PreviewCoinCard(
                            output = input,
                            mode = MODE_VIEW_ONLY,
                            tags = state.tags,
                            isReused = input.isOnReusedAddress(state.reusedAddresses),
                        )
                    }

                    if (state.txInputCoins.size > 30) {
                        item {
                            Text(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(
                                    R.string.nc_more_address,
                                    state.txInputCoins.size - 30
                                ),
                                style = NunchukTheme.typography.bodySmall.copy(textAlign = TextAlign.Center),
                            )
                        }
                    }
                }
            }

            if (miniscriptUiState.isTimelockedActive) {
                item {
                    TimeLockUtilView(
                        lockedTime = miniscriptUiState.lockedTime,
                        lockedBase = miniscriptUiState.lockedBase
                    )
                }
            }

            if (!state.transaction.isReceive && miniscriptUiState.isMiniscriptWallet && miniscriptUiState.signerMap.isNotEmpty() && !isMiniscriptTaprootSingleKeyPathTransaction) {
                item {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        val scriptNode = miniscriptUiState.scriptNode
                            ?: MiniscriptUtil.buildMusigNode(state.wallet.totalRequireSigns)
                        // TODO find better way to handle this
                        val rootKeySetStatus =
                            if (state.transaction.keySetStatus.isNotEmpty()) {
                                mapOf("1" to state.transaction.keySetStatus[0])
                            } else {
                                emptyMap()
                            }
                        ScriptNodeTree(
                            node = scriptNode,
                            data = ScriptNodeData(
                                mode = ScriptMode.SIGN,
                                signers = miniscriptUiState.signerMap,
                                showBip32Path = false,
                                signedSigners = signedSigner,
                                signedXfp = miniscriptUiState.signedSigners.ifEmpty { transaction.signers },
                                satisfiableMap = miniscriptUiState.satisfiableMap,
                                signedHash = miniscriptUiState.signedHash,
                                collapsedNode = miniscriptUiState.collapsedNode,
                                topLevelDisableNode = miniscriptUiState.topLevelDisableNode,
                                onPreImageClick = { scriptNode ->
                                    preImageScriptMode = scriptNode
                                },
                                coinGroups = miniscriptUiState.coinGroups,
                                keySetStatues = miniscriptUiState.keySetStatues + rootKeySetStatus,
                                lockBased = miniscriptUiState.lockedBase,
                                inputCoins = state.txInputCoins,
                                transactionStatus = state.transaction.status,
                                serverTransaction = state.serverTransaction,
                                groupTransactionState = state.groupTransactionState,
                                enableSignerSize = state.enabledSigners.size,
                                isDummyTx = isDummyTx
                            ),
                            onChangeBip32Path = { _, _ -> },
                            onActionKey = { nodeId, signer ->
                                onSetPendingSignNodeId(nodeId)
                                signer?.let(onSignClick)
                            }
                        )
                    }
                }
            }
            // taproot key set view
            else if (transaction.keySetStatus.isNotEmpty() && !isMiniscriptTaprootSingleKeyPathTransaction) {
                if (firstKeySet != null) {
                    item {
                        KeySetView(
                            signers = signerMap,
                            keySetIndex = state.defaultKeySetIndex,
                            requiredSignatures = transaction.m,
                            keySet = firstKeySet,
                            onSignClick = onSignClick
                        )
                    }
                }

                if (isValueKeySetDisable) {
                    item {
                        OtherKeySetView(
                            toggleExpand = {
                                isExpanded = !isExpanded
                            },
                            count = transaction.keySetStatus.size,
                            isExpanded = isExpanded,
                            isValueKeySetDisable = true
                        )
                    }
                } else {
                    item {
                        OtherKeySetView(
                            modifier = Modifier.padding(top = 16.dp),
                            toggleExpand = {
                                isExpanded = !isExpanded
                            },
                            count = transaction.keySetStatus.size - 1,
                            isExpanded = isExpanded,
                            isValueKeySetDisable = false
                        )
                    }
                }

                if (isExpanded) {
                    val finalKeySet = if (isValueKeySetDisable) {
                        keySetMap
                    } else {
                        keySetMap.filter { it.key != state.defaultKeySetIndex }
                    }
                    finalKeySet.forEach { (index, keySetStatus) ->
                        item {
                            KeySetView(
                                signers = signerMap,
                                keySetIndex = index,
                                requiredSignatures = transaction.m,
                                keySet = keySetStatus,
                                onSignClick = onSignClick,
                                showDivider = index < finalKeySet.size.dec(),
                                isValueKeySetDisable = isValueKeySetDisable
                            )
                        }
                    }
                }
            }
            // normal transaction signer view
            else if (!transaction.isReceive && inheritanceClaimTxDetailInfo == null && state.signers.isNotEmpty()) {
                item {
                    PendingSignatureStatusView(
                        isTaproot = addressType.isTaproot(),
                        pendingSigners = transaction.getPendingSignatures(),
                        status = transaction.status
                    )
                }

                itemsIndexed(state.signers) { index, signer ->
                    TransactionSignerView(
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .padding(horizontal = 16.dp),
                        signer = signer,
                        showValueKey = index < transaction.m && addressType.isTaproot() && !isValueKeySetDisable && !miniscriptUiState.isMiniscriptWallet,
                        isSigned = transaction.signers.isNotEmpty() && transaction.signers[signer.fingerPrint] ?: false,
                        canSign = !transaction.status.signDone() && (state.enabledSigners.isEmpty() || state.enabledSigners.contains(
                            signer.fingerPrint
                        )),
                        onSignClick = onSignClick,
                    ) {
                        val isSigned =
                            transaction.signers.isNotEmpty() && transaction.signers[signer.fingerPrint] ?: false
                        CosignStatusView(
                            isFreeGroupWallet = state.isFreeGroupWallet,
                            groupTransactionState = state.groupTransactionState,
                            serverTransaction = state.serverTransaction,
                            isSigned = isSigned,
                            isPendingSignatures = transaction.status.isPendingSignatures(),
                        )
                    }
                }
            }
        }
    }

    if (inspectAddress != null) {
        InspectAddressBottomSheet(
            address = inspectAddress!!,
            onCopy = { address ->
                onCopyText(address)
            },
            onDismiss = { inspectAddress = null },
        )
    }

    if (preImageScriptMode != null) {
        NcPreimageBottomSheet(
            sheetState = preimageBottomSheetState,
            walletId = walletId,
            txId = txId,
            node = preImageScriptMode!!,
            onSuccess = { scriptNodeId ->
                onPreimageSuccess(scriptNodeId)
                preImageScriptMode = null
            },
            onDismiss = {
                preImageScriptMode = null
            }
        )
    }
}

@Composable
private fun TransactionDetailBottomBar(
    transaction: Transaction,
    inheritanceClaimTxDetailInfo: InheritanceClaimTxDetailInfo?,
    state: TransactionDetailsState,
    miniscriptUiState: TransactionMiniscriptUiState,
    isShowRetryButton: Boolean = false,
    onRetryClick: () -> Unit = {},
    onBroadcastClick: () -> Unit,
    onViewOnBlockExplorer: () -> Unit
) {
    when {
        isShowRetryButton -> {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth(),
                onClick = onRetryClick
            ) {
                Text(stringResource(R.string.nc_retry))
            }
        }
        (transaction.status.canBroadCast() || transaction.status.isRejected())
            && (inheritanceClaimTxDetailInfo == null || state.userRole.isObserver.not())
            && isServerBroadcastTime(transaction, state.serverTransaction).not() -> {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth(),
                enabled = !miniscriptUiState.isTimelockedActive,
                onClick = onBroadcastClick
            ) {
                Text(
                    text = if (transaction.status.isRejected()) stringResource(R.string.nc_re_broadcast_transaction) else stringResource(
                        R.string.nc_transaction_broadcast
                    ),
                )
            }
        }
        transaction.status.hadBroadcast() -> {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth(),
                onClick = onViewOnBlockExplorer
            ) {
                Text(
                    text = stringResource(R.string.nc_transaction_view_blockchain),
                )
            }
        }
    }
}

@Composable
private fun TransactionHeader(
    inheritanceClaimTxDetailInfo: InheritanceClaimTxDetailInfo?,
    isTimelockedActive: Boolean,
    transaction: Transaction,
    serverTransaction: ServerTransaction?,
    allTxCoins: List<UnspentOutput>,
    outputs: List<TxOutput>,
    amountOutputs: List<TxOutput> = outputs,
    userRole: AssistedWalletRole,
    showDetail: Boolean,
    onShowDetails: () -> Unit,
    onManageCoinClick: () -> Unit,
    isDummyTx: Boolean,
    isLiquid: Boolean = false,
    usdtAssetId: String = "",
) {
    val sendToAddress = if (outputs.size >= 2) {
        stringResource(R.string.nc_multiple_addresses)
    } else {
        outputs.firstOrNull()?.first.orEmpty().truncatedAddress()
    }
    val statusTextColor = if (isTimelockedActive) {
        MaterialTheme.colorScheme.textPrimary
    } else {
        colorResource(R.color.nc_grey_g7)
    }
    val status = if (isTimelockedActive) {
        stringResource(R.string.nc_timelocked)
    } else when (transaction.status) {
        TransactionStatus.PENDING_SIGNATURES -> stringResource(R.string.nc_transaction_pending_signatures)
        TransactionStatus.READY_TO_BROADCAST -> stringResource(R.string.nc_ready_to_broadcast)
        TransactionStatus.PENDING_CONFIRMATION -> stringResource(R.string.nc_transaction_pending_confirmation)
        TransactionStatus.CONFIRMED -> "${transaction.height} ${stringResource(R.string.nc_transaction_confirmations)}"
        TransactionStatus.NETWORK_REJECTED -> stringResource(R.string.nc_transaction_network_rejected)
        TransactionStatus.REPLACED -> stringResource(R.string.nc_transaction_replaced)
        TransactionStatus.PENDING_NONCE -> ""
    }
    val statusBackgroundColor = if (isTimelockedActive) {
        MaterialTheme.colorScheme.fillPink
    } else when (transaction.status) {
        TransactionStatus.PENDING_SIGNATURES -> colorResource(R.color.nc_red_tint_color)
        TransactionStatus.READY_TO_BROADCAST -> colorResource(R.color.nc_beeswax_tint)
        TransactionStatus.PENDING_CONFIRMATION -> colorResource(R.color.nc_lavender_tint_color)
        TransactionStatus.CONFIRMED -> colorResource(R.color.nc_denim_tint_color)
        TransactionStatus.NETWORK_REJECTED -> colorResource(R.color.nc_red_tint_color)
        TransactionStatus.REPLACED -> colorResource(R.color.nc_white_color)
        TransactionStatus.PENDING_NONCE -> colorResource(R.color.nc_white_color)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = MaterialTheme.colorScheme.lightGray)
            .padding(horizontal = 16.dp, vertical = 24.dp),
    ) {
        if (serverTransaction != null && transaction.status.canBroadCast() && serverTransaction.type == ServerTransactionType.SCHEDULED) {
            val broadcastTime = Date(serverTransaction.broadcastTimeInMilis)
            val scheduleTime = stringResource(
                R.string.nc_broadcast_on,
                broadcastTime.simpleWeekDayYearFormat(),
                broadcastTime.formatByHour()
            )
            Row(
                modifier = Modifier
                    .background(
                        color = statusBackgroundColor,
                        shape = RoundedCornerShape(20.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_schedule),
                    contentDescription = stringResource(R.string.nc_transaction_schedule),
                    tint = colorResource(R.color.nc_grey_g7),
                )
                Text(
                    text = scheduleTime,
                    color = colorResource(R.color.nc_grey_g7),
                    style = NunchukTheme.typography.caption,
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    modifier = Modifier
                        .background(
                            color = statusBackgroundColor,
                            shape = RoundedCornerShape(20.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    text = status,
                    color = statusTextColor,
                    style = NunchukTheme.typography.caption,
                )

                if (transaction.replacedTxid.isNotEmpty()) {
                    Text(
                        modifier = Modifier
                            .background(
                                color = colorResource(R.color.nc_white_color),
                                shape = RoundedCornerShape(20.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        text = stringResource(R.string.nc_replace_by_fee),
                        color = colorResource(R.color.nc_grey_g7),
                        style = NunchukTheme.typography.caption,
                    )
                }
            }
        }

        Row(modifier = Modifier.padding(top = 24.dp)) {
            Text(
                text = stringResource(
                    if (transaction.isReceive) R.string.nc_transaction_receive_at else R.string.nc_transaction_send_to,
                ),
                style = NunchukTheme.typography.body,
            )

            Text(
                modifier = Modifier.padding(start = 4.dp),
                text = sendToAddress,
                style = NunchukTheme.typography.body.copy(fontWeight = FontWeight.Bold),
            )
        }

        if (isLiquid) {
            val perAsset = amountOutputs
                .groupBy { it.assetId }
                .mapValues { (_, outs) -> Amount(outs.sumOf { o -> o.second.value }) }
            perAsset.entries.forEachIndexed { index, (assetId, amount) ->
                // USDT keeps its fixed 8-decimal display; LBTC honours the selected unit setting.
                val text = if (assetId == usdtAssetId) {
                    amount.getUsdtTokenAmount()
                } else {
                    amount.getLbtcAmount()
                }
                Text(
                    text = text,
                    style = NunchukTheme.typography.heading,
                    modifier = if (index == 0) Modifier.padding(top = 4.dp)
                    else Modifier.padding(top = 2.dp),
                )
            }
        } else {
            Text(
                text = transaction.totalAmount.getBTCAmount(),
                style = NunchukTheme.typography.heading,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // For Liquid transactions, hide the placeholder "--/--/--" date until the tx is
        // confirmed (blockTime > 0); the design shows no date on pending tx details.
        val hidePendingLiquidDate = isLiquid && transaction.blockTime <= 0
        if (inheritanceClaimTxDetailInfo == null && !isDummyTx && !hidePendingLiquidDate) {
            Text(
                text = transaction.getFormatDate(),
                style = NunchukTheme.typography.body,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (!isLiquid && allTxCoins.isNotEmpty() && transaction.status.hadBroadcast() && userRole.isKeyHolderLimited.not()) {
            Row(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .clickable(onClick = onManageCoinClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.nc_manage_coin),
                    style = NunchukTheme.typography.title,
                )

                NcIcon(
                    painter = painterResource(id = R.drawable.ic_arrow),
                    contentDescription = stringResource(R.string.nc_transaction_manage_coin_icon),
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 24.dp),
            color = MaterialTheme.colorScheme.backgroundMidGray,
            thickness = 1.dp
        )

        Row(
            modifier = Modifier
                .clickable(onClick = onShowDetails)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (showDetail)
                    stringResource(R.string.nc_transaction_less_details)
                else
                    stringResource(R.string.nc_transaction_more_details),
                style = NunchukTheme.typography.title,
            )

            NcIcon(
                painter = painterResource(id = if (showDetail) R.drawable.ic_collapse else R.drawable.ic_expand),
                contentDescription = stringResource(R.string.nc_transaction_show_details),
            )
        }
    }
}

@Composable
private fun TransactionEstimateFee(
    modifier: Modifier = Modifier,
    fee: Amount,
    hideFiatCurrency: Boolean = false,
    isLiquid: Boolean = false,
    lbtcAssetId: String = "",
    usdtAssetId: String = "",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.nc_fee),
            style = NunchukTheme.typography.body,
        )

        Spacer(modifier = Modifier.weight(1f))

        AmountView(
            amount = fee,
            hideFiatCurrency = hideFiatCurrency,
            assetId = if (isLiquid) lbtcAssetId else "",
            usdtAssetId = usdtAssetId,
        )
    }
}

@Composable
private fun TransactionTotalAmount(
    modifier: Modifier = Modifier,
    total: Amount,
    fee: Amount = Amount.ZER0,
    outputs: List<TxOutput> = emptyList(),
    hideFiatCurrency: Boolean = false,
    isLiquid: Boolean = false,
    lbtcAssetId: String = "",
    usdtAssetId: String = "",
) {
    if (isLiquid) {
        // Liquid fees are always paid in LBTC. Group user outputs by assetId
        // so each asset is rendered with the correct symbol, then add the LBTC
        // fee to the LBTC line (creating one if outputs are USDT-only).
        val perAsset = outputs
            .groupBy { it.assetId }
            .mapValues { (_, outs) -> outs.sumOf { it.second.value } }
            .toMutableMap()
        perAsset[lbtcAssetId] = (perAsset[lbtcAssetId] ?: 0L) + fee.value

        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = stringResource(R.string.nc_transaction_total_amount),
                style = NunchukTheme.typography.body,
                modifier = Modifier.weight(1f),
            )
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                perAsset.forEach { (assetId, value) ->
                    AmountView(
                        amount = Amount(value),
                        hideFiatCurrency = true,
                        assetId = assetId.ifEmpty { lbtcAssetId },
                        usdtAssetId = usdtAssetId,
                    )
                }
            }
        }
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.nc_transaction_total_amount),
            style = NunchukTheme.typography.body,
            modifier = Modifier.weight(1f),
        )

        AmountView(total, hideFiatCurrency)
    }
}

private fun isServerBroadcastTime(
    transaction: Transaction,
    serverTransaction: ServerTransaction?
): Boolean {
    return serverTransaction != null && transaction.status.canBroadCast() && serverTransaction.type == ServerTransactionType.SCHEDULED && serverTransaction.broadcastTimeInMilis > 0L
}

@PreviewLightDark
@Composable
private fun TransactionDetailViewPreview() {
    TransactionDetailView(
        walletId = "walletId",
        txId = "txId",
        state = TransactionDetailsState(
            transaction = Transaction(
                txId = "txId",
                status = TransactionStatus.NETWORK_REJECTED,
                isReceive = false,
                receiveOutputs = emptyList(),
                outputs = listOf(
                    TxOutput(
                        first = "tb1qgu4hrgq6elva2px86xefkkhsjkeh8a5sellryg",
                        second = Amount(value = 10101),
                    ),
                    TxOutput(
                        first = "tb1qgu4hrgq6elva2px86xefkkhsjkeh8a5sellryg",
                        second = Amount(value = 1101),
                    )
                ),
                changeIndex = 0,
                height = 1,
                replacedTxid = "replacedTxid",
            ),
            txInputCoins = listOf(
                UnspentOutput(
                    txid = "tb1qgu4hrgq6elva2px86xefkkhsjkeh8a5sellryg"
                )
            )
        ),
    )
}