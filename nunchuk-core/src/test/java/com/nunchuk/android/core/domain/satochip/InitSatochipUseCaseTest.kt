package com.nunchuk.android.core.domain.satochip

import com.nunchuk.android.core.domain.satochip.SatochipTestCard.isoDep
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.session
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.status
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.satochip.SatochipCapabilities
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InitSatochipUseCaseTest {
    private val repository = FakeSatochipRepository()
    private val useCase = InitSatochipUseCase(Dispatchers.Unconfined, repository)

    private fun data(
        pin: String = "abcd1234",
        mnemonic: String? = "seed words",
        name: String? = "My card",
        retries: Int = 5,
    ) = InitSatochipUseCase.Data(isoDep, pin, mnemonic, passphrase = "pp", name = name, retries = retries)

    @Test
    fun `blank card is set up, seeded and added`() {
        val progress = mutableListOf<Int>()
        val params = InitSatochipUseCase.Data(
            isoDep, "abcd1234", "seed words", "pp", "My card", retries = 10, onProgress = { progress += it },
        )

        val match = useCase.runOnCard(params, status(setupDone = false, seeded = false), session())

        assertEquals(listOf("setup(abcd1234,10)", "importSeed(seed words,pp)", "create(My card)"), repository.calls)
        assertEquals("a1b2c3d4", (match as SatochipLocalMatch.New).masterSigner?.id)
        assertEquals(listOf(100), progress)
    }

    @Test
    fun `retries default to 5`() {
        useCase.runOnCard(
            InitSatochipUseCase.Data(isoDep, "abcd1234", "seed words"),
            status(setupDone = false, seeded = false),
            session(),
        )

        assertEquals("setup(abcd1234,5)", repository.calls.first())
    }

    @Test
    fun `card with a PIN but no seed skips setup`() {
        useCase.runOnCard(data(), status(setupDone = true, seeded = false), session())

        assertEquals(listOf("importSeed(seed words,pp)", "create(My card)"), repository.calls)
    }

    @Test
    fun `seeded card skips setup and import`() {
        useCase.runOnCard(data(), status(setupDone = true, seeded = true), session())

        assertEquals(listOf("create(My card)"), repository.calls)
    }

    @Test
    fun `missing seed fails before the card is set up`() {
        assertThrows<SatochipException.NotSeeded> {
            useCase.runOnCard(data(mnemonic = null), status(setupDone = false, seeded = false), session())
        }
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `invalid new PIN or attempt limit never reaches the card`() {
        assertThrows<IllegalArgumentException> {
            useCase.runOnCard(data(pin = "abc"), status(setupDone = false, seeded = false), session())
        }
        assertThrows<IllegalArgumentException> {
            useCase.runOnCard(data(retries = 0), status(setupDone = false, seeded = false), session())
        }
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `without a name a new key is reported but not created`() {
        val match = useCase.runOnCard(data(name = null), status(), session())

        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), match)
        assertNull((match as SatochipLocalMatch.New).masterSigner)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `card capabilities are passed to the key creation`() {
        useCase.runOnCard(data(), status(taproot = true, taprootMultisig = false), session())

        assertEquals(SatochipCapabilities(supportsTaproot = true, supportsTaprootMultisig = false), repository.lastCapabilities)
    }

    @Test
    fun `existing key of another type is never replaced on init`() {
        repository.masterSigners += com.nunchuk.android.model.MasterSigner(
            id = "a1b2c3d4", name = "Hot", software = true, type = com.nunchuk.android.type.SignerType.SOFTWARE,
        )

        val match = useCase.runOnCard(data(), status(), session())

        assertNotNull(match as? SatochipLocalMatch.DifferentType)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `the seed the user backed up is checked before the key is created`() {
        val params = InitSatochipUseCase.Data(isoDep, "abcd1234", "seed words", name = "My card", expectedXfp = "A1B2C3D4")

        val match = useCase.runOnCard(params, status(setupDone = false, seeded = false), session())

        assertEquals("a1b2c3d4", (match as SatochipLocalMatch.New).masterSigner?.id)
    }

    @Test
    fun `a card already holding another seed is refused before any key is created`() {
        val params = InitSatochipUseCase.Data(isoDep, "abcd1234", "seed words", name = "My card", expectedXfp = "ffff0000")

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(params, status(setupDone = true, seeded = true), session())
        }
        assertTrue(repository.calls.isEmpty())
    }
}
