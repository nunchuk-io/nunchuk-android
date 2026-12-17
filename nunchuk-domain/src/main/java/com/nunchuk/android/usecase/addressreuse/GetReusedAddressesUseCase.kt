package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.ReusedAddress
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/** Addresses of a wallet that received coins more than once and still hold coins, in display order. */
class GetReusedAddressesUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
) : UseCase<String, List<ReusedAddress>>(ioDispatcher) {

    override suspend fun execute(parameters: String): List<ReusedAddress> =
        nativeSdk.getReusedAddresses(walletId = parameters)
            .filter { it.unspentOutputs.isNotEmpty() }
            .sortedForDisplay()
}
