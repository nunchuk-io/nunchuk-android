package com.nunchuk.android.core.domain.satochip

import com.nunchuk.android.core.domain.satochip.SatochipTestCard.isoDep
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.session
import com.nunchuk.android.core.domain.satochip.SatochipTestCard.status
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.satochip.supportsWallet
import com.nunchuk.android.core.satochip.toTaprootNotSupportedOrNull
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.HealthStatus
import com.nunchuk.android.type.WalletType
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipKeyUseCasesTest {
    private val repository = FakeSatochipRepository(cardXfp = "a1b2c3d4")
    private val io = Dispatchers.Unconfined

    // region Taproot capability mapping

    private val taprootError = NCNativeException("-1023:This Satochip card does not support Taproot.")

    @Test
    fun `native version-not-supported maps to TaprootNotSupported by wallet type`() {
        assertEquals(false, taprootError.toTaprootNotSupportedOrNull(WalletType.SINGLE_SIG)?.multisig)
        assertEquals(true, taprootError.toTaprootNotSupportedOrNull(WalletType.MULTI_SIG)?.multisig)
        assertEquals(true, taprootError.toTaprootNotSupportedOrNull(WalletType.MINISCRIPT)?.multisig)
    }

    @Test
    fun `other errors are not Taproot errors`() {
        assertNull(NCNativeException("-1024:Invalid key derivation path.").toTaprootNotSupportedOrNull(WalletType.SINGLE_SIG))
        assertNull(IllegalStateException("-1023").toTaprootNotSupportedOrNull(WalletType.SINGLE_SIG))
    }

    @Test
    fun `capability matrix - Taproot single-sig needs supportsTaproot, multisig needs supportsTaprootMultisig`() {
        for (taproot in listOf(false, true)) for (multisig in listOf(false, true)) {
            val card = status(taproot = taproot, taprootMultisig = multisig)
            assertEquals(taproot, card.supportsWallet(WalletType.SINGLE_SIG, AddressType.TAPROOT))
            assertEquals(multisig, card.supportsWallet(WalletType.MULTI_SIG, AddressType.TAPROOT))
            assertEquals(multisig, card.supportsWallet(WalletType.MINISCRIPT, AddressType.TAPROOT))
            for (addressType in listOf(AddressType.NATIVE_SEGWIT, AddressType.NESTED_SEGWIT, AddressType.LEGACY)) {
                assertTrue(card.supportsWallet(WalletType.SINGLE_SIG, addressType))
                assertTrue(card.supportsWallet(WalletType.MULTI_SIG, addressType))
            }
        }
    }

    @Test
    fun `GetSatochipSigner checks the capability before reading the card`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        val cases = listOf(
            Triple(WalletType.SINGLE_SIG, status(taproot = false, taprootMultisig = true), false),
            Triple(WalletType.MULTI_SIG, status(taproot = true, taprootMultisig = false), true),
        )
        for ((walletType, card, multisig) in cases) {
            val error = assertThrows<SatochipException.TaprootNotSupported> {
                useCase.runOnCard(
                    GetSatochipSignerUseCase.Data(isoDep, "1234", "a1b2c3d4", walletType, AddressType.TAPROOT, 0),
                    card,
                    session(),
                )
            }
            assertEquals(multisig, error.multisig)
        }
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `GetSatochipSigner reads a supported Taproot account with progress`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        val progress = mutableListOf<Int>()
        for ((walletType, card) in listOf(
            WalletType.SINGLE_SIG to status(taproot = true),
            WalletType.MULTI_SIG to status(taprootMultisig = true),
        )) {
            val signer = useCase.runOnCard(
                GetSatochipSignerUseCase.Data(isoDep, "1234", "a1b2c3d4", walletType, AddressType.TAPROOT, 2, progress::add),
                card,
                session(),
            )
            assertEquals(2, signer.index)
        }
        assertEquals(listOf(50, 100, 50, 100), progress)
    }

    @Test
    fun `GetSatochipSigner refuses another card`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(
                GetSatochipSignerUseCase.Data(isoDep, "1234", "ffffffff", WalletType.SINGLE_SIG, AddressType.NATIVE_SEGWIT, 0),
                status(),
                session(),
            )
        }
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `GetSatochipSigner reports TaprootNotSupported for multisig`() {
        repository.signerError = taprootError
        val useCase = GetSatochipSignerUseCase(io, repository)

        val error = assertThrows<SatochipException.TaprootNotSupported> {
            useCase.runOnCard(
                GetSatochipSignerUseCase.Data(isoDep, "1234", "a1b2c3d4", WalletType.MULTI_SIG, AddressType.TAPROOT, 0),
                status(taprootMultisig = true),
                session(),
            )
        }
        assertTrue(error.multisig)
    }

    @Test
    fun `GetSatochipSigner passes other errors through and returns the signer`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        val data = GetSatochipSignerUseCase.Data(isoDep, "1234", "a1b2c3d4", WalletType.MULTI_SIG, AddressType.NATIVE_SEGWIT, 1)

        assertEquals(1, useCase.runOnCard(data, status(), session()).index)

        val other = NCNativeException("-1000:boom")
        repository.signerError = other
        assertSame(other, assertThrows<NCNativeException> { useCase.runOnCard(data, status(), session()) })
    }

    @Test
    fun `GetSatochipSigner reads a path without the account capability check`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        val progress = mutableListOf<Int>()
        val data = GetSatochipSignerUseCase.Data(
            isoDep, "1234", "a1b2c3d4", WalletType.MULTI_SIG, AddressType.TAPROOT, 0, progress::add,
            path = "m/48h/1h/3h/2h",
        )

        // A card without Taproot still derives a non-Taproot path.
        val signer = useCase.runOnCard(data, status(taproot = false, taprootMultisig = false), session())

        assertEquals("m/48h/1h/3h/2h", signer.derivationPath)
        assertEquals(listOf("getSigner(m/48h/1h/3h/2h)"), repository.calls)
        assertEquals(listOf(50, 100), progress)
    }

    @Test
    fun `GetSatochipSigner maps a path the card can't derive to TaprootNotSupported`() {
        repository.signerError = taprootError
        val useCase = GetSatochipSignerUseCase(io, repository)
        val data = GetSatochipSignerUseCase.Data(
            isoDep, "1234", "a1b2c3d4", WalletType.MULTI_SIG, AddressType.ANY, 0, path = "m/87h/1h/0h",
        )

        assertTrue(assertThrows<SatochipException.TaprootNotSupported> { useCase.runOnCard(data, status(), session()) }.multisig)
    }

    @Test
    fun `GetSatochipSigner refuses another card for a path read`() {
        val useCase = GetSatochipSignerUseCase(io, repository)
        val data = GetSatochipSignerUseCase.Data(
            isoDep, "1234", "ffffffff", WalletType.MULTI_SIG, AddressType.ANY, 0, path = "m/48h/1h/0h/2h",
        )

        assertThrows<SatochipException.WrongCard> { useCase.runOnCard(data, status(), session()) }
        assertTrue(repository.calls.isEmpty())
    }

    // endregion

    // region Card must hold the key

    @Test
    fun `top up refuses another card before caching anything`() {
        val useCase = TopUpSatochipXpubUseCase(io, repository)

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(TopUpSatochipXpubUseCase.Data(isoDep, "1234", "ffffffff"), status(), session())
        }
        assertTrue(repository.calls.isEmpty())

        useCase.runOnCard(TopUpSatochipXpubUseCase.Data(isoDep, "1234", "A1B2C3D4"), status(), session())
        assertEquals(listOf("topUp(A1B2C3D4)"), repository.calls)
    }

    @Test
    fun `sign message checks the card, signs and returns the address`() {
        val useCase = SignSatochipMessageUseCase(io, repository)

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(SignSatochipMessageUseCase.Data(isoDep, "1234", "ffffffff", "m/84h", "hi"), status(), session())
        }

        val signed = useCase.runOnCard(
            SignSatochipMessageUseCase.Data(isoDep, "1234", "a1b2c3d4", "m/84h", "hi"), status(), session(),
        )
        assertEquals("addr", signed.address)
        assertEquals("sig", signed.signature)
        assertEquals(listOf("getSigner(m/84h)", "signMessage(hi)"), repository.calls)
    }

    @Test
    fun `sign psbt refuses another card before signing when the key is known`() {
        val useCase = SignSatochipPsbtUseCase(io, repository)
        val wallet = com.nunchuk.android.model.Wallet()

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(SignSatochipPsbtUseCase.Data(isoDep, "1234", wallet, "psbt", expectedXfp = "ffffffff"), status(), session())
        }
        assertTrue(repository.calls.isEmpty())

        val signed = useCase.runOnCard(
            SignSatochipPsbtUseCase.Data(isoDep, "1234", wallet, "psbt", expectedXfp = "A1B2C3D4"), status(), session(),
        )
        assertEquals("signed-psbt", signed)
        assertEquals(listOf("signPsbt"), repository.calls)
    }

    @Test
    fun `sign psbt without an expected key signs whatever card is presented`() {
        val signed = SignSatochipPsbtUseCase(io, repository).runOnCard(
            SignSatochipPsbtUseCase.Data(isoDep, "1234", com.nunchuk.android.model.Wallet(), "psbt"), status(), session(),
        )
        assertEquals("signed-psbt", signed)
    }

    @Test
    fun `health check signs the health-check message at the health-check path`() {
        val result = SatochipHealthCheckUseCase(io, repository).runOnCard(
            SatochipHealthCheckUseCase.Data(isoDep, "1234", "a1b2c3d4"), status(), session(),
        )

        assertEquals(HealthStatus.SUCCESS, result.status)
        assertEquals("m/45h", result.signer.derivationPath)
        assertEquals(listOf("getSigner(m/45h)", "signMessage(health)", "healthCheck(health,sig)"), repository.calls)
    }

    @Test
    fun `reset seed from a key menu refuses another card`() {
        val useCase = ResetSatochipSeedUseCase(io, repository)

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(ResetSatochipSeedUseCase.Data(isoDep, "1234", expectedXfp = "ffffffff"), status(), session())
        }
        assertTrue(repository.calls.isEmpty())

        useCase.runOnCard(ResetSatochipSeedUseCase.Data(isoDep, "1234", expectedXfp = "a1b2c3d4"), status(), session())
        assertEquals(listOf("resetSeed(1234)"), repository.calls)
    }

    @Test
    fun `reset seed leaves a card without seed alone`() {
        ResetSatochipSeedUseCase(io, repository).runOnCard(
            ResetSatochipSeedUseCase.Data(isoDep, "1234"), status(seeded = false), session(),
        )

        assertTrue(repository.calls.isEmpty())
    }

    // endregion

    // region PIN and label

    @Test
    fun `change PIN sends the verified PIN and the new one`() {
        val useCase = ChangeSatochipPinUseCase(io, repository)

        useCase.runOnCard(ChangeSatochipPinUseCase.Data(isoDep, "1234", "new-pin!"), status(), session())
        assertEquals(listOf("changePin(1234,new-pin!)"), repository.calls)

        assertThrows<IllegalArgumentException> {
            useCase.runOnCard(ChangeSatochipPinUseCase.Data(isoDep, "1234", "12"), status(), session())
        }
    }

    @Test
    fun `label validation - 64 UTF-8 bytes, no sentinels`() {
        assertNull(SatochipPinValidator.validateLabel(""))
        assertNull(SatochipPinValidator.validateLabel("a".repeat(64)))
        assertNull(SatochipPinValidator.validateLabel("é".repeat(32)))
        assertEquals(SatochipPinValidator.LabelError.TOO_LONG, SatochipPinValidator.validateLabel("a".repeat(65)))
        assertEquals(SatochipPinValidator.LabelError.TOO_LONG, SatochipPinValidator.validateLabel("é".repeat(33)))
        assertEquals(SatochipPinValidator.LabelError.RESERVED, SatochipPinValidator.validateLabel("(none)"))
        assertEquals(SatochipPinValidator.LabelError.RESERVED, SatochipPinValidator.validateLabel("(unknown)"))
        assertFalse(SatochipPinValidator.isValidLabel("(none)"))
    }

    @Test
    fun `invalid label is rejected before it reaches the card`() {
        val useCase = SetSatochipLabelUseCase(io, repository)

        val error = assertThrows<SatochipException.InvalidLabel> {
            useCase.runOnCard(SetSatochipLabelUseCase.Data(isoDep, "1234", "x".repeat(65)), status(), session())
        }
        assertEquals(SatochipPinValidator.LabelError.TOO_LONG, error.error)
        assertTrue(repository.calls.isEmpty())

        useCase.runOnCard(SetSatochipLabelUseCase.Data(isoDep, "1234", "Card A"), status(), session())
        assertEquals("Card A", GetSatochipLabelUseCase(io, repository).runOnCard(
            GetSatochipLabelUseCase.Data(isoDep, "1234"), status(), session(),
        ))
    }

    @Test
    fun `change PIN and label refuse another card when the key is given`() {
        assertThrows<SatochipException.WrongCard> {
            ChangeSatochipPinUseCase(io, repository).runOnCard(
                ChangeSatochipPinUseCase.Data(isoDep, "1234", "new-pin!", expectedXfp = "ffffffff"), status(), session(),
            )
        }
        assertThrows<SatochipException.WrongCard> {
            GetSatochipLabelUseCase(io, repository).runOnCard(
                GetSatochipLabelUseCase.Data(isoDep, "1234", expectedXfp = "ffffffff"), status(), session(),
            )
        }
        assertThrows<SatochipException.WrongCard> {
            SetSatochipLabelUseCase(io, repository).runOnCard(
                SetSatochipLabelUseCase.Data(isoDep, "1234", "Card A", expectedXfp = "ffffffff"), status(), session(),
            )
        }
        assertTrue(repository.calls.none { it.startsWith("changePin") || it.startsWith("setLabel") })

        ChangeSatochipPinUseCase(io, repository).runOnCard(
            ChangeSatochipPinUseCase.Data(isoDep, "1234", "new-pin!", expectedXfp = "A1B2C3D4"), status(), session(),
        )
        assertEquals("changePin(1234,new-pin!)", repository.calls.last())
    }

    // endregion

    @Test
    fun `signing goes to the repository with the wallet and transaction`() {
        SignSatochipTransactionUseCase(io, repository).runOnCard(
            SignSatochipTransactionUseCase.Data(isoDep, "1234", "w1", "t1"), status(), session(),
        )

        assertEquals(listOf("signTx(w1,t1)"), repository.calls)
    }

    @Test
    fun `signing refuses a card that does not hold the tapped key before signing`() {
        val useCase = SignSatochipTransactionUseCase(io, repository)

        assertThrows<SatochipException.WrongCard> {
            useCase.runOnCard(
                SignSatochipTransactionUseCase.Data(isoDep, "1234", "w1", "t1", expectedXfp = "ffffffff"), status(), session(),
            )
        }
        assertTrue(repository.calls.isEmpty())

        useCase.runOnCard(
            SignSatochipTransactionUseCase.Data(isoDep, "1234", "w1", "t1", expectedXfp = "a1b2c3d4"), status(), session(),
        )
        assertEquals(listOf("signTx(w1,t1)"), repository.calls)
    }
}
