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
import com.nunchuk.android.core.data.model.SeparateAddressesFeeParam
import com.nunchuk.android.core.data.model.SeparateAddressesFeeResult
import com.nunchuk.android.core.data.model.TxReceipt
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.main.R
import com.nunchuk.android.main.rollover.handleMiniscriptSigningPathCheck
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_DISMISSED
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.widget.NCToastMessage
import com.nunchuk.android.widget.NCWarningDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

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

    /** A separate step (path count, picker or fee screen) is open; ignores repeated Continue taps. */
    private var isSeparateStepOpen = false

    private val selectSeparateSigningPathLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            isSeparateStepOpen = false
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                openSeparateFee(data.parcelable<SigningPath>(GlobalResultKey.SIGNING_PATH))
            }
        }

    private val separateFeeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            isSeparateStepOpen = false
            val fee = result.data?.parcelable<SeparateAddressesFeeResult>(SeparateAddressesFeeResult.EXTRA)
            if (result.resultCode == Activity.RESULT_OK && fee != null) {
                viewModel.onSeparateFeeSelected(fee.feeRate)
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
                onSeparateSummaryContinue = ::continueSeparate,
                onSeparateCreated = ::finishSeparateCreated,
                onConfirmUnlockCoins = ::showUnlockCoinsPrompt,
            )
        }
    }

    private fun showUnlockCoinsPrompt() = showUnlockCoinsPrompt(onYes = viewModel::onUnlockCoinsConfirmed)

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

    /** Signing path (miniscript only), then the fee screen of the separate transactions. */
    private fun continueSeparate() {
        val separate = viewModel.state.value.separate
        val summary = separate.summary ?: return
        if (viewModel.hasPendingUpload) {
            // Back on the summary after a failed upload: drafting again would spend pending coins.
            viewModel.onSeparateSelected()
            return
        }
        if (isSeparateStepOpen) return
        isSeparateStepOpen = true
        if (!viewModel.separateParams.isMiniscript) {
            openSeparateFee(null)
            return
        }
        lifecycleScope.launch {
            showLoading()
            // A failed count is reported by the view model and stops here.
            val pathCount = viewModel.countSeparateSigningPaths().getOrNull()
            hideLoading()
            if (pathCount == null) {
                isSeparateStepOpen = false
                return@launch
            }
            handleMiniscriptSigningPathCheck(
                scope = lifecycleScope,
                activity = this@AddressReuseActivity,
                navigator = navigator,
                selectSigningPathLauncher = selectSeparateSigningPathLauncher,
                isMiniscript = true,
                walletId = viewModel.walletId,
                outputAmount = summary.totalAmount.pureBTC(),
                address = separate.transactions.firstOrNull()?.address.orEmpty(),
                separateAddresses = true,
                countSigningPaths = { pathCount },
                singlePath = { viewModel.separateSingleSigningPath },
                openEstimateFeeScreen = ::openSeparateFee,
            )
        }
    }

    private fun openSeparateFee(signingPath: SigningPath?) {
        val summary = viewModel.state.value.separate.summary
        if (summary == null) {
            isSeparateStepOpen = false
            return
        }
        isSeparateStepOpen = true
        viewModel.onSeparateSigningPathSelected(signingPath)
        navigator.openSeparateAddressesFeeScreen(
            launcher = separateFeeLauncher,
            activityContext = this,
            walletId = viewModel.walletId,
            param = SeparateAddressesFeeParam(
                totalAmount = summary.totalAmount,
                estimatedFee = summary.totalFee,
            ),
            title = getString(R.string.nc_transaction_new),
            signingPath = signingPath,
        )
    }

    private fun finishSeparateCreated(count: Int) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_ADDRESS_REUSE_CREATED_TX_COUNT, count))
        finish()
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

/**
 * The app's unlock prompt for locked coins (AR-02L, the send flow's prompt): Yes unlocks them and
 * moves on, No only closes it.
 */
internal fun Activity.showUnlockCoinsPrompt(onYes: () -> Unit) = NCWarningDialog(this).showDialog(
    title = getString(R.string.nc_confirmation),
    message = getString(R.string.nc_locked_coin_can_not_used),
    onYesClick = onYes,
)

@Composable
private fun AddressReuseGraph(
    viewModel: AddressReuseViewModel,
    onClose: () -> Unit,
    onViewCoinDetail: (UnspentOutput) -> Unit,
    onDismissed: () -> Unit,
    onError: (String) -> Unit,
    onLoading: (Boolean) -> Unit,
    onConsolidate: (ConsolidateParams) -> Unit,
    onSeparateSummaryContinue: () -> Unit,
    onSeparateCreated: (Int) -> Unit,
    onConfirmUnlockCoins: () -> Unit,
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
                AddressReuseEvent.OpenSeparateSummary -> navController.navigate(SeparateSummaryRoute)
                AddressReuseEvent.OpenSeparateReview -> navController.navigate(SeparateReviewRoute)
                AddressReuseEvent.OpenSeparateBroadcast -> navController.navigate(SeparateBroadcastRoute)
                AddressReuseEvent.SeparateReviewChanged -> {
                    onError(context.getString(R.string.nc_address_reuse_separate_changed))
                    if (!navController.popBackStack(SeparateReviewRoute, inclusive = false)) {
                        navController.navigate(SeparateReviewRoute)
                    }
                }
                AddressReuseEvent.NoSeparateTransactions ->
                    onError(context.getString(R.string.nc_address_reuse_no_transactions))

                is AddressReuseEvent.SeparateTransactionsCreated -> onSeparateCreated(event.count)
                AddressReuseEvent.ConfirmUnlockCoins -> onConfirmUnlockCoins()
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
            separateAddresses(
                viewModel = viewModel,
                onSummaryContinue = onSeparateSummaryContinue,
                onReviewConfirmed = { navController.navigate(SeparateBroadcastRoute) },
            )
        }
    }
}
