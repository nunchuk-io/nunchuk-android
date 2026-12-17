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
import com.nunchuk.android.core.data.model.ClaimInheritanceTxParam
import com.nunchuk.android.core.data.model.RollOverWalletParam
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.SeparateAddressesFeeParam
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.nfc.RbfType
import com.nunchuk.android.core.nfc.SweepType
import com.nunchuk.android.core.util.InheritanceClaimTxDetailInfo
import com.nunchuk.android.core.util.SavedAddressFlow
import com.nunchuk.android.model.BtcUri
import com.nunchuk.android.model.SatsCardSlot
import com.nunchuk.android.model.SavedAddress
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.args.AddReceiptType
import com.nunchuk.android.share.model.SignFlowType

interface TransactionNavigator {

    fun openReceiveTransactionScreen(
        activityContext: Activity,
        walletId: String
    )

    fun openAddressDetailsScreen(
        activityContext: Activity,
        address: String,
        balance: String,
        walletId: String
    )

    fun openInputAmountScreen(
        activityContext: Activity,
        walletId: String,
        availableAmount: Double,
        inputs: List<UnspentOutput> = emptyList(),
        claimInheritanceTxParam: ClaimInheritanceTxParam? = null,
        btcUri: BtcUri? = null,
        isStablecoin: Boolean = false,
    )

    fun openAddReceiptScreen(
        activityContext: Activity,
        walletId: String,
        outputAmount: Double,
        availableAmount: Double,
        address: String = "",
        privateNote: String = "",
        subtractFeeFromAmount: Boolean = false,
        slots: List<SatsCardSlot> = emptyList(),
        sweepType: SweepType = SweepType.NONE,
        inputs: List<UnspentOutput> = emptyList(),
        claimInheritanceTxParam: ClaimInheritanceTxParam? = null,
        type: AddReceiptType = AddReceiptType.ADD_RECEIPT,
        tokenAssetId: String = "",
    )

    fun openEstimatedFeeScreen(
        activityContext: Activity,
        walletId: String,
        availableAmount: Double,
        txReceipts: List<TxReceipt>,
        privateNote: String,
        subtractFeeFromAmount: Boolean = false,
        sweepType: SweepType = SweepType.NONE,
        slots: List<SatsCardSlot> = emptyList(),
        inputs: List<UnspentOutput> = emptyList(),
        claimInheritanceTxParam: ClaimInheritanceTxParam? = null,
        isConsolidateFlow: Boolean = false,
        title: String = "",
        rollOverWalletParam: RollOverWalletParam? = null,
        confirmTxActionButtonText: String = "",
        signingPath: SigningPath? = null,
        reusedCoinScope: ReusedCoinScope? = null,
    )

    fun openTransactionConfirmScreen(
        activityContext: Activity,
        walletId: String,
        availableAmount: Double,
        txReceipts: List<TxReceipt>,
        privateNote: String,
        subtractFeeFromAmount: Boolean = false,
        manualFeeRate: Int = 0,
        sweepType: SweepType = SweepType.NONE,
        slots: List<SatsCardSlot> = emptyList(),
        inputs: List<UnspentOutput> = emptyList(),
        claimInheritanceTxParam: ClaimInheritanceTxParam? = null,
        actionButtonText: String = "",
        signingPath: SigningPath? = null,
        antiFeeSniping: Boolean
    )

    /**
     * @param isInheritanceClaimingFlow inheritance claiming flow
     */
    fun openTransactionDetailsScreen(
        activityContext: Activity,
        walletId: String,
        txId: String,
        initEventId: String = "",
        roomId: String = "",
        transaction: Transaction? = null,
        inheritanceClaimTxDetailInfo: InheritanceClaimTxDetailInfo? = null,
        isRequestSignatureFlow: Boolean = false,
    )

    fun openTransactionDetailsScreen(
        launcher: ActivityResultLauncher<Intent>,
        activityContext: Activity,
        walletId: String,
        txId: String,
        initEventId: String = "",
        roomId: String = "",
        transaction: Transaction? = null
    )

    fun openImportTransactionScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        walletId: String = "",
        masterFingerPrint: String = "",
        initEventId: String = "",
        signFlowType: SignFlowType = SignFlowType.Normal,
        isFinishWhenError: Boolean = false
    )

    fun openExportTransactionScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        walletId: String = "",
        txId: String = "",
        txToSign: String = "",
        signFlowType: SignFlowType = SignFlowType.Normal,
        isBBQR: Boolean = false,
        /** Device named in the export screen's instructions; only read by [SignFlowType.ClaimAirgapMessage]. */
        deviceName: String = "",
    )

    fun openReplaceTransactionFee(
        launcher: ActivityResultLauncher<Intent>,
        context: Context,
        walletId: String,
        transaction: Transaction,
        type: RbfType,
        signingPath: SigningPath? = null,
        isUseScriptPath: Boolean = false
    )

    fun openSavedAddressScreen(
        launcher: ActivityResultLauncher<Intent>? = null,
        activityContext: Activity,
        @SavedAddressFlow.SavedAddressFlowInfo flow: Int = SavedAddressFlow.NONE,
        address: SavedAddress? = null,
    )

    /**
     * Fee settings of "Move to separate addresses": the subtract-fee option is locked on and there is
     * no coin selection. Continue finishes with RESULT_OK and a
     * [com.nunchuk.android.core.data.model.SeparateAddressesFeeResult] under its `EXTRA`.
     */
    fun openSeparateAddressesFeeScreen(
        launcher: ActivityResultLauncher<Intent>,
        activityContext: Activity,
        walletId: String,
        param: SeparateAddressesFeeParam,
        title: String,
        signingPath: SigningPath? = null,
    )

    fun selectMiniscriptSigningPath(
        launcher: ActivityResultLauncher<Intent>,
        activityContext: Activity,
        walletId: String,
        txId: String? = null,
        outputAmount: Double = 0.0,
        address: String = "",
        subtractFeeFromAmount: Boolean = false,
        rollOverWalletParam: RollOverWalletParam? = null,
        inputs: List<UnspentOutput> = emptyList(),
        separateAddresses: Boolean = false,
    )
}