package com.nunchuk.android.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.io.encoding.Base64

class Bip138BackupTest {
    private val raw = "BIP138".encodeToByteArray() + ByteArray(200) { (it * 7).toByte() }
    private val base64 = Base64.encode(raw)

    @Test
    fun `raw file becomes base64`() = assertEquals(base64, Bip138Backup.toBase64(raw))

    @Test
    fun `base64 text is kept`() =
        assertEquals(base64, Bip138Backup.toBase64(base64.encodeToByteArray()))

    @Test
    fun `line breaks and BOM in base64 text are dropped`() {
        val wrapped = "\uFEFF" + base64.chunked(64).joinToString("\r\n") + "\n"
        assertEquals(base64, Bip138Backup.toBase64(wrapped.encodeToByteArray()))
    }

    @Test
    fun `other wallet files are not backups`() {
        listOf(
            "",
            "BSMS 1.0\nwsh(sortedmulti(2,[aabbccdd/48h/0h/0h/2h]xpub/**))\n/0/*,/1/*\nbc1q",
            "wpkh([aabbccdd/84h/0h/0h]xpub/0/*)#abcdefgh",
            Base64.encode("not a backup".encodeToByteArray()),
        ).forEach { assertNull(it, Bip138Backup.toBase64(it.encodeToByteArray())) }
    }

    @Test
    fun `exported base64 round trips to raw bytes`() =
        assertArrayEquals(raw, Bip138Backup.toBytes(base64))
}
