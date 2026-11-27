package com.nunchuk.android.core.satochip

import android.nfc.tech.IsoDep
import androidx.annotation.VisibleForTesting
import com.nunchuk.android.core.util.NFC_CARD_TIMEOUT
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject

/**
 * Base for Satochip use cases, with the same semantics as `BaseNfcUseCase` (connect with the NFC
 * timeout, one card operation at a time, always close the tag) minus the CKTAP rate-limit handling,
 * and with a tag lost while connecting reported as [SatochipException.CardLost]. Opens the
 * session (select, status, 2FA check, PIN) through [connector] around [executeSatochip]. Inject the
 * `@IoDispatcher` dispatcher.
 */
abstract class BaseSatochipUseCase<P : BaseSatochipUseCase.Data, R>(
    dispatcher: CoroutineDispatcher,
) : UseCase<P, R>(dispatcher) {
    private val mutex = Mutex()

    /** Set by Hilt (method injection, so subclasses keep their constructors); the NFC card otherwise. */
    @set:Inject
    var connector: SatochipCardConnector = NfcSatochipCardConnector()

    final override suspend fun execute(parameters: P): R = mutex.withLock {
        connector.withSession(parameters.isoDep, parameters.pin) { status, session ->
            executeSatochip(parameters, status, session)
        }
    }

    /** Runs on the IO dispatcher with the card selected and, when [Data.pin] is set, unlocked. */
    protected abstract fun executeSatochip(parameters: P, status: SatochipCardStatus, session: SatochipCardSession): R

    /** Runs [executeSatochip] on an already open session, for tests. */
    @VisibleForTesting
    internal fun runOnCard(parameters: P, status: SatochipCardStatus, session: SatochipCardSession): R =
        executeSatochip(parameters, status, session)

    /** [pin] null skips PIN verification (status reads, blank-card setup). */
    open class Data(val isoDep: IsoDep, val pin: String?)
}

/** Connects with the NFC timeout; true when the tag is connected. */
internal fun connectSatochip(isoDep: IsoDep): Boolean {
    isoDep.timeout = NFC_CARD_TIMEOUT
    isoDep.connect()
    return isoDep.isConnected
}

/** Connects, runs [block] and always closes; a failed or dropped connection is [SatochipException.CardLost]. */
internal inline fun <R> runConnected(connect: () -> Boolean, close: () -> Unit, block: () -> R): R {
    try {
        val connected = try {
            connect()
        } catch (e: IOException) {
            throw SatochipException.CardLost(e)
        }
        if (!connected) throw SatochipException.CardLost()
        return block()
    } finally {
        runCatching { close() }
    }
}
