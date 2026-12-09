package com.nunchuk.android.main.addressreuse

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.core.base.BaseComposeActivity
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.EXTRA_ADDRESS_REUSE_DISMISSED
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint

/** Hosts the address-reuse flow of one wallet, starting at the reused-address list. */
@AndroidEntryPoint
class AddressReuseActivity : BaseComposeActivity() {
    private val viewModel: AddressReuseViewModel by viewModels()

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
) {
    val navController = rememberNavController()
    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                AddressReuseEvent.Dismissed -> onDismissed()
                is AddressReuseEvent.Error -> onError(event.message)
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
