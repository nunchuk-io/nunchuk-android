package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.SatochipRepository

/** Changes the PIN. The session verifies [Data.pin] (the current PIN) first. */
class ChangeSatochipPinUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<ChangeSatochipPinUseCase.Data, Unit>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession) {
        require(SatochipPinValidator.isValidPin(parameters.newPin)) { "Invalid Satochip PIN" }
        repository.changePin(session, parameters.pin.orEmpty(), parameters.newPin)
    }

    class Data(isoDep: IsoDep, oldPin: String, val newPin: String) : BaseSatochipUseCase.Data(isoDep, oldPin)
}
