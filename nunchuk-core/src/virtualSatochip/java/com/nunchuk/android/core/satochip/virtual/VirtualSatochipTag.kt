package com.nunchuk.android.core.satochip.virtual

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.os.Parcel

/**
 * The tag a "Use virtual card" scan completes with: an application-made ISO-DEP tag with no NFC
 * service behind it, recognised by its id. Only [VirtualSatochipConnector] opens it; any real I/O
 * on it fails.
 *
 * Built from a parcel because the platform has no public constructor. The parcel layout changed
 * across Android versions (a cookie was added), so each known layout is tried and kept only when
 * the tag writes back exactly the same bytes.
 */
internal object VirtualSatochipTag {
    /** Which virtual card a tag stands for; each has its own tag id. */
    enum class Card(idText: String) {
        FIRST("VSATOCHP"),
        SECOND("VSATOCH2"),
        ;

        val id: ByteArray = idText.toByteArray(Charsets.US_ASCII)
    }

    /** `TagTechnology.ISO_DEP` */
    private const val TECH_ISO_DEP = 3

    fun create(card: Card = Card.FIRST): Tag = sequenceOf(true, false).firstNotNullOfOrNull { tryCreate(card, it) }
        ?: error("Cannot build a virtual NFC tag on this Android version")

    fun isVirtual(isoDep: IsoDep): Boolean = isVirtual(isoDep.tag)

    fun isVirtual(tag: Tag?): Boolean = cardOf(tag) != null

    fun cardOf(tag: Tag?): Card? = tag?.id?.let { id -> Card.entries.firstOrNull { it.id.contentEquals(id) } }

    private fun tryCreate(card: Card, withCookie: Boolean): Tag? {
        val source = Parcel.obtain()
        val check = Parcel.obtain()
        return try {
            source.writeInt(card.id.size)
            source.writeByteArray(card.id)
            source.writeInt(1)
            source.writeIntArray(intArrayOf(TECH_ISO_DEP))
            source.writeTypedArray(arrayOf(Bundle()), 0)
            source.writeInt(0) // service handle
            if (withCookie) source.writeLong(0)
            source.writeInt(1) // mock tag: no NFC service
            source.setDataPosition(0)
            val tag = Tag.CREATOR.createFromParcel(source)
            if (source.dataAvail() != 0) return null
            tag.writeToParcel(check, 0)
            if (!check.marshall().contentEquals(source.marshall())) return null
            tag.takeIf { cardOf(it) == card && IsoDep.get(it) != null }
        } catch (e: RuntimeException) {
            null
        } finally {
            source.recycle()
            check.recycle()
        }
    }
}
