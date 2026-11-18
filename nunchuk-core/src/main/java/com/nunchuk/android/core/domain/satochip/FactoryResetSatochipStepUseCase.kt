package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.IsoDepSatochipChannel
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.connectSatochip
import com.nunchuk.android.core.satochip.runConnected
import com.nunchuk.android.core.satochip.sendSatochipFactoryReset
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/**
 * One scan of the factory-reset sequence: selects the applet and sends a single reset command,
 * with no PIN, so the PUK is never tried. The caller asks the user to remove and re-tap the card
 * while the result is [SatochipFactoryResetStep.Remaining].
 */
class FactoryResetSatochipStepUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
) : UseCase<FactoryResetSatochipStepUseCase.Data, SatochipFactoryResetStep>(dispatcher) {
    private val mutex = Mutex()

    override suspend fun execute(parameters: Data): SatochipFactoryResetStep = mutex.withLock {
        val isoDep = parameters.isoDep
        runConnected(connect = { connectSatochip(isoDep) }, close = isoDep::close) {
            sendSatochipFactoryReset(IsoDepSatochipChannel(isoDep))
        }
    }

    class Data(val isoDep: IsoDep)
}
