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
import com.nunchuk.android.exception.NCNativeException
import com.nunchuk.android.exception.StorageException
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Tries every key on this device on an encrypted descriptor (BIP-138). The first key that opens it
 * saves the wallet. [Param.isCancelled] stops it before the next key; a wallet that was saved by then
 * is still returned, so the caller can remove it.
 *
 * The keys are looped here and not with `NunchukNativeSdk.recoverBip138Wallet`: that call reports a
 * cancel as an error even when it has already saved the wallet, without saying which one.
 */
class RecoverBip138WalletUseCase @Inject constructor(
    private val nativeSdk: NunchukNativeSdk,
    @IoDispatcher dispatcher: CoroutineDispatcher,
) : UseCase<RecoverBip138WalletUseCase.Param, Wallet>(dispatcher) {

    override suspend fun execute(parameters: Param): Wallet {
        val keyIds = (nativeSdk.getMasterSigners().map { it.id } +
                nativeSdk.getRemoteSigners().map { it.masterFingerprint })
            .filter { it.isNotEmpty() }
            .distinct()
        var lastError: NCNativeException? = null
        keyIds.forEachIndexed { index, keyId ->
            if (parameters.isCancelled()) throw CancellationException("Recovery cancelled")
            parameters.onProgress(index, keyIds.size)
            try {
                return nativeSdk.importBip138Wallet(
                    backup = parameters.backup,
                    signerId = keyId,
                    name = parameters.name,
                )
            } catch (e: NCNativeException) {
                if (!e.isWrongKey()) throw e
                lastError = e
            }
        }
        throw lastError ?: NCNativeException("${DECRYPT_FAIL}:No key to open the backup")
    }

    private fun NCNativeException.isWrongKey(): Boolean =
        message.substringBefore(':').toIntOrNull().let {
            it == DECRYPT_FAIL || it == StorageException.MASTERSIGNER_NOT_FOUND
        }

    /** @param backup Base64 text, see [com.nunchuk.android.model.Bip138Backup]. */
    class Param(
        val backup: String,
        val name: String,
        val isCancelled: () -> Boolean = { false },
        val onProgress: (checkedKeys: Int, totalKeys: Int) -> Unit,
    )

    private companion object {
        /** libnunchuk `NunchukException::DECRYPT_FAIL`: this key does not open the backup. */
        const val DECRYPT_FAIL = -1025
    }
}
