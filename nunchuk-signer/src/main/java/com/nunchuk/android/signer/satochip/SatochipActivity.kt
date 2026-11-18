package com.nunchuk.android.signer.satochip

import android.content.Context
import android.content.Intent
import android.nfc.tech.IsoDep
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.core.nfc.BaseComposeNfcActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcDialogs
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filter

/**
 * Adds a Satochip card as a key: intro → status scan → (PIN → key scan) → name / Key Info /
 * "change key type?". Card I/O follows the Satochip NFC convention: `nfcViewModel.satochip`
 * drives the PIN dialog and the scan, and the scanned tag is handed to [SatochipViewModel].
 */
@AndroidEntryPoint
class SatochipActivity : BaseComposeNfcActivity() {
    private val viewModel: SatochipViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val navController = rememberNavController()
            val state by viewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                viewModel.event.collect { event ->
                    when (event) {
                        SatochipEvent.RequestKeyScan ->
                            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_ADD_KEY)
                        SatochipEvent.OpenSetupPin -> navController.navigateToSatochipSetupPending(needsPin = true)
                        SatochipEvent.OpenSeedSource -> navController.navigateToSatochipSetupPending(needsPin = false)
                        is SatochipEvent.OpenName -> navController.navigateToSatochipName(event.defaultName)
                        is SatochipEvent.OpenKeyInfo -> {
                            navigator.openSignerInfoScreen(
                                activityContext = this@SatochipActivity,
                                isMasterSigner = true,
                                id = event.signer.id,
                                masterFingerprint = event.signer.device.masterFingerprint,
                                name = event.signer.name,
                                type = event.signer.type,
                                justAdded = event.justAdded,
                            )
                            finish()
                        }
                        is SatochipEvent.ReturnSigner -> {
                            setResult(RESULT_OK, Intent().putExtra(GlobalResultKey.EXTRA_SIGNER, event.signer))
                            finish()
                        }
                        SatochipEvent.Close -> finish()
                        is SatochipEvent.Error ->
                            NCToastMessage(this@SatochipActivity).showError(event.message.orUnknownError())
                        is SatochipEvent.ErrorRes ->
                            NCToastMessage(this@SatochipActivity).showError(getString(event.messageRes))
                    }
                }
            }

            LaunchedEffect(Unit) { viewModel.routeScannedStatus() }

            NunchukTheme {
                NavHost(navController = navController, startDestination = SatochipIntroRoute) {
                    satochipIntro(
                        onBack = ::finish,
                        onContinue = {
                            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_STATUS, requirePin = false)
                        },
                    )
                    satochipSetupPending(onClose = ::finish)
                    satochipName(
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onContinue = viewModel::saveName,
                    )
                }

                SatochipNfcDialogs(nfcViewModel.satochip)

                state.typeChange?.let { typeChange ->
                    SatochipTypeChangeDialog(
                        typeChange = typeChange,
                        onYes = viewModel::confirmTypeChange,
                        onNo = viewModel::cancelTypeChange,
                    )
                }

                if (state.isLoading) {
                    NcLoadingDialog()
                }
            }
        }
        observeScans()
    }

    private fun observeScans() {
        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_SATOCHIP_STATUS }) {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            if (isoDep == null) {
                nfcViewModel.satochip.onFailure(SatochipException.NotSatochip())
            } else {
                viewModel.onStatusScanned(isoDep, nfcViewModel.satochip)
            }
        }
        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_SATOCHIP_ADD_KEY }) {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            if (isoDep == null) {
                nfcViewModel.satochip.onFailure(SatochipException.NotSatochip())
            } else {
                viewModel.onKeyScanned(isoDep, nfcViewModel.satochip)
            }
        }
    }

    companion object {
        fun buildIntent(activity: Context, args: SatochipArgs): Intent =
            args.putTo(Intent(activity, SatochipActivity::class.java))
    }
}
