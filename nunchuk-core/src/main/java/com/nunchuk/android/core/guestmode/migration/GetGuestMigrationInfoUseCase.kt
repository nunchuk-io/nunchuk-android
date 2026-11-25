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
import com.nunchuk.android.core.guestmode.SignInMode
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import com.nunchuk.android.util.FileHelper
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * What Guest mode on this device holds, or null when it cannot be migrated into the signed-in
 * account: not signed in to an account, a decoy-PIN session, nothing in Guest, or the account
 * already has a wallet or key (libnunchuk only migrates into an empty account).
 */
class GetGuestMigrationInfoUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val accountManager: AccountManager,
    private val nativeSdk: NunchukNativeSdk,
    private val fileHelper: FileHelper,
) : UseCase<Unit, GuestMigrationInfo?>(dispatcher) {

    override suspend fun execute(parameters: Unit): GuestMigrationInfo? {
        val account = accountManager.getAccount()
        if (!accountManager.isAccountExisted() || account.loginType == SignInMode.GUEST_MODE.value) return null
        if (accountManager.getLastDecoyPin().isNotEmpty()) return null
        // Read from Guest storage directly (all chains), while the account instance stays open.
        val (walletCount, keyCount) = nativeSdk.getGuestWalletSignerCount(
            storagePath = fileHelper.getOrCreateNunchukRootDir(),
            passphrase = "",
        )
        val guest = GuestMigrationInfo(walletCount = walletCount, keyCount = keyCount)
        if (!guest.hasData) return null
        if (nativeSdk.countWalletsAndKeys().hasData) return null
        return guest
    }
}
