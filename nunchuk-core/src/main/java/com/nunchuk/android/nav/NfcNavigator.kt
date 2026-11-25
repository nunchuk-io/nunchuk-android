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

import com.nunchuk.android.model.inheritance.ClaimOption
import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import com.nunchuk.android.core.portal.PortalDeviceArgs
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.nav.args.SetupMk4Args
import com.nunchuk.android.share.ColdcardAction
import com.nunchuk.android.type.SignerTag

interface NfcNavigator {
    fun openSetupMk4(
        activity: Activity,
        args: SetupMk4Args
    )

    fun startSetupMk4ForResult(
        launcher: ActivityResultLauncher<Intent>,
        activity: Activity,
        fromMembershipFlow: Boolean,
        action: ColdcardAction = ColdcardAction.CREATE,
        groupId: String = "",
        newIndex: Int = -1,
        xfp: String? = null,
        replacedXfp: String? = null,
        walletId: String? = null,
    )

    fun openSetupTapSigner(
        activity: Activity,
        fromMembershipFlow: Boolean,
        groupId: String = "",
        replacedXfp: String = "",
        walletId: String = "",
        onChainAddSignerParam: OnChainAddSignerParam? = null,
    )

    fun openVerifyBackupTapSigner(
        activity: Activity,
        fromMembershipFlow: Boolean,
        backUpFilePath: String,
        masterSignerId: String,
        groupId: String = "",
        keyId: String = "",
        walletId: String,
        isOnChainBackUp: Boolean = false,
        replacedXfp: String = "",
        /** Which sharing method of an off-chain inheritance key this backup resolves. */
        claimOption: ClaimOption? = null,
    )

    fun openCreateBackUpTapSigner(
        activity: Activity,
        fromMembershipFlow: Boolean,
        masterSignerId: String,
        groupId: String = "",
        signerIndex: Int = 0,
        replacedXfp: String = "",
        walletId: String = "",
        isOnChainBackUp: Boolean = false,
        /** Which sharing method of an off-chain inheritance key this backup resolves. */
        claimOption: ClaimOption? = null,
    )

    fun openRecoverTapSigner(
        launcher: ActivityResultLauncher<Intent>? = null,
        activity: Activity,
        fromMembershipFlow: Boolean,
    )

    fun openPortalScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        activity: Activity, args: PortalDeviceArgs
    )

    /** Opens the Satochip add-key flow; with [launcher] the caller gets the key back as a result. */
    fun openSatochipScreen(
        activity: Activity,
        args: SatochipArgs,
        launcher: ActivityResultLauncher<Intent>? = null,
    )

    fun openAddDesktopKey(
        activity: Activity,
        signerTag: SignerTag,
        groupId: String? = null,
        step: MembershipStep,
        isInheritanceKey: Boolean = false,
        magic: String = "",
    )
}