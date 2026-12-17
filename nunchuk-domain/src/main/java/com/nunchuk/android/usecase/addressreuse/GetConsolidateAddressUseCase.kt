package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The address that "Consolidate into 1 address" moves the reused coins to: the first fresh receive
 * address past the ones the wallet has issued, the same rule as Move to separate addresses
 * ([freshReceiveAddresses]). The wallet's address index does not move.
 */
class GetConsolidateAddressUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
) : UseCase<String, String>(ioDispatcher) {

    override suspend fun execute(parameters: String): String {
        val wallet = nativeSdk.getWallet(parameters)
        // An escrow wallet has a single address, so there is nowhere to move to (as in the library).
        check(!wallet.escrow) { "Escrow wallet has a single address" }
        val reused = nativeSdk.getReusedAddresses(parameters, includeEmpty = true).map { it.address }.toSet()
        return nativeSdk.freshReceiveAddresses(wallet, count = 1, reusedAddresses = reused).single()
    }
}
