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

package com.nunchuk.android.core.nfc

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import com.nunchuk.android.core.R
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_AUTO_CARD_STATUS
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_EXPORT_WALLET_TO_MK4
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_GENERATE_HEAL_CHECK_MSG
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_IMPORT_MULTI_WALLET_FROM_MK4
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_IMPORT_SINGLE_WALLET_FROM_MK4
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_MK4_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_MK4_EXPORT_TRANSACTION
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_MK4_IMPORT_SIGNATURE
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_CHANGE_CVC
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_HEALTH_CHECK
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_SIGN_TRANSACTION
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_STATUS
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_TOPUP_XPUBS
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_NFC_VIEW_BACKUP_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_PORTAL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_ADD_KEY
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_CHANGE_PIN
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_FACTORY_RESET
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_HEALTH_CHECK
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_LABEL
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_RESET_SEED
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_SIGN_MESSAGE
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_SIGN_TX
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_INIT
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_STATUS
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATSCARD_SETUP
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATSCARD_SWEEP_SLOT

fun shouldShowInputCvcFirst(requestCode: Int) = requestCode != REQUEST_NFC_STATUS
        && requestCode != REQUEST_NFC_CHANGE_CVC
        && requestCode != REQUEST_AUTO_CARD_STATUS
        && requestCode != REQUEST_MK4_ADD_KEY
        && requestCode != REQUEST_EXPORT_WALLET_TO_MK4
        && requestCode != REQUEST_MK4_EXPORT_TRANSACTION
        && requestCode != REQUEST_MK4_IMPORT_SIGNATURE
        && requestCode != REQUEST_IMPORT_MULTI_WALLET_FROM_MK4
        && requestCode != REQUEST_IMPORT_SINGLE_WALLET_FROM_MK4
        && requestCode != REQUEST_GENERATE_HEAL_CHECK_MSG
        && requestCode != REQUEST_PORTAL
        && !isSatochipRequest(requestCode)

fun isMk4Request(requestCode: Int) = requestCode == REQUEST_MK4_ADD_KEY
        || requestCode == REQUEST_EXPORT_WALLET_TO_MK4
        || requestCode == REQUEST_MK4_EXPORT_TRANSACTION
        || requestCode == REQUEST_MK4_IMPORT_SIGNATURE
        || requestCode == REQUEST_IMPORT_MULTI_WALLET_FROM_MK4
        || requestCode == REQUEST_IMPORT_SINGLE_WALLET_FROM_MK4
        || requestCode == REQUEST_GENERATE_HEAL_CHECK_MSG

/**
 * Bare ISO-DEP applets: CKTAP (TAPSIGNER / SATSCARD) and Satochip. See [NfcDiscoveryDelegate] for why
 * only these may use reader mode.
 */
fun usesReaderMode(requestCode: Int) = isSatochipRequest(requestCode)
        || requestCode == REQUEST_NFC_STATUS
        || requestCode == REQUEST_NFC_CHANGE_CVC
        || requestCode == REQUEST_NFC_ADD_KEY
        || requestCode == REQUEST_NFC_SIGN_TRANSACTION
        || requestCode == REQUEST_NFC_VIEW_BACKUP_KEY
        || requestCode == REQUEST_NFC_TOPUP_XPUBS
        || requestCode == REQUEST_NFC_HEALTH_CHECK
        || requestCode == REQUEST_AUTO_CARD_STATUS
        || requestCode == REQUEST_SATSCARD_SWEEP_SLOT
        || requestCode == REQUEST_SATSCARD_SETUP

/** Satochip requests. The PIN comes from the Satochip PIN dialogs, so none of them ask for a CVC. */
fun isSatochipRequest(requestCode: Int) = requestCode == REQUEST_SATOCHIP_ADD_KEY
        || requestCode == REQUEST_SATOCHIP_SIGN_TX
        || requestCode == REQUEST_SATOCHIP_SIGN_MESSAGE
        || requestCode == REQUEST_SATOCHIP_HEALTH_CHECK
        || requestCode == REQUEST_SATOCHIP_TOP_UP
        || requestCode == REQUEST_SATOCHIP_CHANGE_PIN
        || requestCode == REQUEST_SATOCHIP_LABEL
        || requestCode == REQUEST_SATOCHIP_RESET_SEED
        || requestCode == REQUEST_SATOCHIP_FACTORY_RESET
        || requestCode == REQUEST_SATOCHIP_STATUS
        || requestCode == REQUEST_SATOCHIP_INIT

fun isNfcTagIntent(intent: Intent) = NfcAdapter.ACTION_NDEF_DISCOVERED == intent.action
        || NfcAdapter.ACTION_TAG_DISCOVERED == intent.action

fun getMk4Hint(context: Context, requestCode: Int) = when (requestCode) {
    REQUEST_MK4_ADD_KEY -> context.getString(R.string.nc_hint_add_mk4)
    REQUEST_EXPORT_WALLET_TO_MK4 -> context.getString(R.string.nc_hint_export_wallet_mk4)
    REQUEST_MK4_EXPORT_TRANSACTION -> context.getString(R.string.nc_hint_export_trans_to_mk4)
    REQUEST_MK4_IMPORT_SIGNATURE -> context.getString(R.string.nc_hint_import_signature_from_mk4)
    REQUEST_IMPORT_MULTI_WALLET_FROM_MK4 -> context.getString(R.string.nc_hint_import_wallet_from_mk4)
    REQUEST_IMPORT_SINGLE_WALLET_FROM_MK4 -> context.getString(R.string.nc_hint_import_single_sig_wallet_from_mk4)
    REQUEST_GENERATE_HEAL_CHECK_MSG -> context.getString(R.string.nc_hint_health_check_coldcard)
    else -> ""
}