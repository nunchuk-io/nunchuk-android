package com.nunchuk.android.wallet.personal.components

import android.net.Uri
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.core.util.getFileFromUri
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.DeleteWalletUseCase
import com.nunchuk.android.usecase.GetCompoundSignersUseCase
import com.nunchuk.android.usecase.RecoverBip138WalletUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetPendingGroupsSandboxUseCase
import com.nunchuk.android.wallet.personal.R
import com.nunchuk.android.wallet.personal.components.recover.Bip138RecoveryState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class WalletIntermediaryViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()
    private val sdk = mockk<NunchukNativeSdk>()
    private val deleteWallet = mockk<DeleteWalletUseCase>()
    private var masters = listOf(MasterSigner(id = KEY_A))
    private var keysGate: CompletableDeferred<Unit>? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkStatic("com.nunchuk.android.core.util.ActivityExtKt")
        every { sdk.getMasterSigners() } answers { masters }
        every { sdk.getRemoteSigners() } returns emptyList()
        coEvery { deleteWallet(any()) } returns Result.success(true)
        every { sdk.importBip138Wallet(any(), KEY_A, any(), any()) } throws
                NCNativeException("-1025:BIP138 decryption failed")
        every { sdk.importBip138Wallet(any(), KEY_B, any(), any()) } returns Wallet(id = "w1")
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun `a key added later opens the same backup without picking the file again`() = runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(BACKUP)
        assertEquals(Bip138RecoveryState.NoMatchingKey, viewModel.recovery)
        assertTrue(viewModel.isAwaitingKeyForBip138Recovery)

        viewModel.onAddKeyForBip138Recovery()
        masters = masters + MasterSigner(id = KEY_B)
        viewModel.retryBip138Recovery()

        assertEquals(Bip138RecoveryState.Recovered("w1"), viewModel.recovery)
        assertFalse(viewModel.isAwaitingKeyForBip138Recovery)
    }

    @Test
    fun `two quick resumes retry only once`() = runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(BACKUP)
        viewModel.onAddKeyForBip138Recovery()
        masters = masters + MasterSigner(id = KEY_B)

        val gate = CompletableDeferred<Unit>().also { keysGate = it }
        viewModel.retryBip138Recovery()
        viewModel.retryBip138Recovery()
        gate.complete(Unit)

        assertEquals(Bip138RecoveryState.Recovered("w1"), viewModel.recovery)
        verify(exactly = 1) { sdk.importBip138Wallet(any(), KEY_B, any(), any()) }
    }

    @Test
    fun `coming back without a new key asks again and does not retry`() = runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(BACKUP)
        viewModel.onAddKeyForBip138Recovery()

        viewModel.retryBip138Recovery()

        assertEquals(Bip138RecoveryState.NoMatchingKey, viewModel.recovery)
        verify(exactly = 1) { sdk.importBip138Wallet(any(), any(), any(), any()) }
    }

    @Test
    fun `cancel drops the backup so a later key does not open it`() = runTest(dispatcher) {
        val viewModel = viewModel()
        viewModel.open(BACKUP)

        viewModel.cancelBip138Recovery()
        masters = masters + MasterSigner(id = KEY_B)
        viewModel.retryBip138Recovery()

        assertNull(viewModel.recovery)
        assertFalse(viewModel.isAwaitingKeyForBip138Recovery)
        verify(exactly = 0) { sdk.importBip138Wallet(any(), KEY_B, any(), any()) }
    }

    @Test
    fun `cancel while the wallet is being saved leaves no wallet`() = runTest(dispatcher) {
        val viewModel = viewModel()
        every { sdk.importBip138Wallet(any(), KEY_A, any(), any()) } answers {
            viewModel.cancelBip138Recovery()
            Wallet(id = "w1")
        }

        viewModel.open(BACKUP)

        assertNull(viewModel.recovery)
        coVerify(exactly = 1) { deleteWallet(DeleteWalletUseCase.Params("w1")) }
    }

    @Test
    fun `a damaged backup shows an error`() =
        assertErrorShown("-1020:invalid backup", R.string.nc_encrypted_descriptor_invalid)

    @Test
    fun `a wallet that is still in the app shows an error`() =
        assertErrorShown("-2008:Wallet existed", R.string.nc_wallet_already_exists)

    private fun assertErrorShown(error: String, message: Int) = runTest(dispatcher) {
        every { sdk.importBip138Wallet(any(), any(), any(), any()) } throws NCNativeException(error)
        val viewModel = viewModel()
        val events = collectEvents(viewModel)

        viewModel.open(BACKUP)

        assertEquals(
            listOf(UiText.resource(message)),
            events.filterIsInstance<WalletIntermediaryEvent.ShowError>().map { it.msg },
        )
        assertNull(viewModel.recovery)
        assertFalse(viewModel.isAwaitingKeyForBip138Recovery)
    }

    @Test
    fun `a file that is not a backup is refused only by the encrypted option`() = runTest(dispatcher) {
        val viewModel = viewModel()
        val events = collectEvents(viewModel)

        viewModel.open("wsh(sortedmulti(2,A,B))", requireEncrypted = true)
        assertTrue(events.last() is WalletIntermediaryEvent.ShowError)

        viewModel.open("wsh(sortedmulti(2,A,B))", requireEncrypted = false)
        assertTrue(events.last() is WalletIntermediaryEvent.OnLoadFileSuccess)
        assertNull(viewModel.recovery)
    }

    private val WalletIntermediaryViewModel.recovery get() = state.value.bip138Recovery

    private fun WalletIntermediaryViewModel.open(content: String, requireEncrypted: Boolean = true) {
        val file = folder.newFile().apply { writeText(content) }
        every { getFileFromUri(any(), any(), any()) } returns file
        openRecoverFile(mockk<Uri>(), requireEncrypted)
    }

    private fun TestScope.collectEvents(viewModel: WalletIntermediaryViewModel) =
        mutableListOf<WalletIntermediaryEvent>().also { events ->
            backgroundScope.launch(dispatcher) { viewModel.event.collect(events::add) }
        }

    private fun viewModel(): WalletIntermediaryViewModel {
        val signers = mockk<GetCompoundSignersUseCase>()
        every { signers.execute() } answers { flow {
            keysGate?.await()
            emit(masters to emptyList<SingleSigner>())
        } }
        val pendingGroups = mockk<GetPendingGroupsSandboxUseCase>()
        coEvery { pendingGroups(Unit) } returns Result.success(emptyList())
        return WalletIntermediaryViewModel(
            isQuickWallet = false,
            getCompoundSignersUseCase = signers,
            ioDispatcher = dispatcher,
            getLocalMembershipPlansFlowUseCase = mockk(relaxed = true),
            application = mockk(relaxed = true),
            getGroupAssistedWalletConfigUseCase = mockk(relaxed = true),
            getPersonalMembershipStepUseCase = mockk(relaxed = true),
            setLocalMembershipPlanFlowUseCase = mockk(relaxed = true),
            joinFreeGroupWalletUseCase = mockk(relaxed = true),
            getPendingGroupsSandboxUseCase = pendingGroups,
            importWalletUseCase = mockk(relaxed = true),
            getGlobalGroupWalletConfigUseCase = mockk(relaxed = true),
            deleteWalletUseCase = deleteWallet,
            checkGroupWalletExistUseCase = mockk(relaxed = true),
            parseWalletDescriptorUseCase = mockk(relaxed = true),
            recoverBip138WalletUseCase = RecoverBip138WalletUseCase(sdk, dispatcher),
        )
    }

    private companion object {
        const val KEY_A = "aaaaaaaa"
        const val KEY_B = "bbbbbbbb"
        const val BACKUP = "BIP138 encrypted bytes"
    }
}
