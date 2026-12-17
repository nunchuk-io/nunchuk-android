package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.repository.TransactionRepository
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Creates the transactions drafted by [DraftConsolidateTransactionsUseCase]. For an assisted wallet
 * they are also sent to the server as a batch and, on request, broadcast at random times within
 * [Params.days] days. Returns an empty list when nothing could be created.
 *
 * A server error after the local creation fails with [ConsolidateServerException], which carries the
 * created transactions: a retry passes their IDs back in [Params.createdTxIds] so that only the
 * server part runs again (with the transactions read from the device) and no second set is created.
 */
class CreateConsolidateTransactionsUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
    private val transactionRepository: TransactionRepository,
) : UseCase<CreateConsolidateTransactionsUseCase.Params, List<Transaction>>(ioDispatcher) {

    override suspend fun execute(parameters: Params): List<Transaction> {
        val transactions = parameters.createdTxIds?.map { nativeSdk.getTransaction(parameters.walletId, it) }
            ?: nativeSdk.prepareConsolidateBatches(parameters.walletId, parameters.separateAddress)
                .createEach { batch ->
                    nativeSdk.createTransaction(
                        walletId = parameters.walletId,
                        outputs = mapOf(batch.address to batch.amount),
                        memo = "",
                        inputs = batch.txInputs,
                        feeRate = parameters.feeRate,
                        subtractFeeFromAmount = true,
                        replaceTxId = "",
                        antiFeeSniping = false,
                        useScriptPath = parameters.signingPath != null,
                        signingPath = parameters.signingPath,
                    )
                }
        if (transactions.isEmpty() || !parameters.isAssisted) return transactions
        val groupId = parameters.groupId.orEmpty()
        var batched = parameters.alreadyBatched
        try {
            if (!batched) {
                transactionRepository.batchTransactions(
                    walletId = parameters.walletId,
                    groupId = groupId,
                    notes = emptyList(),
                    psbts = transactions.map { it.psbt },
                )
                batched = true
            }
            if (parameters.randomizeBroadcast) {
                transactionRepository.randomizeBroadcastBatchTransactions(
                    walletId = parameters.walletId,
                    groupId = groupId,
                    transactionIds = transactions.map { it.txId },
                    days = parameters.days,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ConsolidateServerException(transactions, batched, e)
        }
        return transactions
    }

    /**
     * @param feeRate -1 lets the library pick the rate.
     * @param signingPath The miniscript path to spend with; null outside miniscript wallets.
     * @param randomizeBroadcast Assisted wallets only: let the server broadcast within [days] days.
     */
    data class Params(
        val walletId: String,
        val groupId: String?,
        val isAssisted: Boolean,
        val feeRate: Amount,
        val separateAddress: Boolean = true,
        val signingPath: SigningPath? = null,
        val randomizeBroadcast: Boolean = false,
        val days: Int = 1,
        /** Retry after a [ConsolidateServerException]: skip the local creation, upload these. */
        val createdTxIds: List<String>? = null,
        /** Retry after a [ConsolidateServerException] whose batch had already been sent. */
        val alreadyBatched: Boolean = false,
    )
}

/**
 * The transactions were created locally, but sending them to the server failed.
 *
 * @param batched The batch reached the server; only the randomize request failed.
 */
class ConsolidateServerException(
    val transactions: List<Transaction>,
    val batched: Boolean,
    cause: Throwable,
) : Exception(cause.message, cause)
