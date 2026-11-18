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
import com.nunchuk.android.core.satochip.requireCardFor

/**
 * Adds a seeded card as a Satochip key named [Data.name]: the "New" path, and the
 * "different type, Yes" path with [Data.replaceExisting] (an existing master signer of another
 * type is deleted first, a remote key is converted with its xpubs). Without [Data.replaceExisting]
 * a key of another type comes back as [SatochipLocalMatch.DifferentType] and nothing changes; a card
 * already in the app comes back as [SatochipLocalMatch.AlreadySatochip].
 *
 * [Data.expectedXfp] binds the call to the card the user confirmed the type change for: another
 * card fails with [SatochipException.WrongCard] before anything is deleted or created.
 */
class CreateSatochipMasterSignerUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<CreateSatochipMasterSignerUseCase.Data, SatochipLocalMatch>(dispatcher) {

    override fun executeSatochip(
        parameters: Data,
        status: SatochipCardStatus,
        session: SatochipCardSession,
    ): SatochipLocalMatch {
        if (!status.seeded) throw SatochipException.NotSeeded()
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        return repository.matchOrCreate(
            session = session,
            status = status,
            name = parameters.name,
            replaceExisting = parameters.replaceExisting,
            onProgress = parameters.onProgress,
        )
    }

    /** [onProgress] (0–100) is called on the IO thread while the xpubs are read. */
    class Data(
        isoDep: IsoDep,
        pin: String,
        val name: String,
        val replaceExisting: Boolean = false,
        val onProgress: (Int) -> Unit = {},
        val expectedXfp: String? = null,
    ) : BaseSatochipUseCase.Data(isoDep, pin)
}
