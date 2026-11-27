package com.nunchuk.android.core.satochip.ui

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType

/**
 * What a "New XPUB needed" scan of a Satochip key reads: the account [index] of [walletType] /
 * [addressType], or [path] when set.
 */
data class SatochipXpubRequest(
    val masterId: String,
    val addressType: AddressType,
    val index: Int = 0,
    val path: String? = null,
    val walletType: WalletType = WalletType.MULTI_SIG,
)

/**
 * Runs the scan of a "New XPUB needed" prompt for [request] with the PIN confirmed in
 * [controller], and ends the action (see [runSatochipAction]).
 */
suspend fun GetSatochipSignerUseCase.readXpub(
    isoDep: IsoDep,
    controller: SatochipNfcController,
    request: SatochipXpubRequest,
): SatochipActionResult<SingleSigner> = controller.runSatochipAction { pin ->
    invoke(
        GetSatochipSignerUseCase.Data(
            isoDep = isoDep,
            pin = pin,
            masterId = request.masterId,
            walletType = request.walletType,
            addressType = request.addressType,
            index = request.index,
            onProgress = controller::onProgress,
            path = request.path,
        )
    )
}

/** A [request] waiting for its "New XPUB needed" scan, and what to do with the key it reads. */
class PendingSatochipXpub(
    val request: SatochipXpubRequest,
    val onRead: suspend (SingleSigner) -> Unit,
)
