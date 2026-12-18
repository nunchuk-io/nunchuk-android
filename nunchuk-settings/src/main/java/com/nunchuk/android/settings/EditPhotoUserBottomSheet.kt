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

package com.nunchuk.android.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import com.nunchuk.android.core.base.BaseBottomSheet
import com.nunchuk.android.settings.databinding.BottomSheetEditUserPhotoBinding

internal class EditPhotoUserBottomSheet : BaseBottomSheet<BottomSheetEditUserPhotoBinding>() {

    override fun initializeBinding(inflater: LayoutInflater, container: ViewGroup?): BottomSheetEditUserPhotoBinding {
        return BottomSheetEditUserPhotoBinding.inflate(inflater, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupViews()
    }

    private fun setupViews() {
        binding.btnChooseAlbum.setOnClickListener { onSaveClicked(EditPhotoOption.SelectAlbum) }
        binding.btnTakePhoto.setOnClickListener { onSaveClicked(EditPhotoOption.TakePhoto) }
        binding.btnRemovePhoto.setOnClickListener { onSaveClicked(EditPhotoOption.RemovePhoto) }
        binding.btnRemovePhoto.isVisible = requireArguments().getBoolean(EXTRA_HAS_AVATAR, false)
    }

    private fun onSaveClicked(option: EditPhotoOption) {
        val optionKey = when (option) {
            EditPhotoOption.SelectAlbum -> OPTION_SELECT_ALBUM
            EditPhotoOption.TakePhoto -> OPTION_TAKE_PHOTO
            EditPhotoOption.RemovePhoto -> OPTION_REMOVE_PHOTO
        }
        setFragmentResult(REQUEST_KEY, bundleOf(EXTRA_OPTION to optionKey))
        dismiss()
    }

    companion object {
        private const val TAG = "WalletUpdateBottomSheet"
        private const val EXTRA_HAS_AVATAR = "_a"
        const val REQUEST_KEY = "EditPhotoUserBottomSheet"
        private const val EXTRA_OPTION = "EXTRA_OPTION"
        private const val OPTION_SELECT_ALBUM = "SELECT_ALBUM"
        private const val OPTION_TAKE_PHOTO = "TAKE_PHOTO"
        private const val OPTION_REMOVE_PHOTO = "REMOVE_PHOTO"

        fun optionFrom(bundle: Bundle): EditPhotoOption? = when (bundle.getString(EXTRA_OPTION)) {
            OPTION_SELECT_ALBUM -> EditPhotoOption.SelectAlbum
            OPTION_TAKE_PHOTO -> EditPhotoOption.TakePhoto
            OPTION_REMOVE_PHOTO -> EditPhotoOption.RemovePhoto
            else -> null
        }

        fun show(fragmentManager: FragmentManager, hasAvatar: Boolean): EditPhotoUserBottomSheet {
            return EditPhotoUserBottomSheet().apply {
                arguments = bundleOf(EXTRA_HAS_AVATAR to hasAvatar)
                show(fragmentManager, TAG)
            }
        }
    }
}

sealed class EditPhotoOption {
    object SelectAlbum : EditPhotoOption()
    object TakePhoto : EditPhotoOption()
    object RemovePhoto : EditPhotoOption()
}


