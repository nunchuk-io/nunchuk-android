package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.repository.SettingRepository
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/** Dismisses the address-reuse warning of a wallet. */
class SetAddressReuseDismissedUseCase @Inject constructor(
    private val settingRepository: SettingRepository,
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
) : UseCase<String, Unit>(ioDispatcher) {

    override suspend fun execute(parameters: String) {
        settingRepository.addAddressReuseDismissedWalletId(parameters)
    }
}
