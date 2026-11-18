package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.toTaprootNotSupportedOrNull
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType

/**
 * The wallet key at account [Data.index] for [Data.walletType] / [Data.addressType]. A Taproot
 * account the card cannot derive fails with [SatochipException.TaprootNotSupported].
 */
class GetSatochipSignerUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<GetSatochipSignerUseCase.Data, SingleSigner>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): SingleSigner =
        try {
            repository.getSigner(
                session,
                parameters.masterId,
                parameters.walletType,
                parameters.addressType,
                parameters.index,
                status.capabilities,
            )
        } catch (e: Exception) {
            throw e.toTaprootNotSupportedOrNull(parameters.walletType) ?: e
        }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val masterId: String,
        val walletType: WalletType,
        val addressType: AddressType,
        val index: Int,
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
