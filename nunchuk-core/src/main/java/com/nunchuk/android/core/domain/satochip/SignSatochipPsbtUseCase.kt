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
import com.nunchuk.android.model.Wallet

/**
 * Signs [Data.psbt] for [Data.wallet] without a stored transaction (e.g. a dummy transaction) and
 * returns the signed PSBT. With [Data.expectedXfp] set, a card holding another key is refused with
 * `SatochipException.WrongCard` before anything is signed. [Data.onProgress] (0–100) is called on
 * the IO thread.
 */
class SignSatochipPsbtUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SignSatochipPsbtUseCase.Data, String>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): String {
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        return repository.signPsbt(session, parameters.wallet, parameters.psbt, parameters.onProgress)
    }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val wallet: Wallet,
        val psbt: String,
        val expectedXfp: String? = null,
        val onProgress: (Int) -> Unit = {},
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
