package com.nunchuk.android.core.domain.membership

import com.nunchuk.android.core.gateway.SignerGateway
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.WalletServer
import com.nunchuk.android.model.signer.SignerServer
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.repository.PremiumWalletRepository
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class SatochipExistingKeyUseCasesTest {
    private val sdk = mockk<NunchukNativeSdk>(relaxed = true)
    private val repository = mockk<PremiumWalletRepository>(relaxed = true)
    private val gateway = SignerGateway(sdk)
    private val dispatcher = UnconfinedTestDispatcher()

    private val satochipServer = SignerServer(
        name = "Card",
        xfp = "a1b2c3d4",
        type = SignerType.SATOCHIP_NFC,
        tags = listOf(SignerTag.INHERITANCE.name),
        isVisible = true,
    )

    private fun localSigner(type: SignerType) = SingleSigner(
        name = "Local",
        masterFingerprint = "a1b2c3d4",
        masterSignerId = "a1b2c3d4",
        type = type,
        isVisible = true,
    )

    private fun givenLocalMaster(type: SignerType) {
        every { sdk.getMasterSigners() } returns listOf(MasterSigner(id = "a1b2c3d4", name = "Local", type = type))
        every { sdk.getMasterSigner("a1b2c3d4") } returns
            MasterSigner(id = "a1b2c3d4", name = "a1b2c3d4", type = SignerType.SATOCHIP_NFC)
    }

    @Test
    fun `existing key of another type is replaced by a Satochip master signer`() = runTest(dispatcher) {
        givenLocalMaster(SignerType.NFC)
        coEvery { repository.getUserWalletsServer() } returns listOf(walletServer())
        every { sdk.getWallet("local") } returns Wallet(id = "local", signers = listOf(localSigner(SignerType.NFC)))

        val result = CheckWalletsExistingKeyUseCase(dispatcher, repository, sdk, gateway)(true)

        assertTrue(result.getOrThrow().isEmpty())
        verify(exactly = 1) { sdk.deleteMasterSigner("a1b2c3d4") }
        verify(exactly = 1) { sdk.addSatochip("a1b2c3d4", "Card") }
        verify(exactly = 0) { sdk.addTapSigner(any(), any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { sdk.createSigner(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `software key with a Satochip on the server goes to the existing-key prompt`() = runTest(dispatcher) {
        givenLocalMaster(SignerType.SOFTWARE)
        coEvery { repository.getUserWalletsServer() } returns listOf(walletServer())
        every { sdk.getWallet("local") } returns Wallet(id = "local", signers = listOf(localSigner(SignerType.SOFTWARE)))

        val result = CheckWalletsExistingKeyUseCase(dispatcher, repository, sdk, gateway)(true).getOrThrow()

        assertTrue(result.single().signerServer == satochipServer)
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
        verify(exactly = 0) { sdk.deleteMasterSigner(any()) }
    }

    @Test
    fun `confirmed replace adds the Satochip master signer`() = runTest(dispatcher) {
        givenLocalMaster(SignerType.SOFTWARE)

        UpdateExistingKeyUseCase(dispatcher, repository, sdk, gateway)(
            UpdateExistingKeyUseCase.Params(satochipServer, localSigner(SignerType.SOFTWARE), replace = true)
        ).getOrThrow()

        verify(exactly = 1) { sdk.deleteMasterSigner("a1b2c3d4") }
        verify(exactly = 1) { sdk.addSatochip("a1b2c3d4", "Card") }
        verify(exactly = 0) { sdk.createSigner(any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { repository.updateKeyType(any(), any()) }
    }

    @Test
    fun `keeping the local key updates the server key type`() = runTest(dispatcher) {
        val local = localSigner(SignerType.SOFTWARE)

        UpdateExistingKeyUseCase(dispatcher, repository, sdk, gateway)(
            UpdateExistingKeyUseCase.Params(satochipServer, local, replace = false)
        ).getOrThrow()

        coVerify(exactly = 1) { repository.updateKeyType(local, satochipServer) }
        verify(exactly = 0) { sdk.addSatochip(any(), any()) }
    }

    private fun walletServer() = WalletServer(
        id = "id",
        localId = "local",
        name = "Wallet",
        description = "",
        bsms = "",
        slug = "",
        serverKey = null,
        signers = listOf(satochipServer),
        status = "ACTIVE",
        primaryMembershipId = "",
        alias = "",
    )
}
