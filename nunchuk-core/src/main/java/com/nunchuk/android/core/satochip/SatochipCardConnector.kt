package com.nunchuk.android.core.satochip

import android.nfc.tech.IsoDep
import javax.inject.Inject
import javax.inject.Qualifier

/**
 * Opens Satochip sessions on a scanned tag. The use cases go through it rather than calling
 * [withSatochip] directly; the binding comes from [SatochipCardModule].
 */
interface SatochipCardConnector {
    /**
     * Connects to the card behind [isoDep], opens one session (select, status, 2FA check, and the
     * PIN when the card is set up and [pin] is set), runs [block] and always closes the card.
     * Blocking.
     */
    fun <T> withSession(
        isoDep: IsoDep,
        pin: String?,
        block: (SatochipCardStatus, SatochipCardSession) -> T,
    ): T

    /** Sends one factory-reset command, with no PIN and no secure channel. Blocking. */
    fun factoryResetStep(isoDep: IsoDep): SatochipFactoryResetStep
}

/** The NFC card: connects with the NFC timeout and runs Satochip-Java over the IsoDep link. */
class NfcSatochipCardConnector @Inject constructor() : SatochipCardConnector {
    override fun <T> withSession(
        isoDep: IsoDep,
        pin: String?,
        block: (SatochipCardStatus, SatochipCardSession) -> T,
    ): T = runConnected(connect = { connectSatochip(isoDep) }, close = isoDep::close) {
        withSatochip(isoDep, pin, block)
    }

    override fun factoryResetStep(isoDep: IsoDep): SatochipFactoryResetStep =
        runConnected(connect = { connectSatochip(isoDep) }, close = isoDep::close) {
            sendSatochipFactoryReset(IsoDepSatochipChannel(isoDep))
        }
}

/**
 * A [SatochipCardConnector] that replaces [NfcSatochipCardConnector] when a build type binds one
 * (none does in release).
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SatochipCardConnectorOverride
