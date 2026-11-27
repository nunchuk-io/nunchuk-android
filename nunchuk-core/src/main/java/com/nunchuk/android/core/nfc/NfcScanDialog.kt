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

import android.app.Activity
import android.app.Dialog
import android.view.LayoutInflater
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Window
import androidx.core.view.isVisible
import com.nunchuk.android.core.R
import com.nunchuk.android.core.databinding.NfcScanDialogBinding
import javax.inject.Inject

class NfcScanDialog @Inject constructor(activity: Activity) : Dialog(activity) {
    val binding = NfcScanDialogBinding.inflate(LayoutInflater.from(activity))

    init {
        window?.setBackgroundDrawableResource(android.R.color.transparent)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCancelable(false)
        setCanceledOnTouchOutside(false)
        setContentView(binding.root)

        binding.btnCancel.setOnClickListener {
            dismiss()
        }
        window?.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    fun update(message: String, hint: String = "") {
        binding.btnCancel.isVisible = true
        binding.hint.isVisible = hint.isNotEmpty()
        binding.hint.text = hint
        binding.message.text = message
    }

    /** An extra action under Cancel, or none when [label] is null. Hidden again by [updateProgress]. */
    fun setExtraAction(label: String?, onClick: () -> Unit = {}) {
        binding.btnExtra.isVisible = label != null
        binding.btnExtra.text = label
        binding.btnExtra.setOnClickListener { onClick() }
    }

    /**
     * Satochip: the card is being read; [percent] is 0–100. A running command cannot be stopped,
     * so Cancel is hidden until the dialog is dismissed by the end of the command.
     */
    fun updateProgress(percent: Int) {
        update(message = context.getString(R.string.nc_satochip_command_in_progress, percent))
        binding.btnCancel.isVisible = false
        binding.btnExtra.isVisible = false
    }
}