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

package com.nunchuk.android.messages.components.detail

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import com.nunchuk.android.core.base.BaseBottomSheet
import com.nunchuk.android.messages.databinding.BottomSheetSelectMessageBinding

internal class EditPhotoUserBottomSheet : BaseBottomSheet<BottomSheetSelectMessageBinding>() {

    override fun initializeBinding(inflater: LayoutInflater, container: ViewGroup?): BottomSheetSelectMessageBinding {
        return BottomSheetSelectMessageBinding.inflate(inflater, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupViews()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        onActionClicked(SelectMessageOption.Dismiss)
    }

    private fun setupViews() {
        binding.btnSelect.setOnClickListener { onActionClicked(SelectMessageOption.Select) }
        binding.btnCopy.setOnClickListener { onActionClicked(SelectMessageOption.Copy) }
    }

    private fun onActionClicked(option: SelectMessageOption) {
        val optionKey = when (option) {
            SelectMessageOption.Select -> OPTION_SELECT
            SelectMessageOption.Copy -> OPTION_COPY
            SelectMessageOption.Dismiss -> OPTION_DISMISS
        }
        setFragmentResult(REQUEST_KEY, Bundle(requireArguments()).apply { putString(EXTRA_OPTION, optionKey) })
        dismiss()
    }

    companion object {
        private const val TAG = "WalletUpdateBottomSheet"
        const val REQUEST_KEY = "SelectMessageBottomSheet"
        const val EXTRA_OPTION = "EXTRA_OPTION"
        const val EXTRA_MESSAGE_CONTENT = "EXTRA_MESSAGE_CONTENT"
        const val EXTRA_POSITION = "EXTRA_POSITION"
        private const val OPTION_SELECT = "SELECT"
        private const val OPTION_COPY = "COPY"
        private const val OPTION_DISMISS = "DISMISS"

        /** [messageContent] and [position] come back in the result bundle with the picked option. */
        fun show(fragmentManager: FragmentManager, messageContent: String, position: Int): EditPhotoUserBottomSheet {
            return EditPhotoUserBottomSheet().apply {
                arguments = bundleOf(EXTRA_MESSAGE_CONTENT to messageContent, EXTRA_POSITION to position)
                show(fragmentManager, TAG)
            }
        }

        fun optionFrom(bundle: Bundle): SelectMessageOption? = when (bundle.getString(EXTRA_OPTION)) {
            OPTION_SELECT -> SelectMessageOption.Select
            OPTION_COPY -> SelectMessageOption.Copy
            OPTION_DISMISS -> SelectMessageOption.Dismiss
            else -> null
        }
    }
}

sealed class SelectMessageOption {
    object Select : SelectMessageOption()
    object Copy : SelectMessageOption()
    object Dismiss : SelectMessageOption()
}


