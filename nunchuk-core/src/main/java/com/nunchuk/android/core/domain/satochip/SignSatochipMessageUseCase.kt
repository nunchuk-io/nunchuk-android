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
import com.nunchuk.android.model.SignedMessage

/** Signs [Data.message] with the key at [Data.path]; returns the address, signature and RFC 2440 block. */
class SignSatochipMessageUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SignSatochipMessageUseCase.Data, SignedMessage>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): SignedMessage {
        // A cached signer is returned without reading the card, so check the card first.
        repository.requireCardFor(session, parameters.masterId)
        val signer = repository.getSigner(session, parameters.masterId, parameters.path, status.capabilities)
        val signature = repository.signMessage(session, signer, parameters.message)
        return repository.getSignedMessage(signer, parameters.message, signature)
    }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val masterId: String,
        val path: String,
        val message: String,
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
