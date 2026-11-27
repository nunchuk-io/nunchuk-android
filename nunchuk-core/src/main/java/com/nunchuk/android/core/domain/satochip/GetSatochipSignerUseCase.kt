package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.requireCardFor
import com.nunchuk.android.core.satochip.requireWalletSupport
import com.nunchuk.android.core.satochip.toTaprootNotSupportedOrNull
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The wallet key at account [Data.index] for [Data.walletType] / [Data.addressType] (or at
 * [Data.path] when set), read from the key's cache or derived on the card and cached. For an
 * account, the card status is checked first: a Taproot wallet the card cannot do fails with
 * [SatochipException.TaprootNotSupported] before anything is read. A path the card cannot derive
 * fails the same way after the read. Another card fails with [SatochipException.WrongCard].
 * [Data.onProgress] (0–100) is called on the IO thread.
 */
class GetSatochipSignerUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<GetSatochipSignerUseCase.Data, SingleSigner>(dispatcher) {

    override fun executeSatochip(parameters: Data, status: SatochipCardStatus, session: SatochipCardSession): SingleSigner {
        val path = parameters.path
        // A path carries its own script type, so only the card can tell whether it can derive it.
        if (path == null) status.requireWalletSupport(parameters.walletType, parameters.addressType)
        repository.requireCardFor(session, parameters.masterId)
        parameters.onProgress(PROGRESS_CARD_CHECKED)
        return try {
            if (path != null) {
                repository.getSigner(session, parameters.masterId, path, status.capabilities)
            } else {
                repository.getSigner(
                    session,
                    parameters.masterId,
                    parameters.walletType,
                    parameters.addressType,
                    parameters.index,
                    status.capabilities,
                )
            }
        } catch (e: Exception) {
            throw e.toTaprootNotSupportedOrNull(parameters.walletType) ?: e
        }.also { parameters.onProgress(PROGRESS_DONE) }
    }

    class Data(
        isoDep: IsoDep,
        pin: String,
        val masterId: String,
        val walletType: WalletType,
        val addressType: AddressType,
        val index: Int,
        val onProgress: (Int) -> Unit = {},
        /** When set, the key at this path; [index] is then ignored. */
        val path: String? = null,
    ) : BaseSatochipUseCase.Data(isoDep, pin)

    private companion object {
        const val PROGRESS_CARD_CHECKED = 50
        const val PROGRESS_DONE = 100
    }
}
