package com.nunchuk.android.signer.satochip.setup

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipPinValidator.PinError
import com.nunchuk.android.signer.satochip.setup.SatochipSetupViewModel.PassphraseError
import com.nunchuk.android.usecase.CheckMnemonicUseCase
import com.nunchuk.android.usecase.GenerateMnemonicUseCase
import com.nunchuk.android.usecase.GetMasterFingerprintUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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
import org.junit.Test
import com.nunchuk.android.core.R as CoreR

@OptIn(ExperimentalCoroutinesApi::class)
class SatochipSetupViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val generateMnemonic = mockk<GenerateMnemonicUseCase>()
    private val checkMnemonic = mockk<CheckMnemonicUseCase>()
    private val getMasterFingerprint = mockk<GetMasterFingerprintUseCase>()

    private val seed12 = (1..12).joinToString(" ") { "w$it" }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { generateMnemonic.invoke(12) } returns Result.success(seed12)
        coEvery { generateMnemonic.invoke(24) } returns Result.success((1..24).joinToString(" ") { "x$it" })
        every { checkMnemonic.execute(any()) } returns flowOf(false)
        coEvery { getMasterFingerprint.invoke(any()) } returns Result.success("abcd1234")
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(args: SatochipArgs = SatochipArgs()) = SatochipSetupViewModel(
        savedStateHandle = SavedStateHandle(mapOf(SatochipArgs.EXTRA_ARGS to args)),
        generateMnemonicUseCase = generateMnemonic,
        checkMnemonicUseCase = checkMnemonic,
        getMasterFingerprintUseCase = getMasterFingerprint,
    )

    private fun TestScope.events(vm: SatochipSetupViewModel): List<SatochipSetupEvent> {
        val events = mutableListOf<SatochipSetupEvent>()
        backgroundScope.launch(dispatcher) { vm.event.collect { events += it } }
        return events
    }

    /** Create path up to a verified 12-word seed. */
    private fun SatochipSetupViewModel.createAndVerify() {
        createSeed(12)
        onBackedUp()
        state.value.questions.forEach { selectWord(it.position, it.answer) }
        verifyWords()
    }

    // PIN form

    @Test
    fun `PIN form rejects short, long, non-ASCII and mismatched PINs`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)

        assertEquals(PinError.TOO_SHORT, vm.submitPin("abc", "abc"))
        assertEquals(PinError.TOO_LONG, vm.submitPin("a".repeat(17), "a".repeat(17)))
        assertEquals(PinError.INVALID_CHARACTERS, vm.submitPin("pïn1", "pïn1"))
        assertEquals(PinError.MISMATCH, vm.submitPin("abcd1234", "abcd1235"))
        assertTrue(events.isEmpty())
        assertFalse(vm.hasSecrets)
    }

    @Test
    fun `a valid PIN goes on to the seed source and is used for the init scan`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)

        assertNull(vm.submitPin("Pin 1234", "Pin 1234"))
        assertEquals(SatochipSetupEvent.OpenSeedSource, events.single())

        vm.createAndVerify()
        vm.skipPassphrase()

        assertEquals(SatochipSetupEvent.RequestInitScan(requirePin = false), events.last())
        // Blank card: no Enter-PIN dialog, so no card PIN.
        val request = vm.initRequest(cardPin = null)!!
        assertEquals("Pin 1234", request.pin)
        assertEquals(seed12, request.mnemonic)
        assertEquals("", request.passphrase)
        assertEquals("abcd1234", request.expectedXfp)
    }

    @Test
    fun `attempt limit is 5 by default and takes only 3, 5 or 10`() {
        val vm = viewModel()
        assertEquals(5, vm.state.value.retries)
        vm.selectRetries(3)
        assertEquals(3, vm.state.value.retries)
        vm.selectRetries(10)
        assertEquals(10, vm.state.value.retries)
        vm.selectRetries(7)
        vm.selectRetries(0)
        assertEquals(10, vm.state.value.retries)
    }

    @Test
    fun `the chosen attempt limit reaches the init request`() {
        val vm = viewModel()
        vm.selectRetries(3)
        vm.submitPin("abcd", "abcd")
        vm.createAndVerify()
        vm.skipPassphrase()
        assertEquals(3, vm.initRequest(cardPin = null)!!.retries)
    }

    // Create path

    @Test
    fun `the seed is generated with the chosen length and kept when the same length is picked again`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)

        vm.createSeed(12)
        assertEquals(seed12.split(" "), vm.state.value.words)
        assertEquals(SatochipSetupEvent.OpenBackup, events.last())

        vm.createSeed(12)
        coVerify(exactly = 1) { generateMnemonic.invoke(12) }
        assertEquals(seed12.split(" "), vm.state.value.words)

        vm.createSeed(24)
        assertEquals(24, vm.state.value.words.size)
        vm.createSeed(18)
        assertEquals(24, vm.state.value.words.size)
    }

    @Test
    fun `right words go on to the passphrase`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)

        vm.createAndVerify()

        assertEquals(SatochipSetupEvent.OpenPassphrase, events.last())
    }

    @Test
    fun `a wrong word shows the toast, clears the choices and keeps the seed unconfirmed`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        vm.createSeed(12)
        vm.onBackedUp()
        val questions = vm.state.value.questions
        assertEquals(3, questions.size)
        questions.forEach { vm.selectWord(it.position, it.answer) }
        val wrong = questions.last().options.first { it != questions.last().answer }
        vm.selectWord(questions.last().position, wrong)

        vm.verifyWords()

        assertEquals(SatochipSetupEvent.ErrorRes(CoreR.string.nc_satochip_incorrect_words), events.last())
        assertTrue(vm.state.value.selections.isEmpty())
        // The seed is not taken: the passphrase step has nothing to initialize with.
        vm.skipPassphrase()
        assertEquals(SatochipSetupEvent.Restart, events.last())
    }

    @Test
    fun `missing answers never pass`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        vm.createSeed(12)
        vm.onBackedUp()
        val first = vm.state.value.questions.first()
        vm.selectWord(first.position, first.answer)

        vm.verifyWords()

        assertEquals(SatochipSetupEvent.ErrorRes(CoreR.string.nc_satochip_incorrect_words), events.last())
    }

    // Import path

    @Test
    fun `an invalid seed phrase is refused`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)

        vm.importSeed("not a seed")
        assertTrue(vm.state.value.isImportInvalid)
        vm.updateImportText("")
        assertFalse(vm.state.value.isImportInvalid)
        vm.importSeed("   ")

        assertTrue(vm.state.value.isImportInvalid)
        assertTrue(events.isEmpty())
        assertFalse(vm.hasSecrets)
    }

    @Test
    fun `a seed check that fails counts as invalid`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        every { checkMnemonic.execute(any()) } returns kotlinx.coroutines.flow.flow { error("native") }

        vm.importSeed(seed12)

        assertTrue(vm.state.value.isImportInvalid)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a valid seed is normalized and imported with the passphrase`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        every { checkMnemonic.execute(seed12) } returns flowOf(true)
        val typed = "  " + seed12.uppercase().replace(" ", " \n  ") + " "

        vm.importSeed(typed)
        assertEquals(SatochipSetupEvent.OpenPassphrase, events.last())

        assertNull(vm.submitPassphrase("my pass", "my pass"))
        coVerify { getMasterFingerprint.invoke(GetMasterFingerprintUseCase.Param(seed12, "my pass")) }
        // No new PIN: the card has one, asked in the Enter-PIN dialog of the init scan.
        assertEquals(SatochipSetupEvent.RequestInitScan(requirePin = true), events.last())
        assertNull(vm.initRequest(cardPin = null))
        val request = vm.initRequest(cardPin = "card-pin")!!
        assertEquals("card-pin", request.pin)
        assertEquals(seed12, request.mnemonic)
        assertEquals("my pass", request.passphrase)
    }

    // Passphrase

    @Test
    fun `passphrase must match and stay in the Basic Multilingual Plane`() = runTest(dispatcher) {
        val vm = viewModel()
        val events = events(vm)
        vm.createAndVerify()
        val before = events.size

        assertEquals(PassphraseError.MISMATCH, vm.submitPassphrase("abc", "abd"))
        assertEquals(PassphraseError.UNSUPPORTED_CHARACTERS, vm.submitPassphrase("pass😀", "pass😀"))
        assertEquals(PassphraseError.UNSUPPORTED_CHARACTERS, vm.submitPassphrase("a\u0000b", "a\u0000b"))
        assertEquals(before, events.size)

        // Accents and other BMP scripts are fine.
        assertNull(vm.submitPassphrase("ñandú 日本", "ñandú 日本"))
        assertEquals(SatochipSetupEvent.RequestInitScan(requirePin = true), events.last())
    }

    @Test
    fun `assisted keys get the assisted passphrase copy`() {
        assertTrue(viewModel(SatochipArgs(isAssisted = true)).state.value.isAssisted)
        assertFalse(viewModel().state.value.isAssisted)
    }

    // Sensitive data

    @Test
    fun `clear wipes the PIN, the seed and the passphrase`() {
        val vm = viewModel()
        vm.selectRetries(10)
        vm.submitPin("abcd", "abcd")
        vm.createAndVerify()
        vm.submitPassphrase("pp", "pp")
        assertTrue(vm.hasSecrets)

        vm.clear()

        assertFalse(vm.hasSecrets)
        assertNull(vm.initRequest(cardPin = "1234"))
        with(vm.state.value) {
            assertTrue(words.isEmpty())
            assertTrue(questions.isEmpty())
            assertTrue(selections.isEmpty())
            assertEquals(5, retries)
        }
    }

    @Test
    fun `secrets never show up in the state's text form`() {
        val vm = viewModel()
        vm.submitPin("abcd", "abcd")
        vm.createAndVerify()
        vm.submitPassphrase("secret-pp", "secret-pp")

        val text = vm.state.value.toString() + vm.initRequest(null).toString()
        assertFalse(text.contains("w1"))
        assertFalse(text.contains("abcd"))
        assertFalse(text.contains("secret-pp"))
    }

    @Test
    fun `switching to import drops a generated seed`() {
        val vm = viewModel()
        vm.createAndVerify()
        vm.selectImport()
        assertTrue(vm.state.value.words.isEmpty())
        vm.skipPassphrase()
        assertNull(vm.initRequest(cardPin = "1234"))
    }

    @Test
    fun `a PIN typed in the retry dialog wins over the setup PIN`() {
        // A card set up with another PIN in an earlier, interrupted scan refuses the setup PIN; the
        // PIN then typed in the Enter-PIN dialog must be the one sent on the rescan.
        val vm = viewModel()
        vm.submitPin("new-pin", "new-pin")
        vm.createAndVerify()
        vm.skipPassphrase()

        assertEquals("new-pin", vm.initRequest(cardPin = null)!!.pin)
        assertEquals("card-pin", vm.initRequest(cardPin = "card-pin")!!.pin)
    }

    @Test
    fun `the imported phrase stays in the form after going on, and clear wipes it`() {
        val vm = viewModel()
        every { checkMnemonic.execute(seed12) } returns flowOf(true)
        vm.selectImport()
        vm.updateImportText(seed12)
        vm.importSeed(seed12)

        assertEquals(seed12, vm.state.value.importText)

        vm.selectImport()
        assertEquals("", vm.state.value.importText)
        vm.updateImportText(seed12)
        vm.clear()
        assertEquals("", vm.state.value.importText)
        assertFalse(vm.state.value.toString().contains("w1"))
    }

    @Test
    fun `attach tells a new ViewModel from one kept across a configuration change`() {
        val vm = viewModel()
        assertTrue(vm.attach())
        vm.updateImportText("typed words")
        // Recreated activity, same ViewModel: the data is still there and must not be reset.
        assertFalse(vm.attach())
        assertTrue(vm.hasSecrets)
        // Process death: a new ViewModel.
        assertTrue(viewModel().attach())
    }
}
