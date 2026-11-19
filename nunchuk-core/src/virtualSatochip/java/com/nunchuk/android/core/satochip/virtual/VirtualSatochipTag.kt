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
    val ID: ByteArray = "VSATOCHP".toByteArray(Charsets.US_ASCII)

    /** `TagTechnology.ISO_DEP` */
    private const val TECH_ISO_DEP = 3

    fun create(): Tag = sequenceOf(true, false).firstNotNullOfOrNull(::tryCreate)
        ?: error("Cannot build a virtual NFC tag on this Android version")

    fun isVirtual(isoDep: IsoDep): Boolean = isVirtual(isoDep.tag)

    fun isVirtual(tag: Tag?): Boolean = tag?.id?.contentEquals(ID) == true

    private fun tryCreate(withCookie: Boolean): Tag? {
        val source = Parcel.obtain()
        val check = Parcel.obtain()
        return try {
            source.writeInt(ID.size)
            source.writeByteArray(ID)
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
            tag.takeIf { isVirtual(it) && IsoDep.get(it) != null }
        } catch (e: RuntimeException) {
            null
        } finally {
            source.recycle()
            check.recycle()
        }
    }
}
