package com.nunchuk.android.core.satochip.virtual

import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.SatochipPinValidator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VirtualSatochipCardTest {
    private val store = InMemoryVirtualSatochipStore()
    private val card = VirtualSatochipCard(store)
    private val connector = VirtualSatochipConnector(VirtualSatochipCards(card, VirtualSatochipCard(InMemoryVirtualSatochipStore())), io.mockk.mockk())

    private fun pin(text: String) = text.toByteArray(Charsets.UTF_8)

    @Test
    fun `blank card reports no setup and no seed`() {
        val status = card.status()
        assertFalse(status.setupDone)
        assertFalse(status.seeded)
        assertFalse(status.supportsTaproot)
        assertFalse(status.supportsTaprootMultisig)
        assertTrue(status.supportsFactoryReset)
    }

    @Test
    fun `setup then wrong PINs count down to blocked, a correct PIN restores the attempts`() {
        connector.withVirtualSession(card, null) { _, session -> session.setupPin(pin("1234"), 3) }
        assertEquals(3, card.status().pinRemaining)

        val first = expect<SatochipException.IncorrectPin> { connector.withVirtualSession(card, "0000") { _, _ -> } }
        assertEquals(2, first.remaining)
        connector.withVirtualSession(card, "1234") { _, _ -> }
        assertEquals(3, card.status().pinRemaining)

        expect<SatochipException.IncorrectPin> { connector.withVirtualSession(card, "0000") { _, _ -> } }
        expect<SatochipException.IncorrectPin> { connector.withVirtualSession(card, "0000") { _, _ -> } }
        val blocked = expect<SatochipException.PinBlocked> { connector.withVirtualSession(card, "0000") { _, _ -> } }
        assertTrue(blocked.resetSupported)
        // Blocked: even the right PIN is refused.
        expect<SatochipException.PinBlocked> { connector.withVirtualSession(card, "1234") { _, _ -> } }
    }

    @Test
    fun `key commands need the PIN`() {
        card.resetToSeeded()
        expect<SatochipException.CommandFailed> {
            connector.withVirtualSession(card, null) { _, session -> session.getExtendedKey("m") }
        }
        val key = connector.withVirtualSession(card, VirtualSatochipCard.TEST_PIN) { _, session -> session.getExtendedKey("m") }
        assertEquals("73c5da0a", VirtualBip32Test.fingerprint(key[0]))
        assertEquals(32, key[1].size)
    }

    @Test
    fun `seed import is stored once, and reset seed checks the PIN`() {
        val seed = ByteArray(64) { it.toByte() }
        connector.withVirtualSession(card, "1234") { _, session ->
            session.setupPin(pin("1234"), 5)
            session.importSeed(seed)
        }
        assertArrayEquals(seed, store.load().seed)
        assertTrue(card.status().seeded)
        expect<SatochipException.CommandFailed> {
            connector.withVirtualSession(card, "1234") { _, session -> session.importSeed(seed) }
        }

        expect<SatochipException.IncorrectPin> {
            connector.withVirtualSession(card, "1234") { _, session -> session.resetSeed(pin("9999")) }
        }
        assertTrue(card.status().seeded)
        connector.withVirtualSession(card, "1234") { _, session -> session.resetSeed(pin("1234")) }
        assertFalse(card.status().seeded)
    }

    @Test
    fun `getExtendedKey on an unseeded card is NotSeeded`() {
        expect<SatochipException.NotSeeded> {
            connector.withVirtualSession(card, "1234") { _, session ->
                session.setupPin(pin("1234"), 5)
                session.getExtendedKey("m")
            }
        }
    }

    @Test
    fun `sign uses the key of the last derivation`() {
        card.resetToSeeded()
        connector.withVirtualSession(card, VirtualSatochipCard.TEST_PIN) { _, session ->
            expect<SatochipException.CommandFailed> { session.signTransactionHash(0xFF, ByteArray(32)) }
            session.getExtendedKey("m/84'/1'/0'/0/0")
            val der = session.signTransactionHash(0xFF, ByteArray(32) { 7 })
            val expected = VirtualBip32.signDer(
                VirtualBip32.derive(VirtualBip32.seedFromMnemonic(VirtualSatochipCard.TEST_MNEMONIC), "m/84'/1'/0'/0/0").privateKey,
                ByteArray(32) { 7 },
            )
            assertArrayEquals(expected, der)
        }
    }

    @Test
    fun `Taproot and MuSig2 are unsupported`() {
        card.resetToSeeded()
        connector.withVirtualSession(card, VirtualSatochipCard.TEST_PIN) { _, session ->
            expect<UnsupportedOperationException> { session.taprootTweakPrivateKey(0xFF, ByteArray(0), false) }
            expect<UnsupportedOperationException> { session.signSchnorrHash(ByteArray(32)) }
            expect<UnsupportedOperationException> {
                session.musig2GenerateNonce(0xFF, ByteArray(33), ByteArray(32), ByteArray(0))
            }
        }
    }

    @Test
    fun `label and change PIN`() {
        connector.withVirtualSession(card, null) { _, session ->
            session.setupPin(pin("1234"), 5)
            assertEquals(SatochipPinValidator.LABEL_NONE, session.readLabel())
            assertTrue(session.writeLabel("Card A"))
            assertEquals("Card A", session.readLabel())
        }
        connector.withVirtualSession(card, "1234") { _, session -> session.changePin(pin("1234"), pin("5678")) }
        expect<SatochipException.IncorrectPin> { connector.withVirtualSession(card, "1234") { _, _ -> } }
        connector.withVirtualSession(card, "5678") { _, _ -> }
    }

    @Test
    fun `factory reset takes two scans in a row, another command breaks the sequence`() {
        card.resetToSeeded()
        assertEquals(SatochipFactoryResetStep.Remaining(1), card.factoryResetStep())
        connector.withVirtualSession(card, null) { _, _ -> }
        assertEquals(SatochipFactoryResetStep.Interrupted, card.factoryResetStep())
        assertEquals(SatochipFactoryResetStep.Remaining(1), card.factoryResetStep())
        assertTrue(card.status().seeded)
        assertEquals(SatochipFactoryResetStep.Done, card.factoryResetStep())
        assertFalse(card.status().setupDone)
        assertFalse(card.status().seeded)
    }

    @Test
    fun `a callback failure swallowed by the native layer is reported as its typed error`() {
        card.resetToSeeded()
        val error = expect<SatochipException.CommandFailed> {
            connector.withVirtualSession(card, null) { _, session ->
                runCatching { session.getExtendedKey("m") }
                throw IllegalStateException("native error")
            }
        }
        assertTrue(error.message!!.contains("PIN not verified"))
    }

    @Test
    fun `Taproot and MuSig2 are refused with the typed Taproot error`() {
        card.resetToSeeded()
        val taproot = expect<SatochipException.TaprootNotSupported> {
            connector.withVirtualSession(card, VirtualSatochipCard.TEST_PIN) { _, session ->
                expect<UnsupportedOperationException> { session.signSchnorrHash(ByteArray(32)) }
                throw IllegalStateException("native error")
            }
        }
        assertFalse(taproot.multisig)
        val musig = expect<SatochipException.TaprootNotSupported> {
            connector.withVirtualSession(card, VirtualSatochipCard.TEST_PIN) { _, session ->
                session.musig2Sign(0xFF, ByteArray(32), ByteArray(32), ByteArray(32), true, true)
            }
        }
        assertTrue(musig.multisig)
    }

    private inline fun <reified T : Throwable> expect(block: () -> Unit): T {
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
