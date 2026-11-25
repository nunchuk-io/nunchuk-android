package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/** Reads the card status without a PIN (setup done, seeded, attempts left, capabilities). */
class GetSatochipStatusUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
) : BaseSatochipUseCase<GetSatochipStatusUseCase.Data, SatochipCardStatus>(dispatcher) {

    override fun executeSatochip(
        parameters: Data,
        status: SatochipCardStatus,
        session: SatochipCardSession,
    ): SatochipCardStatus = status

    class Data(isoDep: IsoDep) : BaseSatochipUseCase.Data(isoDep, pin = null)
}
