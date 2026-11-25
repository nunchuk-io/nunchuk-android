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
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.HealthStatus

/**
 * Health check: signs a fresh health-check message with the key at the health-check path and
 * verifies the signature. The message and signature are returned too, for flows that upload them.
 */
class SatochipHealthCheckUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SatochipHealthCheckUseCase.Data, SatochipHealthCheckUseCase.Result>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): Result {
        repository.requireCardFor(session, parameters.masterId)
        val path = repository.getHealthCheckPath()
        val message = repository.generateHealthCheckMessage()
        val signer = repository.getSigner(session, parameters.masterId, path, status.capabilities)
        val signature = repository.signMessage(session, signer, message)
        val health = repository.healthCheckSingleSigner(signer, message, signature)
        return Result(health, signer, message, signature)
    }

    class Data(isoDep: IsoDep, pin: String, val masterId: String) : BaseSatochipUseCase.Data(isoDep, pin)

    data class Result(
        val status: HealthStatus,
        val signer: SingleSigner,
        val message: String,
        val signature: String,
    )
}
