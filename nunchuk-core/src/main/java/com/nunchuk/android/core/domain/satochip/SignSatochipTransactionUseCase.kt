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
import com.nunchuk.android.model.Transaction

/**
 * Signs a wallet transaction. The native layer checks that the card belongs to the wallet, but then
 * signs every key the card holds; with [Data.expectedXfp] set (the key whose Sign was tapped), a card
 * holding another key of the wallet is refused with `SatochipException.WrongCard` before anything is
 * signed. [Data.onProgress] (0–100) is called on the IO thread.
 */
class SignSatochipTransactionUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<SignSatochipTransactionUseCase.Data, Transaction>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): Transaction {
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        return repository.signTransaction(session, parameters.walletId, parameters.txId, parameters.onProgress)
    }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val walletId: String,
        val txId: String,
        val expectedXfp: String? = null,
        val onProgress: (Int) -> Unit = {},
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
