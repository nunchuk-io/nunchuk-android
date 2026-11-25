package com.nunchuk.android.core.satochip

import com.nunchuk.android.nativelib.NunchukNativeSdk
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.satochip.client.Constants
import org.satochip.io.APDUException
import org.satochip.io.APDUResponse
import java.io.IOException

/** Raw card commands of [SatochipRepositoryImpl] and the factory-reset step, over a scripted card. */
class SatochipCardCommandsTest {
    private val firmware = intArrayOf(0, 12, 0, 4)
    private val repository = SatochipRepositoryImpl(mockk<NunchukNativeSdk>())

    // region Label

    @Test
    fun `label is read as UTF-8`() {
        val label = "Thẻ A".toByteArray(Charsets.UTF_8)
        val card = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to byteArrayOf(label.size.toByte()) + label + sw(0x9000)))

        assertEquals("Thẻ A", withSatochip(card, "1234") { _, session -> repository.getLabel(session) })
    }

    @Test
    fun `no label set reads as empty`() {
        val card = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to sw(0x6D00)))

        assertEquals("", withSatochip(card, "1234") { _, session -> repository.getLabel(session) })
    }

    @Test
    fun `label read error is reported, not shown as a label`() {
        val card = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to sw(0x6F00)))

        assertThrows<SatochipException.LabelUnreadable> {
            withSatochip(card, "1234") { _, session -> repository.getLabel(session) }
        }
    }

    @Test
    fun `card lost while reading the label`() {
        val card = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to null))

        assertThrows<SatochipException.CardLost> {
            withSatochip(card, "1234") { _, session -> repository.getLabel(session) }
        }
    }

    @Test
    fun `label is written length-prefixed, a refusal is an error`() {
        val ok = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to sw(0x9000)))
        withSatochip(ok, "1234") { _, session -> repository.setLabel(session, "Card") }
        assertArrayEquals(byteArrayOf(4) + "Card".toByteArray(), ok.sent.getValue(Constants.INS_CARD_LABEL))

        val refused = ScriptedCard(mapOf(Constants.INS_CARD_LABEL to sw(0x6F00)))
        assertThrows<SatochipException.CommandFailed> {
            withSatochip(refused, "1234") { _, session -> repository.setLabel(session, "Card") }
        }
    }

    // endregion

    @Test
    fun `blank card setup sets the PIN and attempt limit, then verifies the PIN`() {
        val card = ScriptedCard(
            mapOf(Constants.INS_SETUP to sw(0x9000)),
            status = sw(0x9C04),
        )

        withSatochip(card, "abcd") { status, session ->
            assertEquals(false, status.setupDone)
            repository.setupCard(session, "abcd", 3)
        }

        val setup = card.sent.getValue(Constants.INS_SETUP)
        // [len | default PIN (8)] then pin_tries0, ublk_tries0, len, PIN0
        assertEquals(3, setup[9].toInt())
        assertEquals(4, setup[11].toInt())
        assertArrayEquals("abcd".toByteArray(), setup.copyOfRange(12, 16))
        assertArrayEquals("abcd".toByteArray(), card.sent.getValue(Constants.INS_VERIFY_PIN))
    }

    @Test
    fun `after setup the card can ask for the PIN again and gets the new one`() {
        var labelReads = 0
        val verified = mutableListOf<String>()
        val card = object : SatochipCardChannel() {
            override fun transceive(apdu: ByteArray): ByteArray = when (apdu[1]) {
                0xA4.toByte(), Constants.INS_SETUP -> sw(0x9000)
                Constants.INS_GET_STATUS -> sw(0x9C04)
                Constants.INS_VERIFY_PIN -> {
                    verified += String(apdu.copyOfRange(5, 5 + apdu[4]))
                    sw(0x9000)
                }
                // First read: "PIN required" (9C06), so Satochip-Java re-verifies with its cached PIN.
                Constants.INS_CARD_LABEL -> if (labelReads++ == 0) sw(0x9C06) else byteArrayOf(1, 0x41) + sw(0x9000)
                else -> sw(0x6D00)
            }

            override fun isConnected() = true
        }

        val label = withSatochip(card, "abcd") { _, session ->
            repository.setupCard(session, "abcd", 5)
            repository.getLabel(session)
        }

        assertEquals("A", label)
        assertEquals(listOf("abcd", "abcd"), verified)
    }

    @Test
    fun `wrong PIN on seed reset reports the attempts left`() {
        val card = ScriptedCard(mapOf(Constants.INS_BIP32_RESET_SEED to sw(0x63C2)))

        val error = assertThrows<SatochipException.IncorrectPin> {
            withSatochip(card, "1234") { _, session -> repository.resetSeed(session, "1234") }
        }
        assertEquals(2, error.remaining)
    }

    // region Factory reset

    @Test
    fun `factory reset status words`() {
        assertEquals(SatochipFactoryResetStep.Done, factoryResetStepFor(0xFF00))
        assertEquals(SatochipFactoryResetStep.Remaining(4), factoryResetStepFor(0xFF04))
        assertEquals(SatochipFactoryResetStep.Remaining(1), factoryResetStepFor(0xFF01))
        assertEquals(SatochipFactoryResetStep.Interrupted, factoryResetStepFor(0xFFFF))
        assertEquals(SatochipFactoryResetStep.Error(0x9000), factoryResetStepFor(0x9000))
        assertTrue((factoryResetStepFor(0x6D00) as SatochipFactoryResetStep.Error).unsupported)
    }

    @Test
    fun `factory reset sends only select and one reset command, no PIN`() {
        val card = ScriptedCard(mapOf(Constants.INS_RESET_TO_FACTORY to sw(0xFF03)))

        assertEquals(SatochipFactoryResetStep.Remaining(3), sendSatochipFactoryReset(card))
        assertEquals(listOf(0xA4.toByte(), Constants.INS_RESET_TO_FACTORY), card.instructions)
    }

    @Test
    fun `factory reset on another applet or a lost card`() {
        assertThrows<SatochipException.NotSatochip> { sendSatochipFactoryReset(ScriptedCard(emptyMap(), select = sw(0x6A82))) }
        assertThrows<SatochipException.CardLost> {
            sendSatochipFactoryReset(ScriptedCard(mapOf(Constants.INS_RESET_TO_FACTORY to null)))
        }
    }

    @Test
    fun `protocol 0_16 card resets in one V3 command, legacy command never sent`() {
        val card = ScriptedCard(emptyMap(), select = statusResponse(intArrayOf(0, 16, 0, 2)))
        var v3Calls = 0

        val step = sendSatochipFactoryReset(card) { v3Calls++; APDUResponse(sw(0x9000)) }

        assertEquals(SatochipFactoryResetStep.Done, step)
        assertEquals(1, v3Calls)
        assertEquals(listOf(0xA4.toByte()), card.instructions)
    }

    @Test
    fun `older card whose select returns its status keeps the legacy countdown`() {
        val card = ScriptedCard(
            mapOf(Constants.INS_RESET_TO_FACTORY to sw(0xFF02)),
            select = statusResponse(intArrayOf(0, 12, 0, 4)),
        )

        val step = sendSatochipFactoryReset(card) { throw AssertionError("V3 must not run on a legacy card") }

        assertEquals(SatochipFactoryResetStep.Remaining(2), step)
        assertEquals(listOf(0xA4.toByte(), Constants.INS_RESET_TO_FACTORY), card.instructions)
    }

    @Test
    fun `V3 failures map to steps`() {
        fun v3(error: Throwable) = sendSatochipFactoryReset(
            ScriptedCard(emptyMap(), select = statusResponse(intArrayOf(0, 16, 0, 2))),
        ) { throw error }

        assertEquals(SatochipFactoryResetStep.Done, v3(APDUException(0x9C04, "Card setup not done")))
        assertEquals(SatochipFactoryResetStep.Error(0x6F00), v3(APDUException(0x6F00, "Factory reset failed")))
        assertTrue((v3(UnsupportedOperationException("no V3")) as SatochipFactoryResetStep.Error).unsupported)
        assertThrows<SatochipException.CardLost> { v3(IOException("Tag was lost.")) }
    }

    @Test
    fun `V3 support is read from the select response`() {
        assertTrue(supportsFactoryResetV3(statusResponse(intArrayOf(0, 16, 0, 2))))
        assertTrue(supportsFactoryResetV3(statusResponse(intArrayOf(1, 0, 0, 1))))
        assertFalse(supportsFactoryResetV3(statusResponse(intArrayOf(0, 15, 0, 9))))
        assertFalse(supportsFactoryResetV3(ByteArray(0)))
        assertFalse(supportsFactoryResetV3(null))
    }

    // endregion

    private fun sw(sw: Int) = byteArrayOf((sw shr 8).toByte(), sw.toByte())

    /**
     * Select, status and verify succeed unless overridden; [responses] answers other instructions
     * (null drops the tag). Unknown instructions get 6D00.
     */
    private inner class ScriptedCard(
        private val responses: Map<Byte, ByteArray?>,
        private val select: ByteArray = sw(0x9000),
        private val status: ByteArray = statusResponse(firmware, seeded = true),
    ) : SatochipCardChannel() {
        val sent = mutableMapOf<Byte, ByteArray>()
        val instructions = mutableListOf<Byte>()

        override fun transceive(apdu: ByteArray): ByteArray {
            val ins = apdu[1]
            instructions += ins
            if (apdu.size > 5) sent[ins] = apdu.copyOfRange(5, 5 + (apdu[4].toInt() and 0xFF))
            if (ins == 0xA4.toByte()) return select
            if (ins == Constants.INS_GET_STATUS) return status
            if (ins in responses) return responses[ins] ?: throw IOException("Tag was lost.")
            if (ins == Constants.INS_VERIFY_PIN) return sw(0x9000)
            return sw(0x6D00)
        }

        override fun isConnected() = true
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
}
