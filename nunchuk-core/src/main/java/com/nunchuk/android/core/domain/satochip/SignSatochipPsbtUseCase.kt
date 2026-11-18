package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.model.Wallet

/**
 * Signs [Data.psbt] for a wallet that has no local storage (e.g. the sign-in dummy transaction)
 * and returns the signed PSBT. [Data.onProgress] (0–100) is called on the IO thread.
 */
class SignSatochipPsbtUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SignSatochipPsbtUseCase.Data, String>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): String =
        repository.signPsbt(session, parameters.wallet, parameters.psbt, parameters.onProgress)

    class Data(
        isoDep: IsoDep,
        pin: String,
        val wallet: Wallet,
        val psbt: String,
        val onProgress: (Int) -> Unit = {},
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
