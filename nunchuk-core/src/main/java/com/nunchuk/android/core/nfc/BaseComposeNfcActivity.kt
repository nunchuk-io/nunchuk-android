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

import android.app.Dialog
import android.content.Intent
import android.nfc.NdefRecord
import android.nfc.Tag
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nunchuk.android.core.R
import com.nunchuk.android.core.satochip.ui.SatochipScanShortcut
import com.nunchuk.android.core.base.BaseComposeShareSaveFileActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.EXTRA_REQUEST_NFC_CODE
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.EXTRA_SCAN_PROMPT_SHOWING
import com.nunchuk.android.core.util.isValidCvc
import com.nunchuk.android.widget.NCInfoDialog
import com.nunchuk.android.widget.NCInputDialog
import com.nunchuk.android.widget.NUMBER_TYPE
import kotlinx.coroutines.launch
import java.util.Optional
import javax.inject.Inject

abstract class BaseComposeNfcActivity : BaseComposeShareSaveFileActivity(), NfcActionListener {
    protected val nfcViewModel: NfcViewModel by viewModels()
    private var requestCode: Int = 0

    /** Extra action of the Satochip scan prompt, when the build type binds one. */
    @Inject
    lateinit var satochipScanShortcut: Optional<SatochipScanShortcut>

    private val nfcDiscovery: NfcDiscoveryDelegate by lazy(LazyThreadSafetyMode.NONE) {
        NfcDiscoveryDelegate(this, ::onNfcTagDiscovered)
    }

    private val nfcUnsupportedDialog: Dialog by lazy(LazyThreadSafetyMode.NONE) {
        NCInfoDialog(this).init(
            title = getString(R.string.nc_no_nfc_title),
            message = getString(R.string.no_nfc_message)
        )
    }

    private val requestEnableNfc =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (nfcDiscovery.isEnabled) {
                askToScan()
            }
        }

    private val satochipScan by lazy(LazyThreadSafetyMode.NONE) {
        SatochipScanDialogDelegate(
            activity = this,
            controller = { nfcViewModel.satochip },
            scanDialog = { askScanNfcDialog },
            startScan = { startNfcFlow(it, "") },
        )
    }

    private val askScanNfcDialogLazy = lazy(LazyThreadSafetyMode.NONE) {
        NfcScanDialog(this).apply {
            // Re-arming here would drop the tag this dismissal was triggered by.
            setOnDismissListener {
                nfcDiscovery.updateRequestCode(0)
                satochipScan.onScanDialogDismissed()
            }
        }
    }
    private val askScanNfcDialog: NfcScanDialog by askScanNfcDialogLazy

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            requestCode = savedInstanceState.getInt(EXTRA_REQUEST_NFC_CODE, 0)
            if (savedInstanceState.getBoolean(EXTRA_SCAN_PROMPT_SHOWING) && requestCode != 0) {
                // Recreated (rotation, fold, resize) while waiting for a tap: ask again.
                window.decorView.post { askToScan() }
            }
        }
        observer()
        satochipScan.observe()
    }

    // The one-argument overload: the PersistableBundle one only runs for persistableMode activities,
    // so requestCode was never saved.
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(EXTRA_REQUEST_NFC_CODE, requestCode)
        outState.putBoolean(EXTRA_SCAN_PROMPT_SHOWING, isScanPromptShowing())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (askScanNfcDialogLazy.isInitialized()) {
            // Recreated, not cancelled: the dismiss listener would reset requestCode and drop a
            // pending Satochip command. The prompt is shown again after recreation.
            if (isChangingConfigurations) askScanNfcDialog.setOnDismissListener(null)
            askScanNfcDialog.dismiss()
        }
        super.onDestroy()
    }

    private fun isScanPromptShowing() =
        askScanNfcDialogLazy.isInitialized() && askScanNfcDialog.isShowing && !satochipScan.isCommandRunning

    private fun observer() {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                nfcViewModel.event.collect {
                    when (it) {
                        NfcState.WrongCvc -> handleWrongCvc()
                        NfcState.LimitCvcInput -> handleLimitCvcInput()
                    }
                    nfcViewModel.clearEvent()
                }
            }
        }
    }

    private fun handleLimitCvcInput() {
        if (shouldShowInputCvcFirst(requestCode)) {
            showInputCvcDialog(
                errorMessage = getString(R.string.nc_incorrect_cvc_please_try_again),
                descMessage = getString(R.string.nc_cvc_incorrect_3_times)
            )
        } else {
            NCInfoDialog(this).showDialog(message = getString(R.string.nc_cvc_incorrect_3_times))
        }
    }

    private fun handleWrongCvc() {
        if (shouldShowInputCvcFirst(requestCode)) {
            showInputCvcDialog(errorMessage = getString(R.string.nc_incorrect_cvc_please_try_again))
        }
    }

    override fun onResume() {
        super.onResume()
        // Armed with 0 when idle, so tags are not dispatched to other apps.
        nfcDiscovery.arm(if (askScanNfcDialog.isShowing && !satochipScan.isCommandRunning) requestCode else 0)
    }

    override fun onPause() {
        nfcDiscovery.disarm()
        super.onPause()
    }

    override fun startNfcFlow(requestCode: Int, description: String) {
        this.requestCode = requestCode
        // A scan shortcut completes Satochip scans without the reader, so it needs no NFC.
        val hasShortcut = scanShortcutFor(requestCode) != null
        if (!nfcDiscovery.isSupported && !hasShortcut) {
            nfcUnsupportedDialog.show()
            return
        }
        if (nfcDiscovery.isEnabled || hasShortcut) {
            if (shouldShowInputCvcFirst(requestCode)) {
                showInputCvcDialog(descMessage = description)
            } else {
                askToScan()
            }
        } else {
            navigateTurnOnNfc()
        }
    }

    private fun askToScan() {
        // Not in an onShow listener: that would not fire when the dialog is already visible.
        nfcDiscovery.arm(requestCode)
        if (isMk4Request(requestCode)) {
            askScanNfcDialog.update(
                message = getString(R.string.nc_hold_device_near_the_coldcard),
                hint = getMk4Hint(this, requestCode)
            )
        } else if (isSatochipRequest(requestCode)) {
            askScanNfcDialog.update(message = getString(R.string.nc_satochip_hold_near_nfc))
        } else {
            askScanNfcDialog.update(message = getString(R.string.nc_hold_your_device_near_the_nfc))
        }
        val shortcut = scanShortcutFor(requestCode)
        val scanRequestCode = requestCode
        askScanNfcDialog.setExtraAction(shortcut?.label(this)) {
            shortcut?.onClick(this) { tag ->
                if (askScanNfcDialog.isShowing && !satochipScan.isCommandRunning) {
                    onNfcTagDiscovered(scanRequestCode, tag, emptyList())
                }
            }
        }
        askScanNfcDialog.show()
    }

    private fun scanShortcutFor(requestCode: Int): SatochipScanShortcut? =
        satochipScanShortcut.orElse(null)?.takeIf { isSatochipRequest(requestCode) }

    private fun navigateTurnOnNfc() {
        requestEnableNfc.launch(Intent(this, TurnOnNfcActivity::class.java))
    }

    private fun onNfcTagDiscovered(requestCode: Int, tag: Tag, records: List<NdefRecord>) {
        if (satochipScan.onTagDiscovered(requestCode)) {
            // One card per command; the dialog stays up to show the progress.
            nfcDiscovery.updateRequestCode(0)
        } else {
            askScanNfcDialog.dismiss()
        }
        nfcViewModel.updateNfcScanInfo(requestCode, tag, records)
    }

    private fun showInputCvcDialog(errorMessage: String? = null, descMessage: String? = null) {
        NCInputDialog(this)
            .showDialog(
                title = getString(R.string.nc_enter_pin),
                onConfirmed = { cvc ->
                    if (cvc.isValidCvc()) {
                        nfcViewModel.updateInputCvc(cvc)
                        askToScan()
                    } else {
                        showInputCvcDialog(errorMessage = getString(R.string.nc_required_minimum_6_characters))
                    }
                },
                isMaskedInput = true,
                errorMessage = errorMessage,
                descMessage = descMessage,
                inputType = NUMBER_TYPE
            ).show()
    }

    protected fun isNfcIntent(intent: Intent) = isNfcTagIntent(intent)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        nfcDiscovery.handleIntent(intent)
    }
}