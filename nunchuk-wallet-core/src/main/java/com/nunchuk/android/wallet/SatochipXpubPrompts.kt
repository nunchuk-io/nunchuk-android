package com.nunchuk.android.wallet

import android.app.Activity
import android.nfc.tech.IsoDep
import androidx.appcompat.app.AppCompatActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity.Companion.REQUEST_SATOCHIP_TOP_UP
import com.nunchuk.android.core.nfc.NfcViewModel
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.widget.NCInfoDialog
import com.nunchuk.android.widget.NCWarningDialog
import kotlinx.coroutines.flow.filter
import com.nunchuk.android.core.R as CoreR

/**
 * The existing "New XPUB needed" prompt for a Satochip key; OK asks for the card PIN and scans
 * ([REQUEST_SATOCHIP_TOP_UP]), Cancel leaves the selection as it was.
 */
fun Activity.showSatochipXpubPrompt(nfcViewModel: NfcViewModel, onCancel: () -> Unit = {}) {
    NCWarningDialog(this).showDialog(
        title = getString(CoreR.string.nc_text_info),
        message = getString(CoreR.string.nc_new_xpub_need),
        btnYes = getString(CoreR.string.nc_ok),
        btnNo = getString(CoreR.string.nc_cancel),
        onYesClick = { nfcViewModel.satochip.start(REQUEST_SATOCHIP_TOP_UP) },
        onNoClick = onCancel,
    )
}

/** The card can't do this Taproot wallet type; the key stays unselected. */
fun Activity.showSatochipWalletNotSupported(multisig: Boolean) {
    NCInfoDialog(this).showDialog(
        title = getString(
            if (multisig) CoreR.string.nc_satochip_taproot_multisig_not_supported
            else CoreR.string.nc_satochip_taproot_not_supported
        ),
        message = getString(
            if (multisig) CoreR.string.nc_satochip_taproot_multisig_not_supported_desc
            else CoreR.string.nc_satochip_taproot_not_supported_desc
        ),
        btnYes = getString(CoreR.string.nc_satochip_choose_another_key),
    )
}

/** Runs the Satochip scans of the "New XPUB needed" prompt through [viewModel]. */
fun AppCompatActivity.observeSatochipXpubScan(nfcViewModel: NfcViewModel, viewModel: ConfigureWalletViewModel) =
    observeSatochipXpubScan(nfcViewModel) { viewModel.getSatochipXpub(it, nfcViewModel.satochip) }

/** Hands each Satochip scan of the "New XPUB needed" prompt to [onScan]. */
fun AppCompatActivity.observeSatochipXpubScan(nfcViewModel: NfcViewModel, onScan: (IsoDep) -> Unit) {
    flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == REQUEST_SATOCHIP_TOP_UP }) {
        nfcViewModel.clearScanInfo()
        val isoDep = IsoDep.get(it.tag)
        if (isoDep == null) {
            nfcViewModel.satochip.onFailure(SatochipException.NotSatochip())
        } else {
            onScan(isoDep)
        }
    }
}
