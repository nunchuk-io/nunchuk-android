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

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.nunchuk.android.core.base.BaseActivity
import com.nunchuk.android.core.matrix.MatrixEvenBus
import com.nunchuk.android.core.matrix.MatrixEvent
import com.nunchuk.android.core.matrix.MatrixEventListener
import com.nunchuk.android.core.profile.UserDeviceResponse
import com.nunchuk.android.settings.R
import com.nunchuk.android.settings.databinding.ActivityUserDevicesBinding
import com.nunchuk.android.widget.NCToastMessage
import com.nunchuk.android.widget.NCWarningDialog
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class UserDevicesActivity : BaseActivity<ActivityUserDevicesBinding>() {

    private val viewModel: UserDevicesViewModel by viewModels()

    private lateinit var adapter: UserDevicesAdapter


    // A recovered Matrix session can change which row is this phone (API ID -> Matrix ID), so reload.
    private val matrixEventListener: MatrixEventListener = {
        if (it is MatrixEvent.SignedInEvent) {
            runOnUiThread { viewModel.getUserDevices() }
        }
    }

    override fun initializeBinding() = ActivityUserDevicesBinding.inflate(layoutInflater).also {
        enableEdgeToEdge()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setupViews()
        setupDate()
        observeEvent()
        supportFragmentManager.setFragmentResultListener(ModifyUserDeviceBottomSheet.REQUEST_KEY, this) { _, bundle ->
            val device = ModifyUserDeviceBottomSheet.deviceFrom(bundle) ?: return@setFragmentResultListener
            when (ModifyUserDeviceBottomSheet.optionFrom(bundle)) {
                ModifyDeviceOption.MarkCompromise -> showConfirmDialogCompromise(device)
                ModifyDeviceOption.SignOut -> showConfirmDialogSignOut(device)
                null -> Unit
            }
        }
        MatrixEvenBus.instance.subscribe(matrixEventListener)
    }

    override fun onDestroy() {
        MatrixEvenBus.instance.unsubscribe(matrixEventListener)
        super.onDestroy()
    }

    private fun setupDate() {
        viewModel.getUserDevices()
    }

    private fun observeEvent() {
        viewModel.state.observe(this, ::handleState)
        viewModel.event.observe(this, ::handleEvent)
    }

    private fun handleEvent(event: UserDeviceEvent) {
        when (event) {
            is UserDeviceEvent.Loading -> if (event.loading) {
                showLoading(true)
            } else {
                hideLoading()
            }
            is UserDeviceEvent.DeleteDevicesSuccessEvent -> {
                hideLoading()
                NCToastMessage(this).showMessage(
                    message = getString(R.string.nc_text_device_deleted_msg, event.device.name),
                    icon = R.drawable.ic_check_circle_outline
                )
                viewModel.getUserDevices()
            }
            is UserDeviceEvent.CompromisedDevicesSuccessEvent -> {
                hideLoading()
                NCToastMessage(this).showMessage(
                    message = getString(R.string.nc_text_device_compromised_msg, event.device.name),
                    icon = R.drawable.ic_check_circle_outline
                )
                viewModel.getUserDevices()
            }
            UserDeviceEvent.GetDevicesErrorEvent -> {
                NCToastMessage(this).showMessage(
                    message = getString(R.string.nc_text_error_get_devices),
                    icon = R.drawable.ic_check_circle_outline
                )
            }
            UserDeviceEvent.SignOutAllSuccessEvent -> {
                hideLoading()
                NCToastMessage(this).showMessage(
                    message = getString(R.string.nc_text_signd_out_devices),
                    icon = R.drawable.ic_check_circle_outline
                )
                viewModel.getUserDevices()
            }
        }
    }

    private fun handleState(state: UserDeviceState) {
        adapter.items = state.devices
    }

    private fun setupViews() {
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.signOutAll.setOnClickListener { signOutAllDevices(viewModel.getCurrentDeviceList()) }
        adapter = UserDevicesAdapter { device ->
            ModifyUserDeviceBottomSheet.show(
                fragmentManager = supportFragmentManager,
                device = device
            )
        }
        binding.rcUserDevices.layoutManager =
            LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        binding.rcUserDevices.adapter = adapter

    }

    private fun showConfirmDialogSignOut(device: UserDeviceResponse) {

        NCWarningDialog(this).showDialog(
            title = getString(R.string.nc_confirmation),
            message = getString(R.string.nc_txt_dialog_sign_out_message, device.name),
            onYesClick = { viewModel.deleteDevices(listOf(device)) }
        )

    }

    private fun showConfirmDialogCompromise(device: UserDeviceResponse) {
        NCWarningDialog(this).showDialog(
            title = getString(R.string.nc_confirmation),
            message = getString(R.string.nc_txt_dialog_compromised_message, device.name),
            onYesClick = { viewModel.markCompromised(listOf(device)) }
        )
    }

    private fun signOutAllDevices(devices: List<UserDeviceResponse>) {
        if (devices.isEmpty()) {
            return
        }
        NCWarningDialog(this).showDialog(
            title = getString(R.string.nc_confirmation),
            message = getString(R.string.nc_txt_dialog_sign_out_all_message),
            onYesClick = { viewModel.deleteDevices(devices) }
        )
    }

    companion object {

        fun start(activityContext: Context) {
            activityContext.startActivity(Intent(activityContext, UserDevicesActivity::class.java))
        }

    }
}