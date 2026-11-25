package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.matchOrCreate

/** Reads a seeded card's fingerprint and how it matches the app's keys. Creates nothing. */
class ReadSatochipKeyUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<ReadSatochipKeyUseCase.Data, SatochipLocalMatch>(dispatcher) {

    override fun executeSatochip(
        parameters: Data,
        status: SatochipCardStatus,
        session: SatochipCardSession,
    ): SatochipLocalMatch {
        if (!status.seeded) throw SatochipException.NotSeeded()
        return repository.matchOrCreate(session, status, name = null, replaceExisting = false, onProgress = {})
    }

    class Data(isoDep: IsoDep, pin: String) : BaseSatochipUseCase.Data(isoDep, pin)
}
