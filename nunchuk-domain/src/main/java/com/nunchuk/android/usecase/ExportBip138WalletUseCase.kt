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

package com.nunchuk.android.usecase

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.Bip138Backup
import com.nunchuk.android.nativelib.NunchukNativeSdk
import kotlinx.coroutines.CoroutineDispatcher
import java.io.File
import javax.inject.Inject

/** Writes the wallet's encrypted descriptor (BIP-138) to a file and returns the file path. */
class ExportBip138WalletUseCase @Inject constructor(
    private val nativeSdk: NunchukNativeSdk,
    @IoDispatcher dispatcher: CoroutineDispatcher,
) : UseCase<ExportBip138WalletUseCase.Param, String>(dispatcher) {

    override suspend fun execute(parameters: Param): String {
        val backup = nativeSdk.exportBip138Wallet(parameters.walletId)
        File(parameters.filePath).writeBytes(Bip138Backup.toBytes(backup))
        return parameters.filePath
    }

    data class Param(val walletId: String, val filePath: String)
}
