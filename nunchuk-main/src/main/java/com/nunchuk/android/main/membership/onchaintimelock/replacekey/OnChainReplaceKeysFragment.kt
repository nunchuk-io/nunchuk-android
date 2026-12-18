package com.nunchuk.android.main.membership.onchaintimelock.replacekey

import com.nunchuk.android.main.membership.annotatedStringWithStyledArg
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.clearFragmentResult
import androidx.fragment.app.setFragmentResultListener
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.findNavController
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.nunchuk.android.compose.NcCircleImage
import com.nunchuk.android.compose.NcDashLineBox
import com.nunchuk.android.compose.NcIcon
import com.nunchuk.android.compose.NcOutlineButton
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcScaffold
import com.nunchuk.android.compose.NcSelectableBottomSheet
import com.nunchuk.android.compose.NcTag
import com.nunchuk.android.compose.NcToastType
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.compose.provider.SignersModelProvider
import com.nunchuk.android.compose.pullrefresh.PullRefreshIndicator
import com.nunchuk.android.compose.pullrefresh.pullRefresh
import com.nunchuk.android.compose.pullrefresh.rememberPullRefreshState
import com.nunchuk.android.compose.showNunchukSnackbar
import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toSingleSigner
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.signer.SignerIntroFlow
import com.nunchuk.android.core.signer.SignerIntroRequest
import com.nunchuk.android.core.util.BackUpSeedPhraseType
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.showError
import com.nunchuk.android.core.util.toReadableDrawableResId
import com.nunchuk.android.core.util.toReadableSignerType
import com.nunchuk.android.main.R
import com.nunchuk.android.main.membership.onchaintimelock.addkey.ChooseKeySheet
import com.nunchuk.android.main.membership.MembershipActivity
import com.nunchuk.android.main.membership.key.list.TapSignerListBottomSheetFragment
import com.nunchuk.android.main.membership.key.list.TapSignerListBottomSheetFragmentArgs
import com.nunchuk.android.main.membership.model.AddReplaceKeyOnChainData
import com.nunchuk.android.main.membership.model.ReplaceStepData
import com.nunchuk.android.main.membership.model.resId
import com.nunchuk.android.model.OnChainReplaceKeyStep
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.TimelockBased
import com.nunchuk.android.model.TimelockExtra
import com.nunchuk.android.model.VerifyType
import com.nunchuk.android.model.WalletTimelock
import com.nunchuk.android.model.toTimelockExtra
import com.nunchuk.android.model.inheritance.RecoveredKey
import com.nunchuk.android.model.byzantine.isFacilitatorAdmin
import com.nunchuk.android.model.isAddInheritanceKey
import com.nunchuk.android.nav.NunchukNavigator
import com.nunchuk.android.nav.args.AddAirSignerArgs
import com.nunchuk.android.nav.args.BackUpSeedPhraseArgs
import com.nunchuk.android.nav.args.SetupMk4Args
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
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

@AndroidEntryPoint
class OnChainReplaceKeysFragment : Fragment() {
    @Inject
    lateinit var navigator: NunchukNavigator

    private val viewModel: OnChainReplaceKeysViewModel by activityViewModels()

    private val args by navArgs<OnChainReplaceKeysFragmentArgs>()
    private var selectedSignerTag: SignerTag?
        get() = viewModel.selectedSignerTag
        set(value) {
            viewModel.selectedSignerTag = value
        }
    private var currentKeyData: AddReplaceKeyOnChainData?
        get() = viewModel.currentKeyData
        set(value) {
            viewModel.currentKeyData = value
        }

    private val signerIntroLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.isExitWizard()) {
            requireActivity().finish()
            return@registerForActivityResult
        }
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            handleSignerIntroResult(result.data!!)
        }
    }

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

    /** A new Satochip set up for this replacement: its accounts are read off the card. */
    private val addSatochipLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER)?.let(::addSatochipKey)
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
     * Ledger paired in-app for this slot: the device hands back the key it read, or reports that
     * the user picked "Add via desktop app" on its intro — which this flow can not do.
     */
    private val addLedgerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SingleSigner>(GlobalResultKey.EXTRA_SIGNER)?.let { signer ->
                    viewModel.handleSignerNewIndex(signer, currentKeyData)
                    return@registerForActivityResult
                }
                if (data.getStringExtra(LedgerActivity.EXTRA_RESULT_ACTION) == LedgerActivity.RESULT_ACTION_OPEN_DESKTOP_FLOW) {
                    openRequestAddDesktopKey(SignerTag.LEDGER)
                }
            }
        }

    /** BitBox mirror of [addLedgerLauncher]. */
    private val addBitBoxLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                data.parcelable<SingleSigner>(GlobalResultKey.EXTRA_SIGNER)?.let { signer ->
                    viewModel.handleSignerNewIndex(signer, currentKeyData)
                    return@registerForActivityResult
                }
                if (data.getStringExtra(BitBoxActivity.EXTRA_RESULT_ACTION) == BitBoxActivity.RESULT_ACTION_OPEN_DESKTOP_FLOW) {
                    openRequestAddDesktopKey(SignerTag.BITBOX)
                }
            }
        }

    /**
     * Tail end of "verify your inheritance key seed phrase": the user restored the seed onto the
     * device and re-added it, and the flow hands back the fingerprint it saw. Matching it against
     * the key on the card is what the verification is, so mark the step verified from here — the
     * same relay the add-key list runs, against the replacement key instead of the wizard step.
     */
    private val verifyBackUpSeedPhraseLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.isExitWizard()) {
                requireActivity().finish()
                return@registerForActivityResult
            }
            val verifiedXfp = result.data?.getStringExtra(GlobalResultKey.EXTRA_VERIFIED_XFP)
            if (result.resultCode == Activity.RESULT_OK && !verifiedXfp.isNullOrEmpty()) {
                // A configurable wallet verifies against the account the device reported.
                val recoveredKey = result.data?.parcelable<RecoveredKey>(GlobalResultKey.EXTRA_RECOVERED_KEY)
                viewModel.setReplaceKeyVerified(verifiedXfp, recoveredKey)
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setContent {
                OnChainReplaceKeysScreen(
                    viewModel = viewModel,
                    onAddKeyClicked = ::handleOnAddKey,
                    onConfigTimelockClicked = { data ->
                        openReplaceTimelock(data.newTimelock ?: data.originalTimelock)
                    },
                    // Primary only: the timelock request omits `fallback_index`.
                    onChangePrimaryTimelock = ::openReplaceTimelock,
                    onChangeFallbackTimelock = ::openReplaceFallbackTimelock,
                    onConfigurableReplace = viewModel::onConfigurableReplaceClicked,
                    onConfigurableVerify = viewModel::onConfigurableVerifyClicked,
                    onCreateNewWalletSuccess = { walletId ->
                        findNavController().navigate(
                            OnChainReplaceKeysFragmentDirections.actionOnChainReplaceKeysFragmentToCreateWalletSuccessFragment(
                                walletId = walletId,
                                replacedWalletId = args.walletId
                            )
                        )
                    },
                    onVerifyClicked = viewModel::onVerifyClicked,
                    onRemove = viewModel::onRemoveKey,
                )
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        observer()

        setFragmentResultListener(TapSignerListBottomSheetFragment.REQUEST_KEY) { _, bundle ->
            val data = TapSignerListBottomSheetFragmentArgs.fromBundle(bundle)
            if (data.signers.isNotEmpty()) {
                val signer = data.signers.first()
                when (data.type) {
                    SignerType.NFC -> viewModel.addExistingTapSignerKey(
                        signer,
                        currentKeyData,
                        (activity as MembershipActivity).walletId
                    )

                    SignerType.SATOCHIP_NFC -> addSatochipKey(signer)

                    else -> {
                        val selectedSignerTag = selectedSignerTag
                        if (signer.type == SignerType.AIRGAP && signer.tags.isEmpty() && selectedSignerTag != null) {
                            viewModel.onUpdateSignerTag(signer, selectedSignerTag)
                        } else {
                            viewModel.handleSignerNewIndex(signer.toSingleSigner())
                        }
                    }
                }
            } else {
                handleSignerTypeLogic(data.type, selectedSignerTag)
            }
            clearFragmentResult(TapSignerListBottomSheetFragment.REQUEST_KEY)
        }

        setFragmentResultListener(ColdCardIntroFragment.REQUEST_KEY) { _, bundle ->
            val signerTag = bundle.getSerializable(GlobalResultKey.EXTRA_SIGNER_TAG) as? SignerTag
            if (signerTag != null) {
                handleHardwareSignerTag(signerTag)
            }
            clearFragmentResult(ColdCardIntroFragment.REQUEST_KEY)
        }

        if (viewModel.getRole().isFacilitatorAdmin) {
            showFacilitatorInfoDialog()
        }

        // Setup TapSigner caching with MembershipActivity
        val membershipActivity = activity as? MembershipActivity
        membershipActivity?.setTapSignerCachingCallback { isoDep, cvc ->
            viewModel.cacheTapSignerXpub(isoDep, cvc)
        }

        // Observe requestCacheTapSignerXpubEvent state to handle TapSigner caching
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiState.collect { state ->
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
        flowObserver(viewModel.uiState.map { it.requestSatochipXpub }.distinctUntilChanged()) { isRequested ->
            if (isRequested) {
                viewModel.onSatochipXpubRequestHandled()
                membershipActivity?.requestSatochipXpub(onCancel = viewModel::cancelSatochipXpub)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.getReplaceWalletStatus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Clear TapSigner caching callback when fragment is destroyed
        val membershipActivity = activity as? MembershipActivity
        membershipActivity?.clearTapSignerCachingCallback()
        membershipActivity?.clearSatochipScanCallback()
    }

    private fun openReplaceTimelock(walletTimelock: WalletTimelock?) {
        findNavController().navigate(
            OnChainReplaceKeysFragmentDirections.actionOnChainReplaceKeysFragmentToOnChainSetUpTimelockFragment(
                groupId = args.groupId,
                timelockExtra = TimelockExtra(
                    value = walletTimelock?.timelockValue ?: 0L,
                    timezone = walletTimelock?.timezone ?: "",
                    based = walletTimelock?.based ?: TimelockBased.TIME_LOCK,
                    blockHeight = walletTimelock?.blockHeight
                ),
                isReplaceKeyFlow = true,
                walletId = (activity as MembershipActivity).walletId,
                firstFallbackTimelock = viewModel.configurable.value?.fallbackTimelocks?.get(0)?.effective?.toTimelockExtra(),
            )
        )
    }

    /** TIME-02 for an existing fallback; saving posts the replacement timelock with its `fallback_index`. */
    private fun openReplaceFallbackTimelock(index: Int) {
        val configurable = viewModel.configurable.value ?: return
        val target = configurable.fallbackTimelockTarget(index) ?: return
        val timelock = configurable.fallbackTimelocks[index]?.effective
        findNavController().navigate(
            OnChainReplaceKeysFragmentDirections.actionOnChainReplaceKeysFragmentToOnChainSetUpTimelockFragment(
                groupId = args.groupId,
                timelockExtra = timelock?.toTimelockExtra(),
                isReplaceKeyFlow = true,
                walletId = (activity as MembershipActivity).walletId,
                fallbackTarget = target,
            )
        )
    }

    private fun showFacilitatorInfoDialog() {
        NCInfoDialog(requireActivity())
            .showDialog(message = getString(R.string.nc_info_facilitator))
    }

    private fun handleSignerIntroResult(data: Intent) {
        handleSignerIntroResult(
            signerModel = data.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER),
            requestDesktopSignerTag = data.getSerializableExtra(GlobalResultKey.EXTRA_SIGNER_TAG) as? SignerTag,
        )
    }

    private fun handleSignerIntroResult(
        signerModel: SignerModel?,
        requestDesktopSignerTag: SignerTag?,
    ) {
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
                        val selectedSignerTag = selectedSignerTag
                        if (signer.type == SignerType.AIRGAP && signer.tags.isEmpty() && selectedSignerTag != null) {
                            viewModel.onUpdateSignerTag(signer, selectedSignerTag)
                        } else {
                            viewModel.handleSignerNewIndex(signer.toSingleSigner())
                        }
                    }
                }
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
                OnChainReplaceKeysFragmentDirections.actionOnChainReplaceKeysFragmentToTapSignerListBottomSheetFragment(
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

    /**
     * Ledger and BitBox pair with the app over BLE/USB, the same as they do when the key is first
     * added; every other hardware key has no in-app flow here.
     */
    private fun openInAppHardwareOrDesktopFlow(tag: SignerTag) {
        when (tag) {
            SignerTag.LEDGER -> openLedgerFlow()
            SignerTag.BITBOX -> openBitBoxFlow()
            else -> openRequestAddDesktopKey(tag)
        }
    }

    /**
     * The add-key run for a configurable wallet's slot: the key picker for the first account of a
     * new key, or that key's own device flow for the rest (REP-02: no device choice again).
     */
    private fun handleConfigurableAdd(request: ConfigurableReplaceRequest) {
        currentKeyData = null
        val device = request.sameDevice
        if (device != null) {
            handleSignerTypeLogic(device.type, device.tags.firstOrNull { it != SignerTag.INHERITANCE })
            return
        }
        navigator.openSignerIntroScreen(
            launcher = signerIntroLauncher,
            activityContext = requireActivity(),
            request = SignerIntroRequest(
                walletId = (activity as MembershipActivity).walletId,
                groupId = args.groupId,
                flow = SignerIntroFlow.OnChainTimelockKey(
                    isInheritanceKey = request.isInheritance,
                    keyIndex = request.accountIndex,
                    replaceInfo = configurableReplaceInfo(request),
                ),
                walletType = WalletType.MINISCRIPT,
            ),
        )
    }

    private fun configurableReplaceInfo(request: ConfigurableReplaceRequest) = OnChainAddSignerParam.ReplaceInfo(
        replacedXfp = request.originalXfp,
        step = viewModel.getCurrentStep(),
        keyIndex = request.keyIndex,
    )

    /**
     * The account the device flow reads: a configurable slot names it; a legacy card holds two
     * accounts of one device, so it is however many signers the card already has.
     */
    private fun flowAccountIndex(): Int =
        viewModel.configurableRequest?.accountIndex ?: currentKeyData?.getAllSigners()?.size ?: 0

    /** The device the account has to come off, if one is already set. */
    private fun flowCurrentSigner(): SignerModel? {
        val request = viewModel.configurableRequest
        return if (request != null) request.sameDevice else currentKeyData?.getAllSigners()?.firstOrNull()
    }

    private fun flowAddSignerParam(
        nextStep: OnChainReplaceKeyStep?,
        currentStep: OnChainReplaceKeyStep?,
    ): OnChainAddSignerParam {
        val request = viewModel.configurableRequest
        val isInheritance = request?.isInheritance ?: (nextStep?.isAddInheritanceKey == true)
        return OnChainAddSignerParam(
            flags = if (isInheritance) OnChainAddSignerParam.FLAG_ADD_INHERITANCE_SIGNER else OnChainAddSignerParam.FLAG_ADD_SIGNER,
            keyIndex = flowAccountIndex(),
            currentSigner = flowCurrentSigner(),
            replaceInfo = if (request != null) {
                configurableReplaceInfo(request)
            } else {
                currentStep?.let {
                    OnChainAddSignerParam.ReplaceInfo(
                        replacedXfp = viewModel.replacedXfp,
                        step = it
                    )
                }
            },
        )
    }

    private fun openLedgerFlow() {
        addLedgerLauncher.launch(
            LedgerActivity.buildIntent(
                activityContext = requireActivity(),
                isMembershipFlow = true,
                accountIndex = flowAccountIndex(),
                expectedXfp = flowCurrentSigner()?.fingerPrint.orEmpty(),
            )
        )
    }

    /** Same two-accounts-of-one-device rule as [openLedgerFlow]. */
    private fun openBitBoxFlow() {
        addBitBoxLauncher.launch(
            BitBoxActivity.buildIntent(
                activityContext = requireActivity(),
                isMembershipFlow = true,
                accountIndex = flowAccountIndex(),
                expectedXfp = flowCurrentSigner()?.fingerPrint.orEmpty(),
            )
        )
    }

    /** Replace has no desktop hand-off, so a desktop-only key can only be reported as such. */
    private fun openRequestAddDesktopKey(tag: SignerTag) {
        NCInfoDialog(requireActivity())
            .showDialog(
                message = getString(R.string.nc_info_hardware_key_not_supported),
            )
    }

    private fun handleSelectAddAirgapType(tag: SignerTag?) {
        val nextStep = currentKeyData?.getNextStepToAdd() ?: currentKeyData?.type
        val currentStep = viewModel.getCurrentStep()
        navigator.openAddAirSignerScreen(
            activityContext = requireActivity(),
            args = AddAirSignerArgs(
                isMembershipFlow = true,
                tag = tag,
                groupId = args.groupId,
                replacedXfp = viewModel.replacedXfp,
                walletId = args.walletId,
                onChainAddSignerParam = flowAddSignerParam(nextStep, currentStep)
            )
        )
    }

    private fun observer() {
        flowObserver(viewModel.event) { event ->
            when (event) {
                is OnChainReplaceKeyEvent.OnAddKey -> handleOnAddKey(event.data)
                is OnChainReplaceKeyEvent.OnVerifySigner -> {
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

                OnChainReplaceKeyEvent.OnAddAllKey -> findNavController().popBackStack(
                    R.id.addGroupKeyStepFragment,
                    false
                )

                is OnChainReplaceKeyEvent.ShowError -> showError(event.message)
                OnChainReplaceKeyEvent.SelectAirgapType -> {}
                is OnChainReplaceKeyEvent.OpenUploadConfigurationScreen -> {
                    navigator.openUploadConfigurationScreen(
                        activityContext = requireActivity(),
                        walletId = event.walletId,
                        replacedWalletId = args.walletId,
                        isOnChainFlow = true,
                        groupId = args.groupId.takeIf { it.isNotEmpty() },
                        quickWalletParam = null
                    )
                }

                is OnChainReplaceKeyEvent.UpdateSignerTag -> findNavController().navigate(
                    OnChainReplaceKeysFragmentDirections.actionOnChainReplaceKeysFragmentToCustomKeyAccountFragmentFragment(
                        event.signer,
                        groupId = args.groupId,
                        walletId = (activity as MembershipActivity).walletId,
                    )
                )

                is OnChainReplaceKeyEvent.HandleSignerTypeLogic -> {
                    handleSignerTypeLogic(event.type, event.tag)
                }

                is OnChainReplaceKeyEvent.OpenConfigurableAdd -> handleConfigurableAdd(event.request)
                is OnChainReplaceKeyEvent.ShowErrorRes ->
                    showError(getString(event.messageRes, *event.args.toTypedArray()))

                is OnChainReplaceKeyEvent.OnKeyVerified -> openVerifyBackUpSuccess(event.fallbackNumber)
            }
        }
    }

    private fun handleOnAddKey(data: AddReplaceKeyOnChainData) {
        currentKeyData = data
        // Get the actual next step to determine what UI to show
        val nextStep = data.getNextStepToAdd() ?: data.type
        viewModel.setCurrentStep(nextStep)
        viewModel.setReplacingXfp(data.fingerPrint)
        viewModel.initReplaceKey()
        when (nextStep) {
            OnChainReplaceKeyStep.INHERITANCE_KEY, OnChainReplaceKeyStep.INHERITANCE_KEY_TIMELOCK, OnChainReplaceKeyStep.INHERITANCE_KEY_1, OnChainReplaceKeyStep.INHERITANCE_KEY_1_TIMELOCK,
            OnChainReplaceKeyStep.HARDWARE_KEY, OnChainReplaceKeyStep.HARDWARE_KEY_TIMELOCK, OnChainReplaceKeyStep.HARDWARE_KEY_1, OnChainReplaceKeyStep.HARDWARE_KEY_1_TIMELOCK -> handleHardwareKeyAdd(
                data
            )

            else -> Unit
        }
    }

    private fun handleHardwareKeyAdd(data: AddReplaceKeyOnChainData) {
        currentKeyData = data
        // Get the next step to determine what to add
        val nextStep = data.getNextStepToAdd() ?: data.type
        val allSigners = data.getAllSigners()

        if (allSigners.isEmpty()) {
            // No signers exist, check if this is inheritance key or hardware key
            if (nextStep == OnChainReplaceKeyStep.INHERITANCE_KEY ||
                nextStep == OnChainReplaceKeyStep.INHERITANCE_KEY_TIMELOCK ||
                nextStep == OnChainReplaceKeyStep.INHERITANCE_KEY_1 ||
                nextStep == OnChainReplaceKeyStep.INHERITANCE_KEY_1_TIMELOCK
            ) {
                // The picker comes first; it shows the seed-phrase guides only for a key type that has one.
                val currentStep = viewModel.getCurrentStep()
                navigator.openSignerIntroScreen(
                    launcher = signerIntroLauncher,
                    activityContext = requireActivity(),
                    request = SignerIntroRequest(
                        walletId = (activity as MembershipActivity).walletId,
                        groupId = args.groupId,
                        flow = SignerIntroFlow.OnChainTimelockKey(
                            isInheritanceKey = true,
                            keyIndex = allSigners.size,
                            replaceInfo = currentStep?.let {
                                OnChainAddSignerParam.ReplaceInfo(
                                    replacedXfp = viewModel.replacedXfp,
                                    step = it
                                )
                            }
                        ),
                        walletType = WalletType.MINISCRIPT,
                    ),
                )
            } else {
                // For hardware keys, open signer intro activity
                val currentStep = viewModel.getCurrentStep()
                navigator.openSignerIntroScreen(
                    launcher = signerIntroLauncher,
                    activityContext = requireActivity(),
                    request = SignerIntroRequest(
                        walletId = (activity as MembershipActivity).walletId,
                        groupId = args.groupId,
                        flow = SignerIntroFlow.OnChainTimelockKey(
                            keyIndex = allSigners.size,
                            currentSigner = allSigners.firstOrNull(),
                            replaceInfo = currentStep?.let {
                                OnChainAddSignerParam.ReplaceInfo(
                                    replacedXfp = viewModel.replacedXfp,
                                    step = it
                                )
                            }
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
        val nextStep = currentKeyData?.getNextStepToAdd() ?: currentKeyData?.type
        val currentStep = viewModel.getCurrentStep()
        navigator.openSetupMk4(
            activity = requireActivity(),
            args = SetupMk4Args(
                fromMembershipFlow = true,
                groupId = (activity as MembershipActivity).groupId,
                walletId = (activity as MembershipActivity).walletId,
                replacedXfp = viewModel.replacedXfp,
                onChainAddSignerParam = flowAddSignerParam(nextStep, currentStep)
            )
        )
    }

    private fun openBackupTapSigner(event: OnChainReplaceKeyEvent.OnVerifySigner) {
        navigator.openCreateBackUpTapSigner(
            activity = requireActivity(),
            fromMembershipFlow = true,
            masterSignerId = event.signer.fingerPrint,
            groupId = (activity as MembershipActivity).groupId,
            walletId = (activity as MembershipActivity).walletId,
            replacedXfp = event.signer.fingerPrint,
            isOnChainBackUp = true,
        )
    }

    private fun openVerifyTapSigner(event: OnChainReplaceKeyEvent.OnVerifySigner) {
        navigator.openVerifyBackupTapSigner(
            activity = requireActivity(),
            fromMembershipFlow = true,
            backUpFilePath = event.filePath,
            masterSignerId = event.signer.fingerPrint,
            groupId = (activity as MembershipActivity).groupId,
            walletId = (activity as MembershipActivity).walletId,
            replacedXfp = event.signer.fingerPrint,
            isOnChainBackUp = true,
        )
    }

    private fun openVerifyColdCard(event: OnChainReplaceKeyEvent.OnVerifySigner) {
        navigator.openBackUpSeedPhraseActivity(
            requireActivity(),
            BackUpSeedPhraseArgs(
                type = BackUpSeedPhraseType.INTRO,
                signer = event.signer,
                groupId = (activity as MembershipActivity).groupId,
                walletId = (activity as MembershipActivity).walletId,
                replacedXfp = event.signer.fingerPrint,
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
                signer = null,
                groupId = (activity as MembershipActivity).groupId,
                walletId = (activity as MembershipActivity).walletId,
                fallbackNumber = fallbackNumber,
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

    private fun openSetupTapSigner() {
        val nextStep = currentKeyData?.getNextStepToAdd() ?: currentKeyData?.type
        val currentStep = viewModel.getCurrentStep()
        addTapSignerLauncher.launch(
            NfcSetupActivity.buildIntent(
                activity = requireActivity(),
                setUpAction = NfcSetupActivity.SETUP_TAP_SIGNER,
                fromMembershipFlow = true,
                replacedXfp = viewModel.replacedXfp,
                groupId = args.groupId,
                walletId = (activity as MembershipActivity).walletId,
                onChainAddSignerParam = flowAddSignerParam(nextStep, currentStep)
            )
        )
    }
}

@Composable
fun OnChainReplaceKeysScreen(
    viewModel: OnChainReplaceKeysViewModel,
    onAddKeyClicked: (AddReplaceKeyOnChainData) -> Unit,
    onConfigTimelockClicked: (AddReplaceKeyOnChainData) -> Unit,
    onCreateNewWalletSuccess: (String) -> Unit,
    onVerifyClicked: (AddReplaceKeyOnChainData) -> Unit,
    onRemove: (String) -> Unit,
    onConfigurableReplace: (ReplaceKeyRow) -> Unit = {},
    onConfigurableVerify: (ReplaceKeyRow) -> Unit = {},
    onChangePrimaryTimelock: (WalletTimelock?) -> Unit = {},
    onChangeFallbackTimelock: (index: Int) -> Unit = {},
) {
    val keys by viewModel.key.collectAsStateWithLifecycle()
    val configurable by viewModel.configurable.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.createWalletSuccess) {
        if (uiState.createWalletSuccess is com.nunchuk.android.model.StateEvent.String) {
            onCreateNewWalletSuccess((uiState.createWalletSuccess as com.nunchuk.android.model.StateEvent.String).data)
            viewModel.markOnCreateWalletSuccess()
        }
    }

    LaunchedEffect(uiState.message) {
        if (uiState.message.isNotEmpty()) {
            snackState.showNunchukSnackbar(message = uiState.message, type = NcToastType.ERROR)
            viewModel.onHandledMessage()
        }
    }

    OnChainReplaceKeysContent(
        uiState = uiState,
        keys = keys,
        isEnableCreateWallet = configurable?.canContinue ?: viewModel.isEnableContinueButton(),
        configurable = configurable,
        onConfigurableReplace = onConfigurableReplace,
        onConfigurableVerify = onConfigurableVerify,
        onChangePrimaryTimelock = onChangePrimaryTimelock,
        onChangeFallbackTimelock = onChangeFallbackTimelock,
        snackState = snackState,
        onAddKeyClicked = onAddKeyClicked,
        onConfigTimelockClicked = onConfigTimelockClicked,
        onCreateWalletClicked = viewModel::onCreateWallet,
        onCancelReplaceWallet = viewModel::onCancelReplaceWallet,
        onVerifyClicked = onVerifyClicked,
        onRemove = onRemove,
        refresh = viewModel::getReplaceWalletStatus,
        isRefreshing = uiState.isRefreshing
    )

    val chooseWalletKey by viewModel.chooseWalletKey.collectAsStateWithLifecycle()
    chooseWalletKey?.let { prompt ->
        // REP-07: replace a fallback-only key with a key already in this wallet.
        NunchukTheme {
            ChooseKeySheet(
                options = prompt.options,
                fallbackNumber = prompt.fallbackNumber,
                description = stringResource(R.string.nc_replace_choose_wallet_key_desc),
                onChooseKey = viewModel::onChooseWalletKeySelected,
                onAddKey = viewModel::onChooseWalletKeyAddNew,
                onDismiss = viewModel::dismissChooseWalletKey,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnChainReplaceKeysContent(
    uiState: OnChainReplaceKeysUiState = OnChainReplaceKeysUiState(),
    isEnableCreateWallet: Boolean = false,
    keys: List<AddReplaceKeyOnChainData> = emptyList(),
    configurable: ConfigurableReplaceState? = null,
    onConfigurableReplace: (ReplaceKeyRow) -> Unit = {},
    onConfigurableVerify: (ReplaceKeyRow) -> Unit = {},
    onChangePrimaryTimelock: (WalletTimelock?) -> Unit = {},
    onChangeFallbackTimelock: (index: Int) -> Unit = {},
    onAddKeyClicked: (AddReplaceKeyOnChainData) -> Unit = {},
    onConfigTimelockClicked: (AddReplaceKeyOnChainData) -> Unit = {},
    snackState: SnackbarHostState = remember { SnackbarHostState() },
    onCreateWalletClicked: () -> Unit = {},
    onCancelReplaceWallet: () -> Unit = {},
    onVerifyClicked: (AddReplaceKeyOnChainData) -> Unit = {},
    onRemove: (String) -> Unit = {},
    refresh: () -> Unit = {},
    isRefreshing: Boolean = false
) {
    val pullRefreshState = rememberPullRefreshState(isRefreshing, refresh)
    var showSheetOptions by rememberSaveable { mutableStateOf(false) }
    var showConfirmationDialog by rememberSaveable { mutableStateOf(false) }
    var showRemoveDialog by rememberSaveable { mutableStateOf(false) }
    var removeXfp by rememberSaveable { mutableStateOf("") }
    NunchukTheme {
        if (uiState.isLoading) {
            NcLoadingDialog()
        }
        NcScaffold(
            modifier = Modifier
                .systemBarsPadding()
                .fillMaxSize(),
            snackState = snackState,
            topBar = {
                NcTopAppBar(title = "", actions = {
                    IconButton(onClick = { showSheetOptions = true }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_more),
                            contentDescription = stringResource(R.string.nc_membership_cd_more_icon)
                        )
                    }
                })
            },
            bottomBar = {
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    onClick = onCreateWalletClicked,
                    enabled = isEnableCreateWallet && !uiState.isFinalizing && !uiState.isWalletFinalized
                ) {
                    Text(text = stringResource(R.string.nc_continue_to_create_a_new_wallet))
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .pullRefresh(pullRefreshState)
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxSize()
                ) {
                    Text(
                        text = stringResource(R.string.nc_membership_replace_key_or_change_timelock),
                        style = NunchukTheme.typography.heading
                    )

                    Text(
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        text = annotatedStringWithStyledArg(
                            formatRes = R.string.nc_membership_before_timelock_desc,
                            argRes = R.string.nc_membership_before_the_timelock,
                            style = SpanStyle(fontWeight = FontWeight.W700),
                        ),
                        style = NunchukTheme.typography.body
                    )

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (configurable != null) {
                            configurableReplaceItems(
                                state = configurable,
                                onReplaceClicked = onConfigurableReplace,
                                onVerifyClicked = onConfigurableVerify,
                                onRemoveClicked = { xfp ->
                                    removeXfp = xfp
                                    showRemoveDialog = true
                                },
                                onChangePrimaryTimelock = onChangePrimaryTimelock,
                                onChangeFallbackTimelock = onChangeFallbackTimelock,
                            )
                            return@LazyColumn
                        }
                        items(keys.filter { it.isServerOrTimelockKey().not() }) { data ->
                            ReplaceKeyCard(
                                data = data,
                                isMissingBackup = uiState.missingBackupKeys.contains(data) && data.replaceSigners?.firstOrNull()?.type == SignerType.NFC,
                                onReplaceClicked = {
                                    onAddKeyClicked(data)
                                },
                                onRemoveClicked = {
                                    removeXfp = data.fingerPrint
                                    showRemoveDialog = true
                                },
                                onVerifyClicked = {
                                    onVerifyClicked(data)
                                }
                            )
                        }

                        item {
                            val serverKey =
                                keys.firstOrNull { it.type == OnChainReplaceKeyStep.SERVER_KEY }
                            serverKey?.let {
                                ReplaceServerCard(resId = serverKey.type.resId)
                            }
                        }

                        item {
                            Text(
                                modifier = Modifier
                                    .padding(top = 12.dp)
                                    .fillMaxWidth(),
                                text = stringResource(R.string.nc_membership_pull_to_refresh_key_status),
                                style = NunchukTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }

                        item {
                            Text(
                                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                                text = annotatedStringWithStyledArg(
                                    formatRes = R.string.nc_membership_after_timelock_desc,
                                    argRes = R.string.nc_membership_after_the_timelock,
                                    style = SpanStyle(fontWeight = FontWeight.W700),
                                ),
                                style = NunchukTheme.typography.body
                            )
                            val timelockKey =
                                keys.firstOrNull { it.type == OnChainReplaceKeyStep.TIMELOCK }
                            if (timelockKey != null) {
                                TimelockReplaceCard(
                                    modifier = Modifier.padding(top = 16.dp),
                                    data = timelockKey,
                                    onChangeClicked = { onConfigTimelockClicked(timelockKey) }
                                )
                            }
                        }
                    }
                }
                PullRefreshIndicator(
                    refreshing = isRefreshing,
                    state = pullRefreshState,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }

            if (showConfirmationDialog) {
                NcConfirmationDialog(
                    title = stringResource(R.string.nc_confirmation),
                    message = stringResource(R.string.nc_confirm_cancel_replacement_desc),
                    onPositiveClick = {
                        onCancelReplaceWallet()
                        showConfirmationDialog = false
                    },
                    onDismiss = {
                        showConfirmationDialog = false
                    }
                )
            }

            if (showRemoveDialog) {
                NcConfirmationDialog(
                    title = stringResource(R.string.nc_text_warning),
                    message = stringResource(R.string.nc_delete_key_msg),
                    onPositiveClick = {
                        onRemove(removeXfp)
                        showRemoveDialog = false
                    },
                    onDismiss = {
                        showRemoveDialog = false
                    }
                )
            }

            if (showSheetOptions) {
                NcSelectableBottomSheet(
                    options = listOf(
                        stringResource(R.string.nc_cancel_key_replacement),
                    ),
                    showSelectIndicator = false,
                    onSelected = {
                        showConfirmationDialog = true
                        showSheetOptions = false
                    },
                    onDismiss = {
                        showSheetOptions = false
                    }
                )
            }
        }
    }
}

@Composable
fun ReplaceKeyCard(
    data: AddReplaceKeyOnChainData,
    isMissingBackup: Boolean = false,
    modifier: Modifier = Modifier,
    onReplaceClicked: (data: AddReplaceKeyOnChainData) -> Unit = {},
    onRemoveClicked: (data: AddReplaceKeyOnChainData) -> Unit = {},
    onVerifyClicked: (AddReplaceKeyOnChainData) -> Unit
) {
    val replacedSigners = data.stepDataMap.values.mapNotNull { it.signer }
    val displaySigners = replacedSigners.ifEmpty { data.originalSigners }
    val isReplaced = replacedSigners.isNotEmpty()
    val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

    ConstraintLayout(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        val (banner, content, footer) = createRefs()
        val isVerified =
            data.verifyType != VerifyType.NONE ||
                    data.isInheritanceKey()
                        .not() && data.replaceSigners?.firstOrNull()?.type != SignerType.NFC
        Box(
            modifier = modifier
                .constrainAs(content) {
                    top.linkTo(parent.top)
                    start.linkTo(parent.start)
                    end.linkTo(parent.end)
                }) {
            if (displaySigners.isNotEmpty()) {
                val shouldShowDashLine =
                    displaySigners.size == 1 && isReplaced && data.isServerOrTimelockKey().not()
                val modifier = if (isReplaced.not()) {
                    Modifier.border(
                        BorderStroke(1.dp, colorResource(id = R.color.nc_stroke_primary)),
                        RoundedCornerShape(8.dp)
                    )
                } else {
                    Modifier
                }
                NcDashLineBox(
                    modifier = modifier,
                    showDashedBorder = shouldShowDashLine
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = when {
                                    isReplaced.not() -> colorResource(id = R.color.nc_background_primary)
                                    displaySigners.size == 1 -> colorResource(id = R.color.nc_fill_slime).copy(
                                        alpha = 0.4f
                                    )

                                    isVerified -> colorResource(id = R.color.nc_fill_slime)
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
                                resId = displaySigners.firstOrNull()?.toReadableDrawableResId()
                                    ?: R.drawable.ic_hardware_key,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1.0f)
                                    .padding(start = 8.dp)
                            ) {
                                Text(
                                    text = displaySigners.firstOrNull()?.name ?: stringResource(R.string.nc_membership_unknown_signer),
                                    style = NunchukTheme.typography.body
                                )

                                Row(modifier = Modifier.padding(top = 4.dp)) {
                                    NcTag(
                                        label = displaySigners.firstOrNull()
                                            ?.toReadableSignerType(context = LocalContext.current)
                                            ?: stringResource(R.string.nc_unknown),
                                        backgroundColor = colorResource(
                                            id = R.color.nc_bg_mid_gray
                                        ),
                                    )
                                    val firstAcctLabel =
                                        displaySigners.firstOrNull()?.let { firstSigner ->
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
                                        displaySigners.getOrNull(1)?.let { secondSigner ->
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

                                Text(
                                    modifier = Modifier.padding(top = 4.dp),
                                    text = displaySigners.firstOrNull()?.getXfpOrCardIdLabel()
                                        ?: "",
                                    style = NunchukTheme.typography.bodySmall
                                )
                            }
                            if (displaySigners.size >= 2) {
                                if (isVerified || isReplaced.not()) {
                                    NcOutlineButton(
                                        modifier = Modifier.height(36.dp),
                                        contentPadding = contentPadding,
                                        onClick = {
                                            if (isReplaced) onRemoveClicked(data) else onReplaceClicked(
                                                data
                                            )
                                        },
                                    ) {
                                        Text(
                                            text = if (isReplaced) stringResource(R.string.nc_remove) else stringResource(R.string.nc_replace),
                                            style = NunchukTheme.typography.captionTitle,
                                        )
                                    }
                                } else if (displaySigners.any { it.isVisible }) {
                                    NcOutlineButton(
                                        modifier = Modifier.height(36.dp),
                                        contentPadding = contentPadding,
                                        onClick = { onVerifyClicked(data) },
                                    ) {
                                        Text(
                                            text = if (isMissingBackup.not()) stringResource(R.string.nc_verify) else stringResource(
                                                R.string.nc_upload_backup
                                            ),
                                            style = NunchukTheme.typography.captionTitle
                                        )
                                    }
                                }
                            } else {
                                NcOutlineButton(
                                    modifier = Modifier.height(36.dp),
                                    contentPadding = contentPadding,
                                    onClick = {
                                        onReplaceClicked(data)
                                    },
                                ) {
                                    Text(
                                        text = stringResource(R.string.nc_replace),
                                        style = NunchukTheme.typography.captionTitle,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (data.type.isAddInheritanceKey) {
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

        if (replacedSigners.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .constrainAs(footer) {
                        top.linkTo(content.bottom)
                        start.linkTo(content.start)
                    }
                    .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                NcIcon(
                    painter = painterResource(id = R.drawable.ic_replace),
                    contentDescription = stringResource(R.string.nc_membership_cd_replace_icon)
                )

                val originalSigner = data.originalSigners.firstOrNull()
                if (originalSigner != null) {
                    Text(
                        text = stringResource(
                            R.string.nc_membership_replacing_signer,
                            originalSigner.name,
                            originalSigner.getXfpOrCardIdLabel(),
                        ),
                        style = NunchukTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReplaceServerCard(
    resId: Int = OnChainReplaceKeyStep.SERVER_KEY.resId,
) {
    Row(
        modifier = Modifier
            .border(
                BorderStroke(1.dp, colorResource(id = R.color.nc_stroke_primary)),
                RoundedCornerShape(8.dp)
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NcCircleImage(resId = resId)
        Column(
            modifier = Modifier
                .weight(1.0f)
                .padding(start = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.nc_membership_platform_key),
                style = NunchukTheme.typography.body
            )
        }
    }
}

@Composable
private fun TimelockReplaceCard(
    modifier: Modifier = Modifier,
    data: AddReplaceKeyOnChainData,
    onChangeClicked: () -> Unit = {},
) {
    ReplaceTimelockCard(
        modifier = modifier,
        originalTimelock = data.originalTimelock,
        newTimelock = data.newTimelock,
        onChangeClicked = onChangeClicked,
    )
}

/**
 * "After <date>" with Change, and "Replacing existing timelock (<date>)" once a new time is pending.
 * [onChangeClicked] null hides Change; [isHighlighted] circles it for a `timelock` validation error.
 */
@Composable
internal fun ReplaceTimelockCard(
    modifier: Modifier = Modifier,
    originalTimelock: WalletTimelock?,
    newTimelock: WalletTimelock?,
    isHighlighted: Boolean = false,
    onChangeClicked: (() -> Unit)? = {},
) {
    val isTimelockWithData = (newTimelock ?: originalTimelock) != null
    val isTimelockReplaced = newTimelock != null
    val displayedTimelock = newTimelock ?: originalTimelock
    val isHeightLock = displayedTimelock?.based == TimelockBased.HEIGHT_LOCK
    // First line: Date (with "Est." prefix for HEIGHT_LOCK)
    val formattedDate = if (isTimelockWithData && displayedTimelock != null) {
        val dateFormat = SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.getDefault())
        dateFormat.timeZone = TimeZone.getTimeZone(displayedTimelock.timezone)
        val dateStr = dateFormat.format(Date(displayedTimelock.timelockValue * 1000))
        if (isHeightLock) stringResource(R.string.nc_membership_est_date, dateStr) else dateStr
    } else ""
    Column(
        modifier = modifier
            .fillMaxWidth()
    ) {
        Box(
            modifier = modifier
                .background(
                    color = if (isTimelockReplaced) colorResource(id = R.color.nc_fill_slime) else colorResource(
                        id = R.color.nc_background_primary
                    ),
                    shape = RoundedCornerShape(8.dp)
                )
                .border(
                    BorderStroke(
                        1.dp,
                        if (isHighlighted) MaterialTheme.colorScheme.error else colorResource(id = R.color.nc_stroke_primary)
                    ),
                    RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NcCircleImage(resId = R.drawable.ic_timer)
                Column(
                    modifier = Modifier
                        .weight(1.0f)
                        .padding(start = 8.dp)
                ) {
                    if (isHeightLock.not()) {
                        Text(
                            text = if (isTimelockWithData) "After" else stringResource(R.string.nc_timelock),
                            style = NunchukTheme.typography.body
                        )
                    }
                    if (isTimelockWithData) {
                        Text(
                            text = formattedDate,
                            style = NunchukTheme.typography.body
                        )
                        // Second line: Block Height (only for HEIGHT_LOCK)
                        if (isHeightLock && displayedTimelock?.blockHeight != null) {
                            val formattedBlockHeight = NumberFormat.getNumberInstance(Locale.US).format(displayedTimelock.blockHeight)
                            Text(
                                text = stringResource(R.string.nc_block_height_with_value, formattedBlockHeight),
                                style = NunchukTheme.typography.bodySmall
                            )
                        }
                    }
                }
                if (onChangeClicked != null) {
                    NcOutlineButton(
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        onClick = onChangeClicked,
                    ) {
                        Text(
                            text = stringResource(R.string.nc_change),
                            style = NunchukTheme.typography.captionTitle,
                        )
                    }
                }
            }
        }
        if (isTimelockReplaced) {
            Row(
                modifier = Modifier
                    .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                NcIcon(
                    painter = painterResource(id = R.drawable.ic_replace),
                    contentDescription = stringResource(R.string.nc_membership_cd_replace_icon)
                )

                val formattedOriginalDate = originalTimelock?.let {
                    val dateFormat = SimpleDateFormat("MM/dd/yyyy", Locale.getDefault())
                    it.timezone.let { timezoneId ->
                        dateFormat.timeZone = TimeZone.getTimeZone(timezoneId)
                    }
                    dateFormat.format(Date(it.timelockValue * 1000))
                } ?: ""
                Text(
                    text = if (formattedOriginalDate.isNotEmpty()) {
                        stringResource(R.string.nc_membership_replacing_existing_timelock_date, formattedOriginalDate)
                    } else {
                        stringResource(R.string.nc_membership_replacing_existing_timelock)
                    },
                    style = NunchukTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
@PreviewLightDark
private fun OnChainReplaceKeysContentPreview(
    @PreviewParameter(SignersModelProvider::class) signers: List<SignerModel>,
) {
    OnChainReplaceKeysContent(
        uiState = OnChainReplaceKeysUiState(
            walletSigners = signers
        ),
        keys = listOf(
            AddReplaceKeyOnChainData(
                steps = listOf(OnChainReplaceKeyStep.INHERITANCE_KEY),
                stepDataMap = mapOf(
                    OnChainReplaceKeyStep.HARDWARE_KEY to ReplaceStepData(
                        signer = signers[0],
                        verifyType = VerifyType.NONE
                    )
                )
            ),
        ),
    )
}