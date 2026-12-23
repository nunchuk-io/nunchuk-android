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

package com.nunchuk.android.wallet.components.config

import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.ByzantineGroup
import com.nunchuk.android.model.ScriptNode
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.model.WalletExtended
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.membership.AssistedWalletBrief

data class WalletConfigState(
    val walletExtended: WalletExtended = WalletExtended(),
    val scriptNode: ScriptNode? = null,
    val scriptNodeMuSig: ScriptNode? = null,
    val signers: List<SignerModel> = emptyList(),
    val signerMap: Map<String, SignerModel?> = emptyMap(),
    val muSigSignerMap: Map<String, SignerModel?> = emptyMap(),
    val isAssistedWallet: Boolean = false,
    val isInactiveAssistedWallet: Boolean = false,
    val verifyToken: String? = null,
    val isShowDeleteAssistedWallet: Boolean = false,
    val role: String = AssistedWalletRole.NONE.name,
    val alias: String = "",
    val transactions: List<Transaction> = emptyList(),
    val assistedWallet: AssistedWalletBrief? = null,
    val group: ByzantineGroup? = null,
    val isGroupSandboxWallet: Boolean = false,
    val isDeprecatedGroupWallet: Boolean = false,
    val usdtAssetId: String = "",
    /** True while the "Ledger" export option's register-wallet sheet is open. */
    val isRegisterWalletOnLedger: Boolean = false,
    /** True while the "BitBox" export option's register-wallet sheet is open. */
    val isRegisterWalletOnBitBox: Boolean = false,
    /** True while the "Encrypted descriptor (BIP-138)" export sheet is open. */
    val isExportEncryptedDescriptor: Boolean = false,
)