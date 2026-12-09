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

import com.nunchuk.android.nativelib.NunchukNativeSdk

data class GuestMigrationInfo(
    val walletCount: Int = 0,
    val keyCount: Int = 0,
) {
    val hasData: Boolean get() = walletCount > 0 || keyCount > 0
}

/**
 * Wallets and keys of the storage the active native instance has open.
 *
 * Deliberately unfiltered (hidden, SERVER and PLATFORM signers count): it mirrors libnunchuk's
 * "Account storage already has data" check in `MigrateGuestToAccount`, which refuses any file under
 * `<chain>/wallets` or `<chain>/signers`. Filtering here would show a migrate prompt that then fails.
 */
internal fun NunchukNativeSdk.countWalletsAndKeys() = GuestMigrationInfo(
    walletCount = getWallets().size,
    keyCount = getMasterSigners().size + getRemoteSigners().size,
)
