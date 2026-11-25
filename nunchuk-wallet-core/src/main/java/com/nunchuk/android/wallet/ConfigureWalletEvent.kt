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

package com.nunchuk.android.wallet

import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.signer.SupportedSigner

sealed class ConfigureWalletEvent {
    object ChangeBip32Success : ConfigureWalletEvent()
    data class Loading(val loading: Boolean) : ConfigureWalletEvent()
    data class AssignSignerCompletedEvent(
        val totalRequireSigns: Int = 0,
        val signers: List<SingleSigner>,
    ) : ConfigureWalletEvent()
    data object OpenConfigKeySet : ConfigureWalletEvent()
    data class PromptInputPassphrase(val signer: SignerModel) : ConfigureWalletEvent()
    data class ShowError(val message: String) : ConfigureWalletEvent()
    data class ShowRiskSignerDialog(val isShow: Boolean) : ConfigureWalletEvent()
    data class RequestCacheTapSignerXpub(val signer: SignerModel) : ConfigureWalletEvent()
    data class CacheTapSignerXpubError(val error: Throwable?) : ConfigureWalletEvent()
    /** A Satochip key has no xpub for this wallet yet: show the "New XPUB needed" prompt, then scan. */
    data class RequestSatochipXpub(val signer: SignerModel) : ConfigureWalletEvent()
    /** The scanned Satochip can't do this Taproot wallet type; the key stays unselected. */
    data class SatochipWalletNotSupported(val multisig: Boolean) : ConfigureWalletEvent()
    data class NfcLoading(val isLoading: Boolean) : ConfigureWalletEvent()
    data object ShowEnableKeySet : ConfigureWalletEvent()
}

data class ConfigureWalletState(
    val totalRequireSigns: Int = 1,
    val masterSigners: List<MasterSigner> = emptyList(),
    val remoteSigners: List<SingleSigner> = emptyList(),
    val allSigners : List<SignerModel> = emptyList(),
    val selectedSigners: Set<SignerModel> = emptySet(),
    val isShowPath: Boolean = false,
    val supportedSigners: List<SupportedSigner> = emptyList(),
    val keySet: Set<SignerModel> = emptySet(),
    val groupSigners: List<SingleSigner> = emptyList(),
    val isKeySetEnable: Boolean = false,
    // `xfp|path` keys (see pathKey) of ticked keys on a non-standard path for the wallet the selection makes.
    val nonStandardPathKeys: Set<String> = emptySet(),
)