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

package com.nunchuk.android.transaction.components.details

import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.ByzantineMember
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.CoinsGroup
import com.nunchuk.android.model.GroupTransactionState
import com.nunchuk.android.model.KeySetStatus
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.transaction.ServerTransaction
import com.nunchuk.android.type.MiniscriptTimelockBased
import com.nunchuk.android.type.WalletType

data class TransactionDetailsState(
    val transaction: Transaction = Transaction(),
    val serverTransaction: ServerTransaction? = null,
    val signers: List<SignerModel> = emptyList(),
    val coins: List<UnspentOutput> = emptyList(),
    val tags: Map<Int, CoinTag> = emptyMap(),
    val members: List<ByzantineMember> = emptyList(),
    val userRole: AssistedWalletRole = AssistedWalletRole.NONE,
    val txInputCoins: List<UnspentOutput> = emptyList(),
    /** Addresses of the wallet that received more than once: their coins carry the Reused badge. */
    val reusedAddresses: Set<String> = emptySet(),
    val wallet: Wallet = Wallet(),
    val defaultKeySetIndex: Int = 0,
    val savedAddress: Map<String, String> = emptyMap(),
    val hideFiatCurrency: Boolean = false,
    val enabledSigners: Set<String> = emptySet(),
    val isFreeGroupWallet: Boolean = false,
    val groupTransactionState: GroupTransactionState? = null,
    val usdtAssetId: String = "",
    val lbtcAssetId: String = "",
) {
    val isLiquidWallet: Boolean get() = wallet.walletType == WalletType.LIQUID
}

data class TransactionMiniscriptUiState(
    val signerMap: Map<String, SignerModel?> = emptyMap(),
    val isMiniscriptWallet: Boolean = false,
    val scriptNode: ScriptNode? = null,
    val satisfiableMap: Map<String, Boolean> = emptyMap(),
    val keySetStatues: Map<String, KeySetStatus> = emptyMap(),
    val signedHash: Map<String, Boolean> = emptyMap(),
    val coinGroups: Map<String, CoinsGroup> = emptyMap(),
    val collapsedNode: ScriptNode? = null,
    val topLevelDisableNode: ScriptNode? = null,
    val lockedTime: Long = 0L,
    val lockedBase: MiniscriptTimelockBased = MiniscriptTimelockBased.NONE,
    val chainTip: Int = 0,
    val signedSigners: Map<String, Boolean> = emptyMap(),
) {
    val isTimelockedActive: Boolean =
        lockedBase != MiniscriptTimelockBased.NONE && lockedTime > 0 && when (lockedBase) {
            // compare with current time (seconds)
            MiniscriptTimelockBased.TIME_LOCK -> System.currentTimeMillis() / 1000 < lockedTime
            MiniscriptTimelockBased.HEIGHT_LOCK -> chainTip < lockedTime
            else -> false
        }
}