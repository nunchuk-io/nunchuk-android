package com.nunchuk.android.signer.bitbox

import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nunchuk.android.model.inheritance.RecoveredKey
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.core.base.BaseComposeActivity
import com.nunchuk.android.core.signer.hardwareDeviceSignerModel
import com.nunchuk.android.core.util.resolve
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.signer.R
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.ResultExistingKey
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale

/**
 * "Add key" flow for BitBox02, the BitBox counterpart of
 * [com.nunchuk.android.signer.ledger.LedgerActivity]. The device is driven in-app over BLE/USB;
 * [BitBoxViewModel] owns the transport ([com.nunchuk.android.core.bitbox.BitBoxController], on
 * the application context so it survives recreation) and runs the Confluence "Get XPUB" step: connect → initialize → getMasterFingerprint →
 * getExtendedPublicKey → create the signer.
 *
 * Two differences from Ledger, both from the BitBox protocol:
 * - **initialize comes first.** Every session starts with `initialize()`, whose result says
 *   whether the device is genuine, whether its firmware is usable, and whether it has been set
 *   up. Anything short of ready ends the flow on a hand-off screen (05B / 05C) — Nunchuk no
 *   longer carries device setup, per the 2026-08-21 design revision.
 * - **pairing may need confirming.** A first-time pairing surfaces a code to compare with the
 *   device; pairing data is stored per Nunchuk account/chain, so a known device skips it.
 *
 * Modes match Ledger: standalone (user picks wallet config, signer opens its info screen) and
 * membership (`isMembershipFlow`, config fixed to multisig / native segwit / [EXTRA_ACCOUNT_INDEX],
 * signer returned via [GlobalResultKey.EXTRA_SIGNER]). Claiming an inheritance key runs in the
 * membership mode too, with the intro's desktop row as the hand-off the claim used to be
 * hard-wired to.
 */
@AndroidEntryPoint
class BitBoxActivity : BaseComposeActivity() {

    // Owns the transport and the per-flow options read from the intent, so a connection survives
    // this activity being recreated (rotation, fold, resize).
    private val viewModel: BitBoxViewModel by viewModels()

    private val isMembershipFlow: Boolean get() = viewModel.isMembershipFlow

    /**
     * Set when the add-key was started from a flow that is building a wallet (the free group
     * wallet and the miniscript create-wallet screens). Those screens pick the key up over
     * [com.nunchuk.android.core.push.PushEvent.LocalUserSignerAdded], and key info's back button
     * returns to the wallet list — so showing it here drops the user out of the flow they were in.
     * The air-gap add-key screen skips the screen for the same reason.
     */
    private val isFromWalletFlow: Boolean by lazy {
        intent.getBooleanExtra(EXTRA_FROM_WALLET_FLOW, false)
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            viewModel.startScan()
        } else {
            viewModel.onPermissionsDenied()
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.startScan()
        } else {
            viewModel.onBluetoothStillOff()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            NunchukTheme {
                val navController = rememberNavController()
                val state by viewModel.state.collectAsStateWithLifecycle()
                val currentEntry by navController.currentBackStackEntryAsState()
                // Screens that report progress themselves: the picker spins its Connect button,
                // and confirm-pairing has the inline spinner beside "Confirm the code on your
                // BitBox". The modal below is for the steps that show nothing of their own.
                val hasInlineProgress = currentEntry?.destination?.let { destination ->
                    destination.hasRoute<BitBoxDeviceScanRoute>() ||
                        destination.hasRoute<BitBoxConfirmPairingRoute>()
                } == true

                LaunchedEffect(Unit) {
                    viewModel.event.collect { event ->
                        when (event) {
                            BitBoxScanEvent.DismissConfirmPairing -> navController.dismissConfirmPairing()

                            is BitBoxScanEvent.NavigateToConfirmPairing ->
                                // The controller shows a code once per session, but guard the
                                // destination anyway so a re-emit can't stack a second copy.
                                if (navController.currentDestination
                                        ?.hasRoute<BitBoxConfirmPairingRoute>() != true
                                ) {
                                    navController.navigateToBitBoxConfirmPairing()
                                }

                            BitBoxScanEvent.NavigateToBitBoxAppRequired -> {
                                navController.dismissConfirmPairing()
                                navController.navigateToBitBoxAppRequired()
                            }

                            BitBoxScanEvent.NavigateToAttestationWarning -> {
                                navController.dismissConfirmPairing()
                                navController.navigateToBitBoxAttestationWarning()
                            }

                            BitBoxScanEvent.NavigateToSetKeyName ->
                                if (navController.currentDestination?.route != bitBoxSetKeyNameRoute) {
                                    navController.navigateToBitBoxSetKeyName()
                                }

                            is BitBoxScanEvent.OpenSignerInfo -> {
                                val signer = event.signer
                                if (isMembershipFlow) {
                                    setResult(
                                        RESULT_OK,
                                        Intent().apply {
                                            putExtra(GlobalResultKey.EXTRA_SIGNER, signer)
                                        }
                                    )
                                } else if (!isFromWalletFlow) {
                                    navigator.openSignerInfoScreen(
                                        activityContext = this@BitBoxActivity,
                                        isMasterSigner = signer.hasMasterSigner,
                                        id = signer.masterFingerprint,
                                        masterFingerprint = signer.masterFingerprint,
                                        name = signer.name,
                                        type = signer.type,
                                        derivationPath = signer.derivationPath,
                                        justAdded = true,
                                    )
                                }
                                finish()
                            }

                            is BitBoxScanEvent.Verified -> returnVerifiedAccount(event.xfp, event.key)

                            is BitBoxScanEvent.MismatchedDevice -> returnMismatchedDevice(event.actualXfp)

                            BitBoxScanEvent.RequestEnableBluetooth -> {
                                runCatching {
                                    enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                }.onFailure {
                                    viewModel.onBluetoothStillOff()
                                }
                            }

                            is BitBoxScanEvent.Error -> {
                                navController.dismissConfirmPairing()
                                NCToastMessage(this@BitBoxActivity)
                                    .showError(event.message.resolve(this@BitBoxActivity))
                            }
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = BitBoxIntroRoute,
                ) {
                    bitBoxIntro(
                        onBack = { finish() },
                        // The prepare screen leads for both transports — settled on the thread
                        // (Trezor does this; Ledger shows it for Bluetooth only).
                        onAddViaBluetooth = {
                            viewModel.setTransport(isUsb = false)
                            navController.navigateToBitBoxInstruction(isUsb = false)
                        },
                        onAddViaUsb = {
                            viewModel.setTransport(isUsb = true)
                            navController.navigateToBitBoxInstruction(isUsb = true)
                        },
                        onAddViaDesktop = {
                            setResult(
                                RESULT_OK,
                                Intent().apply {
                                    putExtra(EXTRA_RESULT_ACTION, RESULT_ACTION_OPEN_DESKTOP_FLOW)
                                }
                            )
                            finish()
                        },
                        // Verifying a backup means reading this device; the desktop app can't
                        // stand in for it.
                        isAddViaDesktopEnabled = isMembershipFlow && !viewModel.isVerifyXfpOnly,
                    )
                    bitBoxInstruction(
                        onBack = { navController.popBackStack() },
                        onContinue = { isUsb ->
                            if (isMembershipFlow) {
                                // Config is fixed for membership wallets, so skip screen 03.
                                navController.navigateToBitBoxDeviceScan()
                                startScanForTransport(isUsb)
                            } else {
                                navController.navigateToBitBoxSelectWalletType(isUsb = isUsb)
                            }
                        },
                        hasSelectWalletTypeStep = !isMembershipFlow,
                    )
                    bitBoxSelectWalletType(
                        onBack = { navController.popBackStack() },
                        onContinue = { isUsb, isSingleSig, addressType, accountIndex ->
                            viewModel.setWalletConfig(
                                walletType = if (isSingleSig) WalletType.SINGLE_SIG else WalletType.MULTI_SIG,
                                addressType = addressType,
                                index = accountIndex,
                            )
                            navController.navigateToBitBoxDeviceScan()
                            startScanForTransport(isUsb)
                        },
                    )
                    bitBoxDeviceScan(
                        onBack = {
                            viewModel.closeConnection()
                            if (!navController.popBackStack()) finish()
                        },
                        isScanning = { state.isScanning },
                        devices = { state.devices },
                        selectedAddress = { state.selectedAddress },
                        statusText = { state.statusText?.resolve(this@BitBoxActivity).orEmpty() },
                        isProcessing = { state.isProcessing },
                        onRescan = { startScanForTransport(state.isUsbTransport) },
                        onRefreshUsb = { viewModel.refreshUsb() },
                        onSelectDevice = { device -> viewModel.selectDevice(device.id) },
                        // Every BitBox session opens with initialize(); the result decides whether
                        // the device is usable at all. No-op while a connection is in flight.
                        onConnect = { viewModel.connect() },
                    )
                    bitBoxConfirmPairing(
                        pairingCode = { state.pairingCode },
                        onBack = { navController.popBackStack() },
                        onConfirm = { accepted ->
                            navController.popBackStack()
                            viewModel.confirmPairing(accepted)
                        },
                    )
                    bitBoxAppRequired(
                        onBack = { navController.popBackStack() },
                        onOpenBitBoxApp = { openBitBoxApp() },
                        onScanAgain = {
                            // Back to the picker so a device prepared in the meantime is picked
                            // up without restarting the flow — over the transport the user chose,
                            // so a USB user isn't asked for the Bluetooth permission.
                            navController.popBackStack()
                            startScanForTransport(state.isUsbTransport)
                        },
                    )
                    bitBoxAttestationWarning(
                        onDisconnect = {
                            viewModel.closeConnection()
                            finish()
                        },
                    )
                    // Standalone add-key only: membership flows auto-name the key and never
                    // reach this step.
                    bitBoxSetKeyName(
                        defaultName = { state.defaultSignerName },
                        onBack = { navController.popBackStack() },
                        onContinue = { name -> viewModel.createBitBoxSigner(name) },
                    )
                }

                val pendingSigner = state.pendingSigner
                if (state.existingKeyType != null && pendingSigner != null) {
                    val fingerprint = pendingSigner.masterFingerprint.uppercase(Locale.getDefault())
                    val messageRes = if (state.existingKeyType == ResultExistingKey.Software) {
                        com.nunchuk.android.core.R.string.nc_existing_key_is_software_key_delete_key
                    } else {
                        com.nunchuk.android.core.R.string.nc_existing_key_change_key_type
                    }
                    NcConfirmationDialog(
                        title = stringResource(id = R.string.nc_info),
                        message = stringResource(id = messageRes, fingerprint),
                        positiveButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_text_yes),
                        negativeButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_text_no),
                        onPositiveClick = { viewModel.confirmExistingKeyDialog() },
                        onDismiss = { viewModel.dismissExistingKeyDialog() },
                    )
                }

                // Only the steps without their own indicator get the modal — in practice the
                // create-signer wait on "Name your key". Stacking it over a screen that already
                // shows progress double-reports the same wait, and over confirm-pairing it also
                // covered the two answer buttons that step depends on.
                if (state.isProcessing && !hasInlineProgress) {
                    NcLoadingDialog(onDismiss = {})
                }
            }
        }
    }

    /**
     * Closes the confirm-pairing screen if it is the one on top. Pairing can finish without the
     * user pressing either button — over BLE, and whenever the device rejects or the session
     * fails — so every exit from initialization calls this rather than relying on the buttons.
     */
    private fun NavHostController.dismissConfirmPairing() {
        if (currentDestination?.hasRoute<BitBoxConfirmPairingRoute>() == true) popBackStack()
    }

    /** USB needs no Bluetooth permission — just list what's attached. */
    private fun startScanForTransport(isUsb: Boolean) {
        if (isUsb) viewModel.refreshUsb() else ensurePermissionThenScan()
    }

    /** Verify mode: the restored device matched; hand back its fingerprint and account. */
    private fun returnVerifiedAccount(xfp: String, key: RecoveredKey?) {
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(EXTRA_VERIFIED_XFP, xfp)
                key?.let { putExtra(GlobalResultKey.EXTRA_RECOVERED_KEY, it) }
            }
        )
        finish()
    }

    /**
     * Verify mode read a device other than the one the inheritance key came from. Hand it back as
     * a stand-in key so the seed-phrase host can show "This key doesn't match" against the key
     * being verified, the same way it does for a Coldcard or air-gapped key.
     */
    private fun returnMismatchedDevice(actualXfp: String) {
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(
                    GlobalResultKey.EXTRA_SIGNER,
                    hardwareDeviceSignerModel(actualXfp, SignerTag.BITBOX),
                )
            }
        )
        finish()
    }

    /** Opens BitBoxApp if it's installed, otherwise its Play listing. */
    private fun openBitBoxApp() {
        val launch = packageManager.getLaunchIntentForPackage(BITBOX_APP_PACKAGE)
        if (launch != null) {
            startActivity(launch)
            return
        }
        runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$BITBOX_APP_PACKAGE"))
            )
        }.onFailure { error ->
            if (error is ActivityNotFoundException) {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=$BITBOX_APP_PACKAGE"),
                    )
                )
            } else {
                NCToastMessage(this).showError(getString(R.string.nc_bitbox_open_app_failed))
            }
        }
    }

    private fun ensurePermissionThenScan() {
        if (viewModel.hasBlePermissions()) {
            viewModel.startScan()
        } else {
            permissionLauncher.launch(viewModel.requiredPermissions())
        }
    }

    companion object {
        private const val BITBOX_APP_PACKAGE = "ch.shiftcrypto.bitboxapp"

        const val EXTRA_IS_MEMBERSHIP_FLOW = "extra_is_membership_flow"
        const val EXTRA_ACCOUNT_INDEX = "extra_account_index"
        const val EXTRA_ACCOUNT_COUNT = "extra_account_count"
        const val EXTRA_EXPECTED_XFP = "extra_expected_xfp"
        const val EXTRA_VERIFY_XFP_ONLY = "extra_verify_xfp_only"
        const val EXTRA_FROM_WALLET_FLOW = "extra_from_wallet_flow"
        const val EXTRA_RESULT_ACTION = "extra_result_action"

        /** Lowercased fingerprint of the connected device, returned by [verifyXfpOnly]. */
        const val EXTRA_VERIFIED_XFP = GlobalResultKey.EXTRA_VERIFIED_XFP

        /** The user chose to claim the key from the desktop app instead of pairing here. */
        const val RESULT_ACTION_OPEN_DESKTOP_FLOW = "result_action_open_desktop_flow"

        /**
         * "Add key" flow (Get XPUB). [accountIndex] and [expectedXfp] only apply to
         * [isMembershipFlow], which skips the screen where the user would pick the account.
         *
         * [verifyXfpOnly] turns this into a "which device is this?" round trip used by the
         * seed-phrase-backup verification: no key is created and [EXTRA_VERIFIED_XFP] comes back
         * on RESULT_OK. Pass [expectedXfp] with it — a device reporting anything else is turned
         * away here rather than by the caller.
         *
         * [isFromWalletFlow] keeps the standalone config step but ends the flow without opening
         * key info, for callers that are in the middle of building a wallet.
         *
         * [accountCount] reads that many consecutive accounts in the one session, starting at the
         * account the flow settled on, and creates a key for each. Used by the miniscript "Reuse
         * keys across policies" slots, which need one xpub per policy off the same device.
         */
        fun buildIntent(
            activityContext: Context,
            isMembershipFlow: Boolean = false,
            accountIndex: Int = 0,
            expectedXfp: String = "",
            verifyXfpOnly: Boolean = false,
            isFromWalletFlow: Boolean = false,
            accountCount: Int = 1,
        ): Intent = Intent(activityContext, BitBoxActivity::class.java).apply {
            putExtra(EXTRA_IS_MEMBERSHIP_FLOW, isMembershipFlow)
            putExtra(EXTRA_ACCOUNT_INDEX, accountIndex)
            putExtra(EXTRA_ACCOUNT_COUNT, accountCount)
            putExtra(EXTRA_EXPECTED_XFP, expectedXfp)
            putExtra(EXTRA_VERIFY_XFP_ONLY, verifyXfpOnly)
            putExtra(EXTRA_FROM_WALLET_FLOW, isFromWalletFlow)
        }
    }
}
