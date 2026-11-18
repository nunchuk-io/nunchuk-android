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

package com.nunchuk.android.main.membership.authentication

import androidx.annotation.StringRes
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.byzantine.DummyTransactionType
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.TransactionStatus

sealed class WalletAuthenticationEvent {
    data class Loading(val isLoading: Boolean) : WalletAuthenticationEvent()
    data class ProcessFailure(val message: String) : WalletAuthenticationEvent()
    /** [messageRes], when set, takes precedence over [message] (app-authored, localizable text). */
    data class ShowError(
        val message: String = "",
        @StringRes val messageRes: Int? = null,
    ) : WalletAuthenticationEvent()
    data class SignDummyTxSuccess(val signatures: Map<String, String> = emptyMap()) :
        WalletAuthenticationEvent()

    data class UploadSignatureSuccess(val status: TransactionStatus) : WalletAuthenticationEvent()

    class NfcLoading(val isLoading: Boolean, val isColdCard: Boolean = false) :
        WalletAuthenticationEvent()

    data object ScanTapSigner : WalletAuthenticationEvent()

    /** Ask the Satochip PIN, then scan the card to sign the dummy transaction. */
    data object ScanSatochip : WalletAuthenticationEvent()
    data object ScanColdCard : WalletAuthenticationEvent()
    data object CanNotSignHardwareKey : WalletAuthenticationEvent()
    data class ShowOpenTrezorSuiteConfirmation(val deeplink: String) : WalletAuthenticationEvent()
    data object GenerateColdcardHealthMessagesSuccess : WalletAuthenticationEvent()
    data object ShowAirgapOption : WalletAuthenticationEvent()
    data class RequestSignPortal(val fingerprint: String, val psbt: String) :
        WalletAuthenticationEvent()

    /**
     * Show the in-app sign sheet for [fingerprint] so it can sign the dummy transaction [psbt].
     * [tag] picks which sheet — the hardware keys that pair with the app over BLE/USB (Ledger,
     * BitBox) take the same PSBT in and hand the same signed PSBT back, so only the transport
     * differs.
     *
     * Signing registers the wallet policy on the device. [wallet] is null in the usual case, where
     * the sheet loads it by the flow's local wallet id; it carries the wallet parsed from the BSMS
     * when there is no local one to load — signing in via digital signature, before the wallet has
     * ever been stored.
     */
    data class RequestSignHardwareKey(
        val tag: SignerTag,
        val fingerprint: String,
        val psbt: String,
        val wallet: Wallet? = null,
    ) : WalletAuthenticationEvent()

    data object ExportTransactionToColdcardSuccess : WalletAuthenticationEvent()
    data object CanNotSignDummyTx : WalletAuthenticationEvent()
    data class FinalizeDummyTxSuccess(val isGoBack: Boolean) : WalletAuthenticationEvent()
    data class ForceSyncSuccess(val isSuccess: Boolean) : WalletAuthenticationEvent()
    data class SignFailed(val singleSigner: SingleSigner, val e: Throwable? = null) :
        WalletAuthenticationEvent()

    data object PromptPassphrase : WalletAuthenticationEvent()
    data object NoInternetConnectionToSign : WalletAuthenticationEvent()
    data object NoInternetConnectionForceSync : WalletAuthenticationEvent()
    data object NoSignatureDetected : WalletAuthenticationEvent()
    data class SignInSuccess(val token: String, val deviceId: String) : WalletAuthenticationEvent()
}

data class WalletAuthenticationState(
    val walletSigner: List<SignerModel> = emptyList(),
    val singleSigners: List<SingleSigner> = emptyList(),
    val signatures: Map<String, String> = emptyMap(),
    val transaction: Transaction? = null,
    val pendingSignature: Int = 0,
    val interactSingleSigner: SingleSigner? = null,
    val dummyTransactionType: DummyTransactionType = DummyTransactionType.NONE,
    val enabledSigners: Set<String> = emptySet(),
    val isDraft: Boolean = false,
    val transactionStatus: TransactionStatus = TransactionStatus.PENDING_SIGNATURES,
)
