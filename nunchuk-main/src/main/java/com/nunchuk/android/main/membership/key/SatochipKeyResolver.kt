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

package com.nunchuk.android.main.membership.key

import android.nfc.tech.IsoDep
import androidx.annotation.StringRes
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.satochip.NfcXpubScan
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.nfcXpubScanFor
import com.nunchuk.android.core.satochip.ui.SatochipActionResult
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.SatochipXpubRequest
import com.nunchuk.android.core.satochip.ui.readXpub
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetMasterSignerUseCase
import com.nunchuk.android.usecase.signer.GetCurrentSignerIndexUseCase
import com.nunchuk.android.usecase.signer.GetSignerFromMasterSignerByIndexUseCase
import com.nunchuk.android.usecase.signer.GetUnusedSignerFromMasterSignerV2UseCase
import javax.inject.Inject

/**
 * Turns a Satochip key the app already holds into the key to put on an assisted wallet.
 *
 * Like a TAPSIGNER, a Satochip is a master signer: the key for the wallet is derived from it, and
 * the xpub of that account is often not cached on the phone. A cached account resolves without a
 * card; otherwise the owner confirms the "New XPUB needed" prompt and the PIN, and one Satochip
 * scan ([GetSatochipSignerUseCase]) reads the account off the card — refusing another card.
 *
 * One instance serves one screen: the request waiting for the scan is kept between [resolve] and
 * [resolveAfterScan].
 */
class SatochipKeyResolver @Inject constructor(
    private val getMasterSignerUseCase: GetMasterSignerUseCase,
    private val getUnusedSignerFromMasterSignerV2UseCase: GetUnusedSignerFromMasterSignerV2UseCase,
    private val getSignerFromMasterSignerByIndexUseCase: GetSignerFromMasterSignerByIndexUseCase,
    private val getCurrentSignerIndexUseCase: GetCurrentSignerIndexUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
) {

    sealed interface Outcome {
        data class Resolved(val signer: SingleSigner) : Outcome

        /** The account is not cached: show the "New XPUB needed" prompt, then the PIN and the scan. */
        data object NeedsCardScan : Outcome

        /** The scan's controller already showed the error (wrong PIN, blocked card, lost card). */
        data object Handled : Outcome

        /** Show [messageRes] when set, else [message]. */
        data class Failed(val message: String?, @param:StringRes val messageRes: Int? = null) : Outcome
    }

    /** The account waiting for its card scan, kept between [resolve] and [resolveAfterScan]. */
    var pendingRequest: SatochipXpubRequest? = null
        private set

    /**
     * The key at account [index] of [walletType] / [addressType] of the Satochip [masterSignerId];
     * with no [index], the next account not used by a wallet on this phone.
     */
    suspend fun resolve(
        masterSignerId: String,
        walletType: WalletType = WalletType.MULTI_SIG,
        addressType: AddressType = AddressType.NATIVE_SEGWIT,
        index: Int? = null,
    ): Outcome {
        pendingRequest = null
        val masterSigner = getMasterSignerUseCase(masterSignerId).getOrElse {
            return Outcome.Failed(it.message)
        }
        if (masterSigner.type != SignerType.SATOCHIP_NFC) {
            return Outcome.Failed("Not a Satochip key: $masterSignerId")
        }
        val cached = if (index != null) {
            // Derived from the master key, so an account no wallet uses yet reports "not cached"
            // (-1009, fixed by a scan) instead of "signer not found".
            getSignerFromMasterSignerByIndexUseCase(
                GetSignerFromMasterSignerByIndexUseCase.Param(masterSignerId, walletType, addressType, index)
            )
        } else {
            getUnusedSignerFromMasterSignerV2UseCase(
                GetUnusedSignerFromMasterSignerV2UseCase.Params(masterSigner, walletType, addressType)
            )
        }
        val error = cached.fold(
            onSuccess = { signer -> if (signer != null) return Outcome.Resolved(signer) else null },
            onFailure = { it },
        )
        // Only an uncached account is fixed by a scan; anything else is shown as it is.
        if (error != null && nfcXpubScanFor(SignerType.SATOCHIP_NFC, error) != NfcXpubScan.SATOCHIP) {
            return Outcome.Failed(error.message)
        }
        val accountIndex = index ?: nextAccount(masterSignerId, walletType, addressType)
            ?: return Outcome.Failed(error?.message)
        pendingRequest = SatochipXpubRequest(
            masterId = masterSignerId,
            addressType = addressType,
            index = accountIndex,
            walletType = walletType,
        )
        return Outcome.NeedsCardScan
    }

    /**
     * The card was scanned for [pendingRequest] with the PIN in [controller]. A wrong PIN keeps the
     * request, so the rescan the PIN dialog asks for reads the same account.
     */
    suspend fun resolveAfterScan(isoDep: IsoDep, controller: SatochipNfcController): Outcome {
        val request = pendingRequest ?: run {
            controller.onFailure(SatochipException.CardLost())
            return Outcome.Handled
        }
        return when (val result = getSatochipSignerUseCase.readXpub(isoDep, controller, request)) {
            is SatochipActionResult.Success -> {
                pendingRequest = null
                Outcome.Resolved(result.value)
            }

            SatochipActionResult.Handled -> Outcome.Handled
            is SatochipActionResult.Failed -> {
                pendingRequest = null
                Outcome.Failed(result.error.message, result.messageRes)
            }
        }
    }

    /** The owner cancelled the "New XPUB needed" prompt. */
    fun cancel() {
        pendingRequest = null
    }

    /** The account after the last one a wallet on this phone uses (0 when none does). */
    private suspend fun nextAccount(
        masterSignerId: String,
        walletType: WalletType,
        addressType: AddressType,
    ): Int? = getCurrentSignerIndexUseCase(
        GetCurrentSignerIndexUseCase.Param(masterSignerId, walletType, addressType)
    ).getOrNull()?.let { lastUsed -> lastUsed.coerceAtLeast(-1) + 1 }
}
