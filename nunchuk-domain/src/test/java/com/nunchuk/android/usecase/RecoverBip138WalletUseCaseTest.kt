package com.nunchuk.android.usecase

import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.exception.StorageException
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecoverBip138WalletUseCaseTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val sdk = mockk<NunchukNativeSdk>()
    private val useCase = RecoverBip138WalletUseCase(sdk, dispatcher)
    private val progress = mutableListOf<Pair<Int, Int>>()
    private val param = RecoverBip138WalletUseCase.Param("backup", "Savings") { checked, total ->
        progress += checked to total
    }

    init {
        every { sdk.getMasterSigners() } returns listOf(MasterSigner(id = "aaaaaaaa"))
        every { sdk.getRemoteSigners() } returns listOf(
            SingleSigner(masterFingerprint = "bbbbbbbb", derivationPath = "m/48h/0h/0h/2h"),
            SingleSigner(masterFingerprint = "bbbbbbbb", derivationPath = "m/84h/0h/0h"),
        )
    }

    private fun import(keyId: String) = sdk.importBip138Wallet("backup", keyId, "Savings", "")

    @Test
    fun `a remote key opens the backup after a wrong key`() = runTest(dispatcher) {
        every { import("aaaaaaaa") } throws NCNativeException("-1025:BIP138 decryption failed")
        every { import("bbbbbbbb") } returns Wallet(id = "w1")

        assertEquals("w1", useCase(param).getOrThrow().id)
        assertEquals(listOf(0 to 2, 1 to 2), progress)
    }

    @Test
    fun `no matching key fails with the decrypt error`() = runTest(dispatcher) {
        every { sdk.importBip138Wallet(any(), any(), any(), any()) } throws
                NCNativeException("-1025:BIP138 decryption failed")

        assertTrue(useCase(param).exceptionOrNull()?.message.orEmpty().startsWith("-1025:"))
    }

    @Test
    fun `no key at all fails with the decrypt error`() = runTest(dispatcher) {
        givenNoKeys()
        every { sdk.importBip138Wallet(any(), any(), any(), any()) } throws KEY_NOT_FOUND

        assertTrue(useCase(param).exceptionOrNull()?.message.orEmpty().startsWith("-1025:"))
        assertTrue(progress.isEmpty())
    }

    @Test
    fun `a damaged backup is reported even without a key`() = runTest(dispatcher) {
        givenNoKeys()
        every { sdk.importBip138Wallet(any(), any(), any(), any()) } throws
                NCNativeException("-1020:truncated BIP138 field")

        assertTrue(useCase(param).exceptionOrNull()?.message.orEmpty().startsWith("-1020:"))
    }

    @Test
    fun `a key that is gone counts as a wrong key`() = runTest(dispatcher) {
        every { import("aaaaaaaa") } throws NCNativeException("-1025:BIP138 decryption failed")
        every { import("bbbbbbbb") } throws KEY_NOT_FOUND

        assertTrue(useCase(param).exceptionOrNull()?.message.orEmpty().startsWith("-1025:"))
    }

    private fun givenNoKeys() {
        every { sdk.getMasterSigners() } returns emptyList()
        every { sdk.getRemoteSigners() } returns emptyList()
    }

    @Test
    fun `another error stops at once`() = runTest(dispatcher) {
        every { import("aaaaaaaa") } throws NCNativeException("-2008:Wallet existed")

        assertTrue(useCase(param).exceptionOrNull()?.message.orEmpty().startsWith("-2008:"))
        verify(exactly = 0) { import("bbbbbbbb") }
    }

    @Test
    fun `cancelling between keys stops before the next one`() = runTest(dispatcher) {
        var isCancelled = false
        every { import("aaaaaaaa") } answers {
            isCancelled = true
            throw NCNativeException("-1025:BIP138 decryption failed")
        }

        val result = useCase(RecoverBip138WalletUseCase.Param("backup", "Savings", { isCancelled }) { _, _ -> })

        assertTrue(result.isFailure)
        verify(exactly = 0) { import("bbbbbbbb") }
    }

    @Test
    fun `a wallet saved while cancelling is still returned`() = runTest(dispatcher) {
        var isCancelled = false
        every { import("aaaaaaaa") } answers {
            isCancelled = true
            Wallet(id = "w1")
        }

        val result = useCase(RecoverBip138WalletUseCase.Param("backup", "Savings", { isCancelled }) { _, _ -> })

        assertEquals("w1", result.getOrThrow().id)
    }

    private companion object {
        val KEY_NOT_FOUND =
            NCNativeException("${StorageException.MASTERSIGNER_NOT_FOUND}:Key doesn't exist!")
    }
}
