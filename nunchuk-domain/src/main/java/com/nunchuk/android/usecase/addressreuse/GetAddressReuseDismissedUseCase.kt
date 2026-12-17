package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.FlowUseCase
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.repository.SettingRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Whether the user dismissed the address-reuse warning of a wallet (stored on this device). */
class GetAddressReuseDismissedUseCase @Inject constructor(
    private val settingRepository: SettingRepository,
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
) : FlowUseCase<String, Boolean>(ioDispatcher) {

    override fun execute(parameters: String): Flow<Boolean> =
        settingRepository.addressReuseDismissedWalletIds.map { parameters in it }
}
