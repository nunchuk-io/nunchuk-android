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

package com.nunchuk.android.wallet.components.upload

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import com.nunchuk.android.core.manager.ActivityManager
import com.nunchuk.android.core.share.IntentSharingController
import com.nunchuk.android.core.sheet.BottomSheetOption
import com.nunchuk.android.core.sheet.SheetOption
import com.nunchuk.android.core.sheet.SheetOptionType
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.nav.args.UploadConfigurationArgs
import com.nunchuk.android.nav.args.UploadConfigurationType
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.wallet.R
import com.nunchuk.android.wallet.components.base.BaseWalletConfigActivity
import com.nunchuk.android.wallet.components.upload.UploadConfigurationEvent.ExportColdcardSuccess
import com.nunchuk.android.wallet.databinding.ActivityWalletUploadConfigurationBinding
import com.nunchuk.android.widget.util.setLightStatusBar
import com.nunchuk.android.widget.util.setOnDebounceClickListener
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class UploadConfigurationActivity : BaseWalletConfigActivity<ActivityWalletUploadConfigurationBinding>() {

    private val args: UploadConfigurationArgs by lazy { UploadConfigurationArgs.deserializeFrom(intent) }

    private val launcher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            handleRegisterDone()
        }

    private val sharingController: IntentSharingController by lazy { IntentSharingController.from(this, launcher) }

    private var isColdCardExportFlow = false

    override fun initializeBinding() = ActivityWalletUploadConfigurationBinding.inflate(layoutInflater)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isColdCardExportFlow = savedInstanceState?.getBoolean(KEY_COLDCARD_EXPORT_FLOW) ?: false

        setLightStatusBar()
        setupViews()
        sharedViewModel.init(args.walletId)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_COLDCARD_EXPORT_FLOW, isColdCardExportFlow)
        super.onSaveInstanceState(outState)
    }

    private fun setupViews() {
        binding.description.text = if (args.isOnChainFlow) {
            getString(R.string.nc_wallet_upload_configuration_onchain)
        } else {
            getString(R.string.nc_wallet_upload_configuration)
        }
        binding.btnExportConfiguration.setOnDebounceClickListener {
            showExportOptions()
        }
        binding.btnSkipUpload.setOnDebounceClickListener {
            handleRegisterDone()
        }
        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
    }

    override fun onSaveFileLocalSuccess() {
        handleRegisterDone()
    }

    private fun handleRegisterDone() {
        if (args.type == UploadConfigurationType.RegisterOnly) {
            finish()
        } else if (args.isOnChainFlow) {
            openWalletCreatedSuccess()
        } else {
            goToWalletConfigScreen()
        }
    }

    override fun handleSharedEvent(event: UploadConfigurationEvent) {
        super.handleSharedEvent(event)
        when (event) {
            is ExportColdcardSuccess -> {
                shareConfigurationFile(event.filePath)
            }
            is UploadConfigurationEvent.DoneScanQr -> {
                // In the on-chain create flow this screen is the last step before the wallet
                // success screen, so finishing alone would drop the user back on the create step.
                if (args.isOnChainFlow) handleRegisterDone() else finish()
            }
            else -> {}
        }
    }

    override fun onOptionClicked(option: SheetOption) {
        if (option.type == SheetOptionType.EXPORT_COLDCARD_VIA_FILE || option.type == SheetOptionType.TYPE_EXPORT_BBQR) {
            startActivity(
                RegisterColdCardWalletActivity.createIntent(
                    context = this,
                    walletId = args.walletId,
                    isExportViaFile = option.type == SheetOptionType.EXPORT_COLDCARD_VIA_FILE,
                    groupId = args.groupId,
                    replacedWalletId = args.replacedWalletId,
                    quickWalletParam = args.quickWalletParam,
                    isMembershipFlow = args.isOnChainFlow,
                    uploadConfigurationType = args.type
                )
            )
            return
        }
        super.onOptionClicked(option)
        when (option.type) {
            SheetOptionType.TYPE_EXPORT_QR, SheetOptionType.TYPE_EXPORT_AS_QR -> {
                val isMiniscriptWallet = sharedViewModel.getIsMiniscriptWallet()
                val wallet = sharedViewModel.getWallet()
                if (wallet != null) {
                    showExportQRTypeOption(wallet, isMiniscriptWallet)
                }
            }
            SheetOptionType.TYPE_EXPORT_FILE -> {
                showSaveShareOption()
            }
            SheetOptionType.TYPE_EXPORT_BSMS -> {
                sharedViewModel.handleExportBSMS()
            }
            SheetOptionType.TYPE_EXPORT_DESCRIPTOR -> {
                sharedViewModel.exportDescriptor()
            }
            SheetOptionType.TYPE_EXPORT_TO_COLD_CARD -> {
                isColdCardExportFlow = true
                showExportColdcardOptions()
            }
        }
    }

    fun showExportOptions() {
        if (args.isOnChainFlow) {
            showOnChainFlowExportOptions()
        } else {
            BottomSheetOption.newInstance(
                listOf(
                    SheetOption(
                        type = SheetOptionType.TYPE_EXPORT_QR,
                        resId = R.drawable.ic_qr,
                        stringId = R.string.nc_export_configuration_qr_code
                    ),
                    SheetOption(
                        type = SheetOptionType.TYPE_EXPORT_FILE,
                        resId = R.drawable.ic_share,
                        stringId = R.string.nc_wallet_save_configuration
                    ),
                )
            ).show(supportFragmentManager, "BottomSheetOption")
        }
    }

    private fun showOnChainFlowExportOptions() {
        val wallet = sharedViewModel.getWallet() ?: return
        val isMultisig = wallet.signers.size > 1
        val addressType = wallet.addressType
        val isSupportedType = addressType == AddressType.LEGACY ||
                addressType == AddressType.NESTED_SEGWIT ||
                addressType == AddressType.NATIVE_SEGWIT || addressType == AddressType.TAPROOT

        val isMiniscript = sharedViewModel.getIsMiniscriptWallet()

        val options = mutableListOf<SheetOption>()
        options.add(SheetOption(SheetOptionType.TYPE_EXPORT_BSMS, stringId = R.string.nc_bsms))
        options.add(SheetOption(SheetOptionType.TYPE_EXPORT_DESCRIPTOR, stringId = R.string.nc_descriptor))

        // Show COLDCARD only for multisig and supported address types
        if (isMultisig && isSupportedType) {
            options.add(SheetOption(SheetOptionType.TYPE_EXPORT_TO_COLD_CARD, stringId = R.string.nc_coldcard))
        }

        // Wallet QR (BC-UR2) — same rule as the wallet-config export sheet. Air-gapped devices
        // such as Passport can only take the wallet this way, so it has to be offered here too.
        if (!isMiniscript && addressType != AddressType.TAPROOT && isMultisig) {
            options.add(
                SheetOption(
                    SheetOptionType.TYPE_EXPORT_AS_QR,
                    stringId = R.string.nc_text_wallet_qr_code
                )
            )
        }

        BottomSheetOption.newInstance(
            title = getString(R.string.nc_select_export_format),
            options = options
        ).show(supportFragmentManager, "BottomSheetOption")
    }

    private fun shareConfigurationFile(filePath: String?) {
        if (filePath.isNullOrEmpty().not()) {
            sharingController.shareFile(filePath)
        }
    }

    override fun shareFile() {
        if (isColdCardExportFlow) {
            handleColdcardExportToFile(false)
            isColdCardExportFlow = false
        } else {
            super.shareFile()
        }
    }

    override fun saveFileToLocal() {
        if (isColdCardExportFlow) {
            handleColdcardExportToFile(true)
            isColdCardExportFlow = false
        } else {
            super.saveFileToLocal()
        }
    }

    private fun goToWalletConfigScreen() {
        navigator.openWalletConfigScreen(this, args.walletId)
        ActivityManager.popUntilRoot()
    }

    private fun openWalletCreatedSuccess() {
        navigator.openMembershipActivity(
            activityContext = this,
            groupStep = MembershipStage.CREATE_WALLET_SUCCESS,
            walletId = args.walletId,
            groupId = args.groupId,
            replacedWalletId = args.replacedWalletId,
            quickWalletParam = args.quickWalletParam
        )
        ActivityManager.popUntilRoot()
    }

    companion object {
        private const val KEY_COLDCARD_EXPORT_FLOW = "KEY_COLDCARD_EXPORT_FLOW"

        fun start(
            activityContext: Context,
            args: UploadConfigurationArgs
        ) {
            activityContext.startActivity(
                Intent(activityContext, UploadConfigurationActivity::class.java).apply {
                    putExtras(args.buildBundle())
                }
            )
        }
    }
}