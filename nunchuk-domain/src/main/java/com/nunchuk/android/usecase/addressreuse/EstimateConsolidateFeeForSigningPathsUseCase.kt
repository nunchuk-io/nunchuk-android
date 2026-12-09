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

    override suspend fun execute(parameters: Params): List<Pair<SigningPath, Amount>> =
        nativeSdk.estimateConsolidateFeeForSigningPaths(
            walletId = parameters.walletId,
            feeRate = parameters.feeRate,
            separateAddress = parameters.separateAddress,
        )

    /** @param feeRate -1 lets the library pick the rate. */
    data class Params(
        val walletId: String,
        val separateAddress: Boolean,
        val feeRate: Amount = Amount(-1),
    )
}
