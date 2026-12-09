package com.nunchuk.android.main.addressreuse

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.core.base.BaseComposeActivity
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.main.R
import com.nunchuk.android.main.rollover.handleMiniscriptSigningPathCheck
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_DISMISSED
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint

/** Hosts the address-reuse flow of one wallet, starting at the reused-address list. */
@AndroidEntryPoint
class AddressReuseActivity : BaseComposeActivity() {
    private val viewModel: AddressReuseViewModel by viewModels()

    private val selectSigningPathLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val params = viewModel.pendingConsolidate
            if (result.resultCode == Activity.RESULT_OK && data != null && params != null) {
                openEstimatedFee(params, data.parcelable<SigningPath>(GlobalResultKey.SIGNING_PATH))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AddressReuseGraph(
                viewModel = viewModel,
                onClose = ::finish,
                onViewCoinDetail = ::openCoinDetail,
                onDismissed = ::finishDismissed,
                onError = { NCToastMessage(this).showError(it) },
                onLoading = { showOrHideLoading(it) },
                onConsolidate = ::consolidate,
            )
        }
    }

    override fun onRestart() {
        super.onRestart()
        // Coin detail can lock or unlock a coin; show its current state.
        viewModel.loadReusedAddresses()
    }

    private fun openCoinDetail(output: UnspentOutput) {
        navigator.openCoinDetail(context = this, walletId = viewModel.walletId, output = output)
    }

    /** Signing path (miniscript only), then the fee screen of the consolidation, like rollover's. */
    private fun consolidate(params: ConsolidateParams) {
        handleMiniscriptSigningPathCheck(
            scope = lifecycleScope,
            activity = this,
            navigator = navigator,
            selectSigningPathLauncher = selectSigningPathLauncher,
            isMiniscript = params.isMiniscript,
            walletId = viewModel.walletId,
            outputAmount = params.amount.pureBTC(),
            address = params.address,
            inputs = params.inputs,
            countSigningPaths = {
                showLoading()
                try {
                    viewModel.countConsolidateSigningPaths(params)
                } finally {
                    hideLoading()
                }
            },
            singlePath = { viewModel.signingPath },
            openEstimateFeeScreen = { signingPath -> openEstimatedFee(params, signingPath) },
        )
    }

    private fun openEstimatedFee(params: ConsolidateParams, signingPath: SigningPath?) {
        val amount = params.amount.pureBTC()
        navigator.openEstimatedFeeScreen(
            activityContext = this,
            walletId = viewModel.walletId,
            availableAmount = amount,
            txReceipts = listOf(TxReceipt(address = params.address, amount = amount)),
            privateNote = "",
            subtractFeeFromAmount = true,
            inputs = params.inputs,
            isConsolidateFlow = false,
            title = getString(R.string.nc_transaction_new),
            signingPath = signingPath,
            reusedCoinScope = ReusedCoinScope(
                coins = params.inputs,
                spentFromAddresses = params.spentFromAddresses,
            ),
        )
    }

    private fun finishDismissed() {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_ADDRESS_REUSE_DISMISSED, true))
        finish()
    }

    companion object {
        internal const val EXTRA_WALLET_ID = "wallet_id"

        fun buildIntent(context: Context, walletId: String): Intent =
            Intent(context, AddressReuseActivity::class.java).putExtra(EXTRA_WALLET_ID, walletId)
    }
}

@Composable
private fun AddressReuseGraph(
    viewModel: AddressReuseViewModel,
    onClose: () -> Unit,
    onViewCoinDetail: (UnspentOutput) -> Unit,
    onDismissed: () -> Unit,
    onError: (String) -> Unit,
    onLoading: (Boolean) -> Unit,
    onConsolidate: (ConsolidateParams) -> Unit,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                AddressReuseEvent.Dismissed -> onDismissed()
                is AddressReuseEvent.Error -> onError(event.message)
                is AddressReuseEvent.Loading -> onLoading(event.isLoading)
                is AddressReuseEvent.Consolidate -> onConsolidate(event.params)
                AddressReuseEvent.NoMovableCoins ->
                    onError(context.getString(R.string.nc_address_reuse_no_movable_coins))
                // Moving to separate addresses arrives with its own flow.
                AddressReuseEvent.MoveToSeparateAddresses -> Unit
            }
        }
    }
    NunchukTheme {
        NavHost(navController = navController, startDestination = ReusedAddressesRoute) {
            reusedAddresses(
                viewModel = viewModel,
                onClose = onClose,
                onViewCoinDetail = onViewCoinDetail,
            )
        }
    }
}
