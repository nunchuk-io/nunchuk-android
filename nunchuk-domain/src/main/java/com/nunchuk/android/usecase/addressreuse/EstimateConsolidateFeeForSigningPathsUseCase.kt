package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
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
     * The library returns a fee of 0 for a path it can't build any transaction with (e.g. a timelock
     * not reached yet). Such a path is left out, unless there is no other.
     */
    override suspend fun execute(parameters: Params): List<Pair<SigningPath, Amount>> {
        val paths = nativeSdk.estimateConsolidateFeeForSigningPaths(
            walletId = parameters.walletId,
            feeRate = parameters.feeRate,
            separateAddress = parameters.separateAddress,
        )
        return paths.filter { (_, fee) -> fee.value > 0 }.ifEmpty { paths }
    }

    /** @param feeRate -1 lets the library pick the rate. */
    data class Params(
        val walletId: String,
        val separateAddress: Boolean,
        val feeRate: Amount = Amount(-1),
    )
}
