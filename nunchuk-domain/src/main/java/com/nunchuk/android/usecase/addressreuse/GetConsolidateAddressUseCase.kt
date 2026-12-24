package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import com.nunchuk.android.usecase.wallet.GetUnusedWalletAddressUseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The address that a move to one destination ("Move to a new address", "Consolidate into 1 address")
 * sends the reused coins to: the wallet's first unused receive address, as in Consolidate coins and
 * on iOS and Desktop. Only Move to separate addresses uses fresh ones, picked by the
 * library ([CreateConsolidateTransactionsUseCase]).
 */
class GetConsolidateAddressUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
    private val getUnusedWalletAddressUseCase: GetUnusedWalletAddressUseCase,
) : UseCase<String, String>(ioDispatcher) {

    override suspend fun execute(parameters: String): String {
        // An escrow wallet has a single address, so there is nowhere to move to (as in the library).
        check(!nativeSdk.getWallet(parameters).escrow) { "Escrow wallet has a single address" }
        return getUnusedWalletAddressUseCase(parameters).getOrThrow().first()
    }
}
