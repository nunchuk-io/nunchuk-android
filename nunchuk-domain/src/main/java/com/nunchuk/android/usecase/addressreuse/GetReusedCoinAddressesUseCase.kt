package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The addresses whose coins carry the "Reused" badge in a wallet, or none when the wallet does not
 * support the check ([supportsAddressReuseCheck]) or is not on this device (a blank id).
 */
class GetReusedCoinAddressesUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
) : UseCase<String, Set<String>>(ioDispatcher) {

    override suspend fun execute(parameters: String): Set<String> {
        if (parameters.isBlank()) return emptySet()
        val wallet = nativeSdk.getWallet(parameters)
        if (!supportsAddressReuseCheck(wallet.addressType, wallet.walletType, wallet.escrow)) return emptySet()
        return nativeSdk.getReusedAddresses(walletId = parameters).mapTo(HashSet()) { it.address }
    }
}
