package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The signing paths of a miniscript wallet that can move the coins on its reused addresses, each with
 * the total fee of the move.
 */
class EstimateConsolidateFeeForSigningPathsUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
) : UseCase<EstimateConsolidateFeeForSigningPathsUseCase.Params, List<Pair<SigningPath, Amount>>>(ioDispatcher) {

    /**
     * The library lists the signing paths, but its fees include locked and pending coins, so each
     * path's fee is summed again over the app-side batches ([prepareConsolidateBatches]). A batch
     * that can't pay its fee adds nothing; a path that fails for another reason (e.g. a timelock not
     * reached yet) is left out, and when every path fails the first error is thrown.
     */
    override suspend fun execute(parameters: Params): List<Pair<SigningPath, Amount>> {
        val paths = nativeSdk.estimateConsolidateFeeForSigningPaths(
            walletId = parameters.walletId,
            feeRate = parameters.feeRate,
            separateAddress = parameters.separateAddress,
        ).map { it.first }
        if (paths.isEmpty()) return emptyList()
        val batches = nativeSdk.prepareConsolidateBatches(parameters.walletId, parameters.separateAddress)
        var error: NCNativeException? = null
        val fees = paths.mapNotNull { path ->
            try {
                val fee = batches.mapSkippingUnaffordable { batch ->
                    nativeSdk.draftTransaction(
                        walletId = parameters.walletId,
                        outputs = mapOf(batch.address to batch.amount),
                        inputs = batch.txInputs,
                        feeRate = parameters.feeRate,
                        subtractFeeFromAmount = true,
                        replaceTxId = "",
                        useScriptPath = true,
                        signingPath = path,
                    ).fee.value
                }.sum()
                path to Amount(fee)
            } catch (e: NCNativeException) {
                error = error ?: e
                null
            }
        }
        error?.let { if (fees.isEmpty()) throw it }
        return fees
    }

    /** @param feeRate -1 lets the library pick the rate. */
    data class Params(
        val walletId: String,
        val separateAddress: Boolean,
        val feeRate: Amount = Amount(-1),
    )
}
