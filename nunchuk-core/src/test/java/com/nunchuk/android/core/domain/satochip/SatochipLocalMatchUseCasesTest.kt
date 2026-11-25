package com.nunchuk.android.core.domain.satochip

import com.nunchuk.android.core.domain.satochip.SatochipTestCard.isoDep
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.session
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.status
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipLocalMatch
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerType
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every [SatochipLocalMatch] branch through Read (no create) and Create (with / without replace). */
class SatochipLocalMatchUseCasesTest {
    private val repository = FakeSatochipRepository(cardXfp = "a1b2c3d4")
    private val read = ReadSatochipKeyUseCase(Dispatchers.Unconfined, repository)
    private val create = CreateSatochipMasterSignerUseCase(Dispatchers.Unconfined, repository)

    private fun create(replace: Boolean = false) = create.runOnCard(
        CreateSatochipMasterSignerUseCase.Data(isoDep, "1234", name = "Satochip", replaceExisting = replace),
        status(),
        session(),
    )

    private fun read() = read.runOnCard(ReadSatochipKeyUseCase.Data(isoDep, "1234"), status(), session())

    @Test
    fun `new card - read reports it, create adds it`() {
        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), read())
        assertTrue(repository.calls.isEmpty())

        val created = create() as SatochipLocalMatch.New

        assertEquals(listOf("create(Satochip)"), repository.calls)
        assertEquals(SignerType.SATOCHIP_NFC, created.masterSigner?.type)
    }

    @Test
    fun `card already added as Satochip is returned, not created again`() {
        val existing = MasterSigner(id = "a1b2c3d4", name = "Card", type = SignerType.SATOCHIP_NFC)
        repository.masterSigners += existing

        assertSame(existing, (read() as SatochipLocalMatch.AlreadySatochip).masterSigner)
        assertSame(existing, (create(replace = true) as SatochipLocalMatch.AlreadySatochip).masterSigner)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `software key with the same seed - nothing changes until the user confirms`() {
        repository.masterSigners += MasterSigner(id = "a1b2c3d4", name = "Hot", software = true, type = SignerType.SOFTWARE)

        val match = create() as SatochipLocalMatch.DifferentType

        assertTrue(match.isSoftware)
        assertTrue(match.isMasterSigner)
        assertEquals("Hot", match.existingName)
        assertEquals(match, read())
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `confirmed type change deletes the existing master signer then creates`() {
        repository.masterSigners += MasterSigner(id = "a1b2c3d4", name = "Tap", type = SignerType.NFC)

        val match = create(replace = true)

        assertEquals(listOf("delete(a1b2c3d4)", "create(Satochip)"), repository.calls)
        assertEquals(SignerType.SATOCHIP_NFC, (match as SatochipLocalMatch.New).masterSigner?.type)
    }

    @Test
    fun `confirmed type change over a remote key keeps it for conversion`() {
        repository.remoteSigners += SingleSigner(name = "Air", masterFingerprint = "A1B2C3D4", type = SignerType.AIRGAP)

        val pending = create() as SatochipLocalMatch.DifferentType
        assertEquals(SignerType.AIRGAP, pending.existingType)
        assertEquals(false, pending.isMasterSigner)

        create(replace = true)

        assertEquals(listOf("create(Satochip)"), repository.calls)
    }

    @Test
    fun `a type change that fails after the delete is finished by scanning again`() {
        repository.masterSigners += MasterSigner(id = "a1b2c3d4", name = "Hot", software = true, type = SignerType.SOFTWARE)
        repository.createError = SatochipException.CardLost()

        assertThrows<SatochipException.CardLost> { create(replace = true) }
        repository.createError = null

        // The old key is gone, so the card is now simply new; the seed was on the card all along.
        assertEquals(SatochipLocalMatch.New("a1b2c3d4"), read())
        assertEquals(SignerType.SATOCHIP_NFC, (create() as SatochipLocalMatch.New).masterSigner?.type)
    }

    @Test
    fun `a type change confirmed for one card never replaces the key of another card`() {
        repository.masterSigners += MasterSigner(id = "a1b2c3d4", name = "Hot", software = true, type = SignerType.SOFTWARE)

        assertThrows<SatochipException.WrongCard> {
            create.runOnCard(
                CreateSatochipMasterSignerUseCase.Data(
                    isoDep, "1234", name = "Hot", replaceExisting = true, expectedXfp = "ffffffff",
                ),
                status(),
                session(),
            )
        }
        assertTrue(repository.calls.isEmpty())

        val match = create.runOnCard(
            CreateSatochipMasterSignerUseCase.Data(
                isoDep, "1234", name = "Hot", replaceExisting = true, expectedXfp = "A1B2C3D4",
            ),
            status(),
            session(),
        )
        assertEquals(listOf("delete(a1b2c3d4)", "create(Hot)"), repository.calls)
        assertEquals(SignerType.SATOCHIP_NFC, (match as SatochipLocalMatch.New).masterSigner?.type)
    }

    @Test
    fun `blank card has no key to read`() {
        assertThrows<SatochipException.NotSeeded> {
            read.runOnCard(ReadSatochipKeyUseCase.Data(isoDep, "1234"), status(seeded = false), session())
        }
        assertThrows<SatochipException.NotSeeded> {
            create.runOnCard(
                CreateSatochipMasterSignerUseCase.Data(isoDep, "1234", name = "x"), status(seeded = false), session(),
            )
        }
    }
}
