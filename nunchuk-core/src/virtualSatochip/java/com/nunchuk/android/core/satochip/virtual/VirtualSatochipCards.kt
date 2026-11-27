package com.nunchuk.android.core.satochip.virtual

import android.nfc.Tag

/**
 * The two virtual cards: [first] (seeded with [VirtualSatochipCard.TEST_MNEMONIC]) and [second]
 * (seeded with [VirtualSatochipCard.SECOND_TEST_MNEMONIC]), so flows that need two distinct keys
 * (replace key, a fingerprint mismatch) can run. Each card keeps its own state and its own tag id.
 */
internal class VirtualSatochipCards(
    val first: VirtualSatochipCard,
    val second: VirtualSatochipCard,
) {
    fun card(which: VirtualSatochipTag.Card): VirtualSatochipCard = when (which) {
        VirtualSatochipTag.Card.FIRST -> first
        VirtualSatochipTag.Card.SECOND -> second
    }

    /** The virtual card behind [tag], or null for a real tag. */
    fun forTag(tag: Tag?): VirtualSatochipCard? = VirtualSatochipTag.cardOf(tag)?.let(::card)

    companion object {
        const val FIRST_PREFS = "virtual_satochip_card"
        const val SECOND_PREFS = "virtual_satochip_card_2"
    }
}
