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

package com.nunchuk.android.main.membership.onchaintimelock.addkey

import com.nunchuk.android.main.membership.annotatedStringWithStyledArg
import android.app.Activity
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import com.nunchuk.android.model.inheritance.InheritanceSection
import com.nunchuk.android.model.inheritance.RecoveredKey
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.fragment.app.clearFragmentResult
import androidx.fragment.app.setFragmentResultListener
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.nunchuk.android.compose.NcCircleImage
import com.nunchuk.android.compose.NcDashLineBox
import com.nunchuk.android.compose.NcOutlineButton
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcTag
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.compose.provider.SignerModelProvider
import com.nunchuk.android.compose.pullrefresh.PullRefreshIndicator
import com.nunchuk.android.compose.pullrefresh.pullRefresh
import com.nunchuk.android.compose.pullrefresh.rememberPullRefreshState
import com.nunchuk.android.core.sheet.BottomSheetOptionListener
import com.nunchuk.android.core.sheet.SheetOption
import com.nunchuk.android.core.sheet.SheetOptionType
import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.core.signer.OnChainInheritanceRoute
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.signer.SignerIntroFlow
import com.nunchuk.android.core.signer.SignerIntroRequest
import com.nunchuk.android.core.util.BackUpSeedPhraseType
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.orDefault
import com.nunchuk.android.core.util.showError
import com.nunchuk.android.core.util.toReadableDrawableResId
import com.nunchuk.android.core.util.toReadableSignerType
import com.nunchuk.android.main.R
import com.nunchuk.android.main.membership.MembershipActivity
import com.nunchuk.android.main.membership.key.list.TapSignerListBottomSheetFragment
import com.nunchuk.android.main.membership.onchaintimelock.customize.CustomizeInheritanceIntroFragment
import com.nunchuk.android.main.membership.onchaintimelock.customize.FallbackInheritanceIntroFragment
import com.nunchuk.android.main.membership.onchaintimelock.setuptimelock.FallbackTimelockTarget
import com.nunchuk.android.model.toTimelockExtra
import com.nunchuk.android.main.membership.key.list.TapSignerListBottomSheetFragmentArgs
import com.nunchuk.android.main.membership.model.AddKeyOnChainData
import com.nunchuk.android.main.membership.model.StepData
import com.nunchuk.android.main.membership.model.getButtonText
import com.nunchuk.android.main.membership.model.getLabel
import com.nunchuk.android.main.membership.model.resId
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.TimelockBased
import com.nunchuk.android.model.VerifyType
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.byzantine.isFacilitatorAdmin
import com.nunchuk.android.model.byzantine.toRole
import com.nunchuk.android.model.isAddInheritanceKey
import com.nunchuk.android.nav.args.AddAirSignerArgs
import com.nunchuk.android.nav.args.BackUpSeedPhraseArgs
import com.nunchuk.android.nav.args.SetupMk4Args
import com.nunchuk.android.share.membership.MembershipFragment
import com.nunchuk.android.share.membership.MembershipStepManager
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.share.result.isExitWizard
import com.nunchuk.android.signer.bitbox.BitBoxActivity
import com.nunchuk.android.signer.ledger.LedgerActivity
import com.nunchuk.android.signer.mk4.inheritance.ColdCardIntroFragment
import com.nunchuk.android.signer.tapsigner.NfcSetupActivity
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.utils.parcelable
import com.nunchuk.android.widget.NCInfoDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Collections.emptyList
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@AndroidEntryPoint
class OnChainTimelockAddKeyListFragment : MembershipFragment(), BottomSheetOptionListener {

    private val viewModel by viewModels<OnChainTimelockAddKeyListViewModel>()
    private val args: OnChainTimelockAddKeyListFragmentArgs by navArgs()

    private var selectedSignerTag: SignerTag?
        get() = viewModel.selectedSignerTag
        set(value) {
            viewModel.selectedSignerTag = value
        }

    private val signerIntroLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.isExitWizard()) {
            requireActivity().finish()
            return@registerForActivityResult
        }
        if (result.resultCode == Activity.RESULT_OK) viewModel.onDraftSignerIntroCompleted()
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val data = result.data!!
            val signerModel = data.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER)
            val requestDesktopSignerTag =
                data.getSerializableExtra(GlobalResultKey.EXTRA_SIGNER_TAG) as? SignerTag
            handleSignerIntroResult(signerModel, requestDesktopSignerTag)
        }
    }

    private val isKeyHolderLimited: Boolean
        get() = args.role == AssistedWalletRole.KEYHOLDER_LIMITED.name

    private val isFacilitatorAdmin: Boolean
        get() = args.role?.toRole?.isFacilitatorAdmin == true

    private var currentKeyData: AddKeyOnChainData?
        get() = viewModel.currentKeyData
        set(value) {
            viewModel.currentKeyData = value
        }

    /** Set while a configurable-draft slot is being filled: its account replaces "signers so far". */
    private var currentDraftOptions: DraftAddOptions?
        get() = viewModel.currentDraftOptions
        set(value) {
            viewModel.currentDraftOptions = value
        }

    /** The account the device flow reads: the draft slot's, else one per signer already on the card. */
    private fun targetAccountIndex(): Int =
        currentDraftOptions?.accountIndex ?: currentKeyData?.signers?.size ?: 0

    /** The device the account must come off, when it is another account of a known key. */
    private fun targetSameDevice(): SignerModel? =
        if (currentDraftOptions != null) currentDraftOptions?.sameDevice else currentKeyData?.signers?.firstOrNull()

    private fun isTargetInheritanceKey(): Boolean =
        currentDraftOptions?.isInheritance ?: (currentKeyData?.type?.isAddInheritanceKey == true)

    /** A draft primary-inheritance or fallback slot is one account of the device (KEY-05b / KEY-05c). */
    private fun targetInheritanceRoute(): OnChainInheritanceRoute? = currentDraftOptions?.inheritanceRoute()

    private val addTapSignerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER)?.let { signerModel ->
                    viewModel.addExistingTapSignerKey(
                        signerModel,
                        currentKeyData,
                        (activity as MembershipActivity).walletId
                    )
                }
            }
        }

    /** A new Satochip set up for this slot: its account 0 (then account 1) is read off the card. */
    private val addSatochipLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER)?.let { signerModel ->
                    addSatochipKey(signerModel)
                }
            }
        }

    private fun addSatochipKey(signerModel: SignerModel) {
        viewModel.addExistingSatochipKey(
            signerModel,
            currentKeyData,
            (activity as MembershipActivity).walletId
        )
    }

    /**
     * Tail end of "verify your inheritance key seed phrase": the user restored the seed onto the
     * device and re-added it, and the flow hands back the fingerprint it saw. Matching it against
     * the key on the card is what the verification is, so mark the step verified from here.
     */
    private val verifyBackUpSeedPhraseLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.isExitWizard()) {
                requireActivity().finish()
                return@registerForActivityResult
            }
            val verifiedXfp = result.data?.getStringExtra(GlobalResultKey.EXTRA_VERIFIED_XFP)
            if (result.resultCode == Activity.RESULT_OK && !verifiedXfp.isNullOrEmpty()) {
                // The restored account, when the device handed it over (Ledger / BitBox).
                val recoveredKey = result.data?.parcelable<RecoveredKey>(GlobalResultKey.EXTRA_RECOVERED_KEY)
                    ?.takeIf { it.xfp.equals(verifiedXfp, ignoreCase = true) }
                viewModel.setKeyVerified(verifiedXfp, recoveredKey)
            }
        }

    private val addLedgerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SingleSigner>(GlobalResultKey.EXTRA_SIGNER)?.let { signer ->
                    viewModel.onSelectedExistingHardwareSigner(signer, currentKeyData)
                    return@registerForActivityResult
                }
                if (data.getStringExtra(LedgerActivity.EXTRA_RESULT_ACTION) == LedgerActivity.RESULT_ACTION_OPEN_DESKTOP_FLOW) {
                    openRequestAddDesktopKey(SignerTag.LEDGER)
                }
            }
        }

    private val addBitBoxLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SingleSigner>(GlobalResultKey.EXTRA_SIGNER)?.let { signer ->
                    viewModel.onSelectedExistingHardwareSigner(signer, currentKeyData)
                    return@registerForActivityResult
                }
                if (data.getStringExtra(BitBoxActivity.EXTRA_RESULT_ACTION) == BitBoxActivity.RESULT_ACTION_OPEN_DESKTOP_FLOW) {
                    openRequestAddDesktopKey(SignerTag.BITBOX)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setContent {
                AddKeyListScreen(
                    viewModel,
                    membershipStepManager,
                    ::handleShowMore,
                    groupId = args.groupId.orEmpty(),
                    isAddOnly = args.isAddOnly,
                    role = args.role,
                    onCustomizePrimaryClicked = ::onCustomizePrimaryClicked,
                    onAddFallbackClicked = ::onAddFallbackClicked,
                    onFallbackTimelockClicked = ::onFallbackTimelockClicked,
                    onConfigTimelockClicked = { data ->
                        if (isKeyHolderLimited) {
                            showFacilitatorInfoDialog()
                            return@AddKeyListScreen
                        }
                        val timelockExtra =
                            data.stepDataMap[MembershipStep.TIMELOCK]?.timelock
                        findNavController().navigate(
                            OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToOnChainSetUpTimelockFragment(
                                groupId = args.groupId ?: (activity as MembershipActivity).groupId,
                                timelockExtra = timelockExtra,
                                // No firstFallbackTimelock: setup saves a primary time at/after
                                // Fallback 1 and the backend flags the fallback (SET-13b, Huy 2026-11-11).
                            )
                        )
                    })
            }
        }
    }

    /**
     * SET-02a intro the first time (primary still the guided default), the PRI-02 policy sheet once
     * the primary is customized.
     */
    private fun onCustomizePrimaryClicked() {
        if (isKeyHolderLimited || isFacilitatorAdmin) {
            showFacilitatorInfoDialog()
            return
        }
        if (viewModel.state.value.isPrimaryCustomized) {
            viewModel.showPrimaryPolicySheet()
        } else {
            findNavController().navigate(
                OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToCustomizeInheritanceIntroFragment()
            )
        }
    }

    /** FBK-01 before the first fallback; the policy sheet (FBK-01a) straight away for the next ones. */
    private fun onAddFallbackClicked() {
        if (isKeyHolderLimited || isFacilitatorAdmin) {
            showFacilitatorInfoDialog()
            return
        }
        if (viewModel.state.value.fallbacks.isEmpty()) {
            findNavController().navigate(
                OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToFallbackInheritanceIntroFragment()
            )
        } else {
            viewModel.showAddFallbackSheet()
        }
    }

    /** Configure / Change on a fallback's timelock card (TIME-01 / TIME-02), bounded by its neighbours. */
    private fun onFallbackTimelockClicked(index: Int) {
        if (isKeyHolderLimited || isFacilitatorAdmin) {
            showFacilitatorInfoDialog()
            return
        }
        val state = viewModel.state.value
        val fallbacks = state.fallbacks
        val fallback = fallbacks.firstOrNull { it.index == index } ?: return
        val previous = if (index == 0) {
            state.inheritancePolicy?.primary?.timelock
        } else {
            fallbacks.firstOrNull { it.index == index - 1 }?.timelock
        }
        findNavController().navigate(
            OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToOnChainSetUpTimelockFragment(
                groupId = args.groupId ?: (activity as MembershipActivity).groupId,
                timelockExtra = fallback.timelock?.toTimelockExtra(),
                fallbackTarget = FallbackTimelockTarget(
                    index = index,
                    keyCount = fallback.n,
                    previous = previous?.toTimelockExtra(),
                    next = fallbacks.firstOrNull { it.index == index + 1 }?.timelock?.toTimelockExtra(),
                ),
            )
        )
    }

    override fun extraMoreOptions(): List<SheetOption> =
        if (viewModel.state.value.isPrimaryCustomized && !isKeyHolderLimited && !isFacilitatorAdmin) {
            listOf(
                SheetOption(
                    type = SheetOptionType.TYPE_CANCEL_INHERITANCE_CUSTOMIZATION,
                    label = getString(R.string.nc_cancel_customization),
                    subStringId = R.string.nc_cancel_customization_desc,
                )
            )
        } else {
            emptyList()
        }

    override fun onOptionClicked(option: SheetOption) {
        super.onOptionClicked(option)
        if (option.type == SheetOptionType.TYPE_CANCEL_INHERITANCE_CUSTOMIZATION) {
            viewModel.cancelPrimaryCustomization()
        }
    }

    private fun showFacilitatorInfoDialog() {
        NCInfoDialog(requireActivity())
            .showDialog(message = getString(R.string.nc_info_facilitator))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observer()
        setFragmentResultListener(TapSignerListBottomSheetFragment.REQUEST_KEY) { _, bundle ->
            val data = TapSignerListBottomSheetFragmentArgs.fromBundle(bundle)
            if (data.signers.isNotEmpty()) {
                when (data.type) {
                    SignerType.NFC -> viewModel.addExistingTapSignerKey(
                        data.signers.first(),
                        currentKeyData,
                        (activity as MembershipActivity).walletId
                    )

                    SignerType.SATOCHIP_NFC -> addSatochipKey(data.signers.first())

                    else -> {
                        val signer = data.signers.first()
                        val selectedSignerTag = selectedSignerTag
                        if (signer.type == SignerType.AIRGAP && signer.tags.isEmpty() && selectedSignerTag != null) {
                            viewModel.onUpdateSignerTag(signer, selectedSignerTag)
                        } else {
                            viewModel.onSelectedExistingHardwareSigner(
                                signer.toSingleSigner(),
                                currentKeyData
                            )
                        }
                    }
                }
            } else {
                handleSignerTypeLogic(data.type, selectedSignerTag)
            }
            clearFragmentResult(TapSignerListBottomSheetFragment.REQUEST_KEY)
        }
        setFragmentResultListener(CustomizeInheritanceIntroFragment.REQUEST_KEY) { _, bundle ->
            if (bundle.getBoolean(CustomizeInheritanceIntroFragment.EXTRA_CONTINUE)) {
                viewModel.showPrimaryPolicySheet()
            }
            clearFragmentResult(CustomizeInheritanceIntroFragment.REQUEST_KEY)
        }
        setFragmentResultListener(FallbackInheritanceIntroFragment.REQUEST_KEY) { _, bundle ->
            val m = bundle.getInt(FallbackInheritanceIntroFragment.EXTRA_M)
            val n = bundle.getInt(FallbackInheritanceIntroFragment.EXTRA_N)
            if (m > 0 && n > 0) viewModel.addFallback(m, n)
            clearFragmentResult(FallbackInheritanceIntroFragment.REQUEST_KEY)
        }
        setFragmentResultListener(ColdCardIntroFragment.REQUEST_KEY) { _, bundle ->
            val signerTag = bundle.getSerializable(GlobalResultKey.EXTRA_SIGNER_TAG) as? SignerTag
            if (signerTag != null) {
                handleHardwareSignerTag(signerTag)
            }
            clearFragmentResult(ColdCardIntroFragment.REQUEST_KEY)
        }

        // Setup TapSigner caching with MembershipActivity
        val membershipActivity = activity as? MembershipActivity
        membershipActivity?.setTapSignerCachingCallback { isoDep, cvc ->
            viewModel.cacheTapSignerXpub(isoDep, cvc)
        }

        // Observe requestCacheTapSignerXpubEvent state to handle TapSigner caching
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.state.collect { state ->
                if (state.requestCacheTapSignerXpubEvent) {
                    membershipActivity?.requestTapSignerCaching()
                    viewModel.resetRequestCacheTapSignerXpub()
                }
            }
        }

        // A Satochip account that is not cached ("New XPUB needed" → PIN → scan of that card).
        membershipActivity?.setSatochipScanCallback { isoDep, controller ->
            viewModel.onSatochipCardScanned(isoDep, controller)
        }
        flowObserver(viewModel.state.map { it.requestSatochipXpub }.distinctUntilChanged()) { isRequested ->
            if (isRequested) {
                viewModel.onSatochipXpubRequestHandled()
                membershipActivity?.requestSatochipXpub(onCancel = viewModel::cancelSatochipXpub)
            }
        }

        if (isFacilitatorAdmin) {
            showFacilitatorInfoDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Clear TapSigner caching callback when fragment is destroyed
        val membershipActivity = activity as? MembershipActivity
        membershipActivity?.clearTapSignerCachingCallback()
        membershipActivity?.clearSatochipScanCallback()
    }

    private fun handleSignerIntroResult(signerModel: SignerModel?, requestDesktopSignerTag: SignerTag?) {
        val signerTag =
            requestDesktopSignerTag ?: signerModel?.tags?.firstOrNull { it != SignerTag.INHERITANCE }
        selectedSignerTag = signerTag

        when {
            signerModel != null -> {
                // Handle single signer
                val signer = signerModel
                val signerType = if (signer.type == SignerType.COLDCARD_NFC || signer.tags.contains(SignerTag.COLDCARD)) {
                    SignerType.COLDCARD_NFC
                } else {
                    signer.type
                }
                when (signerType) {
                    SignerType.NFC -> viewModel.addExistingTapSignerKey(
                        signer,
                        currentKeyData,
                        (activity as MembershipActivity).walletId
                    )

                    SignerType.SATOCHIP_NFC -> addSatochipKey(signer)

                    else -> {
                        val currentSelectedSignerTag = selectedSignerTag
                        if (signer.type == SignerType.AIRGAP && signer.tags.isEmpty() && currentSelectedSignerTag != null) {
                            viewModel.onUpdateSignerTag(signer, currentSelectedSignerTag)
                        } else {
                            viewModel.onSelectedExistingHardwareSigner(
                                signer.toSingleSigner(),
                                currentKeyData
                            )
                        }
                    }
                }
            }

            // The key picker already offered this phone's keys after "Before you use this device":
            // a tag back means "Add new key", so open the device instead of offering them again.
            signerTag != null && currentDraftOptions?.showDeviceSafety == true -> {
                openInAppHardwareOrDesktopFlow(signerTag)
            }

            signerTag != null -> {
                handleHardwareSignerTag(signerTag)
            }
        }
    }

    private fun handleHardwareSignerTag(tag: SignerTag) {
        selectedSignerTag = tag
        val hardwareSigners = viewModel.getHardwareSigners(tag)
        if (hardwareSigners.isNotEmpty()) {
            findNavController().navigate(
                OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToTapSignerListBottomSheetFragment(
                    hardwareSigners.toTypedArray(),
                    SignerType.HARDWARE,
                    "",
                    true
                )
            )
        } else {
            openInAppHardwareOrDesktopFlow(tag)
        }
    }

    /** Keys already in this setup, so the key picker never offers one of them for another slot. */
    private fun getAllExistingSigners(): List<SignerModel> {
        val draftSigners = viewModel.state.value.draftCards.flatMap { card -> card.slots.mapNotNull { it.signer } }
        return viewModel.key.value.flatMap { it.getAllSigners() } + draftSigners
    }

    /**
     * Ledger and BitBox pair with the app over BLE/USB; every other hardware key (Trezor,
     * COLDCARD over USB, Jade) is desktop-only here.
     */
    private fun openInAppHardwareOrDesktopFlow(tag: SignerTag) {
        when (tag) {
            SignerTag.LEDGER -> openLedgerFlow()
            SignerTag.BITBOX -> openBitBoxFlow()
            else -> openRequestAddDesktopKey(tag)
        }
    }

    /**
     * A key slot here holds two accounts of the same device, so the account to read is however
     * many signers the slot already has, and the second one has to come off the first one's device.
     */
    private fun openLedgerFlow() {
        addLedgerLauncher.launch(
            LedgerActivity.buildIntent(
                activityContext = requireActivity(),
                isMembershipFlow = true,
                accountIndex = targetAccountIndex(),
                expectedXfp = targetSameDevice()?.fingerPrint.orEmpty(),
            )
        )
    }

    /** Same two-accounts-of-one-device rule as [openLedgerFlow]. */
    private fun openBitBoxFlow() {
        addBitBoxLauncher.launch(
            BitBoxActivity.buildIntent(
                activityContext = requireActivity(),
                isMembershipFlow = true,
                accountIndex = targetAccountIndex(),
                expectedXfp = targetSameDevice()?.fingerPrint.orEmpty(),
            )
        )
    }

    private fun openRequestAddDesktopKey(tag: SignerTag) {
        membershipStepManager.currentStep?.let { step ->
            findNavController().navigate(
                OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToAddDesktopKeyFragment(
                    tag,
                    step
                )
            )
        }
    }

    private fun handleSelectAddAirgapType(tag: SignerTag?) {
        navigator.openAddAirSignerScreen(
            activityContext = requireActivity(),
            args = AddAirSignerArgs(
                isMembershipFlow = true,
                tag = tag,
                step = membershipStepManager.currentStep,
                onChainAddSignerParam = OnChainAddSignerParam(
                    flags = if (isTargetInheritanceKey()) OnChainAddSignerParam.FLAG_ADD_INHERITANCE_SIGNER else OnChainAddSignerParam.FLAG_ADD_SIGNER,
                    keyIndex = targetAccountIndex(),
                    currentSigner = targetSameDevice(),
                    existingSigners = getAllExistingSigners(),
                    inheritanceRoute = targetInheritanceRoute(),
                )
            )
        )
    }

    private fun observer() {
        flowObserver(viewModel.event) { event ->
            when (event) {
                is AddKeyListEvent.OnAddKey -> {
                    currentDraftOptions = event.draftOptions
                    handleOnAddKey(event.data)
                }
                is AddKeyListEvent.OnVerifySigner -> {
                    if (event.signer.type == SignerType.NFC) {
                        if (event.isBackupNfc) {
                            openBackupTapSigner(event)
                        } else {
                            openVerifyTapSigner(event)
                        }
                    } else {
                        openVerifyColdCard(event)
                    }
                }

                AddKeyListEvent.OnAddAllKey -> onAddAllKey()

                is AddKeyListEvent.OnKeyVerified -> openVerifyBackUpSuccess(event.fallbackNumber)

                is AddKeyListEvent.ShowError -> showError(event.message)
                is AddKeyListEvent.ShowErrorRes -> showError(getString(event.messageRes, *event.args.toTypedArray()))
                is AddKeyListEvent.OpenDraftDeviceFlow -> {
                    currentKeyData = event.data
                    currentDraftOptions = event.options
                    handleSignerTypeLogic(event.type, event.tag)
                }
                AddKeyListEvent.SelectAirgapType -> {

                }

                AddKeyListEvent.RequireReopenWallet -> requireActivity().finish()

                is AddKeyListEvent.HandleSignerTypeLogic -> {
                    handleSignerTypeLogic(event.type, event.tag)
                }

                is AddKeyListEvent.UpdateSignerTag -> {
                    handleSignerTypeLogic(event.signer.type, event.signer.tags.firstOrNull())
                }
            }
        }

        // Handle shouldShowKeyAdded for group wallet
        flowObserver(viewModel.state) { state ->
            if (state.shouldShowKeyAdded) {
                viewModel.markHandledShowKeyAdded()
                findNavController().navigate(
                    OnChainTimelockAddKeyListFragmentDirections.actionOnChainTimelockAddKeyListFragmentToKeyAddedToGroupWalletFragment()
                )
            }
        }
    }

    private fun onAddAllKey() {
        if (viewModel.isGroupWallet) {
            findNavController().popBackStack(R.id.addGroupKeyStepFragment, false)
        } else {
            findNavController().popBackStack(R.id.addKeyStepFragment, false)
        }
    }

    private fun handleOnAddKey(data: AddKeyOnChainData) {
        // Get the actual next step to determine what UI to show
        val nextStep = data.getNextStepToAdd() ?: data.type

        when (nextStep) {
            MembershipStep.ADD_SEVER_KEY -> {
                if (viewModel.isGroupWallet) {
                    navigator.openConfigGroupServerKeyActivity(
                        activityContext = requireActivity(),
                        groupStep = MembershipStage.NONE,
                        groupId = args.groupId.orEmpty()
                    )
                } else {
                    navigator.openConfigServerKeyActivity(
                        activityContext = requireActivity(),
                        groupStep = MembershipStage.NONE
                    )
                }
            }

            else -> handleHardwareKeyAdd(
                data
            )
        }
    }

    private fun handleHardwareKeyAdd(data: AddKeyOnChainData) {
        currentKeyData = data
        currentDraftOptions?.let { options ->
            openDraftSignerIntro(options)
            return
        }
        // Get the next step to determine what to add
        val nextStep = data.getNextStepToAdd() ?: data.type
        val allSigners = data.getAllSigners()
        val groupId = args.groupId ?: (activity as MembershipActivity).groupId

        if (viewModel.state.value.isCustomized && !nextStep.isAddInheritanceKey) {
            navigator.openSignerIntroScreen(
                launcher = signerIntroLauncher,
                activityContext = requireActivity(),
                request = SignerIntroRequest(
                    canRestartWizard = canRestartWizard,
                    walletId = (activity as MembershipActivity).walletId,
                    groupId = groupId,
                    flow = SignerIntroFlow.OnChainTimelockKey(
                        keyIndex = allSigners.size,
                        currentSigner = allSigners.firstOrNull(),
                        existingSigners = getAllExistingSigners()
                    ),
                    walletType = WalletType.MINISCRIPT,
                ),
            )
            return
        }

        if (allSigners.isEmpty()) {
            // No signers exist, check if this is inheritance key or hardware key
            if (nextStep.isAddInheritanceKey) {
                // The picker comes first; it shows the seed-phrase guides only for a key type that has one.
                navigator.openSignerIntroScreen(
                    launcher = signerIntroLauncher,
                    activityContext = requireActivity(),
                    request = SignerIntroRequest(
                        canRestartWizard = canRestartWizard,
                        walletId = (activity as MembershipActivity).walletId,
                        groupId = groupId,
                        flow = SignerIntroFlow.OnChainTimelockKey(
                            isInheritanceKey = true,
                            keyIndex = allSigners.size,
                            existingSigners = getAllExistingSigners()
                        ),
                        walletType = WalletType.MINISCRIPT,
                    ),
                )
            } else {
                navigator.openSignerIntroScreen(
                    launcher = signerIntroLauncher,
                    activityContext = requireActivity(),
                    request = SignerIntroRequest(
                        canRestartWizard = canRestartWizard,
                        walletId = (activity as MembershipActivity).walletId,
                        groupId = groupId,
                        flow = SignerIntroFlow.OnChainTimelockKey(
                            keyIndex = allSigners.size,
                            currentSigner = allSigners.firstOrNull(),
                            existingSigners = getAllExistingSigners()
                        ),
                        walletType = WalletType.MINISCRIPT,
                    ),
                )
            }
        } else {
            val firstSigner = allSigners.first()

            // Special handling for TapSigner (SignerType.NFC) to add second signer for Acct 1
            if (firstSigner.type == SignerType.NFC && allSigners.size == 1) {
                viewModel.handleTapSignerAcct1Addition(
                    data,
                    firstSigner,
                    (activity as MembershipActivity).walletId
                )
                return
            }

            // Signers exist, delegate to ViewModel to handle the logic
            viewModel.handleSignerIndexCheck(
                data,
                firstSigner,
                (activity as MembershipActivity).walletId
            )
        }
    }

    /**
     * Key picker for a configurable-draft slot: the slot's account, the inheritance guide once per
     * setup, and "Before you use this device" ahead of a new device.
     */
    private fun openDraftSignerIntro(options: DraftAddOptions) {
        navigator.openSignerIntroScreen(
            launcher = signerIntroLauncher,
            activityContext = requireActivity(),
            request = SignerIntroRequest(
                canRestartWizard = canRestartWizard,
                walletId = (activity as MembershipActivity).walletId,
                groupId = args.groupId ?: (activity as MembershipActivity).groupId,
                flow = SignerIntroFlow.OnChainTimelockKey(
                    isInheritanceKey = options.isInheritance,
                    keyIndex = options.accountIndex,
                    currentSigner = options.sameDevice,
                    existingSigners = getAllExistingSigners(),
                    inheritanceGuide = options.inheritanceGuide,
                    fallbackNumber = options.fallbackNumber,
                    showInheritanceGuide = options.showInheritanceGuide,
                    showDeviceSafety = options.showDeviceSafety,
                    inheritanceRoute = options.inheritanceRoute(),
                ),
                walletType = WalletType.MINISCRIPT,
            ),
        )
    }

    private fun handleSignerTypeLogic(type: SignerType, tag: SignerTag?) {
        when (type) {
            SignerType.NFC -> openSetupTapSigner()

            SignerType.SATOCHIP_NFC -> openSetupSatochip()

            SignerType.COLDCARD_NFC -> {
                selectedSignerTag = SignerTag.COLDCARD
                openSetupColdCard()
            }

            SignerType.AIRGAP -> {
                selectedSignerTag = tag
                if (selectedSignerTag == SignerTag.COLDCARD) {
                    openSetupColdCard()
                    return
                }
                handleSelectAddAirgapType(tag)
            }

            SignerType.HARDWARE -> {
                selectedSignerTag = tag
                when (tag) {
                    SignerTag.LEDGER,
                    SignerTag.TREZOR,
                    SignerTag.BITBOX,
                    SignerTag.COLDCARD,
                    SignerTag.JADE,
                        -> openInAppHardwareOrDesktopFlow(tag)

                    else -> {}
                }
            }

            else -> {}
        }
        selectedSignerTag = null
    }

    private fun openSetupColdCard() {
        val groupId = args.groupId ?: (activity as MembershipActivity).groupId
        navigator.openSetupMk4(
            activity = requireActivity(),
            args = SetupMk4Args(
                fromMembershipFlow = true,
                groupId = groupId,
                walletId = (activity as MembershipActivity).walletId,
                onChainAddSignerParam = OnChainAddSignerParam(
                    flags = if (isTargetInheritanceKey()) OnChainAddSignerParam.FLAG_ADD_INHERITANCE_SIGNER else OnChainAddSignerParam.FLAG_ADD_SIGNER,
                    keyIndex = targetAccountIndex(),
                    currentSigner = targetSameDevice(),
                    existingSigners = getAllExistingSigners(),
                    inheritanceRoute = targetInheritanceRoute(),
                )
            )
        )
    }

    private fun openSetupTapSigner() {
        val groupId = args.groupId ?: (activity as MembershipActivity).groupId
        addTapSignerLauncher.launch(
            NfcSetupActivity.buildIntent(
                activity = requireActivity(),
                setUpAction = NfcSetupActivity.SETUP_TAP_SIGNER,
                fromMembershipFlow = true,
                groupId = groupId,
                walletId = (activity as MembershipActivity).walletId,
                onChainAddSignerParam = OnChainAddSignerParam(
                    flags = if (isTargetInheritanceKey()) OnChainAddSignerParam.FLAG_ADD_INHERITANCE_SIGNER else OnChainAddSignerParam.FLAG_ADD_SIGNER,
                    keyIndex = targetAccountIndex(),
                    currentSigner = targetSameDevice(),
                    existingSigners = getAllExistingSigners(),
                    inheritanceRoute = targetInheritanceRoute(),
                )
            )
        )
    }

    /** The Satochip add flow (assisted passphrase copy); it hands the master key back. */
    private fun openSetupSatochip() {
        navigator.openSatochipScreen(
            activity = requireActivity(),
            args = SatochipArgs(isAssisted = true, returnResult = true),
            launcher = addSatochipLauncher,
        )
    }

    private fun openVerifyTapSigner(event: AddKeyListEvent.OnVerifySigner) {
        navigator.openVerifyBackupTapSigner(
            activity = requireActivity(),
            fromMembershipFlow = true,
            backUpFilePath = event.filePath,
            masterSignerId = event.signer.fingerPrint,
            groupId = (activity as MembershipActivity).groupId,
            walletId = (activity as MembershipActivity).walletId,
            isOnChainBackUp = true,
        )
    }

    private fun openBackupTapSigner(event: AddKeyListEvent.OnVerifySigner) {
        navigator.openCreateBackUpTapSigner(
            activity = requireActivity(),
            fromMembershipFlow = true,
            masterSignerId = event.signer.fingerPrint,
            groupId = (activity as MembershipActivity).groupId,
            walletId = (activity as MembershipActivity).walletId,
            isOnChainBackUp = true,
        )
    }

    private fun openVerifyColdCard(event: AddKeyListEvent.OnVerifySigner) {
        navigator.openBackUpSeedPhraseActivity(
            requireActivity(),
            BackUpSeedPhraseArgs(
                type = BackUpSeedPhraseType.INTRO,
                canRestartWizard = canRestartWizard,
                signer = event.signer,
                groupId = (activity as MembershipActivity).groupId,
                walletId = (activity as MembershipActivity).walletId,
                // Scopes the key types offered when the restored key is re-added. The server
                // advertises an inheritance entry per wallet type, so without this the same
                // device is listed once for each of them.
                walletType = WalletType.MINISCRIPT,
                fallbackNumber = event.fallbackNumber,
            ),
            // Keys that re-add themselves in-app (Ledger, BitBox) report the restored device back
            // here; Coldcard and air-gap finish verification on their own screens and return nothing.
            launcher = verifyBackUpSeedPhraseLauncher,
        )
    }

    private fun openVerifyBackUpSuccess(fallbackNumber: Int?) {
        navigator.openBackUpSeedPhraseActivity(
            requireActivity(),
            BackUpSeedPhraseArgs(
                type = BackUpSeedPhraseType.SUCCESS,
                canRestartWizard = canRestartWizard,
                signer = null,
                groupId = (activity as MembershipActivity).groupId,
                walletId = (activity as MembershipActivity).walletId,
                fallbackNumber = fallbackNumber,
            )
        )
    }
}

@Composable
fun AddKeyListScreen(
    viewModel: OnChainTimelockAddKeyListViewModel = viewModel(),
    membershipStepManager: MembershipStepManager,
    onMoreClicked: () -> Unit = {},
    groupId: String = "",
    isAddOnly: Boolean = false,
    role: String? = null,
    onCustomizePrimaryClicked: () -> Unit = {},
    onAddFallbackClicked: () -> Unit = {},
    onFallbackTimelockClicked: (index: Int) -> Unit = {},
    onConfigTimelockClicked: (AddKeyOnChainData) -> Unit
) {
    val keys by viewModel.key.collectAsStateWithLifecycle()
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val remainingTime by membershipStepManager.remainingTime.collectAsStateWithLifecycle()
    val isGroupWallet = groupId.isNotEmpty()
    OnChainTimelockAddKeyListContent(
        onContinueClicked = viewModel::onContinueClicked,
        onAddClicked = viewModel::onAddKeyClicked,
        onVerifyClicked = viewModel::onVerifyClicked,
        keys = keys,
        uiState = uiState,
        remainingTime = remainingTime,
        onMoreClicked = onMoreClicked,
        refresh = viewModel::refresh,
        isRefreshing = uiState.isRefresh,
        onConfigTimelockClicked = onConfigTimelockClicked,
        onChangeTimelockClicked = onConfigTimelockClicked,
        isGroupWallet = isGroupWallet,
        isAddOnly = isAddOnly,
        role = role?.toRole ?: AssistedWalletRole.NONE,
        onCustomizePrimaryClicked = onCustomizePrimaryClicked,
        onPrimaryPolicyContinue = viewModel::updatePrimaryPolicy,
        onPrimaryPolicyDismiss = viewModel::dismissPrimaryPolicySheet,
        onDraftSlotAddClicked = viewModel::onDraftSlotAddClicked,
        onDraftSlotVerifyClicked = viewModel::onDraftSlotVerifyClicked,
        chooseKeyOptions = uiState.chooseKeyTarget?.let { viewModel.chooseKeyOptions(it.card) }.orEmpty(),
        onChooseKeySelected = viewModel::onChooseKeySelected,
        onChooseKeyAddNew = viewModel::onChooseKeyAddNew,
        onChooseKeyDismiss = viewModel::dismissChooseKey,
        onFallbackConflictContinue = viewModel::onFallbackConflictContinue,
        onFallbackConflictCancel = viewModel::onFallbackConflictCancel,
        onVerifyDraftKey = viewModel::verifyDraftKey,
        onVerifyBackupsDone = viewModel::dismissVerifyBackups,
        fallbackActions = FallbackSetupActions(
            onAddFallback = onAddFallbackClicked,
            onEditFallback = viewModel::showEditFallbackSheet,
            onRemoveFallback = viewModel::requestRemoveFallback,
            onFallbackTimelock = onFallbackTimelockClicked,
            onPolicyContinue = viewModel::saveFallbackPolicy,
            onPolicyDismiss = viewModel::dismissFallbackPolicySheet,
            onRemoveConfirm = viewModel::confirmRemoveFallback,
            onRemoveDismiss = viewModel::dismissRemoveFallback,
        ),
    )
}

/** The fallback callbacks of the setup screen (Row 2 · FBK). */
data class FallbackSetupActions(
    val onAddFallback: () -> Unit = {},
    val onEditFallback: (index: Int) -> Unit = {},
    val onRemoveFallback: (index: Int) -> Unit = {},
    val onFallbackTimelock: (index: Int) -> Unit = {},
    val onPolicyContinue: (m: Int, n: Int) -> Unit = { _, _ -> },
    val onPolicyDismiss: () -> Unit = {},
    val onRemoveConfirm: () -> Unit = {},
    val onRemoveDismiss: () -> Unit = {},
)

/**
 * "Let's configure your wallet" for a configurable draft (SET-02 … SET-16): the server's cards in
 * order — spending devices and the Platform key, then primary inheritance with its slots, timelock,
 * setup issues and Customize / Edit. The Platform key and timelock keep their existing cards.
 */
private fun LazyListScope.configurableDraftItems(
    uiState: AddKeyListState,
    keys: List<AddKeyOnChainData>,
    role: AssistedWalletRole,
    isAddOnly: Boolean,
    onConfigServerKeyClicked: (AddKeyOnChainData) -> Unit,
    onConfigTimelockClicked: (AddKeyOnChainData) -> Unit,
    onChangeTimelockClicked: (AddKeyOnChainData) -> Unit,
    onDraftSlotAddClicked: (DraftSetupCard, DraftSetupSlot) -> Unit,
    onDraftSlotVerifyClicked: (DraftSetupCard, DraftSetupSlot) -> Unit,
    onCustomizePrimaryClicked: () -> Unit,
    fallbackActions: FallbackSetupActions,
) {
    val isLimited = role == AssistedWalletRole.KEYHOLDER_LIMITED
    val isDisabled = role.isFacilitatorAdmin
    val serverKey = keys.firstOrNull { it.type == MembershipStep.ADD_SEVER_KEY }
    val timelockKey = keys.firstOrNull { it.type == MembershipStep.TIMELOCK }
    val primary = uiState.inheritancePolicy?.primary
    val highlighted = uiState.validationErrors.highlightedKeyIndices(InheritanceSection.PRIMARY)

    uiState.spendingCards.forEachIndexed { index, card ->
        item(key = "spending_$index") {
            if (card.isServerKey) {
                serverKey?.let { key ->
                    BlurView(isBlur = isLimited) { modifier ->
                        AddKeyCard(
                            modifier = modifier,
                            item = key,
                            onAddClicked = { if (!isLimited) onConfigServerKeyClicked(it) },
                            isDisabled = isDisabled,
                        )
                    }
                }
            } else {
                BlurView(isBlur = isLimited && card.device?.isVisible == false) { modifier ->
                    Box(modifier) {
                        DraftSpendingCard(
                            card = card,
                            number = uiState.spendingCards.take(index + 1).count { !it.isServerKey },
                            isDisabled = isDisabled || isLimited,
                            onAddClicked = onDraftSlotAddClicked,
                        )
                    }
                }
            }
        }
    }
    item(key = "primary_header") {
        Column {
            Text(
                modifier = Modifier.padding(bottom = 16.dp),
                text = afterTimelockPrimaryDescription(primary),
                style = NunchukTheme.typography.body,
            )
            PrimaryInheritanceHeader(primary = primary)
        }
    }
    uiState.primaryCards.forEach { card ->
        card.slots.forEach { slot ->
            item(key = "primary_${slot.keyIndex}") {
                DraftPrimarySlotCard(
                    card = card,
                    slot = slot,
                    number = uiState.primarySlots.indexOf(slot) + 1,
                    isCustomized = uiState.isPrimaryCustomized,
                    isHighlighted = slot.keyIndex in highlighted,
                    isVerificationPending = uiState.hasUnverifiedBackup,
                    isPrimaryVerified = uiState.primarySlots.all { it.isVerified },
                    isDisabled = isDisabled || isLimited,
                    onAddClicked = onDraftSlotAddClicked,
                    onVerifyClicked = onDraftSlotVerifyClicked,
                )
            }
        }
    }
    if (timelockKey != null) {
        item(key = "primary_timelock") {
            val isTimelockError = uiState.validationErrors.isTimelockHighlighted(InheritanceSection.PRIMARY)
            val timelockBorder = if (isTimelockError) {
                Modifier.border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(8.dp))
            } else {
                Modifier
            }
            BlurView(isBlur = isLimited) { modifier ->
                Box(modifier.then(timelockBorder)) {
                    AddKeyCard(
                        item = timelockKey,
                        onAddClicked = { if (!isLimited) onConfigTimelockClicked(it) },
                        onChangeTimelockClicked = { if (!isLimited) onChangeTimelockClicked(it) },
                        isDisabled = isDisabled,
                        isError = isTimelockError,
                        showHeightLockEstimate = false,
                    )
                }
            }
        }
    }
    item(key = "primary_footer") {
        Column {
            InheritanceValidationErrors(errors = uiState.primaryValidationErrors)
            if (!isAddOnly && !isLimited) {
                Box(modifier = Modifier.padding(top = 12.dp)) {
                    CustomizePrimaryInheritanceLink(
                        isCustomized = uiState.isPrimaryCustomized,
                        onClick = onCustomizePrimaryClicked,
                    )
                }
            }
        }
    }
    fallbackDraftItems(
        uiState = uiState,
        canEdit = !isAddOnly && !isLimited,
        isDisabled = isDisabled || isLimited,
        onDraftSlotAddClicked = onDraftSlotAddClicked,
        onDraftSlotVerifyClicked = onDraftSlotVerifyClicked,
        actions = fallbackActions,
    )
    if (uiState.otherValidationErrors.isNotEmpty()) {
        item(key = "other_errors") {
            InheritanceValidationErrors(errors = uiState.otherValidationErrors)
        }
    }
}

/**
 * The Fallbacks section (SET-09 / FBK-02 / FBK-03 / SET-11): per fallback its header with Edit /
 * Remove, one slot per key, its unlock time and its issues; then Add (another) fallback.
 */
private fun LazyListScope.fallbackDraftItems(
    uiState: AddKeyListState,
    canEdit: Boolean,
    isDisabled: Boolean,
    onDraftSlotAddClicked: (DraftSetupCard, DraftSetupSlot) -> Unit,
    onDraftSlotVerifyClicked: (DraftSetupCard, DraftSetupSlot) -> Unit,
    actions: FallbackSetupActions,
) {
    val fallbacks = uiState.fallbacks
    if (fallbacks.isEmpty() && !canEdit) return
    item(key = "fallbacks_header") { FallbacksSectionHeader() }
    fallbacks.forEach { fallback ->
        val slots = uiState.fallbackSlots(fallback.index)
        val highlighted = uiState.validationErrors.highlightedKeyIndices(InheritanceSection.FALLBACK, fallback.index)
        item(key = "fallback_${fallback.index}_header") {
            FallbackSetupHeader(
                fallback = fallback,
                showActions = canEdit,
                enabled = !isDisabled,
                onEditClicked = { actions.onEditFallback(fallback.index) },
                onRemoveClicked = { actions.onRemoveFallback(fallback.index) },
            )
        }
        uiState.fallbackCards(fallback.index).forEach { card ->
            card.slots.forEach { slot ->
                item(key = "fallback_${fallback.index}_${slot.keyIndex}") {
                    DraftPrimarySlotCard(
                        card = card,
                        slot = slot,
                        number = slots.indexOf(slot) + 1,
                        isCustomized = true,
                        isHighlighted = slot.keyIndex in highlighted,
                        isFallback = true,
                        isDisabled = isDisabled,
                        onAddClicked = onDraftSlotAddClicked,
                        onVerifyClicked = onDraftSlotVerifyClicked,
                    )
                }
            }
        }
        item(key = "fallback_${fallback.index}_timelock") {
            val isTimelockError = uiState.validationErrors.isTimelockHighlighted(InheritanceSection.FALLBACK, fallback.index)
            val timelockBorder = if (isTimelockError) {
                Modifier.border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(8.dp))
            } else {
                Modifier
            }
            Column {
                Box(timelockBorder) {
                    AddKeyCard(
                        item = AddKeyOnChainData(steps = listOf(MembershipStep.TIMELOCK)).updateStep(
                            step = MembershipStep.TIMELOCK,
                            signer = null,
                            // A set time draws the filled card with Change (SET-10), like the primary's.
                            verifyType = if ((fallback.timelock?.timelockValue ?: 0L) > 0) VerifyType.APP_VERIFIED else VerifyType.NONE,
                            timelock = fallback.timelock?.toTimelockExtra(),
                        ),
                        onAddClicked = { actions.onFallbackTimelock(fallback.index) },
                        onChangeTimelockClicked = { actions.onFallbackTimelock(fallback.index) },
                        isDisabled = isDisabled,
                        isError = isTimelockError,
                        showHeightLockEstimate = false,
                    )
                }
                InheritanceValidationErrors(errors = uiState.fallbackValidationErrors(fallback.index))
            }
        }
    }
    if (canEdit) {
        item(key = "fallback_add") {
            AddFallbackButton(
                hasFallbacks = fallbacks.isNotEmpty(),
                enabled = !isDisabled,
                onClick = actions.onAddFallback,
            )
        }
    }
}

@Composable
fun OnChainTimelockAddKeyListContent(
    isRefreshing: Boolean = false,
    remainingTime: Int,
    uiState: AddKeyListState = AddKeyListState(),
    onContinueClicked: () -> Unit = {},
    onMoreClicked: () -> Unit = {},
    onConfigTimelockClicked: (data: AddKeyOnChainData) -> Unit = {},
    keys: List<AddKeyOnChainData> = emptyList(),
    onVerifyClicked: (data: AddKeyOnChainData) -> Unit = {},
    onAddClicked: (data: AddKeyOnChainData) -> Unit = {},
    refresh: () -> Unit = { },
    onChangeTimelockClicked: (data: AddKeyOnChainData) -> Unit = {},
    isGroupWallet: Boolean = false,
    isAddOnly: Boolean = false,
    role: AssistedWalletRole = AssistedWalletRole.NONE,
    onCustomizePrimaryClicked: () -> Unit = {},
    onPrimaryPolicyContinue: (m: Int, n: Int) -> Unit = { _, _ -> },
    onPrimaryPolicyDismiss: () -> Unit = {},
    onDraftSlotAddClicked: (DraftSetupCard, DraftSetupSlot) -> Unit = { _, _ -> },
    onDraftSlotVerifyClicked: (DraftSetupCard, DraftSetupSlot) -> Unit = { _, _ -> },
    chooseKeyOptions: List<SignerModel> = emptyList(),
    onChooseKeySelected: (xfp: String) -> Unit = {},
    onChooseKeyAddNew: () -> Unit = {},
    onChooseKeyDismiss: () -> Unit = {},
    onFallbackConflictContinue: () -> Unit = {},
    onFallbackConflictCancel: () -> Unit = {},
    onVerifyDraftKey: (SignerModel) -> Unit = {},
    onVerifyBackupsDone: () -> Unit = {},
    fallbackActions: FallbackSetupActions = FallbackSetupActions(),
) {
    val state = rememberPullRefreshState(isRefreshing, refresh)

    NunchukTheme {
        Scaffold(
            modifier = Modifier.navigationBarsPadding(),
            topBar = {
                NcTopAppBar(
                    title = if (remainingTime <= 0) "" else stringResource(R.string.nc_estimate_remain_time, remainingTime),
                    actions = {
                        IconButton(onClick = onMoreClicked) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_more),
                                contentDescription = stringResource(R.string.nc_membership_cd_more_icon)
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (isAddOnly.not() && role != AssistedWalletRole.KEYHOLDER_LIMITED) {
                    NcPrimaryDarkButton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        onClick = onContinueClicked,
                        enabled = if (uiState.isConfigurableInheritance) {
                            // Slots and verification come from the server's cards, readiness from `finalized`.
                            uiState.isDraftReadyToContinue
                        } else {
                            keys.all { data ->
                                data.steps.all { step ->
                                    data.stepDataMap[step]?.isComplete == true
                                }
                            } && keys.filter { it.type.isAddInheritanceKey }
                                .all { it.verifyType != VerifyType.NONE }
                                    && keys.filter { data ->
                                data.signers?.any { it.type == SignerType.NFC } == true
                            }.all { it.verifyType != VerifyType.NONE }
                        }
                    ) {
                        Text(text = stringResource(id = R.string.nc_text_continue))
                    }
                }
            },
        ) { innerPadding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .pullRefresh(state)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 16.dp)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.nc_let_configure_your_wallet),
                            style = NunchukTheme.typography.heading
                        )
                        Text(
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                            text = annotatedStringWithStyledArg(
                                formatRes = if (isGroupWallet) {
                                    R.string.nc_membership_before_timelock_group_desc
                                } else {
                                    R.string.nc_membership_before_timelock_desc
                                },
                                argRes = R.string.nc_membership_before_the_timelock,
                                style = SpanStyle(fontWeight = FontWeight.W700),
                            ),
                            style = NunchukTheme.typography.body
                        )
                    }

                    if (uiState.isConfigurableInheritance) {
                        configurableDraftItems(
                            uiState = uiState,
                            keys = keys,
                            role = role,
                            isAddOnly = isAddOnly,
                            onConfigServerKeyClicked = onAddClicked,
                            onConfigTimelockClicked = onConfigTimelockClicked,
                            onChangeTimelockClicked = onChangeTimelockClicked,
                            onDraftSlotAddClicked = onDraftSlotAddClicked,
                            onDraftSlotVerifyClicked = onDraftSlotVerifyClicked,
                            onCustomizePrimaryClicked = onCustomizePrimaryClicked,
                            fallbackActions = fallbackActions,
                        )
                    } else {
                    items(keys.filter { it.type != MembershipStep.TIMELOCK }) { key ->
                        val keyIsBlur = (key.signers?.firstOrNull()?.isVisible == false || key.type == MembershipStep.ADD_SEVER_KEY) && role == AssistedWalletRole.KEYHOLDER_LIMITED
                        BlurView(
                            isBlur = keyIsBlur,
                        ) { modifier ->
                            AddKeyCard(
                                modifier = modifier,
                                item = key,
                                onAddClicked = { if (!keyIsBlur) onAddClicked(it) },
                                onVerifyClicked = { if (!keyIsBlur) onVerifyClicked(it) },
                                onChangeTimelockClicked = { if (!keyIsBlur) onChangeTimelockClicked(it) },
                                isMissingBackup = uiState.missingBackupKeys.contains(key) && key.signers?.firstOrNull()?.type == SignerType.NFC,
                                isDisabled = role.isFacilitatorAdmin
                            )
                        }
                    }
                    item {
                        Text(
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .fillMaxWidth(),
                            text = stringResource(R.string.nc_membership_pull_to_refresh_key_statuses),
                            style = NunchukTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }

                    val timelockKey = keys.firstOrNull { it.type == MembershipStep.TIMELOCK }
                    if (timelockKey != null) {
                        item {
                            Text(
                                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                                text = annotatedStringWithStyledArg(
                                    formatRes = if (isGroupWallet) {
                                        R.string.nc_membership_after_timelock_group_desc
                                    } else {
                                        R.string.nc_membership_after_timelock_desc
                                    },
                                    argRes = R.string.nc_membership_after_the_timelock,
                                    style = SpanStyle(fontWeight = FontWeight.W700),
                                ),
                                style = NunchukTheme.typography.body
                            )
                            Column {
                                val timelockIsBlur = role == AssistedWalletRole.KEYHOLDER_LIMITED
                                BlurView(
                                    isBlur = timelockIsBlur,
                                ) { modifier ->
                                    AddKeyCard(
                                        modifier = modifier,
                                        item = timelockKey,
                                        onAddClicked = { if (!timelockIsBlur) onConfigTimelockClicked(it) },
                                        onVerifyClicked = { if (!timelockIsBlur) onVerifyClicked(it) },
                                        onChangeTimelockClicked = { if (!timelockIsBlur) onChangeTimelockClicked(it) },
                                        isDisabled = role.isFacilitatorAdmin
                                    )
                                }
                            }
                        }
                    }
                    } // legacy layout
                }

                PullRefreshIndicator(isRefreshing, state, Modifier.align(Alignment.TopCenter))
            }
        }

        if (uiState.chooseKeyTarget != null) {
            ChooseKeySheet(
                options = chooseKeyOptions,
                fallbackNumber = uiState.chooseKeyTarget.card.fallbackNumber.takeIf { it > 0 },
                onChooseKey = onChooseKeySelected,
                onAddKey = onChooseKeyAddNew,
                onDismiss = onChooseKeyDismiss,
            )
        }
        uiState.fallbackKeyConflict?.let { conflict ->
            KeyUsedInFallbackSheet(
                keyName = conflict.keyName,
                fallbacks = conflict.fallbacks,
                onContinue = onFallbackConflictContinue,
                onDismiss = onFallbackConflictCancel,
            )
        }
        if (uiState.isVerifyBackupsVisible) {
            VerifyBackupsScreen(
                remainingTime = remainingTime,
                inheritanceKeys = uiState.primarySlots.filter { it.isFilled },
                ownerKeys = uiState.ownerKeys,
                ownerAccounts = uiState.spendingCards
                    .flatMap { it.slots }
                    .mapNotNull { slot -> slot.signer?.let { it.fingerPrint.lowercase() to it.index } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, accounts) -> accounts.distinct().sorted() },
                onVerifyClicked = onVerifyDraftKey,
                onMoreClicked = onMoreClicked,
                onDone = onVerifyBackupsDone,
            )
        }
        if (uiState.isPrimaryPolicySheetVisible) {
            PrimaryInheritancePolicySheet(
                primary = uiState.inheritancePolicy?.primary,
                onContinue = onPrimaryPolicyContinue,
                onDismiss = onPrimaryPolicyDismiss,
            )
        }
        uiState.fallbackPolicyTarget?.let { target ->
            val fallback = target.index?.let { index -> uiState.fallbacks.firstOrNull { it.index == index } }
            InheritancePolicySheet(
                title = stringResource(R.string.nc_fallback_policy, (target.index ?: uiState.fallbacks.size) + 1),
                initialM = fallback?.m ?: DEFAULT_FALLBACK_REQUIRED_KEYS,
                initialN = fallback?.n ?: DEFAULT_FALLBACK_TOTAL_KEYS,
                onContinue = fallbackActions.onPolicyContinue,
                onDismiss = fallbackActions.onPolicyDismiss,
            )
        }
        uiState.removeFallbackIndex?.let { index ->
            uiState.fallbacks.firstOrNull { it.index == index }?.let { fallback ->
                RemoveFallbackSheet(
                    fallback = fallback,
                    fallbackCount = uiState.fallbacks.size,
                    onConfirm = fallbackActions.onRemoveConfirm,
                    onDismiss = fallbackActions.onRemoveDismiss,
                )
            }
        }
        if (uiState.isLoading) {
            NcLoadingDialog()
        }
    }
}

@Composable
private fun BlurView(
    isBlur: Boolean,
    content: @Composable (modifier: Modifier) -> Unit,
) {
    if (isBlur) {
        content(
            Modifier.graphicsLayer {
                renderEffect = BlurEffect(16f, 16f, TileMode.Decal)
            }
        )
    } else {
        content(Modifier)
    }
}

@Composable
private fun AddKeyCard(
    item: AddKeyOnChainData,
    modifier: Modifier = Modifier,
    isDisabled: Boolean = false,
    isStandard: Boolean = false,
    isMissingBackup: Boolean = false,
    // A validation error circles the configured timelock: white fill under the red border, not green.
    isError: Boolean = false,
    // See ConfigItem: false draws a height-based timelock as "After <date>", without block height.
    showHeightLockEstimate: Boolean = true,
    onAddClicked: (data: AddKeyOnChainData) -> Unit = {},
    onVerifyClicked: (data: AddKeyOnChainData) -> Unit = {},
    onChangeTimelockClicked: (data: AddKeyOnChainData) -> Unit = {}
) {
    ConstraintLayout(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        val (banner, content) = createRefs()
        val signers = item.signers ?: emptyList()
        val isVerified =
            item.verifyType != VerifyType.NONE ||
                    item.isInheritanceKey()
                        .not() && item.signers?.firstOrNull()?.type != SignerType.NFC
        Box(
            modifier = modifier
                .constrainAs(content) {
                    top.linkTo(parent.top)
                    start.linkTo(parent.start)
                    end.linkTo(parent.end)
                    bottom.linkTo(parent.bottom)
                }) {
            if (signers.isNotEmpty()) {
                val shouldShowDashLine = signers.size == 1
                NcDashLineBox(
                    modifier = modifier,
                    showDashedBorder = shouldShowDashLine
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = when {
                                    signers.size == 1 -> colorResource(id = R.color.nc_fill_slime).copy(
                                        alpha = 0.4f
                                    )

                                    isVerified -> colorResource(id = R.color.nc_fill_slime)
                                    isDisabled -> colorResource(id = R.color.nc_grey_dark_color)
                                    else -> colorResource(id = R.color.nc_fill_beewax)
                                },
                                shape = RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NcCircleImage(
                                resId = signers.firstOrNull()?.toReadableDrawableResId()
                                    ?: R.drawable.ic_hardware_key,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1.0f)
                                    .padding(start = 8.dp)
                            ) {
                                Text(
                                    text = signers.firstOrNull()?.name ?: stringResource(R.string.nc_membership_unknown_signer),
                                    style = NunchukTheme.typography.body
                                )
                                Row(modifier = Modifier.padding(top = 4.dp)) {
                                    NcTag(
                                        label = signers.firstOrNull()
                                            ?.toReadableSignerType(context = LocalContext.current)
                                            ?: stringResource(R.string.nc_unknown),
                                        backgroundColor = colorResource(
                                            id = R.color.nc_bg_mid_gray
                                        ),
                                    )
                                    val firstAcctLabel = signers.firstOrNull()?.let { firstSigner ->
                                        if (firstSigner.isShowAcctX(true)) {
                                            stringResource(
                                                R.string.nc_acct_x,
                                                if (firstSigner.index >= 0) firstSigner.index else 0
                                            )
                                        } else {
                                            stringResource(R.string.nc_membership_acct_x_placeholder)
                                        }
                                    } ?: stringResource(R.string.nc_membership_acct_x_placeholder)
                                    NcTag(
                                        modifier = Modifier
                                            .padding(start = 4.dp)
                                            .alpha(if (firstAcctLabel == stringResource(R.string.nc_membership_acct_x_placeholder)) 0.5f else 1.0f),
                                        label = firstAcctLabel,
                                        backgroundColor = colorResource(
                                            id = R.color.nc_bg_mid_gray
                                        ),
                                    )
                                    val secondAcctLabel =
                                        signers.getOrNull(1)?.let { secondSigner ->
                                            if (secondSigner.isShowAcctX(true)) {
                                                stringResource(
                                                    R.string.nc_acct_x,
                                                    if (secondSigner.index >= 0) secondSigner.index else 0
                                                )
                                            } else {
                                                stringResource(R.string.nc_membership_acct_y_placeholder)
                                            }
                                        } ?: stringResource(R.string.nc_membership_acct_y_placeholder)
                                    NcTag(
                                        modifier = Modifier
                                            .padding(start = 4.dp)
                                            .alpha(if (secondAcctLabel == stringResource(R.string.nc_membership_acct_y_placeholder)) 0.5f else 1.0f),
                                        label = secondAcctLabel,
                                        backgroundColor = colorResource(
                                            id = R.color.nc_bg_mid_gray
                                        ),
                                    )
                                }
                                if (signers.size >= 2) {
                                    Text(
                                        modifier = Modifier.padding(top = 4.dp),
                                        text = signers[0].getXfpOrCardIdLabel(),
                                        style = NunchukTheme.typography.bodySmall
                                    )
                                } else {
                                    Text(
                                        modifier = Modifier.padding(top = 4.dp),
                                        text = signers.firstOrNull()?.getXfpOrCardIdLabel() ?: "",
                                        style = NunchukTheme.typography.bodySmall
                                    )
                                }
                            }
                            if (signers.size >= 2) {
                                if (isVerified) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.nc_circle_checked),
                                        contentDescription = stringResource(R.string.nc_membership_cd_checked_icon)
                                    )
                                    Text(
                                        modifier = Modifier.padding(start = 4.dp),
                                        style = NunchukTheme.typography.body,
                                        text = stringResource(
                                            R.string.nc_added
                                        )
                                    )
                                } else if (signers.any { it.isVisible }) {
                                    NcOutlineButton(
                                        modifier = Modifier.height(36.dp),
                                        onClick = { onVerifyClicked(item) },
                                    ) {
                                        Text(
                                            text = if (isMissingBackup.not()) stringResource(R.string.nc_verify) else stringResource(
                                                R.string.nc_upload_backup
                                            ),
                                            style = NunchukTheme.typography.caption
                                        )
                                    }
                                }
                            } else {
                                NcOutlineButton(
                                    modifier = Modifier.height(36.dp),
                                    enabled = isDisabled.not(),
                                    onClick = { onAddClicked(item) },
                                ) {
                                    Text(
                                        text = item.type.getButtonText(LocalContext.current),
                                        style = NunchukTheme.typography.caption,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                if (item.verifyType != VerifyType.NONE) {
                    Box(
                        modifier = modifier
                            .background(
                                if (isError) MaterialTheme.colorScheme.background else colorResource(id = R.color.nc_fill_slime),
                                shape = RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ConfigItem(
                            item,
                            isDisabled = isDisabled,
                            showHeightLockEstimate = showHeightLockEstimate,
                            onChangeTimelockClicked = onChangeTimelockClicked
                        )
                    }
                } else {
                    NcDashLineBox(modifier = modifier) {
                        ConfigItem(
                            item = item,
                            onAddClicked = onAddClicked,
                            isDisabled = isDisabled,
                            isStandard = isStandard,
                            showHeightLockEstimate = showHeightLockEstimate,
                            onChangeTimelockClicked = onChangeTimelockClicked
                        )
                    }
                }
            }
        }

        if (item.type.isAddInheritanceKey) {
            Image(
                modifier = Modifier
                    .constrainAs(banner) {
                        top.linkTo(parent.top)
                        end.linkTo(parent.end)
                    },
                contentDescription = stringResource(R.string.nc_membership_cd_inheritance_icon),
                painter = painterResource(id = R.drawable.ic_badge_inheritance)
            )
        }
    }
}

@Composable
private fun ConfigItem(
    item: AddKeyOnChainData,
    onAddClicked: ((data: AddKeyOnChainData) -> Unit)? = null,
    isDisabled: Boolean = false,
    isStandard: Boolean = false,
    // The configurable setup (SET-13b) shows every unlock time as "After <date>" — even one past
    // Y2K38, which is height-based — without the legacy "Est. <date>" + block-height lines.
    showHeightLockEstimate: Boolean = true,
    onChangeTimelockClicked: (data: AddKeyOnChainData) -> Unit = {}
) {
    val signers = item.signers ?: emptyList()

    // Check if this is a TIMELOCK step with timelock data configured
    val isTimelockWithData = item.type == MembershipStep.TIMELOCK &&
            item.stepDataMap[MembershipStep.TIMELOCK]?.timelock?.value.orDefault(0) > 0
    val timelockExtra = item.stepDataMap[MembershipStep.TIMELOCK]?.timelock
    val isHeightLock = showHeightLockEstimate && timelockExtra?.based == TimelockBased.HEIGHT_LOCK
    Row(
        modifier = Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NcCircleImage(resId = item.type.resId)
        Column(
            modifier = Modifier
                .weight(1.0f)
                .padding(start = 8.dp)
        ) {
            if (isHeightLock.not()) {
                Text(
                    text = if (item.type == MembershipStep.TIMELOCK && isTimelockWithData) stringResource(R.string.nc_membership_after) else item.type.getLabel(
                        context = LocalContext.current,
                        isStandard = isStandard,
                        isOnChain = true
                    ),
                    style = NunchukTheme.typography.body
                )
            }
            if (item.shouldShowAcctXBadge()) {
                Row(modifier = Modifier.padding(top = 4.dp)) {
                    val firstAcctLabel = signers.firstOrNull()?.let { firstSigner ->
                        if (firstSigner.isShowAcctX(true)) {
                            stringResource(R.string.nc_acct_x, firstSigner.index)
                        } else {
                            stringResource(R.string.nc_membership_acct_x_placeholder)
                        }
                    } ?: stringResource(R.string.nc_membership_acct_x_placeholder)
                    NcTag(
                        modifier = Modifier.alpha(if (firstAcctLabel == stringResource(R.string.nc_membership_acct_x_placeholder)) 0.5f else 1.0f),
                        label = firstAcctLabel,
                        backgroundColor = colorResource(
                            id = R.color.nc_bg_mid_gray
                        ),
                    )
                    val secondAcctLabel = signers.getOrNull(1)?.let { secondSigner ->
                        if (secondSigner.isShowAcctX(true)) {
                            stringResource(R.string.nc_acct_x, secondSigner.index)
                        } else {
                            stringResource(R.string.nc_membership_acct_y_placeholder)
                        }
                    } ?: stringResource(R.string.nc_membership_acct_y_placeholder)
                    NcTag(
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .alpha(if (secondAcctLabel == stringResource(R.string.nc_membership_acct_y_placeholder)) 0.5f else 1.0f),
                        label = secondAcctLabel,
                        backgroundColor = colorResource(
                            id = R.color.nc_bg_mid_gray
                        ),
                    )
                }
            }
            if (isTimelockWithData) {
                // First line: Date (with "Est." prefix for HEIGHT_LOCK)
                val formattedDate = timelockExtra?.let {
                    val dateFormat = SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.getDefault())
                    it.timezone?.let { timezoneId ->
                        dateFormat.timeZone = TimeZone.getTimeZone(timezoneId)
                    }
                    val dateStr = dateFormat.format(Date(it.value * 1000))
                    if (isHeightLock) stringResource(R.string.nc_membership_est_date, dateStr) else dateStr
                } ?: ""
                Text(
                    text = formattedDate,
                    style = NunchukTheme.typography.body
                )
                // Second line: Block Height (only for HEIGHT_LOCK)
                if (isHeightLock && timelockExtra.blockHeight != null) {
                    val formattedBlockHeight = NumberFormat.getNumberInstance(Locale.US).format(timelockExtra.blockHeight)
                    Text(
                        text = stringResource(R.string.nc_block_height_with_value, formattedBlockHeight),
                        style = NunchukTheme.typography.bodySmall
                    )
                }
            }
        }
        if (onAddClicked != null) {
            NcOutlineButton(
                modifier = Modifier.height(36.dp),
                enabled = isDisabled.not(),
                onClick = { onAddClicked(item) },
            ) {
                Text(
                    text = item.type.getButtonText(LocalContext.current),
                    style = NunchukTheme.typography.caption,
                )
            }
        } else if (isTimelockWithData) {
            // Show "Change" button for configured timelock
            NcOutlineButton(
                modifier = Modifier.height(36.dp),
                enabled = isDisabled.not(),
                onClick = { onChangeTimelockClicked(item) },
            ) {
                Text(
                    text = stringResource(R.string.nc_change),
                    style = NunchukTheme.typography.caption,
                )
            }
        } else {
            Icon(
                painter = painterResource(id = R.drawable.nc_circle_checked),
                contentDescription = stringResource(R.string.nc_membership_cd_checked_icon)
            )
            Text(
                modifier = Modifier.padding(start = 4.dp),
                style = NunchukTheme.typography.body,
                text = stringResource(R.string.nc_configured)
            )
        }
    }
}

@PreviewLightDark
@Composable
fun AddKeyListScreenIronHandPreview(
    @PreviewParameter(SignerModelProvider::class) signer: SignerModel,
) {
    OnChainTimelockAddKeyListContent(
        keys = listOf(
            AddKeyOnChainData(
                steps = listOf(MembershipStep.IRON_ADD_HARDWARE_KEY_1),
                stepDataMap = mapOf(
                    MembershipStep.IRON_ADD_HARDWARE_KEY_1 to StepData(
                        signer = signer,
                        verifyType = VerifyType.APP_VERIFIED
                    )
                )
            ),
            AddKeyOnChainData(
                steps = listOf(MembershipStep.IRON_ADD_HARDWARE_KEY_2),
                stepDataMap = mapOf(
                    MembershipStep.IRON_ADD_HARDWARE_KEY_2 to StepData(
                        signer = signer,
                        verifyType = VerifyType.NONE
                    )
                )
            ),
            AddKeyOnChainData(steps = listOf(MembershipStep.ADD_SEVER_KEY)),
        ),
        remainingTime = 0,
    )
}

@PreviewLightDark
@Composable
fun AddKeyListScreenHoneyBadgerPreview(
    @PreviewParameter(SignerModelProvider::class) signer: SignerModel,
) {
    OnChainTimelockAddKeyListContent(
        keys = listOf(
            AddKeyOnChainData(
                steps = listOf(MembershipStep.HONEY_ADD_INHERITANCE_KEY),
                stepDataMap = emptyMap()
            ),
            AddKeyOnChainData(
                steps = listOf(MembershipStep.HONEY_ADD_HARDWARE_KEY_1),
                stepDataMap = mapOf(
                    MembershipStep.HONEY_ADD_HARDWARE_KEY_1 to StepData(
                        signer = signer,
                        verifyType = VerifyType.NONE
                    )
                )
            ),
            AddKeyOnChainData(steps = listOf(MembershipStep.HONEY_ADD_HARDWARE_KEY_2)),
            AddKeyOnChainData(steps = listOf(MembershipStep.ADD_SEVER_KEY)),
        ),
        remainingTime = 0,
    )
}
