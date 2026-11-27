package com.nunchuk.android.app.miniscript

import android.nfc.tech.IsoDep
import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.mapper.MasterSignerMapper
import com.nunchuk.android.core.mapper.SingleSignerMapper
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.ScriptNodeResult
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.GetScriptNodeFromMiniscriptTemplateUseCase
import com.nunchuk.android.usecase.signer.GetAllSignersUseCase
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Miniscript: a Satochip key asks for its own scan when a related key needs an uncached account. */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniscriptSharedWalletViewModelSatochipTest {
    private val getAllSigners = mockk<GetAllSignersUseCase>()
    private val getScriptNode = mockk<GetScriptNodeFromMiniscriptTemplateUseCase>()
    private val getUnusedSigner = mockk<GetUnusedSignerFromMasterSignerV2UseCase>()
    private val getCurrentIndex = mockk<GetCurrentIndexFromMasterSignerUseCase>()
    private val getSignerByIndex = mockk<GetSignerFromMasterSignerByIndexUseCase>()
    private val getSatochipSigner = mockk<GetSatochipSignerUseCase>()
    private val singleSignerMapper = mockk<SingleSignerMapper>()
    private val masterSignerMapper = mockk<MasterSignerMapper>(relaxed = true)
    private val pushEventManager = mockk<PushEventManager>()
    private val chainSetting = mockk<GetChainSettingFlowUseCase>()
    private val isoDep = mockk<IsoDep>(relaxed = true)
    private val controller = SatochipNfcController()

    private val satochip = MasterSigner(id = XFP, name = "Satochip", type = SignerType.SATOCHIP_NFC)
    private val notCached = NCNativeException("-1009:has run out of XPUBs. Please top up.")
    private val keys = listOf("key_0_0", "key_0_1", "key_0_2")

    private fun account(index: Int) = SingleSigner(
        name = "Satochip",
        masterFingerprint = XFP,
        masterSignerId = XFP,
        derivationPath = "m/48h/1h/${index}h/2h",
        type = SignerType.SATOCHIP_NFC,
        hasMasterSigner = true,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { getAllSigners(true) } returns Result.success(listOf(satochip) to emptyList())
        coEvery { getScriptNode(any()) } returns Result.success(
            ScriptNodeResult(ScriptNode(listOf(0), "THRESH", keys, emptyList(), 2, byteArrayOf(), null), emptyList())
        )
        coEvery { getUnusedSigner(any()) } returns Result.success(account(0))
        coEvery { getCurrentIndex(any()) } returns Result.success(0)
        coEvery { getSignerByIndex(match { it.index == 0 }) } returns Result.success(account(0))
        // Account 1 isn't cached until the scan reads it.
        coEvery { getSignerByIndex(match { it.index == 1 }) } returnsMany listOf(Result.failure(notCached), Result.success(account(1)))
        coEvery { getSignerByIndex(match { it.index == 2 }) } returns Result.success(account(2))
        coEvery { singleSignerMapper(any()) } answers { firstArg<SingleSigner>().toModel() }
        every { pushEventManager.event } returns emptyFlow()
        every { chainSetting(Unit) } returns emptyFlow()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an uncached account of a related key asks for the Satochip scan, then fills every key once`() {
        val data = slot<GetSatochipSignerUseCase.Data>()
        coEvery { getSatochipSigner(capture(data)) } returns Result.success(account(1))
        val vm = viewModel()

        vm.addExistingSigner(satochipModel(), "key_0_0")

        assertTrue(vm.uiState.value.requestSatochipXpubEvent)
        assertFalse(vm.uiState.value.requestCacheTapSignerXpubEvent)

        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        assertEquals(1, data.captured.index)
        assertEquals(AddressType.NATIVE_SEGWIT, data.captured.addressType)
        assertEquals(
            mapOf(
                "key_0_0" to "m/48h/1h/0h/2h",
                "key_0_1" to "m/48h/1h/1h/2h",
                "key_0_2" to "m/48h/1h/2h/2h",
            ),
            vm.uiState.value.signers.mapValues { it.value?.derivationPath },
        )
    }

    @Test
    fun `cancel on the prompt assigns nothing more`() {
        val vm = viewModel()
        vm.addExistingSigner(satochipModel(), "key_0_0")

        vm.cancelSatochipXpub()
        controller.start(REQUEST_SATOCHIP_TOP_UP, PIN)
        vm.getSatochipXpub(isoDep, controller)

        coVerify(exactly = 0) { getSatochipSigner(any()) }
        assertEquals(null, vm.uiState.value.signers["key_0_2"])
    }

    private fun satochipModel() = SignerModel(
        id = XFP,
        name = "Satochip",
        derivationPath = "",
        fingerPrint = XFP,
        type = SignerType.SATOCHIP_NFC,
        isMasterSigner = true,
    )

    private fun viewModel() = MiniscriptSharedWalletViewModel(
        getScriptNodeFromMiniscriptTemplateUseCase = getScriptNode,
        getAllSignersUseCase = getAllSigners,
        masterSignerMapper = masterSignerMapper,
        getSupportedSignersUseCase = mockk(relaxed = true),
        getUnusedSignerFromMasterSignerV2UseCase = getUnusedSigner,
        pushEventManager = pushEventManager,
        getSignerFromMasterSignerUseCase = mockk(relaxed = true),
        getSignerFromMasterSignerByIndexUseCase = getSignerByIndex,
        getCurrentIndexFromMasterSignerUseCase = getCurrentIndex,
        createMiniscriptWalletUseCase = mockk(relaxed = true),
        singleSignerMapper = singleSignerMapper,
        getSignerFromTapsignerMasterSignerByPathUseCase = mockk(relaxed = true),
        getChainSettingFlowUseCase = chainSetting,
        accountManager = mockk(relaxed = true),
        getMasterSignerUseCase = mockk(relaxed = true),
        sendSignerPassphraseUseCase = mockk(relaxed = true),
        getNonStandardPathSignersUseCase = mockk(relaxed = true),
        getSatochipSignerUseCase = getSatochipSigner,
        getCurrentSignerIndexUseCase = mockk(relaxed = true),
        savedStateHandle = SavedStateHandle(),
    ).apply {
        init(
            com.nunchuk.android.app.miniscript.configurewallet.MiniscriptConfigureWallet(
                template = "thresh",
                addressType = AddressType.NATIVE_SEGWIT,
                walletName = "W",
                reuseSigner = true,
            )
        )
    }

    private companion object {
        const val XFP = "73c5da0a"
        const val PIN = "123456"
    }
}
