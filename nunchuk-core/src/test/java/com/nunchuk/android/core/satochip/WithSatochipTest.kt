package com.nunchuk.android.core.satochip

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.satochip.client.Constants
import java.io.IOException

class WithSatochipTest {

    private val firmware = version(0, 12, 0, 4)
    private val oldFirmware = version(0, 11, 0, 3)

    @Test
    fun `select failure means the tag is not a Satochip`() {
        val card = FakeCard(select = sw(0x6A82))

        assertThrows<SatochipException.NotSatochip> { withSatochip(card, "1234") { _, _ -> } }
    }

    @Test
    fun `blank card runs the block without verifying a PIN`() {
        val card = FakeCard(status = sw(0x9C04))

        val status = withSatochip(card, "1234") { status, _ -> status }

        assertFalse(status.setupDone)
        assertFalse(card.verifyCalled)
    }

    @Test
    fun `status without PIN skips verification`() {
        val card = FakeCard(status = statusResponse(firmware, pin0 = 3, seeded = true))

        val status = withSatochip(card, null) { status, _ -> status }

        assertTrue(status.seeded)
        assertEquals(3, status.pinRemaining)
        assertFalse(card.verifyCalled)
    }

    @Test
    fun `2FA cards are rejected before the PIN is sent`() {
        val card = FakeCard(status = statusResponse(firmware, needs2FA = true))

        assertThrows<SatochipException.TwoFactorUnsupported> { withSatochip(card, "1234") { _, _ -> } }
        assertFalse(card.verifyCalled)
    }

    @Test
    fun `correct PIN is sent as ASCII bytes then the block runs`() {
        val card = FakeCard(verify = sw(0x9000))

        val result = withSatochip(card, "Ab1~") { _, _ -> "ok" }

        assertEquals("ok", result)
        assertArrayEquals("Ab1~".toByteArray(Charsets.US_ASCII), card.verifiedPin)
    }

    @Test
    fun `wrong PIN reports remaining attempts`() {
        val card = FakeCard(verify = sw(0x63C2))

        val error = assertThrows<SatochipException.IncorrectPin> { withSatochip(card, "0000") { _, _ -> } }
        assertEquals(2, error.remaining)
    }

    @Test
    fun `last attempt failing blocks the PIN`() {
        val card = FakeCard(verify = sw(0x63C0))

        val error = assertThrows<SatochipException.PinBlocked> { withSatochip(card, "0000") { _, _ -> } }
        assertTrue(error.resetSupported)
    }

    @Test
    fun `blocked PIN on old firmware cannot be reset`() {
        val card = FakeCard(status = statusResponse(oldFirmware), verify = sw(0x9C0C))

        val error = assertThrows<SatochipException.PinBlocked> { withSatochip(card, "0000") { _, _ -> } }
        assertFalse(error.resetSupported)
    }

    @Test
    fun `no attempts left in status blocks without sending the PIN`() {
        val card = FakeCard(status = statusResponse(firmware, pin0 = 0))

        assertThrows<SatochipException.PinBlocked> { withSatochip(card, "0000") { _, _ -> } }
        assertFalse(card.verifyCalled)
    }

    @Test
    fun `legacy wrong PIN reads the counter back`() {
        val card = FakeCard(verify = sw(0x9C02))
        card.statusAfterVerify = statusResponse(firmware, pin0 = 1)

        val error = assertThrows<SatochipException.IncorrectPin> { withSatochip(card, "0000") { _, _ -> } }
        assertEquals(1, error.remaining)
    }

    @Test
    fun `card lost during PIN verification`() {
        val card = FakeCard(verify = null)

        assertThrows<SatochipException.CardLost> { withSatochip(card, "1234") { _, _ -> } }
    }

    @Test
    fun `card lost during select`() {
        val card = FakeCard(select = null)

        assertThrows<SatochipException.CardLost> { withSatochip(card, "1234") { _, _ -> } }
    }

    @Test
    fun `callback signs the hash with no 2FA response`() {
        val signature = ByteArray(70) { it.toByte() }
        val card = FakeCard(sign = signature + sw(0x9000))
        val hash = ByteArray(32) { 7 }

        val result = withSatochip(card, "1234") { _, session -> session.signTransactionHash(0, hash) }

        assertArrayEquals(signature, result)
        // 32-byte hash only: no 2FA flag or challenge response appended.
        assertArrayEquals(hash, card.signedData)
    }

    @Test
    fun `card lost inside a native call surfaces as CardLost`() {
        val card = FakeCard(sign = null)

        assertThrows<SatochipException.CardLost> {
            withSatochip(card, "1234") { _, session ->
                // The native layer turns a callback exception into its own error type.
                try {
                    session.signTransactionHash(0, ByteArray(32))
                } catch (e: Exception) {
                    throw RuntimeException("native: ${e.message}")
                }
            }
        }
    }

    @Test
    fun `unrelated block errors pass through`() {
        val card = FakeCard()

        assertThrows<IllegalStateException> { withSatochip(card, "1234") { _, _ -> error("boom") } }
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName}, got $e", e)
        }
        fail("Expected ${T::class.simpleName}")
        throw AssertionError()
    }

    private fun sw(sw: Int) = byteArrayOf((sw shr 8).toByte(), sw.toByte())

    /** Scripted card: each response is the raw R-APDU, or null to drop the tag (IOException). */
    private inner class FakeCard(
        private val select: ByteArray? = sw(0x9000),
        private val status: ByteArray? = statusResponse(firmware),
        private val verify: ByteArray? = sw(0x9000),
        private val sign: ByteArray? = sw(0x6D00),
    ) : SatochipCardChannel() {
        var statusAfterVerify: ByteArray? = null
        var verifyCalled = false
        var verifiedPin: ByteArray? = null
        var signedData: ByteArray? = null

        override fun transceive(apdu: ByteArray): ByteArray {
            val data = apdu.copyOfRange(5, 5 + (apdu.getOrNull(4)?.toInt()?.and(0xFF) ?: 0))
            return when (apdu[1]) {
                0xA4.toByte() -> select
                Constants.INS_GET_STATUS -> if (verifyCalled) statusAfterVerify ?: status else status
                Constants.INS_VERIFY_PIN -> {
                    verifyCalled = true
                    verifiedPin = data
                    verify
                }

                Constants.INS_SIGN_TRANSACTION_HASH -> {
                    signedData = data
                    sign
                }

                else -> sw(0x6D00)
            } ?: throw IOException("Tag was lost.")
        }

        override fun isConnected() = true
    }
}
