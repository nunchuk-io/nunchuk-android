/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2026 Nunchuk                                             *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.core.guestmode.migration

import com.nunchuk.android.core.account.AccountManager
import com.nunchuk.android.core.account.nativeAccountId
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * The Guest data to offer in the one-time "Migrate Guest wallets and keys?" popup, or null when it
 * should not show. The popup is only for an account just created on this device
 * ([GuestMigrationStore.markNewAccount]): signing in to an existing account never shows it, even
 * while its wallets are still syncing and its local storage looks empty. The first check after
 * sign-up consumes the chance, so "Not now" is final; the user can still migrate from Account
 * settings.
 */
class ConsumeGuestMigrationPromptUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val accountManager: AccountManager,
    private val guestMigrationStore: GuestMigrationStore,
    private val getGuestMigrationInfoUseCase: GetGuestMigrationInfoUseCase,
) : UseCase<Unit, GuestMigrationInfo?>(dispatcher) {

    override suspend fun execute(parameters: Unit): GuestMigrationInfo? {
        val accountId = accountManager.getAccount().nativeAccountId
        if (accountId.isEmpty() || !guestMigrationStore.isNewAccount(accountId)) return null
        val info = getGuestMigrationInfoUseCase(Unit).getOrNull()
        guestMigrationStore.markPromptShown(accountId)
        return info
    }
}
