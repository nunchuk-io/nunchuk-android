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
 * Erases the seed from the card; the PIN and the key in the app stay. With [Data.expectedXfp] set
 * (reset from a key's menu), a card holding another seed is refused with
 * [SatochipException.WrongCard] before anything is erased. A card without a seed is left as is.
 */
class ResetSatochipSeedUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<ResetSatochipSeedUseCase.Data, Unit>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession) {
        if (!status.seeded) return
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        repository.resetSeed(session, parameters.pin.orEmpty())
    }

    class Data(isoDep: IsoDep, pin: String, val expectedXfp: String? = null) : BaseSatochipUseCase.Data(isoDep, pin)
}
