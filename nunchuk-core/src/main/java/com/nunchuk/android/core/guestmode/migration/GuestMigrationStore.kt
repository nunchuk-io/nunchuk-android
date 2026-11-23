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

import android.content.Context
import androidx.core.content.edit
import com.nunchuk.android.core.persistence.PreferenceKeyHasher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Device-level state for migrating Guest wallets and keys into an account. Kept apart from the
 * account preferences so it survives sign-out.
 *
 * libnunchuk has no way yet to count Guest data while an account instance is open, so the counts
 * are taken from the Guest instance right before it is replaced (see InitNunchukUseCase).
 */
@Singleton
class GuestMigrationStore @Inject constructor(
    @ApplicationContext context: Context,
    private val preferenceKeyHasher: PreferenceKeyHasher,
) {
    private val prefs = context.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE)

    val guestWalletCount: Int get() = prefs.getInt(KEY_GUEST_WALLET_COUNT, 0)

    val guestKeyCount: Int get() = prefs.getInt(KEY_GUEST_KEY_COUNT, 0)

    // Synchronous: the move that follows may kill the process before an async apply lands.
    fun saveGuestCounts(walletCount: Int, keyCount: Int) = prefs.edit(commit = true) {
        putInt(KEY_GUEST_WALLET_COUNT, walletCount)
        putInt(KEY_GUEST_KEY_COUNT, keyCount)
    }

    fun isPromptShown(accountId: String): Boolean =
        prefs.getBoolean(promptShownKey(accountId), false)

    fun markPromptShown(accountId: String) = prefs.edit {
        putBoolean(promptShownKey(accountId), true)
    }

    // Hashed so the account email does not land in the preference file.
    private fun promptShownKey(accountId: String) =
        KEY_PROMPT_SHOWN_PREFIX + preferenceKeyHasher.derive(accountId.lowercase())

    private companion object {
        const val PREFERENCE_NAME = "com.nunchuk.android.guest_migration"
        const val KEY_GUEST_WALLET_COUNT = "guest_wallet_count"
        const val KEY_GUEST_KEY_COUNT = "guest_key_count"
        const val KEY_PROMPT_SHOWN_PREFIX = "prompt_shown_"
    }
}
