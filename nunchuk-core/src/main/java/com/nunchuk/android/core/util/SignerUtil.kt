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

package com.nunchuk.android.core.util

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.nunchuk.android.core.R
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.signer.SupportedSigner
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.SignerType.AIRGAP
import com.nunchuk.android.type.SignerType.COLDCARD_NFC
import com.nunchuk.android.type.SignerType.FOREIGN_SOFTWARE
import com.nunchuk.android.type.SignerType.HARDWARE
import com.nunchuk.android.type.SignerType.NFC
import com.nunchuk.android.type.SignerType.PORTAL_NFC
import com.nunchuk.android.type.SignerType.SATOCHIP_NFC
import com.nunchuk.android.type.SignerType.SERVER
import com.nunchuk.android.type.SignerType.SOFTWARE
import com.nunchuk.android.type.SignerType.UNKNOWN
import com.nunchuk.android.type.WalletType

fun List<SupportedSigner>.filterTaprootSigners(
    addressType: AddressType?,
    walletType: WalletType?
): List<SupportedSigner> {
    // An empty list leaves non-Taproot pickers unrestricted.
    if (addressType?.isTaproot() != true) return emptyList()
    val supported = filter {
        // Keep software keys available with older Taproot API responses.
        it.walletType == null || it.walletType == walletType ||
                (walletType == WalletType.MINISCRIPT && it.type == SOFTWARE)
    }
    // Taproot support of a Satochip depends on the card, which the server can't know; the card
    // is checked when its xpub is read (as in Configure wallet).
    if (supported.isEmpty() || supported.any { it.type == SATOCHIP_NFC }) return supported
    return supported + SupportedSigner(type = SATOCHIP_NFC, tag = null, walletType = walletType, addressType = addressType)
}

val SingleSigner.isColdCard: Boolean
    get() = type == COLDCARD_NFC || tags.contains(SignerTag.COLDCARD)

val SignerModel.isColdCard: Boolean
    get() = type == COLDCARD_NFC || tags.contains(SignerTag.COLDCARD)

/**
 * A wallet signer that a Trezor device can act for (e.g. verify an address in Trezor Suite).
 * The tag alone is not enough: keys of another device can carry a stray `TREZOR` tag (a COLDCARD
 * tagged TREZOR was picked for verification, so Suite derived the COLDCARD's path and failed with
 * "Pubkey not found in multisig script"), so a type that belongs to another device rules it out.
 */
val SingleSigner.isTrezorCandidate: Boolean
    get() = tags.contains(SignerTag.TREZOR) && !isColdCard && type !in NON_TREZOR_SIGNER_TYPES

private val NON_TREZOR_SIGNER_TYPES = setOf(
    SignerType.NFC,
    SignerType.COLDCARD_NFC,
    SignerType.PORTAL_NFC,
    SignerType.SATOCHIP_NFC,
    SignerType.SOFTWARE,
    SignerType.FOREIGN_SOFTWARE,
    SignerType.SERVER,
)

val SignerType.isPlatformKey: Boolean
    get() = this == SERVER || this == SignerType.PLATFORM

fun SignerType.toReadableString(context: Context, isPrimaryKey: Boolean): String =
    context.getString(toReadableStringRes(isPrimaryKey))

/** The key-type badge: every NFC card (TAPSIGNER, COLDCARD, Portal, Satochip) reads "NFC". */
@StringRes
fun SignerType.toReadableStringRes(isPrimaryKey: Boolean): Int {
    if (isPrimaryKey) return R.string.nc_signer_type_primary_key
    return when (this) {
        AIRGAP -> R.string.nc_signer_type_airgapped
        SOFTWARE -> R.string.nc_signer_type_software
        HARDWARE -> R.string.nc_signer_type_hardware
        FOREIGN_SOFTWARE -> R.string.nc_signer_type_foreign_software
        NFC, COLDCARD_NFC, PORTAL_NFC, SATOCHIP_NFC -> R.string.nc_nfc
        UNKNOWN -> R.string.nc_unknown
        SERVER, SignerType.PLATFORM -> R.string.nc_server_key
    }
}

fun String?.toSignerType() = SignerType.values().find { it.name == this } ?: UNKNOWN

fun SignerModel.toReadableSignerType(context: Context, isIgnorePrimary: Boolean = false) =
    type.toReadableString(context, if (isIgnorePrimary) false else isPrimaryKey)

internal fun toReadableDrawableResId(
    type: SignerType,
    tags: List<SignerTag>,
    isPrimaryKey: Boolean = false,
): Int {
    if (isPrimaryKey) return R.drawable.ic_signer_type_primary_key_small
    return when {
        type == AIRGAP && tags.contains(SignerTag.JADE) -> R.drawable.ic_air_gapped_jade
        type == AIRGAP && tags.contains(SignerTag.SEEDSIGNER) -> R.drawable.ic_air_gapped_seedsigner
        type == AIRGAP && tags.contains(SignerTag.PASSPORT) -> R.drawable.ic_air_gapped_passport
        type == AIRGAP && tags.contains(SignerTag.KEYSTONE) -> R.drawable.ic_air_gapped_keystone
        type == AIRGAP && tags.contains(SignerTag.KRUX) -> R.drawable.ic_air_gapped_krux
        type == AIRGAP && tags.contains(SignerTag.COLDCARD) -> R.drawable.ic_coldcard_small
        type == HARDWARE && tags.contains(SignerTag.COLDCARD) -> R.drawable.ic_coldcard_small
        type == HARDWARE && tags.contains(SignerTag.JADE) -> R.drawable.ic_air_gapped_jade
        type == HARDWARE && tags.contains(SignerTag.TREZOR) -> R.drawable.ic_trezor_hardware
        type == HARDWARE && tags.contains(SignerTag.LEDGER) -> R.drawable.ic_ledger_hardware
        type == HARDWARE && tags.contains(SignerTag.BITBOX) -> R.drawable.ic_bitbox_hardware
        type == AIRGAP -> R.drawable.ic_air_gapped_other
        type == COLDCARD_NFC -> R.drawable.ic_coldcard_small
        type == SOFTWARE -> R.drawable.ic_logo_dark_small
        type == HARDWARE -> R.drawable.ic_signer_type_wired
        type == FOREIGN_SOFTWARE -> R.drawable.ic_logo_dark_small
        type == NFC -> R.drawable.ic_nfc_card
        type.isPlatformKey -> R.drawable.ic_server_key_dark
        type == PORTAL_NFC -> R.drawable.ic_portal_nfc
        type == SATOCHIP_NFC -> R.drawable.ic_satochip
        else -> R.drawable.ic_unknown_key
    }
}

fun SignerModel.toReadableDrawable(context: Context, isPrimaryKey: Boolean = false) =
    ContextCompat.getDrawable(
        context,
        toReadableDrawableResId(type, tags, isPrimaryKey)
    ) ?: throw NullPointerException("Nunchuk can not get drawable")

fun SignerModel.toReadableDrawableResId(isPrimaryKey: Boolean = false): Int {
    return toReadableDrawableResId(type, tags, isPrimaryKey)
}

fun SingleSigner.toReadableDrawableResId(isPrimaryKey: Boolean = false): Int {
    return toReadableDrawableResId(type, tags, isPrimaryKey)
}

fun MasterSigner.toReadableDrawableResId(isPrimaryKey: Boolean = false): Int {
    return toReadableDrawableResId(type, tags, isPrimaryKey)
}

val SignerTag.isAirgapTag: Boolean
    get() = this == SignerTag.JADE || this == SignerTag.SEEDSIGNER || this == SignerTag.PASSPORT || this == SignerTag.KEYSTONE || this == SignerTag.KRUX

/**
 * Hardware signers that have an in-app add-key flow (Trezor via companion app, Ledger and
 * BitBox via BLE/USB) rather than being desktop-only. Used to enable/route these tags in the
 * standalone add-key flow.
 */
val SignerTag?.isInAppHardwareTag: Boolean
    get() = this == SignerTag.TREZOR || this == SignerTag.LEDGER || this == SignerTag.BITBOX

/** Ledger, paired in-app over BLE/USB; signs messages and PSBTs through [LedgerSheet]. */
val SignerModel.isLedger: Boolean
    get() = type == HARDWARE && tags.contains(SignerTag.LEDGER)

/** BitBox, paired in-app over BLE/USB; signs messages and PSBTs through [BitBoxSheet]. */
val SignerModel.isBitBox: Boolean
    get() = type == HARDWARE && tags.contains(SignerTag.BITBOX)

/** Trezor; signs out of the app through a Trezor Suite deeplink and its callback. */
val SignerModel.isTrezor: Boolean
    get() = type == HARDWARE && tags.contains(SignerTag.TREZOR)

val SignerTag?.formattedName: String
    get() = when (this) {
        SignerTag.TREZOR -> "Trezor"
        SignerTag.LEDGER -> "Ledger"
        SignerTag.BITBOX -> "BitBox"
        SignerTag.JADE -> "Jade"
        SignerTag.SEEDSIGNER -> "Seed"
        SignerTag.PASSPORT -> "Passport"
        SignerTag.KEYSTONE -> "Keystone"
        SignerTag.KRUX -> "Krux"
        SignerTag.COLDCARD -> COLDCARD_DEFAULT_KEY_NAME
        else -> "Hardware Key"
    }

/**
 * Next free key name for [baseName] against the names already in the app: "Ledger", then
 * "Ledger 2", "Ledger 3"… Matching is case-insensitive.
 *
 * Name-based rather than counting signers by [SignerType]: the in-app hardware keys (Ledger,
 * Trezor, BitBox) all share [SignerType.HARDWARE], so counting by type would push a first
 * Ledger to "Ledger 2" just because a Trezor is already there.
 */
fun generateUniqueSignerName(baseName: String, existingNames: Collection<String>): String {
    val base = baseName.trim()
    if (base.isEmpty()) return base
    val taken = existingNames.mapTo(mutableSetOf()) { it.trim().lowercase() }
    if (base.lowercase() !in taken) return base
    var index = 2
    while ("$base $index".lowercase() in taken) index++
    return "$base $index"
}

val SignerType.canSign: Boolean
    get() = !this.isPlatformKey && this != UNKNOWN

fun SingleSigner.isIdentical(other: SingleSigner): Boolean {
    return this.masterFingerprint == other.masterFingerprint &&
            this.derivationPath == other.derivationPath
}

fun SignerModel.isIdentical(other: SignerModel): Boolean {
    return this.fingerPrint == other.fingerPrint &&
            this.derivationPath == other.derivationPath
}

