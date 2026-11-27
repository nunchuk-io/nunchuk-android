package com.nunchuk.android.main.membership.custom

import androidx.lifecycle.SavedStateHandle
import com.nunchuk.android.core.domain.settings.GetChainSettingFlowUseCase
import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.usecase.signer.GetCurrentIndexFromMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Custom key account for a Satochip in an on-chain timelock slot: the index goes back to the key list. */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomKeyAccountSatochipTest {
    private val getCurrentSignerIndex = mockk<GetCurrentSignerIndexUseCase>()
    private val getCurrentIndexFromMasterSigner = mockk<GetCurrentIndexFromMasterSignerUseCase>()
    private val getSignerFromMasterSigner = mockk<GetSignerFromMasterSignerUseCase>()
    private val getChainSetting = mockk<GetChainSettingFlowUseCase>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { getCurrentSignerIndex(any()) } returns Result.success(1)
        coEvery { getCurrentIndexFromMasterSigner(any()) } returns Result.success(1)
        coEvery { getSignerFromMasterSigner(any()) } returns Result.failure(IllegalStateException("not cached"))
        every { getChainSetting(Unit) } returns flowOf(Result.success(Chain.TESTNET))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an on-chain Satochip returns the picked index without a lookup`() {
        val events = events(viewModel(SignerType.SATOCHIP_NFC, OnChainAddSignerParam(keyIndex = 1)))

        events.second.checkSignerIndex(5)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.OpenScanTapSigner(5)), events.first)
        coVerify(exactly = 0) { getSignerFromMasterSigner(any()) }
    }

    @Test
    fun `a Satochip outside the on-chain flow keeps the account lookup`() {
        val events = events(viewModel(SignerType.SATOCHIP_NFC, onChainParam = null))

        events.second.checkSignerIndex(5)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.CheckSigner(null)), events.first)
    }

    @Test
    fun `a TAPSIGNER still returns the picked index`() {
        val events = events(viewModel(SignerType.NFC, OnChainAddSignerParam(keyIndex = 1)))

        events.second.checkSignerIndex(3)

        assertEquals(listOf(CustomKeyAccountFragmentEvent.OpenScanTapSigner(3)), events.first)
    }

    private fun events(vm: CustomKeyAccountFragmentViewModel): Pair<List<CustomKeyAccountFragmentEvent>, CustomKeyAccountFragmentViewModel> {
        val events = mutableListOf<CustomKeyAccountFragmentEvent>()
        CoroutineScope(Dispatchers.Unconfined).launch { vm.event.collect { events.add(it) } }
        return events to vm
    }

    private fun viewModel(type: SignerType, onChainParam: OnChainAddSignerParam?) = CustomKeyAccountFragmentViewModel(
        getCurrentIndexFromMasterSignerUseCase = getCurrentIndexFromMasterSigner,
        getCurrentSignerIndexUseCase = getCurrentSignerIndex,
        getSignerFromMasterSignerUseCase = getSignerFromMasterSigner,
        getChainSettingFlowUseCase = getChainSetting,
        savedStateHandle = SavedStateHandle(
            mapOf(
                "signer" to SignerModel(
                    id = XFP, name = "Satochip", derivationPath = "", fingerPrint = XFP, type = type,
                    isMasterSigner = true,
                ),
                "onChainAddSignerParam" to onChainParam,
            )
        ),
    )

    private companion object {
        const val XFP = "73c5da0a"
    }
}
