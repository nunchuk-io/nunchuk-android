package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.requireCardFor

/**
 * Reads more xpubs from the card into the key's cache. The native call does not compare the card
 * with the key, so the fingerprint is checked first. [Data.onProgress] (0–100) is called on the
 * IO thread.
 */
class TopUpSatochipXpubUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<TopUpSatochipXpubUseCase.Data, Unit>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession) {
        repository.requireCardFor(session, parameters.masterId)
        repository.cacheMasterSignerXpub(session, parameters.masterId, status.capabilities, parameters.onProgress)
    }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val masterId: String,
        val onProgress: (Int) -> Unit = {},
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
