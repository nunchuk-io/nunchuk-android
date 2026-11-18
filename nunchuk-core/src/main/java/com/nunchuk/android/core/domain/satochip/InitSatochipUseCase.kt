package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.BaseSatochipUseCase
import com.nunchuk.android.core.satochip.SATOCHIP_DEFAULT_PIN_RETRIES
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.SatochipRepository
import com.nunchuk.android.core.satochip.matchOrCreate
import com.nunchuk.android.core.satochip.requireCardFor
import com.nunchuk.android.domain.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Brings a card to a usable key in one scan, doing only the steps the card still needs:
 * 1. a blank card gets [Data.pin] with [Data.retries] attempts, and the new PIN is verified
 * 2. a card without a seed imports [Data.mnemonic] + [Data.passphrase] (a seeded card keeps its
 *    seed, and the mnemonic is ignored)
 * 3. the card's fingerprint is matched against the app's keys (see [matchOrCreate]); with
 *    [Data.name] set, a new key is created right away, otherwise [SatochipLocalMatch.New] comes
 *    back without a key, for the caller to name it and create it with
 *    [CreateSatochipMasterSignerUseCase]. A key of another type is never replaced here.
 *
 * [Data.onProgress] (0–100) reports the key creation; it is called on the IO thread.
 */
class InitSatochipUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val repository: SatochipRepository,
) : BaseSatochipUseCase<InitSatochipUseCase.Data, SatochipLocalMatch>(dispatcher) {

    override fun executeSatochip(
        parameters: Data,
        status: SatochipCardStatus,
        session: SatochipCardSession,
    ): SatochipLocalMatch {
        // Checked before anything is written, so a missing seed never leaves a half set-up card.
        if (!status.seeded && parameters.mnemonic == null) throw SatochipException.NotSeeded()
        if (!status.setupDone) {
            val pin = parameters.pin.orEmpty()
            require(SatochipPinValidator.isValidPin(pin)) { "Invalid Satochip PIN" }
            require(parameters.retries in 1..MAX_RETRIES) { "PIN attempts must be 1..$MAX_RETRIES" }
            repository.setupCard(session, pin, parameters.retries)
        }
        if (!status.seeded) {
            repository.importSeed(session, parameters.mnemonic.orEmpty(), parameters.passphrase)
        }
        // A card seeded before this scan keeps its own seed, so it must be the one the user backed up.
        parameters.expectedXfp?.let { repository.requireCardFor(session, it) }
        return repository.matchOrCreate(
            session = session,
            status = status,
            name = parameters.name,
            replaceExisting = false,
            onProgress = parameters.onProgress,
        )
    }

    /**
     * @param pin the PIN to set on a blank card, or the card's PIN otherwise
     * @param retries PIN attempts for a blank card (1–255)
     * @param mnemonic the seed to import when the card has none
     * @param expectedXfp fingerprint of [mnemonic] + [passphrase]: the card must end up holding that
     * seed, or [SatochipException.WrongCard] is thrown before any key is created (a card that was
     * already seeded with another seed). Null skips the check.
     */
    class Data(
        isoDep: IsoDep,
        pin: String,
        val mnemonic: String? = null,
        val passphrase: String = "",
        val name: String? = null,
        val retries: Int = SATOCHIP_DEFAULT_PIN_RETRIES,
        val expectedXfp: String? = null,
        val onProgress: (Int) -> Unit = {},
    ) : BaseSatochipUseCase.Data(isoDep, pin)

    private companion object {
        const val MAX_RETRIES = 255
    }
}
