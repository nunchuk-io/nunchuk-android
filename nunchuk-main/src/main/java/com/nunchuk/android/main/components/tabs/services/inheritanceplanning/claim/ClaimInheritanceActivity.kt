package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import com.nunchuk.android.core.util.resolve
import android.app.Activity
import com.nunchuk.android.wallet.observeSatochipXpubScan
import com.nunchuk.android.wallet.showSatochipXpubPrompt
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.ui.SatochipNfcDialogs
import com.nunchuk.android.core.nfc.NfcViewModel
import androidx.activity.ComponentActivity
import android.os.Bundle
import android.content.Context
import com.nunchuk.android.core.signing.signingDevice
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.viewbinding.ViewBinding
import com.nunchuk.android.compose.NcToastType
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.compose.dialog.NcConfirmationVerticalDialog
import com.nunchuk.android.compose.dialog.NcLoadingDialog
import com.nunchuk.android.compose.showNunchukSnackbar
import com.nunchuk.android.core.data.model.ClaimInheritanceTxParam
import com.nunchuk.android.core.data.model.QuickWalletParam
import com.nunchuk.android.core.network.ApiErrorCode.INHERITANCE_PLAN_NOT_ACTIVE
import com.nunchuk.android.core.nfc.BaseNfcActivity
import com.nunchuk.android.core.nfc.SweepType
import com.nunchuk.android.core.push.PushEvent
import com.nunchuk.android.core.push.PushEventManager
import com.nunchuk.android.core.signer.KeyFlow
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.toModel
import com.nunchuk.android.core.signer.SignerIntroFlow
import com.nunchuk.android.core.signer.SignerIntroRequest
import com.nunchuk.android.core.util.BTC_SATOSHI_EXCHANGE_RATE
import com.nunchuk.android.core.util.formattedName
import com.nunchuk.android.core.util.isBitBox
import com.nunchuk.android.core.util.isLedger
import com.nunchuk.android.core.util.isTrezor
import com.nunchuk.android.core.util.SelectWalletType
import com.nunchuk.android.core.util.pureBTC
import com.nunchuk.android.core.util.SATOCHIP_DEFAULT_KEY_NAME
import com.nunchuk.android.main.R
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.addkey.addInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.addkey.navigateToFirstInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.addkey.navigateToNextInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.addkey.returnToKeyCollection
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.backuppassword.claimBackupPassword
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.backuppassword.navigateToClaimBackupPassword
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.bufferperiod.claimBufferPeriod
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.bufferperiod.navigateToClaimBufferPeriod
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.claimnote.ClaimNoteRoute
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.claimnote.claimNote
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.claimnote.navigateToClaimNote
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.exportcomplete.exportComplete
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.exportcomplete.navigateToExportComplete
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.keycount.claimKeyCount
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.keycount.navigateToClaimKeyCount
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.magicphrase.ClaimMagicPhraseRoute
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.separatedevices.claimSeparateDevices
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.separatedevices.navigateToClaimSeparateDevices
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.magicphrase.claimMagicPhrase
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.noinheritancefound.inheritanceError
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.noinheritancefound.navigateToInheritanceError
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.preparerecover.InheritanceOption
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.preparerecover.navigateToPrepareInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.preparerecover.navigateToRecoverInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.preparerecover.prepareInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.preparerecover.recoverInheritanceKey
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.releaseintro.claimReleaseIntro
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.releaseintro.navigateToClaimReleaseIntro
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.releaseschedule.claimReleaseSchedule
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.releaseschedule.navigateToClaimReleaseSchedule
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.restorehardware.navigateToRestoreSeedPhraseHardware
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.restorehardware.restoreSeedPhraseHardware
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.safety.ClaimSafetyNotice
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.safety.claimSafetyNotice
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.safety.navigateToClaimSafetyNotice
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.verifymessage.navigateToVerifyInheritanceMessage
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.verifymessage.verifyInheritanceMessage
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.withdrawbitcoin.claimWithdrawBitcoin
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim.withdrawbitcoin.navigateToClaimWithdrawBitcoin
import com.nunchuk.android.model.Amount
import com.nunchuk.android.nav.NunchukNavigator
import com.nunchuk.android.nav.args.ClaimArgs
import com.nunchuk.android.nav.args.UploadConfigurationType
import com.nunchuk.android.share.result.GlobalResultKey
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.utils.parcelable
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import com.nunchuk.android.core.R as CoreR

@AndroidEntryPoint
class ClaimInheritanceActivity : BaseNfcActivity<ViewBinding>() {
    private val viewModel: ClaimInheritanceViewModel by viewModels()

    override fun initializeBinding(): ViewBinding = ViewBinding {
        val args = ClaimArgs.deserializeFrom(intent)

        if (!args.bsms.isNullOrEmpty()) {
            viewModel.getInheritanceStatus(bsms = args.bsms)
            viewModel.getClaimingWallet(bsms = args.bsms.orEmpty())
        }
        ComposeView(this).apply {
            setContent {
                ClaimInheritanceGraph(
                    args = args,
                    activity = this@ClaimInheritanceActivity,
                    navigator = navigator,
                    pushEventManager = pushEventManager,
                    activityViewModel = viewModel
                )
            }
        }
    }.also {
        enableEdgeToEdge()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A Satochip account the claim could not find cached ("New XPUB needed" → PIN → scan).
        observeSatochipXpubScan(nfcViewModel) { isoDep ->
            viewModel.onSatochipCardScanned(isoDep, nfcViewModel.satochip)
        }
    }
}

@Composable
private fun ClaimInheritanceGraph(
    args: ClaimArgs,
    activity: Activity,
    activityViewModel: ClaimInheritanceViewModel = hiltViewModel(),
    navigator: NunchukNavigator,
    pushEventManager: PushEventManager,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val nfcViewModel = hiltViewModel<NfcViewModel>(viewModelStoreOwner = activity as ComponentActivity)

    val startScreen = if (args.bsms.isNullOrEmpty()) {
        ClaimMagicPhraseRoute
    } else {
        ClaimNoteRoute
    }

    // A key came in: the claim goes on from Magic Phrase. While the switch-key-count dialog is up the
    // key is held back, and the key collection screen behind the dialog stays.
    val returnToMagicPhrase = {
        if (activityViewModel.uiState.value.switchKeyCountPrompt == null) {
            navController.popBackStack<ClaimMagicPhraseRoute>(false)
        }
    }

    val importSeedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            val mnemonic = it.data?.getStringExtra(GlobalResultKey.MNEMONIC).orEmpty()
            val passphrase = it.data?.getStringExtra(GlobalResultKey.PASSPHRASE).orEmpty()
            if (mnemonic.isNotEmpty()) {
                returnToMagicPhrase()
                activityViewModel.createSoftwareSignerFromMnemonic(mnemonic, passphrase)
            }
        }
    }

    val signerIntroLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            val signer = it.data?.parcelable<SignerModel>(GlobalResultKey.EXTRA_SIGNER)
            if (signer != null) {
                returnToMagicPhrase()
                activityViewModel.addSigner(signer)
            }
        } else if (activityViewModel.claimData.value.returnsToKeyCollectionOnCancel) {
            // Backed out of adding a requested account (CLM-16): the claim screen behind it is the
            // Magic Phrase, so go back to adding keys. The accepted keys are kept.
            navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
        }
    }

    val context = LocalContext.current
    val claimData by activityViewModel.claimData.collectAsStateWithLifecycle()
    val sharedUiState by activityViewModel.uiState.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        if (claimData.magic.isNotEmpty()) {
            activityViewModel.checkRequestedAddDesktopKey()
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(sharedUiState.event) {
        sharedUiState.event?.let { event ->
            when (event) {
                is ClaimInheritanceEvent.NavigateToInheritanceError -> {
                    val title = if (event.errorCode == INHERITANCE_PLAN_NOT_ACTIVE) {
                        context.getString(R.string.nc_inheritance_error_title)
                    } else {
                        context.getString(R.string.nc_no_inheritance_plan_found)
                    }
                    val message = if (event.errorCode == INHERITANCE_PLAN_NOT_ACTIVE) {
                        event.message
                    } else {
                        context.getString(R.string.nc_no_inheritance_plan_found_desc)
                    }
                    navController.navigateToInheritanceError(
                        title = title,
                        message = message
                    )
                }

                is ClaimInheritanceEvent.AddMoreSigners -> {
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                }

                ClaimInheritanceEvent.ReturnToKeyCollection -> {
                    navController.returnToKeyCollection(activityViewModel.claimData.value)
                }

                is ClaimInheritanceEvent.AddAnotherKey -> {
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                    snackbarHostState.showNunchukSnackbar(
                        message = context.getString(
                            if (event.rejectedKey) R.string.nc_main_incorrect_key_add_correct_key
                            else R.string.nc_claim_add_another_key_to_continue
                        ),
                        type = NcToastType.ERROR
                    )
                }

                is ClaimInheritanceEvent.NavigateToBufferPeriod -> {
                    navController.navigateToClaimBufferPeriod(event.countdown)
                }

                is ClaimInheritanceEvent.KeyAlreadyAdded -> {
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                    snackbarHostState.showNunchukSnackbar(
                        message = context.getString(R.string.nc_error_add_same_key),
                        type = NcToastType.ERROR
                    )
                }

                is ClaimInheritanceEvent.KeyNotAdded -> {
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                    snackbarHostState.showNunchukSnackbar(
                        message = event.message.resolve(context),
                        type = NcToastType.ERROR
                    )
                }

                is ClaimInheritanceEvent.ShowError -> {
                    snackbarHostState.showNunchukSnackbar(
                        message = event.message.resolve(context),
                        type = NcToastType.ERROR
                    )
                }

                ClaimInheritanceEvent.SignerAdded -> navController.popBackStack<ClaimMagicPhraseRoute>(
                    false
                )

                is ClaimInheritanceEvent.SignMessage -> {
                    navController.navigateToVerifyInheritanceMessage()
                }

                is ClaimInheritanceEvent.GenerateChallengeSuccess -> {
                    when(event.option) {
                        InheritanceOption.HARDWARE_DEVICE -> {
                            navigator.openSignerIntroScreen(
                                launcher = signerIntroLauncher,
                                activityContext = activity,
                                request = SignerIntroRequest(
                                    flow = SignerIntroFlow.ClaimInheritance(
                                        isOnChain = claimData.isOnChainClaim,
                                        magic = claimData.magic,
                                        // The plan fixes which account each inheritance key sits at;
                                        // the device intros name it so the heir exports the right XPUB.
                                        keyIndex = claimData.nextKeyAccountIndex,
                                    ),
                                    // Scopes the server's inheritance-key list to the claimed wallet.
                                    walletType = claimData.walletType,
                                ),
                            )
                        }
                        InheritanceOption.SEED_PHRASE -> {
                            if (claimData.isOnChainClaim) {
                                navController.navigateToRecoverInheritanceKey()
                            } else {
                                navController.navigateToClaimBackupPassword()
                            }
                        }
                    }
                }

                is ClaimInheritanceEvent.ImportSignature -> return@LaunchedEffect
            }
            activityViewModel.onEventHandled()
        }
    }

    LaunchedEffect(Unit) {
        pushEventManager.event.collectLatest { event ->
            if (event is PushEvent.ClaimSignerAdded) {
                val signer = event.signer
                returnToMagicPhrase()
                activityViewModel.addSigner(signer.toModel())
            }
        }
    }

    LaunchedEffect(claimData.inheritanceAdditional) {
        val inheritanceAdditional = claimData.inheritanceAdditional
        val isShowingClaimNote =
            navController.currentDestination?.hasRoute<ClaimNoteRoute>() == true
        if (inheritanceAdditional != null && !isShowingClaimNote) {
            navController.navigateToClaimNote()
        }
    }

    // PIN cancelled, scan dismissed or blocked card closed while a Satochip account was awaited.
    LaunchedEffect(Unit) {
        var wasActive = false
        nfcViewModel.satochip.state.collect { state ->
            val isActive = !state.isIdle()
            if (wasActive && !isActive) activityViewModel.onSatochipActionEnded()
            wasActive = isActive
        }
    }

    LaunchedEffect(sharedUiState.requestSatochipXpub) {
        if (sharedUiState.requestSatochipXpub) {
            activityViewModel.onSatochipXpubRequestHandled()
            activity.showSatochipXpubPrompt(nfcViewModel, onCancel = activityViewModel::cancelSatochipXpub)
        }
    }

    NunchukTheme {
        // PIN, blocked-card and factory-reset dialogs of the Satochip scans (key account, challenge).
        SatochipNfcDialogs(
            nfcViewModel = nfcViewModel,
            onSetUpCard = { navigator.openSatochipScreen(activity, SatochipArgs.afterFactoryReset()) },
        )
        if (sharedUiState.isLoading) {
            NcLoadingDialog()
        }
        sharedUiState.retryDownloadMessage?.let { message ->
            NcConfirmationDialog(
                title = stringResource(CoreR.string.nc_error),
                message = message,
                positiveButtonText = stringResource(CoreR.string.nc_retry),
                negativeButtonText = stringResource(CoreR.string.nc_cancel),
                onPositiveClick = activityViewModel::retryDownload,
                onDismiss = {
                    activityViewModel.onRetryDownloadDismissed()
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                },
            )
        }
        sharedUiState.addAccountPrompt?.let { prompt ->
            val deviceName = prompt.device.claimDeviceName(context)
            // CLM-16f: wired devices read the account themselves once connected, and so does the app
            // for a Satochip already on this phone (cached, or one scan of the card).
            val isSatochip = prompt.device.type == SignerType.SATOCHIP_NFC
            val isWired = prompt.device.isLedger || prompt.device.isBitBox || prompt.device.isTrezor || isSatochip
            NcConfirmationDialog(
                title = stringResource(R.string.nc_claim_add_account_title, prompt.account, deviceName),
                message = stringResource(
                    if (isWired) R.string.nc_claim_add_account_wired_desc else R.string.nc_claim_add_account_desc,
                    deviceName,
                    prompt.account,
                ),
                positiveButtonText = if (isWired) {
                    stringResource(R.string.nc_claim_add_account_action, prompt.account)
                } else {
                    stringResource(R.string.nc_claim_show_me_how)
                },
                negativeButtonText = stringResource(CoreR.string.nc_cancel),
                onPositiveClick = {
                    activityViewModel.onAddAccountPromptHandled()
                    if (isSatochip) {
                        activityViewModel.addSatochipAccount(prompt.device.fingerPrint, prompt.account)
                    } else {
                        // That device's own flow at the account: guided export, or connect for wired devices.
                        navigator.openSignerIntroScreen(
                            launcher = signerIntroLauncher,
                            activityContext = activity,
                            request = prompt.signerIntroRequest(activityViewModel.claimData.value),
                        )
                    }
                },
                onDismiss = {
                    // Accepted keys stay; the heir can add the account later or another key.
                    activityViewModel.onAddAccountPromptHandled()
                    navController.navigateToNextInheritanceKey(activityViewModel.claimData.value)
                },
            )
        }
        sharedUiState.switchKeyCountPrompt?.let { prompt ->
            SwitchKeyCountDialog(
                keyCount = prompt.keyCount,
                onSwitch = {
                    // Same stack as after adding a key: whatever follows opens over Magic Phrase.
                    navController.popBackStack<ClaimMagicPhraseRoute>(false)
                    activityViewModel.switchKeyCount()
                },
                onDismiss = activityViewModel::onSwitchKeyCountDismissed,
            )
        }
        NavHost(
            navController = navController,
            startDestination = startScreen
        ) {
            addInheritanceKey(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onAddKeyClick = { index ->
                    val data = activityViewModel.claimData.value
                    // OFF-CLM-KCa: off-chain shows it here, before the claim method choice.
                    if (data.needsSeparateDevicesAfterIntro(index)) {
                        navController.navigateToClaimSeparateDevices(data.requiredKeyCount)
                    } else {
                        navController.navigateToPrepareInheritanceKey()
                    }
                },
            )
            claimKeyCount(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = { count ->
                    activityViewModel.selectRequiredKeyCount(count)
                    if (activityViewModel.claimData.value.needsSeparateDevicesBeforeIntro(count)) {
                        navController.navigateToClaimSeparateDevices(count)
                    } else {
                        navController.navigateToFirstInheritanceKey(count)
                    }
                },
            )
            claimSeparateDevices(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = { count ->
                    if (activityViewModel.claimData.value.isOnChainClaim) {
                        // Back from the first key returns here, not to Magic Phrase.
                        navController.navigateToFirstInheritanceKey(count, keepBackStack = true)
                    } else {
                        // Off-chain: the "requires 2 keys" intro was already shown.
                        navController.navigateToPrepareInheritanceKey()
                    }
                },
            )
            prepareInheritanceKey(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = { option ->
                    // On-chain claims show the safety notice for the chosen recovery method first.
                    if (claimData.isOnChainClaim && option == InheritanceOption.HARDWARE_DEVICE) {
                        navController.navigateToClaimSafetyNotice(ClaimSafetyNotice.EXISTING_DEVICE)
                    } else {
                        activityViewModel.generateClaimSigningChallengeIfNeeded(option)
                    }
                },
            )
            recoverInheritanceKey(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = { isUseHardwareDevice ->
                    navController.navigateToClaimSafetyNotice(
                        if (isUseHardwareDevice) ClaimSafetyNotice.RESTORE_ON_DEVICE else ClaimSafetyNotice.SOFTWARE_SEED
                    )
                },
            )
            claimSafetyNotice(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = { notice ->
                    when (notice) {
                        ClaimSafetyNotice.EXISTING_DEVICE ->
                            activityViewModel.generateClaimSigningChallengeIfNeeded(InheritanceOption.HARDWARE_DEVICE)

                        ClaimSafetyNotice.RESTORE_ON_DEVICE -> navController.navigateToRestoreSeedPhraseHardware()

                        ClaimSafetyNotice.SOFTWARE_SEED -> navigator.openRecoverSeedScreen(
                            launcher = importSeedLauncher,
                            activityContext = activity,
                            keyFlow = KeyFlow.ADD_AND_RETURN_PASSPHRASE
                        )
                    }
                },
            )
            restoreSeedPhraseHardware(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinue = {
                    navigator.openSignerIntroScreen(
                        launcher = signerIntroLauncher,
                        activityContext = activity,
                        request = SignerIntroRequest(
                            flow = SignerIntroFlow.ClaimInheritance(
                                isOnChain = true,
                                magic = claimData.magic,
                                keyIndex = claimData.nextKeyAccountIndex,
                            ),
                            walletType = claimData.walletType,
                        ),
                    )
                },
            )
            claimMagicPhrase(
                snackState = snackbarHostState,
                onBackPressed = {
                    activity.finish()
                },
                onContinue = { magicPhrase, initResult ->
                    activityViewModel.updateClaimInit(magicPhrase, initResult)
                    val claimInit = activityViewModel.claimData.value
                    if (claimInit.needsKeyCountChoice) {
                        navController.navigateToClaimKeyCount()
                    } else if (claimInit.needsSeparateDevicesBeforeIntro(claimInit.requiredKeyCount)) {
                        navController.navigateToClaimSeparateDevices(claimInit.requiredKeyCount)
                    } else {
                        navController.navigateToFirstInheritanceKey(claimInit.requiredKeyCount)
                    }
                },
            )
            claimBackupPassword(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onNoInheritancePlanFound = {
                    navController.navigateToInheritanceError(
                        title = context.getString(R.string.nc_no_inheritance_plan_found),
                        message = context.getString(R.string.nc_no_inheritance_plan_found_desc)
                    )
                },
                onSignersFromBackup = { signers ->
                    navController.popBackStack()
                    signers.forEach { activityViewModel.addSigner(it) }
                },
                onSuccess = { signers, magic, inheritanceAdditional ->
                    val bufferPeriodCountdown = inheritanceAdditional.bufferPeriodCountdown
                    if (bufferPeriodCountdown == null) {
                        activityViewModel.setClaimDataByBackup(
                            signers,
                            magic,
                            inheritanceAdditional,
                        )
                    } else {
                        navController.navigateToClaimBufferPeriod(bufferPeriodCountdown)
                    }
                },
            )
            claimBufferPeriod(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onGotItClick = {
                    activity.finish()
                },
            )
            inheritanceError(
                snackState = snackbarHostState,
                onCloseClick = {
                    activityViewModel.reset()
                    navController.popBackStack<ClaimMagicPhraseRoute>(false)
                },
            )
            claimNote(
                snackState = snackbarHostState,
                onViewWallet = {
                    navigator.openWalletDetailsScreen(
                        activityContext = context,
                        walletId = sharedUiState.walletId
                    )
                },
                onDoneClick = {
                    activity.finish()
                },
                onWithdrawClick = {
                    navController.navigateToClaimWithdrawBitcoin()
                    if (sharedUiState.isRequiredRegister) {
                        navigator.openUploadConfigurationScreen(
                            activityContext = context,
                            walletId = sharedUiState.walletId,
                            type = UploadConfigurationType.RegisterOnly
                        )
                    }
                },
                onViewReleaseSchedule = {
                    navController.navigateToClaimReleaseIntro()
                },
            )
            claimReleaseIntro(
                snackState = snackbarHostState,
                onBackPressed = {
                    navController.popBackStack()
                },
                onContinueClicked = {
                    navController.navigateToClaimReleaseSchedule()
                },
            )
            claimReleaseSchedule(
                onWithdrawClicked = {
                    navController.navigateToClaimWithdrawBitcoin()
                    if (sharedUiState.isRequiredRegister) {
                        navigator.openUploadConfigurationScreen(
                            activityContext = context,
                            walletId = sharedUiState.walletId,
                            type = UploadConfigurationType.RegisterOnly
                        )
                    }
                },
                onDoneClicked = {
                    activity.finish()
                },
            )
            verifyInheritanceMessage(
                snackState = snackbarHostState,
                navigator = navigator,
                onBackPressed = {
                    navController.popBackStack()
                },
                addMoreSigner = {
                    navController.navigateToNextInheritanceKey(claimData)
                },
                onNavigateToExportComplete = {
                    navController.navigateToExportComplete(
                        device = claimData.signers.last().signingDevice()
                    )
                }
            )
            exportComplete(
                onImportSignature = { via ->
                    navController.popBackStack()
                    activityViewModel.requestImportSignature(via)
                },
                onCancel = {
                    navController.popBackStack()
                }
            )
            claimWithdrawBitcoin(
                snackState = snackbarHostState,
                onViewReleaseSchedule = {
                    navController.popBackStack()
                },
                onNavigateToInputAmount = { customAmount ->
                    claimData.inheritanceAdditional?.let { inheritanceAdditional ->
                        val availableAmount = if (inheritanceAdditional.isCustomizeDistribution) {
                            inheritanceAdditional.availableToWithdraw
                        } else {
                            inheritanceAdditional.balance
                        }
                        navigator.openInputAmountScreen(
                            activityContext = activity,
                            walletId = "",
                            availableAmount = availableAmount,
                            claimInheritanceTxParam = ClaimInheritanceTxParam(
                                masterSignerIds = claimData.requiredSigners.map { it.fingerPrint },
                                magicalPhrase = claimData.magic.trim(),
                                derivationPaths = claimData.derivationPaths,
                                totalAmount = availableAmount,
                                customAmount = customAmount,
                                bsms = claimData.bsms,
                                signatures = claimData.signatures,
                                messageId = claimData.challenge?.id,
                                registrationBsms = claimData.inheritanceAdditional?.registrationBsms,
                            )
                        )
                    }
                },
                onNavigateToSelectWallet = {
                    claimData.inheritanceAdditional?.balance?.let { walletBalance ->
                        navigator.openSelectWalletScreen(
                            activityContext = activity,
                            slots = emptyList(),
                            type = SelectWalletType.TYPE_INHERITANCE_WALLET,
                            claimInheritanceTxParam = ClaimInheritanceTxParam(
                                masterSignerIds = claimData.requiredSigners.map { it.fingerPrint },
                                magicalPhrase = claimData.magic.trim(),
                                derivationPaths = claimData.derivationPaths,
                                totalAmount = walletBalance,
                                isUseWallet = true,
                                bsms = claimData.bsms,
                                signatures = claimData.signatures,
                                messageId = claimData.challenge?.id,
                                registrationBsms = claimData.inheritanceAdditional?.registrationBsms,
                            )
                        )
                    }
                },
                onNavigateToWalletIntermediary = {
                    claimData.inheritanceAdditional?.balance?.let { walletBalance ->
                        navigator.openWalletIntermediaryScreen(
                            activityContext = activity,
                            quickWalletParam = QuickWalletParam(
                                claimInheritanceTxParam = ClaimInheritanceTxParam(
                                    masterSignerIds = claimData.requiredSigners.map { it.fingerPrint },
                                    magicalPhrase = claimData.magic.trim(),
                                    derivationPaths = claimData.derivationPaths,
                                    totalAmount = walletBalance,
                                    isUseWallet = true,
                                    bsms = claimData.bsms,
                                    signatures = claimData.signatures,
                                    messageId = claimData.challenge?.id,
                                    registrationBsms = claimData.inheritanceAdditional?.registrationBsms,
                                ),
                                type = SelectWalletType.TYPE_INHERITANCE_WALLET
                            )
                        )
                    }
                },
                onNavigateToAddReceipt = {
                    claimData.inheritanceAdditional?.balance?.let { walletBalance ->
                        val sweepType = SweepType.SWEEP_TO_EXTERNAL_ADDRESS
                        val totalBalance = walletBalance * BTC_SATOSHI_EXCHANGE_RATE
                        val totalInBtc = Amount(value = totalBalance.toLong()).pureBTC()
                        navigator.openAddReceiptScreen(
                            activityContext = activity,
                            walletId = "",
                            outputAmount = totalInBtc,
                            availableAmount = totalInBtc,
                            subtractFeeFromAmount = true,
                            sweepType = sweepType,
                            claimInheritanceTxParam = ClaimInheritanceTxParam(
                                masterSignerIds = claimData.requiredSigners.map { it.fingerPrint },
                                magicalPhrase = claimData.magic.trim(),
                                derivationPaths = claimData.derivationPaths,
                                totalAmount = walletBalance,
                                isUseWallet = false,
                                bsms = claimData.bsms,
                                signatures = claimData.signatures,
                                messageId = claimData.challenge?.id,
                                registrationBsms = claimData.inheritanceAdditional?.registrationBsms,
                            )
                        )
                    }
                },
            )
        }
    }
}

/** CLM-KCe ([keyCount] ≥ 2) and CLM-KCf (1 key): the added keys claim with another number of keys. */
@Composable
private fun SwitchKeyCountDialog(
    keyCount: Int,
    onSwitch: () -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    NcConfirmationVerticalDialog(
        title = pluralStringResource(R.plurals.nc_claim_switch_key_count_title, keyCount, keyCount),
        message = pluralStringResource(R.plurals.nc_claim_switch_key_count_desc, keyCount, keyCount),
        positiveButtonText = pluralStringResource(R.plurals.nc_claim_switch_key_count_action, keyCount, keyCount),
        negativeButtonText = stringResource(CoreR.string.nc_cancel),
        isNegativeButtonOutlined = true,
        onPositiveClick = onSwitch,
        onDismiss = onDismiss,
    )
}

@PreviewLightDark
@Composable
private fun SwitchToTwoKeysDialogPreview() {
    NunchukTheme { SwitchKeyCountDialog(keyCount = 2) }
}

@PreviewLightDark
@Composable
private fun SwitchToOneKeyDialogPreview() {
    NunchukTheme { SwitchKeyCountDialog(keyCount = 1) }
}

/** Device name for CLM-16 ("Add Account 2 from this Jade"). */
private fun SignerModel.claimDeviceName(context: Context): String = when (type) {
    SignerType.NFC -> TAPSIGNER_NAME
    SignerType.COLDCARD_NFC -> SignerTag.COLDCARD.formattedName
    SignerType.PORTAL_NFC -> PORTAL_NAME
    SignerType.SATOCHIP_NFC -> SATOCHIP_DEFAULT_KEY_NAME
    else -> tags.firstOrNull { it != SignerTag.INHERITANCE }?.formattedName
        ?: context.getString(R.string.nc_claim_this_device)
}

private const val TAPSIGNER_NAME = "TAPSIGNER"
private const val PORTAL_NAME = "Portal"
