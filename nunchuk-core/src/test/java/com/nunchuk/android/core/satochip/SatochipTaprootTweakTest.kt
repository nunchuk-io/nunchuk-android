package com.nunchuk.android.core.satochip

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.satochip.client.Constants
import org.satochip.client.SatochipCommandSet
import org.satochip.client.SecureChannelSession
import org.satochip.io.APDUCommand
import java.security.Security

/**
 * Taproot key tweaking: the session forwards the native tweak unchanged; Satochip-Java sends it as
 * is on applet protocol 0.16+ and refuses below that.
 */
class SatochipTaprootTweakTest {

    private val v016 = version(0, 16, 0, 1)
    private val v012 = version(0, 12, 0, 4)
    private val tweakedKey = ByteArray(65) { (it + 1).toByte() }

    @Test
    fun `session forwards an empty tweak to the command set unchanged`() {
        val commandSet = mockk<SatochipCommandSet>()
        val tweak = slot<ByteArray>()
        every { commandSet.cardTaprootTweakPrivateKey(3, capture(tweak), true) } returns tweakedKey
        val session = SatochipCommandSession(commandSet, NoCard(), resetSupported = { true })

        val result = session.taprootTweakPrivateKey(3, ByteArray(0), true)

        assertArrayEquals(tweakedKey, result)
        assertEquals(0, tweak.captured.size)
        verify(exactly = 1) { commandSet.cardTaprootTweakPrivateKey(any(), any(), any()) }
    }

    @Test
    fun `empty tweak on v0_16 firmware is sent as tweak_size 0`() {
        val card = TweakCard(v016)

        val result = withSatochip(card, "1234") { _, session -> session.taprootTweakPrivateKey(0, ByteArray(0), false) }

        assertArrayEquals(tweakedKey, result)
        assertArrayEquals(byteArrayOf(0), card.tweakData)
    }

    @Test
    fun `older firmware refuses to tweak, without sending the tweak APDU`() {
        // Below applet protocol 0.16 the card status reports no Taproot support, so the app never
        // gets here; Satochip-Java refuses rather than produce a different output key.
        for (tweak in listOf(ByteArray(0), ByteArray(32) { (0xA0 + it).toByte() })) {
            val card = TweakCard(v012)

            assertThrows(UnsupportedOperationException::class.java) {
                withSatochip(card, "1234") { _, session -> session.taprootTweakPrivateKey(0, tweak, false) }
            }
            assertFalse(Constants.INS_TAPROOT_TWEAK_PRIVKEY in card.instructions)
        }
    }

    @Test
    fun `a 32-byte tweak is sent as is`() {
        val tweak = ByteArray(32) { (0xA0 + it).toByte() }
        val card = TweakCard(v016)

        withSatochip(card, "1234") { _, session -> session.taprootTweakPrivateKey(1, tweak, false) }

        assertArrayEquals(byteArrayOf(32) + tweak, card.tweakData)
    }

    @Test
    fun `secure channel crypto needs no provider registered as BC`() {
        // Robolectric tests in the same JVM may have registered one; take it out for this test.
        val registered = Security.getProviders().indexOfFirst { it.name == "BC" }
        val previous = Security.getProvider("BC")
        Security.removeProvider("BC")
        try {
            withSatochip(TweakCard(v016), null) { _, _ -> }
            assertNull(Security.getProvider("BC"))

            val client = SecureChannelSession()
            client.initiateSecureChannel(SecureChannelSession().publicKey)
            val encrypted = client.encrypt_secure_channel(APDUCommand(0xB0, 0x3C, 0, 0, ByteArray(4)))

            assertTrue(client.initializedSecureChannel())
            assertTrue(encrypted.data.isNotEmpty())
        } finally {
            if (previous != null) Security.insertProviderAt(previous, registered + 1)
        }
    }

    private fun sw(sw: Int) = byteArrayOf((sw shr 8).toByte(), sw.toByte())

    /** A seeded card that answers the Taproot tweak with [tweakedKey] and records its data. */
    private inner class TweakCard(private val firmware: IntArray) : SatochipCardChannel() {
        val instructions = mutableListOf<Byte>()
        var tweakData: ByteArray? = null

        override fun transceive(apdu: ByteArray): ByteArray {
            val ins = apdu[1]
            instructions += ins
            return when (ins) {
                0xA4.toByte(), Constants.INS_VERIFY_PIN -> sw(0x9000)
                Constants.INS_GET_STATUS -> statusResponse(firmware, seeded = true)
                Constants.INS_TAPROOT_TWEAK_PRIVKEY -> {
                    tweakData = apdu.copyOfRange(5, 5 + (apdu[4].toInt() and 0xFF))
                    byteArrayOf(0, tweakedKey.size.toByte()) + tweakedKey + sw(0x9000)
                }
                else -> sw(0x6D00)
            }
        }

        override fun isConnected() = true
    }

    private class NoCard : SatochipCardChannel() {
        override fun transceive(apdu: ByteArray): ByteArray = error("no card I/O expected")
        override fun isConnected() = true
    }
}
