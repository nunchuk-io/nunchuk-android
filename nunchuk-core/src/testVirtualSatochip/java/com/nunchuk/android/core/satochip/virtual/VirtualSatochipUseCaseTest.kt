package com.nunchuk.android.core.satochip.virtual

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.domain.satochip.FactoryResetSatochipStepUseCase
import com.nunchuk.android.core.domain.satochip.GetSatochipStatusUseCase
import com.nunchuk.android.core.domain.satochip.ReadSatochipKeyUseCase
import com.nunchuk.android.core.satochip.NfcSatochipCardConnector
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipFactoryResetStep
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.core.satochip.SatochipRepositoryImpl
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.satochip.SatochipCard
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Satochip use cases run end to end against the virtual card, through the virtual tag (API 34, as on the emulator). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VirtualSatochipUseCaseTest {
    private val card = VirtualSatochipCard(InMemoryVirtualSatochipStore())
    private val secondCard = VirtualSatochipCard(InMemoryVirtualSatochipStore(), VirtualSatochipCard.SECOND_TEST_MNEMONIC)
    private val nfc = mockk<NfcSatochipCardConnector>()
    private val connector = VirtualSatochipConnector(VirtualSatochipCards(card, secondCard), nfc)

    /** The native fingerprint call, computed from the card's master key as libnunchuk does. */
    private val nativeSdk = mockk<NunchukNativeSdk> {
        every { satochipGetMasterFingerprint(any()) } answers {
            VirtualBip32Test.fingerprint(firstArg<SatochipCard>().getExtendedKey("m")[0])
        }
        every { getMasterSigners() } returns emptyList()
        every { getRemoteSigners() } returns emptyList()
    }
    private val repository = SatochipRepositoryImpl(nativeSdk)

    private fun virtualIsoDep(which: VirtualSatochipTag.Card = VirtualSatochipTag.Card.FIRST): IsoDep =
        checkNotNull(IsoDep.get(VirtualSatochipTag.create(which)))

    @Test
    fun `virtual tag is an ISO-DEP tag recognised by its id`() {
        val tag = VirtualSatochipTag.create()
        assertTrue(VirtualSatochipTag.isVirtual(tag))
        assertNotNull(IsoDep.get(tag))
    }

    @Test
    fun `read key returns the master fingerprint of the card`() = runBlocking {
        card.resetToSeeded()
        val useCase = ReadSatochipKeyUseCase(Dispatchers.Unconfined, repository).also { it.connector = connector }

        val result = useCase(ReadSatochipKeyUseCase.Data(virtualIsoDep(), VirtualSatochipCard.TEST_PIN))

        assertEquals(SatochipLocalMatch.New("73c5da0a", null), result.getOrThrow())
    }

    @Test
    fun `wrong PIN through a use case`() = runBlocking {
        card.resetToSeeded()
        val useCase = ReadSatochipKeyUseCase(Dispatchers.Unconfined, repository).also { it.connector = connector }

        val error = useCase(ReadSatochipKeyUseCase.Data(virtualIsoDep(), "000000")).exceptionOrNull()

        assertEquals(4, (error as SatochipException.IncorrectPin).remaining)
    }

    @Test
    fun `status read needs no PIN`() = runBlocking {
        card.resetToSeeded()
        val useCase = GetSatochipStatusUseCase(Dispatchers.Unconfined).also { it.connector = connector }
        val status = useCase(GetSatochipStatusUseCase.Data(virtualIsoDep())).getOrThrow()
        assertTrue(status.setupDone)
        assertEquals(5, status.pinRemaining)
        assertFalse(status.supportsTaproot)
    }

    @Test
    fun `factory reset use case runs on the virtual card`() = runBlocking {
        card.resetToSeeded()
        val useCase = FactoryResetSatochipStepUseCase(Dispatchers.Unconfined, connector)
        val isoDep = virtualIsoDep()
        assertEquals(SatochipFactoryResetStep.Remaining(1), useCase(FactoryResetSatochipStepUseCase.Data(isoDep)).getOrThrow())
        assertEquals(SatochipFactoryResetStep.Done, useCase(FactoryResetSatochipStepUseCase.Data(isoDep)).getOrThrow())
        assertFalse(card.status().setupDone)
    }

    @Test
    fun `the second card has its own tag, state and fingerprint`() = runBlocking {
        card.resetToBlank()
        secondCard.resetToSeeded()
        val secondTag = VirtualSatochipTag.create(VirtualSatochipTag.Card.SECOND)
        assertEquals(VirtualSatochipTag.Card.SECOND, VirtualSatochipTag.cardOf(secondTag))
        assertEquals(VirtualSatochipTag.Card.FIRST, VirtualSatochipTag.cardOf(VirtualSatochipTag.create()))
        val useCase = ReadSatochipKeyUseCase(Dispatchers.Unconfined, repository).also { it.connector = connector }

        val result = useCase(
            ReadSatochipKeyUseCase.Data(virtualIsoDep(VirtualSatochipTag.Card.SECOND), VirtualSatochipCard.TEST_PIN)
        )

        assertEquals(SatochipLocalMatch.New(VirtualBip32Test.SECOND_CARD_XFP, null), result.getOrThrow())
        assertFalse(card.status().setupDone)
    }

    @Test
    fun `a factory reset of the second card leaves the first card alone`() = runBlocking {
        card.resetToSeeded()
        secondCard.resetToSeeded()
        val useCase = FactoryResetSatochipStepUseCase(Dispatchers.Unconfined, connector)
        val isoDep = virtualIsoDep(VirtualSatochipTag.Card.SECOND)
        useCase(FactoryResetSatochipStepUseCase.Data(isoDep)).getOrThrow()
        assertEquals(SatochipFactoryResetStep.Done, useCase(FactoryResetSatochipStepUseCase.Data(isoDep)).getOrThrow())
        assertFalse(secondCard.status().setupDone)
        assertTrue(card.status().seeded)
    }

    /** Multisig account 1 (`m/48h/1h/1h/2h`), as a second-account XPUB and its signing key. */
    @Test
    fun `multisig path at account 1 derives and signs through a session`() {
        card.resetToSeeded()
        val path = "m/48h/1h/1h/2h"
        val seed = VirtualBip32.seedFromMnemonic(VirtualSatochipCard.TEST_MNEMONIC)
        connector.withSession(virtualIsoDep(), VirtualSatochipCard.TEST_PIN) { _, session ->
            val (publicKey, chainCode) = session.getExtendedKey(path)
            val expected = VirtualBip32.derive(seed, path)
            assertEquals(expected.publicKey.toHex(), publicKey.toHex())
            assertEquals(expected.chainCode.toHex(), chainCode.toHex())

            session.getExtendedKey("$path/0/3")
            val hash = ByteArray(32) { 9 }
            val der = session.signTransactionHash(0xFF, hash)
            assertEquals(VirtualBip32.signDer(VirtualBip32.derive(seed, "$path/0/3").privateKey, hash).toHex(), der.toHex())
        }
    }

    @Test
    fun `a real tag goes to the NFC connector`() {
        val isoDep = mockk<IsoDep> { every { tag } returns null }
        every { nfc.withSession<Int>(isoDep, "1234", any()) } returns 7
        assertEquals(7, connector.withSession(isoDep, "1234") { _, _ -> 0 })
        verify { nfc.withSession<Int>(isoDep, "1234", any()) }
    }
}
