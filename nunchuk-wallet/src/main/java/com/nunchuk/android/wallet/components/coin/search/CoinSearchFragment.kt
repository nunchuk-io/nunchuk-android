/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.wallet.components.coin.search

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.fragment.app.clearFragmentResult
import androidx.fragment.app.setFragmentResultListener
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.coin.MODE_SELECT
import com.nunchuk.android.compose.coin.MODE_VIEW_DETAIL
import com.nunchuk.android.compose.coin.PreviewCoinCard
import com.nunchuk.android.compose.coin.isOnReusedAddress
import com.nunchuk.android.core.coin.CollectionFlow
import com.nunchuk.android.core.coin.TagFlow
import com.nunchuk.android.core.data.model.ReusedCoinScope
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.fromSATtoBTC
import com.nunchuk.android.model.Amount
import com.nunchuk.android.model.CoinCollection
import com.nunchuk.android.model.CoinTag
import com.nunchuk.android.model.UnspentOutput
import com.nunchuk.android.nav.NunchukNavigator
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.wallet.CoinNavigationDirections
import com.nunchuk.android.wallet.R
import com.nunchuk.android.wallet.components.coin.base.BaseCoinListFragment
import com.nunchuk.android.wallet.components.coin.component.CoinListBottomBar
import com.nunchuk.android.wallet.components.coin.component.CoinListTopBarSelectMode
import com.nunchuk.android.wallet.components.coin.component.SelectCoinCreateTransactionBottomBar
import com.nunchuk.android.wallet.components.coin.component.ViewSelectedCoinList
import com.nunchuk.android.wallet.components.coin.detail.component.CollectionHorizontalList
import com.nunchuk.android.wallet.components.coin.detail.component.TagHorizontalList
import com.nunchuk.android.wallet.components.coin.filter.CoinFilterFragment
import com.nunchuk.android.wallet.components.coin.filter.CoinFilterFragmentArgs
import com.nunchuk.android.wallet.components.coin.list.CoinListEvent
import com.nunchuk.android.wallet.components.coin.list.CoinListMode
import com.nunchuk.android.wallet.components.coin.list.CoinListViewModel
import com.nunchuk.android.wallet.components.coin.list.SpendableAmountSection
import com.nunchuk.android.widget.NCWarningDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

@AndroidEntryPoint
class CoinSearchFragment : BaseCoinListFragment() {
    @Inject
    lateinit var navigator: NunchukNavigator

    private val args: CoinSearchFragmentArgs by navArgs()
    private val viewModel: CoinSearchViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                CoinSearchFragmentScreen(
                    args = args,
                    viewModel = viewModel,
                    coinListViewModel = coinListViewModel,
                    onFilterClicked = {
                        findNavController().navigate(
                            CoinSearchFragmentDirections.actionCoinSearchFragmentFragmentToCoinFilterFragment(
                                filter = viewModel.filter.value,
                            )
                        )
                    },
                    onViewCoinDetail = {
                        findNavController().navigate(
                            CoinNavigationDirections.actionGlobalCoinDetailFragment(
                                walletId = args.walletId,
                                output = it
                            )
                        )
                    },
                    onShowSelectedCoinMoreOption = {
                        showSelectCoinOptions()
                    },
                    onSendBtc = {
                        val selectedCoins = viewModel.getSelectedCoins()
                        if (selectedCoins.any { it.isLocked }) {
                            showUnlockBeforeCreateTransaction(selectedCoins)
                        } else {
                            openCreateTransaction()
                        }
                    },
                    onViewAllTags = {
                        findNavController().navigate(
                            CoinNavigationDirections.actionGlobalCoinTagListFragment(
                                args.walletId,
                                TagFlow.VIEW,
                                emptyArray()
                            )
                        )
                    },
                    onViewAllCollections = {
                        findNavController().navigate(
                            CoinNavigationDirections.actionGlobalCoinCollectionListFragment(
                                args.walletId,
                                CollectionFlow.VIEW,
                                emptyArray()
                            )
                        )
                    },
                    onUseCoinClicked = {
                        val selectedCoins = viewModel.getSelectedCoins()
                        if (selectedCoins.any { it.isLocked }) {
                            showUnlockBeforeCreateTransaction(selectedCoins)
                        } else {
                            requireActivity().setResult(Activity.RESULT_OK, Intent().apply {
                                putParcelableArrayListExtra(
                                    GlobalResultKey.EXTRA_COINS,
                                    ArrayList(viewModel.getSelectedCoins())
                                )
                            })
                            requireActivity().finish()
                        }
                    },
                    onViewTagDetail = {
                        findNavController().navigate(
                            CoinSearchFragmentDirections.actionCoinSearchFragmentToCoinTagDetailFragment(
                                walletId = args.walletId,
                                coinTag = it
                            )
                        )
                    }
                )
            }
        }
    }

    private fun showUnlockBeforeCreateTransaction(selectedCoins: List<UnspentOutput>) {
        NCWarningDialog(requireActivity())
            .showDialog(
                title = getString(R.string.nc_confirmation),
                message = getString(R.string.nc_locked_coin_can_not_used),
                onYesClick = {
                    coinListViewModel.onUnlockCoin(
                        walletId = args.walletId,
                        selectedCoins = selectedCoins,
                        isCreateTransaction = true
                    )
                }
            )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        args.inputs?.let { inputs ->
            viewModel.setSelectedCoin(inputs)
        }

        setFragmentResultListener(CoinFilterFragment.REQUEST_KEY) { _, bundle ->
            val filter = CoinFilterFragmentArgs.fromBundle(bundle)
            viewModel.updateFilter(filter.filter)
            clearFragmentResult(CoinFilterFragment.REQUEST_KEY)
        }

        flowObserver(coinListViewModel.state) { state ->
            viewModel.update(state.coins, state.tags, state.collections)
        }
        flowObserver(coinListViewModel.event) {
            if (it is CoinListEvent.CoinUnlocked && it.isCreateTransaction) {
                openCreateTransaction()
            }
        }
    }

    private fun openCreateTransaction() {
        navigator.openInputAmountScreen(
            activityContext = requireActivity(),
            walletId = args.walletId,
            availableAmount = coinListViewModel.getSelectedCoins()
                .sumOf { it.amount.value }.toDouble().fromSATtoBTC(),
            inputs = coinListViewModel.getSelectedCoins()
        )
    }

    override val walletId: String
        get() = args.walletId

    override fun getSelectedCoins(): List<UnspentOutput> =
        viewModel.state.value.selectedCoins.toList()

    override fun resetSelect() = viewModel.resetSelect()
}

@Composable
private fun CoinSearchFragmentScreen(
    args: CoinSearchFragmentArgs,
    viewModel: CoinSearchViewModel = viewModel(),
    coinListViewModel: CoinListViewModel = viewModel(),
    onFilterClicked: () -> Unit = {},
    onViewCoinDetail: (output: UnspentOutput) -> Unit = {},
    onViewTagDetail: (tag: CoinTag) -> Unit = {},
    onSendBtc: () -> Unit = {},
    onViewAllTags: () -> Unit,
    onViewAllCollections: () -> Unit = {},
    onShowSelectedCoinMoreOption: () -> Unit = {},
    onUseCoinClicked: () -> Unit = {},
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val coinListUiState by coinListViewModel.state.collectAsStateWithLifecycle()
    CoinSearchFragmentContent(
        tags = coinListUiState.tags,
        reusedAddresses = coinListUiState.reusedAddresses,
        collections = coinListUiState.collections,
        coins = uiState.coins,
        mode = if (!args.inputs.isNullOrEmpty() || viewModel.reusedCoinScope != null) CoinListMode.TRANSACTION_SELECT else uiState.mode,
        reusedCoinScope = viewModel.reusedCoinScope,
        onToggleAddress = viewModel::onToggleAddress,
        queryState = viewModel.queryState,
        selectedCoins = uiState.selectedCoins,
        handleSearch = viewModel::handleSearch,
        enableSelectMode = viewModel::enableSelectMode,
        onFilterClicked = onFilterClicked,
        onSelectCoin = viewModel::onCoinSelect,
        onViewCoinDetail = onViewCoinDetail,
        onSelectDone = viewModel::onSelectDone,
        onSelectOrUnselectAll = viewModel::onSelectOrUnselectAll,
        onSendBtc = onSendBtc,
        onViewAllTags = onViewAllTags,
        onViewTagDetail = onViewTagDetail,
        onViewAllCollections = onViewAllCollections,
        onShowSelectedCoinMoreOption = onShowSelectedCoinMoreOption,
        onUseCoinClicked = onUseCoinClicked,
        amount = args.amount ?: Amount(),
        isFilteringOrSearch = viewModel.isFilteringOrSearch,
        isFiltering = viewModel.isFiltering,
        spendableAmount = coinListUiState.spendableAmount,
    )
}

@Composable
private fun CoinSearchFragmentContent(
    amount: Amount = Amount(),
    isFilteringOrSearch: Boolean = false,
    isFiltering: Boolean = false,
    onFilterClicked: () -> Unit = {},
    enableSelectMode: () -> Unit = {},
    queryState: MutableState<String> = mutableStateOf(""),
    handleSearch: suspend (query: String) -> Unit = {},
    tags: Map<Int, CoinTag> = emptyMap(),
    reusedAddresses: Set<String> = emptySet(),
    collections: Map<Int, CoinCollection> = emptyMap(),
    coins: List<UnspentOutput> = emptyList(),
    mode: CoinListMode = CoinListMode.NONE,
    selectedCoins: Set<UnspentOutput> = emptySet(),
    spendableAmount: Amount = Amount(),
    reusedCoinScope: ReusedCoinScope? = null,
    onToggleAddress: (ReusedCoinGroup) -> Unit = {},
    onViewCoinDetail: (output: UnspentOutput) -> Unit = {},
    onViewTagDetail: (tag: CoinTag) -> Unit = {},
    onSelectCoin: (output: UnspentOutput, isSelected: Boolean) -> Unit = { _, _ -> },
    onSelectOrUnselectAll: (isSelect: Boolean, coins: List<UnspentOutput>) -> Unit = { _, _ -> },
    onSelectDone: () -> Unit = {},
    onSendBtc: () -> Unit = {},
    onViewAllTags: () -> Unit = {},
    onViewAllCollections: () -> Unit = {},
    onShowSelectedCoinMoreOption: () -> Unit = {},
    onUseCoinClicked: () -> Unit = {},
) {
    val onBackPressOwner = LocalOnBackPressedDispatcherOwner.current
    var query by remember { queryState }
    var selectedTransactionCoinVisible by rememberSaveable { mutableStateOf(false) }
    var previewSelectedCoins by rememberSaveable { mutableStateOf(emptyList<UnspentOutput>()) }

    LaunchedEffect(query) {
        delay(300L)
        handleSearch(query)
    }

    NunchukTheme {
        Scaffold(
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding(),
            topBar = {
                if (mode == CoinListMode.NONE || mode == CoinListMode.TRANSACTION_SELECT) {
                    SearchCoinTopAppBar(
                        modifier = Modifier.padding(top = 8.dp),
                        onBackPressOwner = onBackPressOwner,
                        query = query,
                        isEmpty = coins.isEmpty(),
                        onQueryChange = {
                            query = it
                        },
                        enableSelectMode = enableSelectMode,
                        onFilterClicked = onFilterClicked,
                        isShowSelect = mode == CoinListMode.NONE,
                        isFiltering = isFiltering
                    )
                } else if (mode == CoinListMode.SELECT) {
                    CoinListTopBarSelectMode(
                        isSelectAll = coins.size == selectedCoins.size,
                        onSelectOrUnselectAll = { isSelect ->
                            onSelectOrUnselectAll(
                                isSelect,
                                coins
                            )
                        },
                        onSelectDone = onSelectDone
                    )
                }
            },
        ) { innerPadding ->
            Column(modifier = Modifier.padding(innerPadding)) {
                if (query.isBlank() && mode != CoinListMode.TRANSACTION_SELECT && !isFilteringOrSearch) {
                    TagHorizontalList(tags = tags.values.toList(), onViewAll = onViewAllTags)
                    CollectionHorizontalList(
                        collections = collections.values.toList(),
                        onViewAll = onViewAllCollections
                    )
                } else {
                    Box(modifier = Modifier.weight(1f)) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (coins.isNotEmpty()) {
                                if (spendableAmount.value > 0 && !isFilteringOrSearch && reusedCoinScope == null) {
                                    SpendableAmountSection(spendableAmount = spendableAmount)
                                }
                                if (mode != CoinListMode.SELECT && isFilteringOrSearch) {
                                    Text(
                                        modifier = Modifier.padding(
                                            horizontal = 16.dp,
                                            vertical = 8.dp
                                        ),
                                        text = pluralStringResource(
                                            R.plurals.nc_results_found,
                                            coins.size,
                                            coins.size
                                        ),
                                        style = NunchukTheme.typography.body
                                    )
                                }
                                if (reusedCoinScope != null) {
                                    ReusedCoinGroupedList(
                                        coins = coins,
                                        scope = reusedCoinScope,
                                        selectedCoins = selectedCoins,
                                        tags = tags,
                                        onToggleAddress = onToggleAddress,
                                        onSelectCoin = onSelectCoin,
                                        onViewTagDetail = onViewTagDetail,
                                    )
                                } else {
                                    LazyColumn {
                                        items(coins) { coin ->
                                            PreviewCoinCard(
                                                output = coin,
                                                onSelectCoin = onSelectCoin,
                                                isSelected = selectedCoins.contains(coin),
                                                mode = if (mode == CoinListMode.SELECT || mode == CoinListMode.TRANSACTION_SELECT) MODE_SELECT else MODE_VIEW_DETAIL,
                                                onViewCoinDetail = onViewCoinDetail,
                                                onViewTagDetail = onViewTagDetail,
                                                tags = tags,
                                                isReused = coin.isOnReusedAddress(reusedAddresses),
                                            )
                                        }
                                    }
                                }
                            } else if (isFilteringOrSearch) {
                                EmptySearchState()
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            modifier = Modifier.align(
                                Alignment.BottomCenter
                            ), visible = selectedTransactionCoinVisible,
                            enter = slideInVertically() + fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                            exit = slideOutVertically() + fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)
                        ) {
                            ViewSelectedCoinList(
                                allTags = tags,
                                // Every coin in the reused-address picker is reused (AR-03k shows no badge).
                                reusedAddresses = if (reusedCoinScope != null) emptySet() else reusedAddresses,
                                selectedCoin = selectedCoins,
                                coins = previewSelectedCoins,
                                onSelectCoin = onSelectCoin,
                                onSelectOrUnselectAll = onSelectOrUnselectAll
                            )
                        }
                    }
                    if (mode == CoinListMode.SELECT && selectedCoins.isNotEmpty()) {
                        CoinListBottomBar(
                            selectedCoin = selectedCoins,
                            onSendBtc = onSendBtc,
                            onShowSelectedCoinMoreOption = onShowSelectedCoinMoreOption,
                        )
                    } else if (mode == CoinListMode.TRANSACTION_SELECT) {
                        SelectCoinCreateTransactionBottomBar(
                            isExpand = selectedTransactionCoinVisible,
                            selectedCoin = selectedCoins,
                            onUseCoinClicked = onUseCoinClicked,
                            amount = amount,
                            skipMinimumAmount = reusedCoinScope != null,
                            onViewSelectedTransactionCoin = {
                                selectedTransactionCoinVisible = !selectedTransactionCoinVisible
                                previewSelectedCoins = selectedCoins.toList()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun CoinSearchFragmentScreenPreview() {
    CoinSearchFragmentContent(isFiltering = true,)
}