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

package com.nunchuk.android.transaction.components.send.fee

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.compose.miniscript.analyzeMiniscriptForTimelocks
import com.nunchuk.android.core.data.model.ClaimInheritanceTxParam
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.RollOverWalletParam
import com.nunchuk.android.core.data.model.SeparateAddressesFeeParam
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.data.model.isInheritanceClaimFlow
import com.nunchuk.android.core.domain.membership.InheritanceClaimCreateTransactionUseCase
import com.nunchuk.android.core.util.isValueKeySetDisable
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.core.util.sum
import com.nunchuk.android.core.util.toAmount
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.EstimateFeeRates
import com.nunchuk.android.model.SatsCardSlot
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.TxInput
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.defaultRate
import com.nunchuk.android.transaction.components.send.confirmation.toManualFeeRate
import com.nunchuk.android.transaction.components.send.fee.EstimatedFeeEvent.EstimatedFeeCompletedEvent
import com.nunchuk.android.transaction.components.send.fee.EstimatedFeeEvent.EstimatedFeeErrorEvent
import com.nunchuk.android.usecase.DraftSatsCardTransactionUseCase
import com.nunchuk.android.usecase.DraftTransactionUseCase
import com.nunchuk.android.usecase.EstimateFeeUseCase
import com.nunchuk.android.usecase.EstimateRollOverAmountUseCase
import com.nunchuk.android.usecase.GetDefaultAntiFeeSnipingUseCase
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.addressreuse.DraftConsolidateTransactionsUseCase
import com.nunchuk.android.usecase.addressreuse.GetReusedAddressesUseCase
import com.nunchuk.android.usecase.addressreuse.toSeparateTransactionsSummary
import com.nunchuk.android.usecase.coin.GetAllCoinUseCase
import com.nunchuk.android.usecase.coin.GetAllTagsUseCase
import com.nunchuk.android.usecase.wallet.GetWalletDetail2UseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class EstimatedFeeViewModel @Inject constructor(
    private val estimateFeeUseCase: EstimateFeeUseCase,
    private val draftTransactionUseCase: DraftTransactionUseCase,
    private val draftSatsCardTransactionUseCase: DraftSatsCardTransactionUseCase,
    private val getAllTagsUseCase: GetAllTagsUseCase,
    private val getAllCoinUseCase: GetAllCoinUseCase,
    private val inheritanceClaimCreateTransactionUseCase: InheritanceClaimCreateTransactionUseCase,
    private val estimateRollOverAmountUseCase: EstimateRollOverAmountUseCase,
    private val getWalletDetail2UseCase: GetWalletDetail2UseCase,
    private val getDefaultAntiFeeSnipingUseCase: GetDefaultAntiFeeSnipingUseCase,
    private val getScriptNodeFromMiniscriptTemplateUseCase: GetScriptNodeFromMiniscriptTemplateUseCase,
    private val draftConsolidateTransactionsUseCase: DraftConsolidateTransactionsUseCase,
    private val getReusedAddressesUseCase: GetReusedAddressesUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(EstimatedFeeState())
    val state = _state.asStateFlow()

    private val _event = MutableSharedFlow<EstimatedFeeEvent>()
    val event = _event.asSharedFlow()

    private var walletId: String = ""
    private var txReceipts: List<TxReceipt> = emptyList()
    private var forceSubtractFeeFromAmount: Boolean = false
    private var draftTranJob: Job? = null
    private val slots = mutableListOf<SatsCardSlot>()
    private val inputs = mutableListOf<UnspentOutput>()
    private var address = ""
    private var claimInheritanceTxParam: ClaimInheritanceTxParam? = null
    private var rollOverWalletParam: RollOverWalletParam? = null
    private var reusedCoinScope: ReusedCoinScope? = null
    private var separateAddressesFee: SeparateAddressesFeeParam? = null
    private var signingPath: SigningPath? = null
    private var availableAmount: Double = 0.0
    private var isInitialized = false

    fun getState() = _state.value

    /** Runs once per ViewModel, so a recreated fragment keeps the coins picked in Customize. */
    fun init(args: EstimatedFeeArgs) {
        if (isInitialized) return
        isInitialized = true
        this.walletId = args.walletId
        this.txReceipts = args.txReceipts
        this.slots.apply {
            clear()
            addAll(args.slots)
        }
        this.inputs.apply {
            clear()
            addAll(args.inputs)
        }
        address = args.txReceipts.first().address
        forceSubtractFeeFromAmount = args.subtractFeeFromAmount
        claimInheritanceTxParam = args.claimInheritanceTxParam
        rollOverWalletParam = args.rollOverWalletParam
        reusedCoinScope = args.reusedCoinScope
        separateAddressesFee = args.separateAddressesFee
        signingPath = args.signingPath
        availableAmount = args.availableAmount
        args.separateAddressesFee?.let { param ->
            _state.update {
                it.copy(estimatedFee = param.estimatedFee, separateTotalAmount = param.totalAmount)
            }
        }
        if (rollOverWalletParam != null) {
            getEstimateRollOverAmount()
        } else {
            getEstimateFeeRates()
        }
        if (slots.isEmpty()) {
            getAllTags()
            getAllCoins()
            getReusedAddresses()
        }
        getWalletDetail(walletId)
        viewModelScope.launch {
            getDefaultAntiFeeSnipingUseCase(Unit)
                .collect { result ->
                    _state.update { it.copy(antiFeeSniping = result.getOrDefault(false)) }
                    _state.update { it.copy(antiFeeSniping = result.getOrDefault(false)) }
                }
        }
    }

    fun updateNewInputs(inputs: List<UnspentOutput>) {
        this.inputs.apply {
            clear()
            addAll(inputs)
        }
        if (reusedCoinScope != null) {
            // Consolidating reused coins sends all selected coins: the amount follows the selection.
            txReceipts = txReceipts.withAmountOf(inputs)
            availableAmount = Amount(inputs.sumOf { it.amount.value }).pureBTC()
        }
        getEstimateFeeRates()
    }

    fun getTxReceipts(): List<TxReceipt> = txReceipts

    fun getAvailableAmount(): Double = availableAmount

    fun getReusedCoinScope(): ReusedCoinScope? = reusedCoinScope

    private fun getWalletDetail(walletId: String) {
        viewModelScope.launch {
            getWalletDetail2UseCase(walletId).onSuccess { wallet ->
                _state.update { it.copy(isValueKeySetDisable = wallet.isValueKeySetDisable) }
                if (wallet.miniscript.isNotEmpty()) {
                    getScriptNodeFromMiniscriptTemplateUseCase(wallet.miniscript).onSuccess { result ->
                        val warningInfo = analyzeMiniscriptForTimelocks(result.scriptNode)
                        _state.update { state ->
                            state.copy(timelockInfo = warningInfo)
                        }
                    }
                }
            }
        }
    }

    private fun getAllTags() {
        viewModelScope.launch {
            getAllTagsUseCase(walletId).onSuccess { tags ->
                _state.update { it.copy(allTags = tags.associateBy { it.id }) }
            }
        }
    }

    private fun getAllCoins() {
        viewModelScope.launch {
            getAllCoinUseCase(walletId).onSuccess { coins ->
                _state.update { it.copy(allCoins = coins) }
            }
        }
    }

    private fun getReusedAddresses() {
        viewModelScope.launch {
            getReusedAddressesUseCase(walletId)
                .onSuccess { addresses ->
                    _state.update { it.copy(reusedAddresses = addresses.mapTo(HashSet()) { it.address }) }
                }
                .onFailure { Timber.e(it, "Failed to load reused addresses") }
        }
    }

    private fun getEstimateRollOverAmount() = viewModelScope.launch {
        val resultFeeRate = estimateFeeUseCase(Unit)
        if (resultFeeRate.isSuccess) {
            _state.update {
                it.copy(
                    estimateFeeRates = resultFeeRate.getOrThrow(),
                    manualFeeRate = resultFeeRate.getOrThrow().defaultRate
                )
            }
            val result = estimateRollOverAmountUseCase(
                EstimateRollOverAmountUseCase.Param(
                    oldWalletId = walletId,
                    newWalletId = rollOverWalletParam?.newWalletId.orEmpty(),
                    tags = rollOverWalletParam?.tags.orEmpty(),
                    collections = rollOverWalletParam?.collections.orEmpty(),
                    feeRate = getState().manualFeeRate.toManualFeeRate()
                )
            )
            if (result.isSuccess) {
            _state.update {
                it.copy(
                        estimatedFee = result.getOrThrow().second,
                        manualFeeRate = result.getOrThrow().second.value.toInt(),
                        rollOverWalletPairAmount = result.getOrThrow()
                    )
                }
            } else {
                if (result.exceptionOrNull() !is CancellationException) {
                    _event.emit(EstimatedFeeErrorEvent(result.exceptionOrNull()?.message.orUnknownError()))
                }
            }
        }
    }

    fun getEstimateFeeRates(isDraft: Boolean = true) {
        viewModelScope.launch {
            val result = estimateFeeUseCase(Unit)
            if (result.isSuccess) {
                _event.emit(EstimatedFeeEvent.GetFeeRateSuccess(result.getOrThrow()))
                _state.update {
                    it.copy(
                        estimateFeeRates = result.getOrThrow(),
                        manualFeeRate = result.getOrThrow().defaultRate
                    )
                }
            } else {
                _event.emit(EstimatedFeeErrorEvent(result.exceptionOrNull()?.message.orUnknownError()))
                _state.update { it.copy(estimateFeeRates = EstimateFeeRates()) }
            }
            if (walletId.isNotEmpty() && isDraft) {
                draftTransaction()
            }
        }
    }

    private fun draftTransaction() {
        if (rollOverWalletParam != null) return
        draftTranJob?.cancel()
        draftTranJob = viewModelScope.launch {
            if (separateAddressesFee != null) {
                draftSeparateTransactions()
            } else if (claimInheritanceTxParam.isInheritanceClaimFlow()) {
                draftInheritanceTransaction()
            } else if (slots.isNotEmpty()) {
                draftSatsCardTransaction()
            } else {
                draftNormalTransaction()
            }
        }
    }

    private suspend fun draftNormalTransaction() {
        val state = getState()
        _event.emit(EstimatedFeeEvent.Loading(true))
        // if selected coin amount is smaller than send amount + fee, we should auto check subtract fee and disable toggle
        var subtractFeeFromAmount = state.subtractFeeFromAmount
        var enableSubtractFeeFromAmount = state.enableSubtractFeeFromAmount
        if (!forceSubtractFeeFromAmount && inputs.isNotEmpty()) {
            val selectedAmount = inputs.map { it.amount }.sum()
            if (selectedAmount.value <= state.estimatedFee.value + getOutputAmount().toAmount().value) {
                subtractFeeFromAmount = true
                enableSubtractFeeFromAmount = false
            }
        }

        draftTransactionUseCase(
            DraftTransactionUseCase.Params(
                walletId = walletId,
                outputs = getOutputs(),
                subtractFeeFromAmount = subtractFeeFromAmount,
                feeRate = state.manualFeeRate.toManualFeeRate(),
                inputs = inputs.map { TxInput(it.txid, it.vout) }
            )
        ).onSuccess { tx ->
            _state.update {
                it.copy(
                    estimatedFee = tx.fee,
                    inputs = tx.inputs,
                    cpfpFee = tx.cpfpFee,
                    scriptPathFee = tx.scriptPathFee,
                    subtractFeeFromAmount = subtractFeeFromAmount,
                    enableSubtractFeeFromAmount = enableSubtractFeeFromAmount,
                )
            }
            _event.emit(EstimatedFeeEvent.DraftTransactionSuccess)
        }.onFailure { exception ->
            if (exception !is CancellationException) {
                _event.emit(EstimatedFeeErrorEvent(exception.message.orUnknownError()))
            }
        }
        _event.emit(EstimatedFeeEvent.Loading(false))
    }

    /** Move to separate addresses: the library drafts one transaction per reused address. */
    private suspend fun draftSeparateTransactions() {
        _state.update { it.copy(isSeparateDraftReady = false) }
        _event.emit(EstimatedFeeEvent.Loading(true))
        draftConsolidateTransactionsUseCase(
            DraftConsolidateTransactionsUseCase.Params(
                walletId = walletId,
                separateAddress = true,
                feeRate = getState().manualFeeRate.toManualFeeRate(),
                signingPath = signingPath,
            )
        ).onSuccess { transactions ->
            if (transactions.isEmpty()) {
                _event.emit(EstimatedFeeEvent.NoSeparateTransactions)
            } else {
                val summary = transactions.toSeparateTransactionsSummary()
                _state.update {
                    it.copy(
                        estimatedFee = summary.totalFee,
                        separateTotalAmount = summary.totalAmount,
                        isSeparateDraftReady = true,
                    )
                }
            }
        }.onFailure { exception ->
            if (exception !is CancellationException) {
                _event.emit(EstimatedFeeErrorEvent(exception.message.orUnknownError()))
            }
        }
        _event.emit(EstimatedFeeEvent.Loading(false))
    }

    fun isSeparateAddresses(): Boolean = separateAddressesFee != null

    fun getOutputAmount() = txReceipts.sumOf { it.amount }

    fun getRollOverTotalAmount(): Amount {
        return getState().rollOverWalletPairAmount.first + getState().rollOverWalletPairAmount.second
    }

    private fun getOutputs(): Map<String, Amount> {
        // Sum duplicate addresses, to match getOutputAmount which sums all receipts.
        val outputs = mutableMapOf<String, Amount>()
        txReceipts.forEach {
            val amount = it.amount.toAmount()
            outputs[it.address] = outputs[it.address]?.let { existing ->
                Amount(value = existing.value + amount.value)
            } ?: amount
        }
        return outputs
    }


    private suspend fun draftSatsCardTransaction() {
        _event.emit(EstimatedFeeEvent.Loading(true))
        val result = draftSatsCardTransactionUseCase(
            DraftSatsCardTransactionUseCase.Data(
                txReceipts.first().address,
                slots,
                getState().manualFeeRate
            )
        )
        _event.emit(EstimatedFeeEvent.Loading(false))
        if (result.isSuccess) {
            _state.update { it.copy(estimatedFee = result.getOrThrow().fee) }
        } else {
            if (result.exceptionOrNull() !is CancellationException) {
                _event.emit(EstimatedFeeErrorEvent(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    private suspend fun draftInheritanceTransaction() {
        _event.emit(EstimatedFeeEvent.Loading(true))
        val result = inheritanceClaimCreateTransactionUseCase(
            InheritanceClaimCreateTransactionUseCase.Param(
                masterSignerIds = claimInheritanceTxParam?.masterSignerIds.orEmpty(),
                address = address,
                magic = claimInheritanceTxParam?.magicalPhrase.orEmpty(),
                feeRate = getState().manualFeeRate.toManualFeeRate(),
                derivationPaths = claimInheritanceTxParam?.derivationPaths.orEmpty(),
                isDraft = true,
                amount = claimInheritanceTxParam?.customAmount ?: 0.0,
                bsms = claimInheritanceTxParam?.bsms,
                antiFeeSniping = getAntiFeeSniping(),
                subtractFeeFromAmount = getState().subtractFeeFromAmount,
                signatures = claimInheritanceTxParam?.signatures.orEmpty(),
                messageId = claimInheritanceTxParam?.messageId
            )
        )
        _event.emit(EstimatedFeeEvent.Loading(false))
        if (result.isSuccess) {
            _state.update { it.copy(estimatedFee = result.getOrThrow().transaction.fee) }
        } else {
            if (result.exceptionOrNull() !is CancellationException) {
                _event.emit(EstimatedFeeErrorEvent(result.exceptionOrNull()?.message.orUnknownError()))
            }
        }
    }

    fun handleSubtractFeeSwitch(checked: Boolean, enable: Boolean = true) {
        _state.update { it.copy(subtractFeeFromAmount = checked, enableSubtractFeeFromAmount = enable) }
        draftTransaction()
    }

    fun handleManualFeeSwitch(checked: Boolean) {
        _state.update { it.copy(manualFeeDetails = checked) }
        updateFeeRate(defaultRate)
    }

    fun handleContinueEvent() = viewModelScope.launch {
        if (separateAddressesFee != null && !getState().isSeparateDraftReady) {
            // Only a rate that drafts the transactions goes back; Continue estimates again otherwise.
            if (draftTranJob?.isActive == true) {
                _event.emit(EstimatedFeeEvent.SeparateDraftPending)
            } else {
                draftTransaction()
            }
            return@launch
        }
        getState().apply {
            _event.emit(
                EstimatedFeeCompletedEvent(
                    subtractFeeFromAmount = subtractFeeFromAmount,
                    manualFeeRate = manualFeeRate
                )
            )
        }
    }

    fun updateFeeRate(feeRate: Int) {
        if (feeRate != getState().manualFeeRate) {
            _state.update { it.copy(manualFeeRate = feeRate) }
            draftTransaction()
        }
    }

    fun validateFeeRate(feeRate: Int): Boolean {
        if (feeRate < getState().estimateFeeRates.minimumFee) {
            viewModelScope.launch {
                _event.emit(EstimatedFeeEvent.InvalidManualFee)
            }
            return false
        }
        return true
    }

    fun setAntiFeeSniping(checked: Boolean) {
        _state.update { it.copy(antiFeeSniping = checked) }
    }

    fun getAntiFeeSniping(): Boolean {
        return getState().antiFeeSniping
    }

    val defaultRate: Int
        get() = getState().estimateFeeRates.defaultRate

    fun getSelectedCoins(): List<UnspentOutput> =
        inputs.ifEmpty { getInputsCoins() }

    fun getInputsCoins(): List<UnspentOutput> {
        val inputs = getState().inputs
        return getState().allCoins.filter { coin -> inputs.any { input -> input.first == coin.txid && input.second == coin.vout } }
    }
}

/** The single receipt of a consolidation, its amount set to the sum of [inputs]. */
internal fun List<TxReceipt>.withAmountOf(inputs: List<UnspentOutput>): List<TxReceipt> {
    val receipt = firstOrNull() ?: return this
    return listOf(receipt.copy(amount = Amount(inputs.sumOf { it.amount.value }).pureBTC()))
}
