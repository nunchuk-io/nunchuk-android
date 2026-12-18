/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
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

package com.nunchuk.android.nav

import androidx.fragment.app.FragmentManager

/**
 * The sheets report their dismissal as a fragment result on [fragmentManager] (keys below), so a
 * host that needs to refresh registers a listener for it in onCreate/onViewCreated. A callback
 * would be lost when the sheet is restored after a configuration change.
 */
interface ContactNavigator {
    fun openAddContactsScreen(fragmentManager: FragmentManager)

    fun openPendingContactsScreen(fragmentManager: FragmentManager)

    companion object {
        const val ADD_CONTACTS_DISMISSED_KEY = "AddContactsBottomSheet.dismissed"
        const val PENDING_CONTACTS_DISMISSED_KEY = "PendingContactsBottomSheet.dismissed"
    }
}

