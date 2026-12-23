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

package com.nunchuk.android.main.membership

import android.app.Activity
import android.content.Intent
import android.nfc.tech.IsoDep
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.navigation.fragment.NavHostFragment
import com.nunchuk.android.core.data.model.QuickWalletParam
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.core.satochip.ui.addSatochipNfcDialogs
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.main.R
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.byzantine.GroupWalletType
import com.nunchuk.android.nav.args.MembershipArgs
import com.nunchuk.android.share.membership.MembershipStepManager
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.utils.serializable
import com.nunchuk.android.wallet.components.base.BaseWalletConfigActivity
import com.nunchuk.android.wallet.observeSatochipXpubScan
import com.nunchuk.android.wallet.showSatochipXpubPrompt
import com.nunchuk.android.widget.databinding.ActivityNavigationBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filter
import javax.inject.Inject

@AndroidEntryPoint
class MembershipActivity : BaseWalletConfigActivity<ActivityNavigationBinding>() {

    @Inject
    lateinit var membershipStepManager: MembershipStepManager

    private val viewModel: MembershipViewModel by viewModels()
    
    // Callback for TapSigner caching
    private var tapSignerCachingCallback: ((IsoDep?, String) -> Unit)? = null
    private var satochipScanCallback: ((IsoDep, SatochipNfcController) -> Unit)? = null

    val quickWalletParam by lazy { intent.parcelable<QuickWalletParam>(MembershipArgs.QUICK_WALLET_PARAM) }
    val stage  by lazy { intent.serializable<MembershipStage>(MembershipArgs.GROUP_STEP) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val navHostFragment =
            (supportFragmentManager.findFragmentById(R.id.nav_host) as NavHostFragment)
        val inflater = navHostFragment.navController.navInflater
        val graph = inflater.inflate(R.navigation.membership_navigation)
        val isPersonalWallet = intent.getBooleanExtra(MembershipArgs.IS_PERSONAL_WALLET, false)
        val groupWalletType = intent.serializable<GroupWalletType>(MembershipArgs.GROUP_WALLET_TYPE)
        val changeTimelockFlow = intent.getIntExtra(MembershipArgs.CHANGE_TIMELOCK_FLOW, -1)
        val walletType = intent.serializable<WalletType>(MembershipArgs.WALLET_TYPE)
        
        membershipStepManager.stage = stage
        if (groupWalletType != null) {
            membershipStepManager.initStep(groupId, groupWalletType)
        }
        when {
            changeTimelockFlow != -1 -> graph.setStartDestination(R.id.inheritancePlanTypeFragment)
            stage == MembershipStage.REPLACE_KEY && walletType == WalletType.MINISCRIPT -> graph.setStartDestination(R.id.onChainReplaceKeyIntroFragment)
            stage == MembershipStage.REPLACE_KEY -> graph.setStartDestination(R.id.replaceKeyIntroFragment)
            stage == MembershipStage.ADD_KEY_ONLY -> graph.setStartDestination(R.id.groupPendingIntroFragment)
            stage == MembershipStage.REGISTER_WALLET -> graph.setStartDestination(R.id.registerWalletToAirgapFragment)
            stage == MembershipStage.CREATE_WALLET_SUCCESS -> graph.setStartDestination(R.id.createWalletSuccessFragment)
            groupWalletType == null && isPersonalWallet -> graph.setStartDestination(R.id.selectGroupFragment)
            groupWalletType == null && !isPersonalWallet -> graph.setStartDestination(R.id.groupWalletIntroFragment)
            groupId.isEmpty() && stage == MembershipStage.NONE -> graph.setStartDestination(R.id.introAssistedWalletFragment)
            groupId.isEmpty() && stage != MembershipStage.NONE -> graph.setStartDestination(R.id.addKeyStepFragment)
            groupId.isNotEmpty() -> graph.setStartDestination(R.id.addGroupKeyStepFragment)

            else -> Unit
        }
        navHostFragment.navController.setGraph(graph, intent.extras)
        observer()
        setupNfcObservers()
        // PIN, blocked-card and factory-reset dialogs of the Satochip scans the key lists start.
        addSatochipNfcDialogs(nfcViewModel) {
            navigator.openSatochipScreen(this, SatochipArgs.afterFactoryReset())
        }
    }

    private fun observer() {
        flowObserver(viewModel.state) {
            if (it.groupWalletType != null) {
                membershipStepManager.initStep(it.groupId, it.groupWalletType)
            }
        }
    }

    private fun setupNfcObservers() {
        // Handle NFC flow for TapSigner xpub caching
        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == REQUEST_NFC_TOPUP_XPUBS }) {
            tapSignerCachingCallback?.invoke(
                IsoDep.get(it.tag),
                nfcViewModel.inputCvc.orEmpty()
            )
            nfcViewModel.clearScanInfo()
        }
        // A Satochip account the key list could not find cached ("New XPUB needed" → PIN → scan).
        observeSatochipXpubScan(nfcViewModel) { isoDep ->
            val callback = satochipScanCallback
            if (callback == null) {
                nfcViewModel.satochip.onFailure(SatochipException.CardLost())
            } else {
                callback(isoDep, nfcViewModel.satochip)
            }
        }
    }

    /** "New XPUB needed" for a Satochip key; OK asks for the PIN and scans the card. */
    fun requestSatochipXpub(onCancel: () -> Unit) {
        showSatochipXpubPrompt(nfcViewModel, onCancel)
    }

    fun setSatochipScanCallback(callback: (IsoDep, SatochipNfcController) -> Unit) {
        satochipScanCallback = callback
    }

    fun clearSatochipScanCallback() {
        satochipScanCallback = null
    }

    /** Clears [callback] only while it is still the one set (a screen below may have set its own). */
    fun clearSatochipScanCallback(callback: (IsoDep, SatochipNfcController) -> Unit) {
        if (satochipScanCallback === callback) satochipScanCallback = null
    }

    fun requestTapSignerCaching() {
        startNfcFlow(REQUEST_NFC_TOPUP_XPUBS, getString(R.string.nc_membership_rescan_tapsigner_new_xpub))
    }

    fun setTapSignerCachingCallback(callback: (IsoDep?, String) -> Unit) {
        tapSignerCachingCallback = callback
    }

    fun clearTapSignerCachingCallback() {
        tapSignerCachingCallback = null
    }

    val groupId: String
            by lazy(LazyThreadSafetyMode.NONE) { intent.getStringExtra(MembershipArgs.GROUP_ID).orEmpty() }

    val walletId: String
            by lazy(LazyThreadSafetyMode.NONE) {
                intent.getStringExtra(MembershipArgs.WALLET_ID).orEmpty()
            }

    val inheritanceType: String?
            by lazy(LazyThreadSafetyMode.NONE) {
                intent.getStringExtra(MembershipArgs.INHERITANCE_TYPE)
            }

    val changeTimelockFlow: Int
            by lazy(LazyThreadSafetyMode.NONE) {
                intent.getIntExtra(MembershipArgs.CHANGE_TIMELOCK_FLOW, -1)
            }

    val slug: String?
            by lazy(LazyThreadSafetyMode.NONE) {
                intent.getStringExtra(MembershipArgs.SLUG)
            }

    val onChainReplaceWalletId: String
        get() = viewModel.onChainReplaceWalletId

    fun setOnChainReplaceWalletId(walletId: String) {
        viewModel.onChainReplaceWalletId = walletId
    }

    fun setGroupId(groupId: String) {
        intent.putExtra(MembershipArgs.GROUP_ID, groupId)
    }

    override fun initializeBinding(): ActivityNavigationBinding {
        return ActivityNavigationBinding.inflate(layoutInflater)
    }

    companion object {
        const val EXTRA_GROUP_STEP = "group_step"
        const val EXTRA_KEY_WALLET_ID = "wallet_id"
        const val EXTRA_INHERITANCE_TYPE = "inheritance_type"
        const val EXTRA_CHANGE_TIMELOCK_FLOW = "change_timelock_flow"
        private const val REQUEST_NFC_TOPUP_XPUBS = 2001

        fun buildIntent(
            activity: Activity,
            args: MembershipArgs
        ) = Intent(activity, MembershipActivity::class.java).apply {
            putExtras(args.buildBundle())
        }

        fun openRegisterWalletIntent(
            activity: Activity,
            args: MembershipArgs
        ) = Intent(activity, MembershipActivity::class.java).apply {
            putExtras(args.buildBundle())
        }

        fun openWalletCreatedSuccessIntent(
            activity: Activity,
            args: MembershipArgs
        ) = Intent(activity, MembershipActivity::class.java).apply {
            putExtras(args.buildBundle())
        }
    }
}