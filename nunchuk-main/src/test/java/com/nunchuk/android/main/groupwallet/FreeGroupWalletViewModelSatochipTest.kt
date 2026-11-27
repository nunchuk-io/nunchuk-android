package com.nunchuk.android.main.groupwallet

import android.app.Application
import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.R as CoreR
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.GroupSandbox
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import com.nunchuk.android.usecase.free.groupwallet.AddSignerToGroupUseCase
import com.nunchuk.android.usecase.free.groupwallet.GetGroupSandboxUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The free group wallet asks for the Satochip "New XPUB needed" scan (not the TAPSIGNER CVC flow)
 * when a Satochip key has no cached xpub for the account or path a slot needs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FreeGroupWalletViewModelSatochipTest {
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val getGroupSandbox = mockk<GetGroupSandboxUseCase>(relaxed = true)
    private val getSignerFromMasterSigner = mockk<GetSignerFromMasterSignerUseCase>()
    private val getUnusedSigner = mockk<GetUnusedSignerFromMasterSignerV2UseCase>()
    private val getCurrentSignerIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val addSignerToGroup = mockk<AddSignerToGroupUseCase>()
    private val masterSignerMapper = mockk<MasterSignerMapper>(relaxed = true)
    private val chainSetting = mockk<GetChainSettingFlowUseCase>()
    private val pushEventManager = mockk<PushEventManager>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val satochip = MasterSigner(id = SATOCHIP_XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val tapsigner = MasterSigner(id = TAPSIGNER_XFP, name = "TAPSIGNER", type = SignerType.NFC)
    private val notCached = NCNativeException("-1009:has run out of XPUBs. Please top up.")
    private val readSigner = SingleSigner(
        name = "Satochip",
        masterFingerprint = SATOCHIP_XFP,
        masterSignerId = SATOCHIP_XFP,
        derivationPath = NEW_PATH,
        type = SignerType.SATOCHIP_NFC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { getAllSigners(any()) } returns Result.success(listOf(satochip, tapsigner) to emptyList())
        coEvery { getSignerFromMasterSigner(any()) } returns Result.failure(notCached)
        every { chainSetting(Unit) } returns emptyFlow()
        every { pushEventManager.event } returns emptyFlow()
        coEvery { addSignerToGroup(any()) } returns Result.success(group())
        coEvery { getCurrentSignerIndex(any()) } returns Result.success(1)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an uncached path of a Satochip key asks for the Satochip scan`() {
        val vm = viewModel()

        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        assertTrue(vm.uiState.value.requestSatochipXpubEvent)
        assertFalse(vm.uiState.value.requestCacheTapSignerXpubEvent)
    }

    @Test
    fun `an uncached path of a TAPSIGNER still asks for the TAPSIGNER scan`() {
        val vm = viewModel()

        vm.changeBip32Path(TAPSIGNER_XFP, NEW_PATH)

        assertTrue(vm.uiState.value.requestCacheTapSignerXpubEvent)
        assertFalse(vm.uiState.value.requestSatochipXpubEvent)
    }

    @Test
    fun `other errors are shown, with no scan`() {
        coEvery { getSignerFromMasterSigner(any()) } returns Result.failure(NCNativeException("-1000:boom"))
        val vm = viewModel()

        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        assertFalse(vm.uiState.value.requestSatochipXpubEvent)
        assertEquals(UiText.Dynamic("-1000:boom"), vm.uiState.value.errorMessage)
    }

    @Test
    fun `the scan reads the path on the key's card and puts the key in the slot`() {
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(readSigner)
        val vm = viewModel()
        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertEquals(SATOCHIP_XFP, data.captured.masterId)
        assertEquals(NEW_PATH, data.captured.path)
        assertEquals(PIN, data.captured.pin)
        coVerify { addSignerToGroup(AddSignerToGroupUseCase.Params(GROUP_ID, readSigner, SLOT)) }
        assertNull(controller.pin)
        assertEquals(0, controller.requestCode)
    }

    @Test
    fun `a Satochip key with no unused account cached reads the next account`() {
        coEvery { getUnusedSigner(any()) } returns Result.failure(notCached)
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(readSigner)
        coEvery { getGroupSandbox(GROUP_ID) } returns Result.success(group(AddressType.NATIVE_SEGWIT))
        val vm = viewModel()
        vm.getGroupSandbox()

        vm.addExistingSigner(
            SignerModel(
                id = SATOCHIP_XFP,
                name = "Satochip",
                derivationPath = "",
                fingerPrint = SATOCHIP_XFP,
                type = SignerType.SATOCHIP_NFC,
                isMasterSigner = true,
            )
        )
        assertTrue(vm.uiState.value.requestSatochipXpubEvent)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertNull(data.captured.path)
        assertEquals(2, data.captured.index) // last used account 1, so account 2
        assertEquals(WalletType.MULTI_SIG, data.captured.walletType)
        assertEquals(AddressType.NATIVE_SEGWIT, data.captured.addressType)
        coVerify { addSignerToGroup(AddSignerToGroupUseCase.Params(GROUP_ID, readSigner, SLOT)) }
    }

    @Test
    fun `another card shows the wrong-card message and adds nothing`() {
        coEvery { getSatochipSigner(any()) } returns Result.failure(SatochipException.WrongCard())
        val vm = viewModel()
        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertEquals(UiText.resource(CoreR.string.nc_satochip_wrong_card), vm.uiState.value.errorMessage)
        coVerify(exactly = 0) { addSignerToGroup(any()) }
    }

    @Test
    fun `a wrong PIN keeps the request for the next scan`() {
        coEvery { getSatochipSigner(any()) } returnsMany listOf(
            Result.failure(SatochipException.IncorrectPin(2)),
            Result.success(readSigner),
        )
        val vm = viewModel()
        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)
        assertEquals(SatochipNfcController.PinDialog.Enter(remainingAttempts = 2), controller.state.value.pinDialog)

        controller.confirmPin(PIN)
        vm.getSatochipXpub(isoDep, controller)

        coVerify(exactly = 1) { addSignerToGroup(any()) }
    }

    @Test
    fun `cancel on the prompt drops the request`() {
        val vm = viewModel()
        vm.changeBip32Path(SATOCHIP_XFP, NEW_PATH)

        vm.cancelSatochipXpub()
        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        coVerify(exactly = 0) { getSatochipSigner(any()) }
        coVerify(exactly = 0) { addSignerToGroup(any()) }
        assertEquals(0, controller.requestCode)
    }

    private fun group(addressType: AddressType = AddressType.NATIVE_SEGWIT) = GroupSandbox(
        id = GROUP_ID,
        replaceWalletId = "",
        name = "Group",
        url = "",
        m = 2,
        n = 3,
        addressType = addressType,
        signers = emptyList(),
        finalized = false,
        walletId = "",
        occupiedSlots = emptyList(),
        walletType = WalletType.MULTI_SIG,
        miniscriptTemplate = "",
        namedSigners = emptyMap(),
        namedOccupied = emptyMap(),
    )

    private fun viewModel(): FreeGroupWalletViewModel {
        val savedStateHandle = SavedStateHandle(mapOf(FreeGroupWalletActivity.EXTRA_GROUP_ID to GROUP_ID))
        return FreeGroupWalletViewModel(
            getGroupSandboxUseCase = getGroupSandbox,
            getAllSignersUseCase = getAllSigners,
            enableGroupPlatformKeyUseCase = mockk(relaxed = true),
            createGroupSandboxUseCase = mockk(relaxed = true),
            masterSignerMapper = masterSignerMapper,
            singleSignerMapper = mockk(relaxed = true),
            savedStateHandle = savedStateHandle,
            addSignerToGroupUseCase = addSignerToGroup,
            removeSignerFromGroupUseCase = mockk(relaxed = true),
            deleteGroupSandboxUseCase = mockk(relaxed = true),
            getSignerUseCase = mockk(relaxed = true),
            // A relaxed mock would hand back a bare Object as Result<Int> and crash viewModelScope.
            getGroupOnlineUseCase = mockk { coEvery { this@mockk(any()) } returns Result.success(0) },
            pushEventManager = pushEventManager,
            getFreeGroupWalletsUseCase = mockk(relaxed = true),
            hasSignerUseCase = mockk(relaxed = true),
            getSupportedSignersUseCase = mockk { coEvery { this@mockk(Unit) } returns Result.success(emptyList()) },
            getUnusedSignerFromMasterSignerV2UseCase = getUnusedSigner,
            getCurrentIndexFromMasterSignerUseCase = mockk(relaxed = true),
            getSignerFromMasterSignerByIndexUseCase = mockk(relaxed = true),
            setSlotOccupiedUseCase = mockk(relaxed = true),
            getGroupDeviceUIDUseCase = mockk { coEvery { this@mockk(Unit) } returns Result.success("device") },
            getSignerFromMasterSignerUseCase = getSignerFromMasterSigner,
            getSignerFromTapsignerMasterSignerByPathUseCase = mockk(relaxed = true),
            createReplaceGroupUseCase = mockk(relaxed = true),
            getWalletDetail2UseCase = mockk(relaxed = true),
            finalizeGroupSandboxUseCase = mockk(relaxed = true),
            getScriptNodeFromMiniscriptTemplateUseCase = mockk(relaxed = true),
            application = mockk<Application>(relaxed = true),
            getChainSettingFlowUseCase = chainSetting,
            getNonStandardPathSignersUseCase = mockk(relaxed = true),
            getSatochipSignerUseCase = getSatochipSigner,
            getCurrentSignerIndexUseCase = getCurrentSignerIndex,
        ).also { it.setCurrentSignerIndex(SLOT) }
    }

    private companion object {
        const val GROUP_ID = "group"
        const val SATOCHIP_XFP = "73c5da0a"
        const val TAPSIGNER_XFP = "a1b2c3d4"
        const val NEW_PATH = "m/48h/1h/5h/2h"
        const val PIN = "123456"
        const val SLOT = 1
    }
}
