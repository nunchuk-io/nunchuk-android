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

package com.nunchuk.android.settings.devices

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.setFragmentResult
import com.nunchuk.android.arch.args.FragmentArgs
import com.nunchuk.android.core.base.BaseBottomSheet
import com.nunchuk.android.core.profile.UserDeviceResponse
import com.nunchuk.android.core.util.getHtmlText
import com.nunchuk.android.settings.R
import com.nunchuk.android.settings.databinding.BottomSheetModifyUserDeviceBinding
import com.nunchuk.android.utils.serializable

internal class ModifyUserDeviceBottomSheet : BaseBottomSheet<BottomSheetModifyUserDeviceBinding>() {

    private val args: ModifyUserDeviceBottomSheetArgs by lazy { ModifyUserDeviceBottomSheetArgs.deserializeFrom(arguments) }

    override fun initializeBinding(inflater: LayoutInflater, container: ViewGroup?): BottomSheetModifyUserDeviceBinding {
        return BottomSheetModifyUserDeviceBinding.inflate(inflater, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupViews()
    }

    private fun setupViews() {
        binding.deviceInfo.text = args.deviceName
        binding.signOut.text = requireActivity().getHtmlText(R.string.nc_user_device_bottom_sheet_sign_out, args.deviceName)
        binding.markCompromise.text = requireActivity().getHtmlText(R.string.nc_user_device_bottom_sheet_mark_compromise, args.deviceName)
        binding.signOut.setOnClickListener { onSaveClicked(ModifyDeviceOption.SignOut) }
        binding.markCompromise.setOnClickListener { onSaveClicked(ModifyDeviceOption.MarkCompromise) }
    }

    private fun onSaveClicked(option: ModifyDeviceOption) {
        val optionKey = when (option) {
            ModifyDeviceOption.SignOut -> OPTION_SIGN_OUT
            ModifyDeviceOption.MarkCompromise -> OPTION_MARK_COMPROMISE
        }
        setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_OPTION to optionKey, EXTRA_DEVICE to requireArguments().serializable<UserDeviceResponse>(EXTRA_DEVICE))
        )
        dismiss()
    }

    companion object {
        private const val TAG = "ModifyUserDeviceBottomSheet.kt"
        const val REQUEST_KEY = "ModifyUserDeviceBottomSheet"
        private const val EXTRA_OPTION = "EXTRA_OPTION"
        private const val EXTRA_DEVICE = "EXTRA_DEVICE"
        private const val OPTION_SIGN_OUT = "SIGN_OUT"
        private const val OPTION_MARK_COMPROMISE = "MARK_COMPROMISE"

        private fun newInstance(device: UserDeviceResponse) = ModifyUserDeviceBottomSheet().apply {
            arguments = ModifyUserDeviceBottomSheetArgs(device.name.orEmpty()).buildBundle().apply {
                putSerializable(EXTRA_DEVICE, device)
            }
        }

        fun show(fragmentManager: FragmentManager, device: UserDeviceResponse): ModifyUserDeviceBottomSheet {
            return newInstance(device).apply { show(fragmentManager, TAG) }
        }

        fun optionFrom(bundle: Bundle): ModifyDeviceOption? = when (bundle.getString(EXTRA_OPTION)) {
            OPTION_SIGN_OUT -> ModifyDeviceOption.SignOut
            OPTION_MARK_COMPROMISE -> ModifyDeviceOption.MarkCompromise
            else -> null
        }

        fun deviceFrom(bundle: Bundle): UserDeviceResponse? = bundle.serializable(EXTRA_DEVICE)

    }
}

sealed class ModifyDeviceOption {
    object SignOut : ModifyDeviceOption()
    object MarkCompromise : ModifyDeviceOption()
}

data class ModifyUserDeviceBottomSheetArgs(val deviceName: String) : FragmentArgs {

    override fun buildBundle() = Bundle().apply {
        putString(EXTRA_DEVICE_NAME, deviceName)
    }

    companion object {
        private const val EXTRA_DEVICE_NAME = "EXTRA_DEVICE_NAME"

        fun deserializeFrom(data: Bundle?) = ModifyUserDeviceBottomSheetArgs(
            data?.getString(EXTRA_DEVICE_NAME).orEmpty()
        )
    }
}