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

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import com.nunchuk.android.core.data.model.QuickWalletParam
import com.nunchuk.android.core.referral.ReferralArgs
import com.nunchuk.android.core.signer.SignerIntroRequest
import com.nunchuk.android.core.util.InheritancePlanFlow
import com.nunchuk.android.core.util.InheritanceSourceFlow
import com.nunchuk.android.core.util.PrimaryOwnerFlow
import com.nunchuk.android.core.util.RollOverWalletFlow
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.GroupKeyPolicy
import com.nunchuk.android.model.Inheritance
import com.nunchuk.android.model.KeyPolicy
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.SignatureFlowType
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.byzantine.GroupWalletType
import com.nunchuk.android.nav.args.BackUpSeedPhraseArgs
import com.nunchuk.android.nav.args.ClaimArgs
import com.nunchuk.android.nav.args.ClaimTransactionArgs
import com.nunchuk.android.nav.args.MiniscriptArgs
import com.nunchuk.android.type.WalletType

interface AppNavigator {
    fun restartApp(activityContext: Context)

    fun openMembershipActivity(
        activityContext: Activity,
        launcher: ActivityResultLauncher<Intent>? = null,
        groupStep: MembershipStage,
        walletId: String? = null,
        groupId: String? = null,
        isPersonalWallet: Boolean = false,
        groupWalletType: GroupWalletType? = null,
        slug: String? = null,
        walletType: WalletType? = null,
        isClearTop: Boolean = false,
        quickWalletParam: QuickWalletParam? = null,
        inheritanceType: String? = null,
        replacedWalletId: String? = null,
        changeTimelockFlow: Int = -1
    )

    fun openConfigServerKeyActivity(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        groupStep: MembershipStage,
        keyPolicy: KeyPolicy? = null,
        xfp: String? = null,
        originalKeyPolicy: KeyPolicy? = null,
    )

    fun openConfigGroupServerKeyActivity(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        groupStep: MembershipStage,
        keyPolicy: GroupKeyPolicy? = null,
        xfp: String? = null,
        groupId: String? = null,
        originalKeyPolicy: GroupKeyPolicy? = null,
        walletType: WalletType? = null,
    )

    /**
     * @param role for Byzantine
     */
    fun openKeyRecoveryScreen(activityContext: Context, role: String? = null)
    fun openEmergencyLockdownScreen(
        activityContext: Context,
        verifyToken: String,
        groupId: String? = null,
        walletId: String? = null
    )

    fun openClaimInheritanceScreen(
        activityContext: Context,
        args: ClaimArgs = ClaimArgs()
    )

    /**
     * @param verifyToken for view/update inheritance [InheritancePlanFlow.VIEW]
     * @param inheritance for view/update inheritance [InheritancePlanFlow.VIEW]
     */
    fun openInheritancePlanningScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        walletId: String = "",
        activityContext: Context,
        verifyToken: String? = null,
        inheritance: Inheritance? = null,
        @InheritancePlanFlow.InheritancePlanFlowInfo flowInfo: Int,
        @InheritanceSourceFlow.InheritanceSourceFlowInfo sourceFlow: Int = InheritanceSourceFlow.NONE,
        groupId: String? = null,
        dummyTransactionId: String? = null
    )

    fun openWalletAuthentication(
        walletId: String,
        userData: String = "",
        requiredSignatures: Int,
        type: String,
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        groupId: String? = null,
        dummyTransactionId: String? = null,
        action: String? = null,
        newEmail: String? = null,
        signatureFlowType: SignatureFlowType = SignatureFlowType.NONE
    )

    fun openGroupDashboardScreen(
        groupId: String? = null,
        walletId: String? = null,
        message: String? = null,
        activityContext: Context,
        isFreeGroupWallet: Boolean = false,
    )

    fun openPrimaryOwnerScreen(
        activityContext: Context,
        groupId: String,
        walletId: String,
        @PrimaryOwnerFlow.PrimaryOwnerFlowInfo flowInfo: Int
    )

    fun openHotWalletScreen(
        launcher: ActivityResultLauncher<Intent>?,
        activityContext: Context,
        quickWalletParam: QuickWalletParam? = null,
    )

    fun openOnBoardingScreen(activityContext: Context)

    /**
     * @param selectedTagIds, selectedCollectionIds, feeRate ,antiFeeSniping for [RollOverWalletFlow.PREVIEW]
     */
    fun openRollOverWalletScreen(
        activityContext: Context,
        oldWalletId: String,
        newWalletId: String,
        @RollOverWalletFlow.RollOverWalletFlowInfo startScreen: Int,
        selectedTagIds: List<Int> = emptyList(),
        selectedCollectionIds: List<Int> = emptyList(),
        feeRate: Amount = Amount.ZER0,
        source: Int,
        antiFeeSniping: Boolean = false,
        signingPath: SigningPath? = null
    )

    fun openReferralScreen(activityContext: Context, args: ReferralArgs)

    /**
     * Opens the reused-address list of a wallet. When the user dismisses the warning there, the
     * activity finishes with RESULT_OK and [EXTRA_ADDRESS_REUSE_DISMISSED] = true; after "Move to
     * separate addresses" it finishes with RESULT_OK and [EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT].
     */
    fun openAddressReuseScreen(
        activityContext: Context,
        walletId: String,
        launcher: ActivityResultLauncher<Intent>? = null,
    )
    fun openFreeGroupWalletScreen(
        activityContext: Context,
        walletId: String? = null,
        groupId: String? = null,
        quickWalletParam: QuickWalletParam? = null
    )

    fun openFreeGroupWalletKeyPoliciesScreen(
        activityContext: Context,
        walletId: String,
    )

    fun openFreeGroupWalletRecoverScreen(
        activityContext: Context,
        walletId: String,
        filePath: String = "",
        qrList: List<String> = emptyList(),
        quickWalletParam: QuickWalletParam?
    )

    fun openMiniscriptScreen(
        activityContext: Context,
        args: MiniscriptArgs
    )

    /**
     * Pass a [launcher] when the caller has to hear how the backup went — the on-chain key list
     * marks the key verified itself once the flow hands back the device fingerprint.
     */
    fun openBackUpSeedPhraseActivity(
        activityContext: Context,
        args: BackUpSeedPhraseArgs,
        launcher: ActivityResultLauncher<Intent>? = null,
    )

    fun openSignerIntroScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Context,
        request: SignerIntroRequest = SignerIntroRequest(),
    )

    fun returnMembershipScreen()

    fun returnToClaimScreen(activityContext: Context)

    fun returnToPreviousScreen(activityClass: Class<*>, activityContext: Context) {
        val intent = Intent(activityContext, activityClass)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        activityContext.startActivity(intent)
    }

    fun openClaimTransactionScreen(
        activityContext: Context,
        args: ClaimTransactionArgs
    )
}

/** Result extra of [AppNavigator.openAddressReuseScreen]: the user dismissed the address-reuse warning. */
const val EXTRA_ADDRESS_REUSE_DISMISSED = "extra_address_reuse_dismissed"

/**
 * Result extra of [AppNavigator.openAddressReuseScreen]: the number of transactions created by
 * "Move to separate addresses".
 */
const val EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT = "extra_address_reuse_created_tx_count"
