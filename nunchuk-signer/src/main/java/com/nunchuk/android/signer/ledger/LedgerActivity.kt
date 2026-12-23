package com.nunchuk.android.signer.ledger

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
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
 * "Add key" flow for Ledger. Ledger talks to the device in-app over BLE/USB. [LedgerViewModel]
 * owns the transport ([com.nunchuk.android.core.ledger.LedgerBleController], on the application
 * context so it survives recreation) and orchestrates the Confluence "Get XPUB" step: connect ->
 * getMasterFingerprint -> getExtendedPublicKey -> create the signer. This activity hosts the UI
 * and does the Activity-only work (launchers, setResult + finish) the view model asks for.
 *
 * Two modes, same as [com.nunchuk.android.signer.trezor.TrezorActivity]:
 * - standalone (`isMembershipFlow = false`): the user picks wallet type / address type / account
 *   index, and the created signer opens its signer-info screen. This is also what the **free group
 *   wallet** uses (via SignerIntroActivity), since its wallet config is user-chosen — the key lands
 *   in the group slot through `PushEvent.LocalUserSignerAdded`.
 * - assisted-wallet / group-wallet membership flows (`isMembershipFlow = true`): those wallets only
 *   accept multisig keys (`isValidPathForAssistedWallet`), so the config is fixed to multisig /
 *   native segwit / [EXTRA_ACCOUNT_INDEX] and the select-wallet-type step is skipped. The created
 *   signer is returned to the caller via [GlobalResultKey.EXTRA_SIGNER], and the intro adds a
 *   desktop-app hand-off returned as [RESULT_ACTION_OPEN_DESKTOP_FLOW]. The on-chain timelock
 *   wallets hold two accounts of the same device per key slot, so they add the key twice — account
 *   0, then account 1 with [EXTRA_EXPECTED_XFP] set to the first key's fingerprint. Claiming an
 *   inheritance key runs in this mode too (via SignerIntroActivity): the key is returned the same
 *   way, and its desktop row is the hand-off the claim used to be hard-wired to.
 *
 * (Sign transaction and health check are hosted inline on their own screens as
 * [com.nunchuk.android.core.ledger.LedgerSignTransactionSheet] /
 * [com.nunchuk.android.core.ledger.LedgerHealthCheckSheet].)
 */
@AndroidEntryPoint
class LedgerActivity : BaseComposeActivity() {

    // Owns the transport and the per-flow options read from the intent, so a connection survives
    // this activity being recreated (rotation, fold, resize).
    private val viewModel: LedgerViewModel by viewModels()

    private val isMembershipFlow: Boolean get() = viewModel.isMembershipFlow

    /**
     * Set when the add-key was started from a flow that is building a wallet (the free group
     * wallet and the miniscript create-wallet screens). Those screens pick the key up over
     * [com.nunchuk.android.core.push.PushEvent.LocalUserSignerAdded], and key info's back button
     * returns to the wallet list — so showing it here drops the user out of the flow they were in.
     * The air-gap and BitBox add-key screens skip the screen for the same reason.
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

                LaunchedEffect(Unit) {
                    viewModel.event.collect { event ->
                        when (event) {
                            LedgerScanEvent.NavigateToSetKeyName -> {
                                if (navController.currentDestination?.route != ledgerSetKeyNameRoute) {
                                    navController.navigateToLedgerSetKeyName()
                                }
                            }

                            is LedgerScanEvent.OpenSignerInfo -> {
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
                                        activityContext = this@LedgerActivity,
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

                            is LedgerScanEvent.Error ->
                                NCToastMessage(this@LedgerActivity)
                                    .showError(event.message.resolve(this@LedgerActivity))

                            is LedgerScanEvent.Verified -> {
                                setResult(
                                    RESULT_OK,
                                    Intent().apply {
                                        putExtra(EXTRA_VERIFIED_XFP, event.xfp)
                                        event.key?.let { putExtra(GlobalResultKey.EXTRA_RECOVERED_KEY, it) }
                                    }
                                )
                                finish()
                            }

                            is LedgerScanEvent.MismatchedDevice -> returnMismatchedDevice(event.actualXfp)

                            LedgerScanEvent.RequestEnableBluetooth -> {
                                runCatching {
                                    enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                }.onFailure {
                                    viewModel.onBluetoothStillOff()
                                }
                            }
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = LedgerIntroRoute,
                ) {
                    ledgerIntro(
                        onBack = { finish() },
                        onAddViaBluetooth = { navController.navigateToLedgerInstruction(isUsb = false) },
                        onAddViaUsb = { navController.navigateToLedgerInstruction(isUsb = true) },
                        onAddViaDesktop = {
                            setResult(
                                RESULT_OK,
                                Intent().apply {
                                    putExtra(EXTRA_RESULT_ACTION, RESULT_ACTION_OPEN_DESKTOP_FLOW)
                                }
                            )
                            finish()
                        },
                        isAddViaUsbEnabled = true,
                        // Verifying a backup means reading this device; the desktop app can't
                        // stand in for it.
                        isAddViaDesktopEnabled = isMembershipFlow && !viewModel.isVerifyXfpOnly,
                    )
                    ledgerSelectWalletType(
                        onBack = { navController.popBackStack() },
                        onContinue = { isUsb, isSingleSig, addressType, accountIndex ->
                            viewModel.setWalletConfig(
                                walletType = if (isSingleSig) WalletType.SINGLE_SIG else WalletType.MULTI_SIG,
                                addressType = addressType,
                                index = accountIndex,
                            )
                            navController.navigateToLedgerDeviceScan()
                            if (isUsb) {
                                // USB needs no Bluetooth permission — just list attached devices.
                                viewModel.refreshUsb()
                            } else {
                                ensurePermissionThenScan()
                            }
                        },
                    )
                    ledgerInstruction(
                        onBack = { navController.popBackStack() },
                        // Add-key-to-wallet has the config fixed (multisig / native segwit /
                        // account index from the caller), so it skips the select-wallet-type step
                        // and connects right away.
                        onContinue = { isUsb ->
                            if (isMembershipFlow) {
                                navController.navigateToLedgerDeviceScan()
                                if (isUsb) {
                                    // USB needs no Bluetooth permission — just list attached devices.
                                    viewModel.refreshUsb()
                                } else {
                                    ensurePermissionThenScan()
                                }
                            } else {
                                navController.navigateToLedgerSelectWalletType(isUsb = isUsb)
                            }
                        }
                    )
                    ledgerDeviceScan(
                        onBack = {
                            viewModel.closeConnection()
                            if (!navController.popBackStack()) finish()
                        },
                        isScanning = { state.isScanning },
                        devices = { state.devices },
                        selectedAddress = { state.selectedAddress },
                        statusText = { state.statusText?.resolve(this@LedgerActivity).orEmpty() },
                        onRescan = { ensurePermissionThenScan() },
                        onRefreshUsb = { viewModel.refreshUsb() },
                        onSelectDevice = { device -> viewModel.selectDevice(device.id) },
                        onConnect = { viewModel.connect() },
                    )
                    // Standalone add-key only: membership flows auto-name the key and never
                    // reach this step.
                    ledgerSetKeyName(
                        defaultName = { state.defaultSignerName },
                        onBack = { navController.popBackStack() },
                        onContinue = { name -> viewModel.createLedgerSigner(name) },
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

                if (state.isProcessing) {
                    NcLoadingDialog(onDismiss = {})
                }
            }
        }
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
                    hardwareDeviceSignerModel(actualXfp, SignerTag.LEDGER),
                )
            }
        )
        finish()
    }

    private fun ensurePermissionThenScan() {
        if (viewModel.hasBlePermissions()) {
            viewModel.startScan()
        } else {
            permissionLauncher.launch(viewModel.requiredPermissions())
        }
    }

    companion object {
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
         * seed-phrase-backup verification: no key is created and [EXTRA_VERIFIED_XFP] comes back on
         * RESULT_OK. Pass [expectedXfp] with it — a device reporting anything else is turned away
         * here rather than by the caller.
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
        ): Intent = Intent(activityContext, LedgerActivity::class.java).apply {
            putExtra(EXTRA_IS_MEMBERSHIP_FLOW, isMembershipFlow)
            putExtra(EXTRA_ACCOUNT_INDEX, accountIndex)
            putExtra(EXTRA_ACCOUNT_COUNT, accountCount)
            putExtra(EXTRA_EXPECTED_XFP, expectedXfp)
            putExtra(EXTRA_VERIFY_XFP_ONLY, verifyXfpOnly)
            putExtra(EXTRA_FROM_WALLET_FLOW, isFromWalletFlow)
        }
    }
}
