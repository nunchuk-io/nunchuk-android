package com.nunchuk.android.core.satochip.virtual

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.NfcSatochipCardConnector
import com.nunchuk.android.core.satochip.SatochipCardConnector
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import javax.inject.Inject

/**
 * Opens the [VirtualSatochipCard] of a [VirtualSatochipTag] and real cards through
 * [NfcSatochipCardConnector] otherwise. Same session semantics as `withSatochip`: status, then
 * the PIN when the card is set up and a PIN is given, then [withSession]'s block.
 */
internal class VirtualSatochipConnector @Inject constructor(
    private val cards: VirtualSatochipCards,
    private val nfc: NfcSatochipCardConnector,
) : SatochipCardConnector {

    override fun <T> withSession(
        isoDep: IsoDep,
        pin: String?,
        block: (SatochipCardStatus, SatochipCardSession) -> T,
    ): T {
        val card = cards.forTag(isoDep.tag) ?: return nfc.withSession(isoDep, pin, block)
        return withVirtualSession(card, pin, block)
    }

    fun <T> withVirtualSession(
        card: VirtualSatochipCard,
        pin: String?,
        block: (SatochipCardStatus, SatochipCardSession) -> T,
    ): T {
        card.interruptFactoryReset()
        val status = card.status()
        val pinBytes = pin?.toByteArray(Charsets.UTF_8)
        try {
            val unlock = status.setupDone && pinBytes != null
            if (unlock) card.verifyPin(checkNotNull(pinBytes))
            val session = VirtualSatochipSession(card, unlocked = unlock)
            try {
                return block(status, session)
            } catch (e: Throwable) {
                // A failed callback is rethrown by the native layer as a generic error: report the cause.
                throw session.failure ?: e
            }
        } finally {
            pinBytes?.fill(0)
        }
    }

    /**
     * The virtual card has no APDU layer, so it does not go through the SELECT-based choice
     * between the one-scan V3 reset and the legacy countdown: it always takes the legacy
     * countdown ([VirtualSatochipCard.FACTORY_RESET_SCANS] scans).
     */
    override fun factoryResetStep(isoDep: IsoDep): SatochipFactoryResetStep =
        cards.forTag(isoDep.tag)?.factoryResetStep() ?: nfc.factoryResetStep(isoDep)
}
