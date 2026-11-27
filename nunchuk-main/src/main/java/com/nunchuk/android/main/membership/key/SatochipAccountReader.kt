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
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.WalletType
import javax.inject.Inject

/**
 * Reads one exact multisig account of a Satochip master key for the on-chain timelock key slots,
 * where every key gives two accounts of the same card (account 0 and account 1).
 *
 * A cached account is handed to the callback at once. Otherwise [read] returns
 * [SatochipKeyResolver.Outcome.NeedsCardScan]: the host shows "New XPUB needed" → PIN → scan and
 * calls [readAfterScan], which reads the account off the card the key came from (another card is
 * refused with the wrong-card message) and then runs the same callback.
 */
class SatochipAccountReader @Inject constructor(
    private val resolver: SatochipKeyResolver,
) {
    private var pendingOnRead: (suspend (SingleSigner) -> Unit)? = null

    /** True while an account waits for its card scan. */
    val isWaitingForScan: Boolean get() = pendingOnRead != null

    suspend fun read(
        masterSignerId: String,
        account: Int,
        onRead: suspend (SingleSigner) -> Unit,
    ): SatochipKeyResolver.Outcome {
        pendingOnRead = null
        val outcome = resolver.resolve(
            masterSignerId = masterSignerId,
            walletType = WalletType.MULTI_SIG,
            addressType = AddressType.NATIVE_SEGWIT,
            index = account,
        )
        return handle(outcome, onRead)
    }

    /** The card was scanned with the PIN in [controller] for the account [read] asked for. */
    suspend fun readAfterScan(isoDep: IsoDep, controller: SatochipNfcController): SatochipKeyResolver.Outcome {
        val onRead = pendingOnRead ?: run {
            controller.onFailure(SatochipException.CardLost())
            return SatochipKeyResolver.Outcome.Handled
        }
        return handle(resolver.resolveAfterScan(isoDep, controller), onRead)
    }

    /** "New XPUB needed" → Cancel: nothing is read. */
    fun cancel() {
        pendingOnRead = null
        resolver.cancel()
    }

    private suspend fun handle(
        outcome: SatochipKeyResolver.Outcome,
        onRead: suspend (SingleSigner) -> Unit,
    ): SatochipKeyResolver.Outcome {
        pendingOnRead = when (outcome) {
            // A wrong PIN keeps the request: the PIN dialog rescans the same account.
            SatochipKeyResolver.Outcome.NeedsCardScan, SatochipKeyResolver.Outcome.Handled -> onRead
            is SatochipKeyResolver.Outcome.Resolved, is SatochipKeyResolver.Outcome.Failed -> null
        }
        if (outcome is SatochipKeyResolver.Outcome.Resolved) onRead(outcome.signer)
        return outcome
    }
}
