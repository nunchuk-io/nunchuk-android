package com.nunchuk.android.main.rollover

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.nunchuk.android.core.data.model.RollOverWalletParam
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.NunchukNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What to do after counting the signing paths of a miniscript spend. */
sealed interface SigningPathCheck {
    /** Go on to the fee screen with [signingPath] (null: no path, or not a miniscript wallet). */
    data class Continue(val signingPath: SigningPath?) : SigningPathCheck

    /** Several paths: the user picks one. */
    data object SelectPath : SigningPathCheck
}

/**
 * Counts the signing paths only for a miniscript wallet. With one path, [singlePath] returns the path
 * the count stored.
 */
suspend fun resolveSigningPathCheck(
    isMiniscript: Boolean,
    countSigningPaths: suspend () -> Int,
    singlePath: () -> SigningPath?,
): SigningPathCheck {
    if (!isMiniscript) return SigningPathCheck.Continue(null)
    return when (countSigningPaths()) {
        0 -> SigningPathCheck.Continue(null)
        1 -> SigningPathCheck.Continue(singlePath())
        else -> SigningPathCheck.SelectPath
    }
}

/**
 * Checks the miniscript signing paths of a spend before its fee screen: no or one path opens the fee
 * screen directly, several paths open the signing-path picker (its result comes back to
 * [selectSigningPathLauncher]).
 *
 * @param walletId The wallet that spends
 * @param outputAmount The amount sent to [address], in BTC
 * @param address The destination address
 * @param rollOverWalletParam The rollover param, null outside the rollover-to-new-wallet path
 * @param inputs The coins the spend uses; empty lets the wallet pick them
 * @param separateAddresses The picker estimates "Move to separate addresses" (one tx per reused address)
 * @param countSigningPaths Counts the signing paths of the spend
 * @param singlePath The path when [countSigningPaths] found exactly one
 */
fun handleMiniscriptSigningPathCheck(
    scope: CoroutineScope,
    activity: Activity,
    navigator: NunchukNavigator,
    selectSigningPathLauncher: ActivityResultLauncher<Intent>,
    isMiniscript: Boolean,
    walletId: String,
    outputAmount: Double,
    address: String,
    rollOverWalletParam: RollOverWalletParam? = null,
    inputs: List<UnspentOutput> = emptyList(),
    separateAddresses: Boolean = false,
    countSigningPaths: suspend () -> Int,
    singlePath: () -> SigningPath?,
    openEstimateFeeScreen: (signingPath: SigningPath?) -> Unit,
) {
    if (!isMiniscript) {
        openEstimateFeeScreen(null)
        return
    }
    scope.launch {
        when (val check = resolveSigningPathCheck(true, countSigningPaths, singlePath)) {
            is SigningPathCheck.Continue -> openEstimateFeeScreen(check.signingPath)
            SigningPathCheck.SelectPath -> navigator.selectMiniscriptSigningPath(
                launcher = selectSigningPathLauncher,
                activityContext = activity,
                walletId = walletId,
                outputAmount = outputAmount,
                address = address,
                subtractFeeFromAmount = true,
                rollOverWalletParam = rollOverWalletParam,
                inputs = inputs,
                separateAddresses = separateAddresses,
            )
        }
    }
}

/** Rollover counts the paths of the move to the new wallet, or of consolidating the whole balance. */
internal fun RollOverWalletViewModel.signingPathCounter(
    rollOverWalletParam: RollOverWalletParam?,
): suspend () -> Int = {
    if (rollOverWalletParam != null) {
        checkSigningPathsForRollOver(rollOverWalletParam)
    } else {
        checkSigningPathsForConsolidation()
    }
}

/**
 * Helper function to handle miniscript signing path checking for rollover fragments.
 *
 * @param rollOverWalletViewModel The view model instance
 * @param rollOverWalletParam The rollover wallet param (can be null for consolidation)
 * @param address The destination address
 * @param isMiniscript Whether the wallet is a miniscript wallet
 * @param selectSigningPathLauncher The launcher for selecting signing path when multiple paths exist
 * @param navigator The navigator instance
 * @param openEstimateFeeScreen Callback to open estimate fee screen with the signing path
 */
fun Fragment.handleRollOverSigningPathCheck(
    rollOverWalletViewModel: RollOverWalletViewModel,
    rollOverWalletParam: RollOverWalletParam?,
    address: String,
    isMiniscript: Boolean,
    selectSigningPathLauncher: ActivityResultLauncher<Intent>,
    navigator: NunchukNavigator,
    openEstimateFeeScreen: (signingPath: SigningPath?) -> Unit
) {
    handleMiniscriptSigningPathCheck(
        scope = viewLifecycleOwner.lifecycleScope,
        activity = requireActivity(),
        navigator = navigator,
        selectSigningPathLauncher = selectSigningPathLauncher,
        isMiniscript = isMiniscript,
        walletId = rollOverWalletViewModel.getOldWalletId(),
        outputAmount = rollOverWalletViewModel.getOldWallet().balance.pureBTC(),
        address = address,
        rollOverWalletParam = rollOverWalletParam,
        countSigningPaths = rollOverWalletViewModel.signingPathCounter(rollOverWalletParam),
        singlePath = rollOverWalletViewModel::getSigningPath,
        openEstimateFeeScreen = openEstimateFeeScreen,
    )
}
