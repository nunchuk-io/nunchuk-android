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
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import com.nunchuk.android.util.FileHelper
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Moves (keep = false) or copies (keep = true) the Guest wallets and keys into the signed-in
 * account. Runs against the open account instance, so the migrated data shows up on the next
 * getWallets / getMasterSigners without a re-init. A move interrupted by a crash is resumed by
 * libnunchuk on the next init.
 */
class MigrateGuestToAccountUseCase @Inject constructor(
    @IoDispatcher dispatcher: CoroutineDispatcher,
    private val accountManager: AccountManager,
    private val guestMigrationStore: GuestMigrationStore,
    private val nativeSdk: NunchukNativeSdk,
    private val fileHelper: FileHelper,
    private val pushEventManager: PushEventManager,
) : UseCase<MigrateGuestToAccountUseCase.Param, Unit>(dispatcher) {

    override suspend fun execute(parameters: Param) {
        val guestWalletCount = guestMigrationStore.guestWalletCount
        val guestKeyCount = guestMigrationStore.guestKeyCount
        // Cleared before a move starts: if the process dies mid-move, libnunchuk finishes it on the
        // next init, and the counts must not keep offering Guest data that is gone.
        if (!parameters.keep) guestMigrationStore.saveGuestCounts(walletCount = 0, keyCount = 0)
        try {
            nativeSdk.migrateGuestToAccount(
                storagePath = fileHelper.getOrCreateNunchukRootDir(),
                account = accountManager.getAccount().nativeAccountId,
                passphrase = "",
                keep = parameters.keep,
            )
        } catch (e: Exception) {
            guestMigrationStore.saveGuestCounts(guestWalletCount, guestKeyCount)
            throw e
        }
        pushEventManager.push(PushEvent.GuestDataMigrated)
    }

    data class Param(val keep: Boolean)
}
