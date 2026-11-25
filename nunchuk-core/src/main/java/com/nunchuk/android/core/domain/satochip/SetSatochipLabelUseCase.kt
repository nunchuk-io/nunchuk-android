package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.requireCardFor

/**
 * Writes the card label. A label over 64 UTF-8 bytes, or one that would read back as "no label" /
 * "read error", fails with [SatochipException.InvalidLabel] before anything is sent. With
 * [Data.expectedXfp], another card is refused with [SatochipException.WrongCard].
 */
class SetSatochipLabelUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SetSatochipLabelUseCase.Data, Unit>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession) {
        SatochipPinValidator.validateLabel(parameters.label)?.let { throw SatochipException.InvalidLabel(it) }
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        repository.setLabel(session, parameters.label)
    }

    class Data(isoDep: IsoDep, pin: String, val label: String, val expectedXfp: String? = null) : BaseSatochipUseCase.Data(isoDep, pin)
}
