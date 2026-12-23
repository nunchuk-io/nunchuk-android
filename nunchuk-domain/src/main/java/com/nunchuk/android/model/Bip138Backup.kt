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

package com.nunchuk.android.model

import java.io.File
import kotlin.io.encoding.Base64

/** The two on-disk forms of a BIP-138 encrypted descriptor: raw bytes (`.bip138`) and Base64 text (`.txt`). */
object Bip138Backup {
    const val FILE_EXTENSION = "bip138"

    private const val MAGIC = "BIP138"
    private const val MAX_FILE_SIZE = 1024 * 1024L

    /** The Base64 text the native SDK expects, or null when [file] is not a BIP-138 backup. */
    fun read(file: File): String? =
        if (file.length() > MAX_FILE_SIZE) null else toBase64(file.readBytes())

    fun toBase64(content: ByteArray): String? {
        if (content.startsWithMagic()) return Base64.encode(content)
        val text = content.decodeToString().removePrefix("\uFEFF").filterNot { it.isWhitespace() }
        val decoded = runCatching { Base64.decode(text) }.getOrNull() ?: return null
        return text.takeIf { decoded.startsWithMagic() }
    }

    fun toBytes(base64: String): ByteArray = Base64.decode(base64)

    private fun ByteArray.startsWithMagic(): Boolean {
        val magic = MAGIC.encodeToByteArray()
        return size >= magic.size && magic.indices.all { this[it] == magic[it] }
    }
}
