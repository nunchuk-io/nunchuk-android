package com.nunchuk.android.signer.satochip

import android.content.Context
import android.content.Intent
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.core.nfc.BaseComposeNfcActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipFlow
import com.nunchuk.android.core.satochip.ui.SatochipNfcDialogs
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.signer.satochip.setup.SatochipSetupEvent
import com.nunchuk.android.signer.satochip.setup.SatochipSetupViewModel
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filter

/**
 * Adds a Satochip card as a key: intro → status scan → either (PIN → key scan) for a seeded card,
 * or the setup of a blank / unseeded card (PIN → seed → passphrase → init scan) → name / Key Info /
 * "change key type?". Card I/O follows the Satochip NFC convention: `nfcViewModel.satochip`
 * drives the PIN dialog and the scan, and the scanned tag is handed to [SatochipViewModel].
 * The setup data lives in [SatochipSetupViewModel] (memory only).
 */
@AndroidEntryPoint
class SatochipActivity : BaseComposeNfcActivity() {
    private val viewModel: SatochipViewModel by viewModels()
    private val setupViewModel: SatochipSetupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After process death the activity is restored with a new setup ViewModel, whose data is gone.
        // After a configuration change the ViewModel (and the data) is kept.
        val isNewSetupViewModel = setupViewModel.attach()
        val setupDataLostWithProcess = savedInstanceState != null && isNewSetupViewModel
        setContent {
            val navController = rememberNavController()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val setupState by setupViewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                viewModel.event.collect { event ->
                    when (event) {
                        SatochipEvent.RequestKeyScan ->
                            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_ADD_KEY)
                        SatochipEvent.OpenSetupPin -> navController.navigateToSatochipSetup(needsPin = true)
                        SatochipEvent.OpenSeedSource -> navController.navigateToSatochipSetup(needsPin = false)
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
                                // Re-scanning a card that is already a Satochip key lands here too.
                                customMessage = if (event.justAdded) "" else {
                                    getString(com.nunchuk.android.core.R.string.nc_error_add_same_key)
                                },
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

            LaunchedEffect(Unit) {
                setupViewModel.event.collect { event ->
                    when (event) {
                        SatochipSetupEvent.OpenSeedSource -> navController.navigate(SatochipSeedSourceRoute)
                        SatochipSetupEvent.OpenSeedLength -> navController.navigate(SatochipSeedLengthRoute)
                        SatochipSetupEvent.OpenBackup -> navController.navigate(SatochipBackupSeedRoute)
                        SatochipSetupEvent.OpenVerify -> navController.navigate(SatochipVerifySeedRoute)
                        SatochipSetupEvent.OpenImport -> navController.navigate(SatochipImportSeedRoute)
                        SatochipSetupEvent.OpenPassphrase -> navController.navigate(SatochipPassphraseRoute)
                        is SatochipSetupEvent.RequestInitScan ->
                            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_INIT, requirePin = event.requirePin)
                        SatochipSetupEvent.Restart -> restartSetup(navController)
                        is SatochipSetupEvent.Error ->
                            NCToastMessage(this@SatochipActivity).showError(event.message)
                        is SatochipSetupEvent.ErrorRes ->
                            NCToastMessage(this@SatochipActivity).showError(getString(event.messageRes))
                    }
                }
            }

            // No screenshots or recents thumbnail while the seed or the passphrase is on screen, including
            // while such a screen is still animating out (visible entries, not only the current one).
            LaunchedEffect(navController) {
                navController.visibleEntries.collect { entries ->
                    if (entries.any { it.destination.showsSecrets() }) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }

            LaunchedEffect(Unit) { viewModel.routeScannedStatus() }

            NunchukTheme {
                NavHost(
                    navController = navController,
                    startDestination = if (viewModel.args.flow == SatochipFlow.SETUP_RESUME) {
                        SatochipSeedSourceRoute
                    } else {
                        SatochipIntroRoute
                    },
                ) {
                    satochipIntro(
                        onBack = ::finish,
                        onContinue = {
                            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_STATUS, requirePin = false)
                        },
                    )
                    satochipSetup(
                        setupViewModel = setupViewModel,
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                    )
                    satochipName(
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onContinue = viewModel::saveName,
                    )
                }

                // The setup data is memory only: after process death, start the setup again.
                LaunchedEffect(Unit) {
                    if (setupDataLostWithProcess && setupDataLost(navController)) {
                        restartSetup(navController)
                    }
                }

                SatochipNfcDialogs(
                    nfcViewModel = nfcViewModel,
                    // The card is blank again: set it up from the PIN, in this screen.
                    onSetUpCard = {
                        setupViewModel.clear()
                        navController.navigateToSatochipSetup(needsPin = true)
                    },
                )

                state.typeChange?.let { typeChange ->
                    SatochipTypeChangeDialog(
                        typeChange = typeChange,
                        onYes = viewModel::confirmTypeChange,
                        onNo = viewModel::cancelTypeChange,
                    )
                }

                if (state.isLoading || setupState.isLoading) {
                    NcLoadingDialog()
                }
            }
        }
        observeScans()
    }

    private fun startedWithPin(navController: NavController): Boolean =
        runCatching { navController.getBackStackEntry<SatochipSetupPinRoute>() }.isSuccess

    private fun setupDataLost(navController: NavController): Boolean {
        val destination = navController.currentDestination ?: return false
        return destination.needsSetupData() ||
            (destination.hasRoute<SatochipSeedSourceRoute>() && startedWithPin(navController))
    }

    private fun restartSetup(navController: NavController) {
        setupViewModel.clear()
        navController.navigateToSatochipSetup(needsPin = startedWithPin(navController))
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
        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_SATOCHIP_INIT }) {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            val controller = nfcViewModel.satochip
            if (isoDep == null) {
                controller.onFailure(SatochipException.NotSatochip())
            } else {
                viewModel.onInitScanned(
                    isoDep = isoDep,
                    controller = controller,
                    request = setupViewModel.initRequest(cardPin = controller.pin),
                    onInitialized = setupViewModel::clear,
                )
            }
        }
    }

    companion object {
        fun buildIntent(activity: Context, args: SatochipArgs): Intent =
            args.putTo(Intent(activity, SatochipActivity::class.java))
    }
}
