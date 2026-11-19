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
import com.nunchuk.android.core.satochip.requireCardFor

/**
 * The card label, empty when none is set. A failed read is [SatochipException.LabelUnreadable].
 * With [Data.expectedXfp], another card is refused with [SatochipException.WrongCard].
 */
class GetSatochipLabelUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<GetSatochipLabelUseCase.Data, String>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): String {
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        return repository.getLabel(session)
    }

    class Data(isoDep: IsoDep, pin: String, val expectedXfp: String? = null) : BaseSatochipUseCase.Data(isoDep, pin)
}
