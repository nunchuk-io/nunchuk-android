package com.nunchuk.android.usecase.addressreuse

import com.nunchuk.android.domain.di.IoDispatcher
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.SigningPath
import com.nunchuk.android.model.Transaction
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.usecase.UseCase
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Drafts the transactions that move every unspent coin on the wallet's reused addresses to new
 * addresses of the same wallet: one transaction, or one per address when [Params.separateAddress].
 * Coins in a pending transaction are moved too, as in Rollover. Locked coins are not excluded: Move
 * asks to unlock them first. The library leaves out a transaction it can't build (e.g. coins that
 * can't cover their fee), so the list may be short or empty.
 */
class DraftConsolidateTransactionsUseCase @Inject constructor(
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
    private val nativeSdk: NunchukNativeSdk,
) : UseCase<DraftConsolidateTransactionsUseCase.Params, List<Transaction>>(ioDispatcher) {

    override suspend fun execute(parameters: Params): List<Transaction> =
        nativeSdk.draftConsolidateTransactions(
            walletId = parameters.walletId,
            feeRate = parameters.feeRate,
            separateAddress = parameters.separateAddress,
            useScriptPath = parameters.signingPath != null,
            signingPath = parameters.signingPath,
        )

    /**
     * @param feeRate -1 lets the library pick the rate.
     * @param signingPath The miniscript path to spend with; null outside miniscript wallets.
     */
    data class Params(
        val walletId: String,
        val separateAddress: Boolean,
        val feeRate: Amount = Amount(-1),
        val signingPath: SigningPath? = null,
    )
}
