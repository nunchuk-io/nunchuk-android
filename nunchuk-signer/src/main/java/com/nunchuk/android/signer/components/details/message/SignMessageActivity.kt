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

package com.nunchuk.android.signer.components.details.message

import android.nfc.tech.IsoDep
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcOutlineButton
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcTextField
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.border
import com.nunchuk.android.compose.dialog.NcConfirmationDialog
import com.nunchuk.android.compose.greyLight
import com.nunchuk.android.compose.whisper
import com.nunchuk.android.core.bitbox.BitBoxSignMessageSheet
import com.nunchuk.android.core.ledger.LedgerSignMessageSheet
import com.nunchuk.android.core.nfc.BaseComposeNfcActivity
import com.nunchuk.android.core.nfc.BaseNfcActivity
import com.nunchuk.android.core.satochip.SatochipException
import com.nunchuk.android.core.satochip.SatochipArgs
import com.nunchuk.android.core.satochip.ui.SatochipNfcDialogs
import com.nunchuk.android.core.util.TrezorCallbackHolder
import com.nunchuk.android.core.util.copyToClipboard
import com.nunchuk.android.core.util.flowObserver
import com.nunchuk.android.core.util.openTrezorSuiteLink
import com.nunchuk.android.core.util.orUnknownError
import com.nunchuk.android.core.util.showOrHideLoading
import com.nunchuk.android.core.util.showOrHideNfcLoading
import com.nunchuk.android.model.SignedMessage
import com.nunchuk.android.signer.R
import com.nunchuk.android.signer.components.details.SignerDialogs
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.widget.NCToastMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull

@OptIn(ExperimentalFoundationApi::class)
@AndroidEntryPoint
class SignMessageActivity : BaseComposeNfcActivity() {
    private val args by lazy { SignMessageArgs.fromBundle(requireNotNull(intent.extras)) }
    private val viewModel: SignMessageViewModel by viewModels()
    private val dialogs = SignerDialogs()
    private var openTrezorSuiteDeeplink: String? by mutableStateOf(null)

    /** Message to sign on a Ledger; non-null shows the connect-and-sign sheet. */
    private var ledgerSignMessage: String? by mutableStateOf(null)

    /**
     * Message + the path it was confirmed at, for the BitBox sheet. The path travels with the
     * message rather than being re-read from state: they match only because the field is locked
     * for BitBox, and nothing at the call site would show that if it ever stopped being true.
     */
    private var bitBoxSignMessage: Pair<String, String>? by mutableStateOf(null)

    @Inject
    lateinit var trezorCallbackHolder: TrezorCallbackHolder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep an open Trezor / Ledger / BitBox prompt across recreation (rotation, fold, resize).
        savedInstanceState?.let { saved ->
            openTrezorSuiteDeeplink = saved.getString(KEY_TREZOR_DEEPLINK)
            ledgerSignMessage = saved.getString(KEY_LEDGER_MESSAGE)
            val bitBoxMessage = saved.getString(KEY_BITBOX_MESSAGE)
            val bitBoxPath = saved.getString(KEY_BITBOX_PATH)
            if (bitBoxMessage != null && bitBoxPath != null) bitBoxSignMessage = bitBoxMessage to bitBoxPath
        }
        enableEdgeToEdge()
        observeEvents()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            NunchukTheme {
                dialogs.Content()
                SatochipNfcDialogs(
                    nfcViewModel = nfcViewModel,
                    onSetUpCard = { navigator.openSatochipScreen(this@SignMessageActivity, SatochipArgs.afterFactoryReset()) },
                )
                SignMessageContent(
                    defaultPath = state.defaultPath,
                    isPathEditable = state.isPathEditable,
                    signedMessage = state.signedMessage,
                    onValidatePath = viewModel::validatePath,
                    onSignMessage = { message, path ->
                        onSignMessage(message, path)
                    },
                    onCopyAddress = {
                        NCToastMessage(this).show(getString(R.string.nc_signer_address_copied_to_clipboard))
                    },
                    onCopySignature = {
                        NCToastMessage(this).show(getString(R.string.nc_signer_signature_copied_to_clipboard))
                    },
                    onExportSignature = {
                        showSaveShareOption()
                    },
                    onResetSignature = viewModel::resetSignature
                )

                if (openTrezorSuiteDeeplink != null) {
                    NcConfirmationDialog(
                        title = stringResource(id = com.nunchuk.android.core.R.string.nc_confirmation),
                        message = stringResource(id = R.string.nc_open_trezor_suite_continue_signing_message),
                        positiveButtonText = stringResource(id = R.string.nc_open_trezor_suite),
                        negativeButtonText = stringResource(id = com.nunchuk.android.core.R.string.nc_cancel),
                        isPositiveButtonWrapContent = true,
                        onPositiveClick = {
                            openTrezorSuiteDeeplink?.let(this@SignMessageActivity::openTrezorSuiteLink)
                            openTrezorSuiteDeeplink = null
                        },
                        onDismiss = { openTrezorSuiteDeeplink = null }
                    )
                }

                ledgerSignMessage?.let { message ->
                    LedgerSignMessageSheet(
                        masterFingerprint = args.masterFingerprint,
                        derivationPath = args.derivationPath,
                        message = message,
                        onDismiss = { ledgerSignMessage = null },
                        onSignature = viewModel::onLedgerMessageSigned,
                    )
                }

                // The BitBox signs at the path the SDK resolved (state.defaultPath), not the
                // signer's own — see Confluence "4. Sign message".
                bitBoxSignMessage?.let { (message, path) ->
                    BitBoxSignMessageSheet(
                        masterFingerprint = args.masterFingerprint,
                        derivationPath = path,
                        message = message,
                        onDismiss = { bitBoxSignMessage = null },
                        onSignature = viewModel::onBitBoxMessageSigned,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TREZOR_DEEPLINK, openTrezorSuiteDeeplink)
        outState.putString(KEY_LEDGER_MESSAGE, ledgerSignMessage)
        outState.putString(KEY_BITBOX_MESSAGE, bitBoxSignMessage?.first)
        outState.putString(KEY_BITBOX_PATH, bitBoxSignMessage?.second)
    }

    override fun shareFile() {
        super.shareFile()
        viewModel.exportSignatureToFile()
    }

    override fun saveFileToLocal() {
        super.saveFileToLocal()
        viewModel.saveLocalFile()
    }

    private fun onSignMessage(message: String, path: String) {
        viewModel.saveMessage(message, path)
        if (viewModel.isLedgerSigner()) {
            // The Ledger signs in-app over BLE/USB, shown inline as a bottom sheet.
            ledgerSignMessage = message.trim()
        } else if (viewModel.isBitBoxSigner()) {
            // Same, over the BitBox transport. Its signing path comes from the SDK, so refuse
            // rather than sign at a path we couldn't resolve — the signature would verify
            // against nothing and look like a device fault.
            if (path.isBlank()) {
                NCToastMessage(this).showError(getString(R.string.nc_signer_invalid_derivation_path))
            } else {
                bitBoxSignMessage = message.trim() to path
            }
        } else if (viewModel.isTrezorSigner()) {
            viewModel.requestSignMessageByTrezor()
        } else if (args.signerType == SignerType.NFC) {
            startNfcFlow(BaseNfcActivity.REQUEST_NFC_HEALTH_CHECK)
        } else if (args.signerType == SignerType.SATOCHIP_NFC) {
            nfcViewModel.satochip.start(BaseNfcActivity.REQUEST_SATOCHIP_SIGN_MESSAGE)
        } else if (args.signerType == SignerType.HARDWARE) {
            // A hardware key can never sign through the software path below, so don't let it fall
            // there. Reaching here means either the signer hasn't loaded yet — its tags are what
            // pick the device flow, and they arrive asynchronously — or it has no in-app flow at
            // all. Both are worth saying out loud; silently attempting a software sign fails in a
            // way that looks like the key is broken.
            NCToastMessage(this).showError(
                getString(
                    if (viewModel.isSignerLoaded()) {
                        com.nunchuk.android.core.R.string.nc_use_desktop_app_to_sign
                    } else {
                        R.string.nc_signer_key_not_loaded
                    }
                )
            )
        } else if (viewModel.needPassphrase()) {
            dialogs.input(
                title = getString(R.string.nc_transaction_enter_passphrase),
                onConfirmed = { viewModel.handleHealthCheck(it) }
            )
        } else {
            viewModel.signMessageBySoftware()
        }
    }

    private fun observeEvents() {
        flowObserver(viewModel.event) { event ->
            when (event) {
                SignMessageEvent.InvalidPath -> NCToastMessage(this).showError(getString(R.string.nc_signer_invalid_derivation_path))
                SignMessageEvent.NoSignatureDetected -> NCToastMessage(this).showError(getString(R.string.nc_signer_no_signature_detected))
                is SignMessageEvent.ShowOpenTrezorSuiteConfirmation -> {
                    openTrezorSuiteDeeplink = event.deeplink
                }

                is SignMessageEvent.ShowErrorRes -> NCToastMessage(this).showError(getString(event.messageRes))
                is SignMessageEvent.ShowError ->
                    if (nfcViewModel.handleNfcError(event.e).not()) {
                        NCToastMessage(this).showError(event.e.message.orUnknownError())
                    }

                SignMessageEvent.SignSuccess -> NCToastMessage(this).show(getString(R.string.nc_signer_the_message_has_been_signed))
                is SignMessageEvent.Loading -> showOrHideLoading(event.isLoading)
                is SignMessageEvent.NfcLoading -> showOrHideNfcLoading(event.isLoading)
                is SignMessageEvent.ShareFile -> controller.shareFile(event.path)
                is SignMessageEvent.SaveLocalFile -> showSaveFileState(event.isSuccess)
            }
        }
        flowObserver(trezorCallbackHolder.callbackUri.filterNotNull()) { callbackUri ->
            if (viewModel.handleTrezorCallback(callbackUri)) {
                trezorCallbackHolder.clear(callbackUri)
            }
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_SATOCHIP_SIGN_MESSAGE }) {
            nfcViewModel.clearScanInfo()
            val isoDep = IsoDep.get(it.tag)
            if (isoDep == null) {
                nfcViewModel.satochip.onFailure(SatochipException.NotSatochip())
            } else {
                viewModel.signMessageBySatochip(isoDep, nfcViewModel.satochip)
            }
        }

        flowObserver(nfcViewModel.nfcScanInfo.filter { it.requestCode == BaseNfcActivity.REQUEST_NFC_HEALTH_CHECK }) {
            val isoDep = IsoDep.get(it.tag) ?: return@flowObserver
            viewModel.signMessageByTapSigner(isoDep, nfcViewModel.inputCvc.orEmpty())
            nfcViewModel.clearScanInfo()
        }
    }
}

@ExperimentalFoundationApi
@Composable
private fun SignMessageContent(
    defaultPath: String = "",
    isPathEditable: Boolean = true,
    signedMessage: SignedMessage? = null,
    onValidatePath: (path: String) -> Unit = {},
    onSignMessage: (message: String, path: String) -> Unit = { _, _ -> },
    onCopyAddress: () -> Unit = {},
    onCopySignature: () -> Unit = {},
    onExportSignature: () -> Unit = {},
    onResetSignature: () -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    var message by rememberSaveable {
        mutableStateOf("")
    }
    var path by rememberSaveable(defaultPath) {
        mutableStateOf(defaultPath)
    }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        delay(300L)
        focusRequester.requestFocus()
    }

    Scaffold(
        modifier = Modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        topBar = {
            NcTopAppBar(
                title = stringResource(id = R.string.nc_signer_sign_message),
                textStyle = NunchukTheme.typography.titleLarge,
                isBack = false,
            )
        },
        bottomBar = {
            NcPrimaryDarkButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                enabled = message.isNotEmpty() && path.isNotEmpty(),
                onClick = { onSignMessage(message, path) }) {
                Text(text = stringResource(id = R.string.nc_transaction_sign))
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            NcTextField(
                modifier = Modifier.focusRequester(focusRequester),
                title = stringResource(R.string.nc_signer_message_to_sign),
                value = message,
                minLines = 3,
                onValueChange = { value ->
                    message = value
                    onResetSignature()
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            NcTextField(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .onFocusChanged {
                        if (it.isFocused.not()) {
                            onValidatePath(path)
                        }
                    },
                title = stringResource(R.string.nc_signer_derivation_path),
                value = path,
                enabled = isPathEditable,
                onValueChange = { value ->
                    path = value
                    onResetSignature()
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            if (signedMessage != null) {
                Spacer(
                    modifier = Modifier
                        .padding(vertical = 16.dp)
                        .height(1.dp)
                        .fillMaxWidth()
                        .background(color = MaterialTheme.colorScheme.whisper)
                )

                Text(
                    text = stringResource(R.string.nc_signer_address),
                    style = NunchukTheme.typography.titleSmall
                )

                Text(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(
                            color = MaterialTheme.colorScheme.greyLight,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.border,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .combinedClickable(
                            onClick = {

                            },
                            onLongClick = {
                                context.copyToClipboard(
                                    label = "Nunchuk",
                                    text = signedMessage.address
                                )
                                onCopyAddress()
                            })
                        .fillMaxWidth()
                        .padding(12.dp),
                    text = signedMessage.address,
                    style = NunchukTheme.typography.body,
                )

                Text(
                    modifier = Modifier.padding(top = 16.dp),
                    text = stringResource(R.string.nc_signer_signature),
                    style = NunchukTheme.typography.titleSmall
                )

                Text(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(
                            color = MaterialTheme.colorScheme.greyLight,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.border,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {

                            },
                            onLongClick = {
                                context.copyToClipboard(
                                    label = "Nunchuk",
                                    text = signedMessage.signature
                                )
                                onCopySignature()
                            })
                        .padding(12.dp),
                    text = signedMessage.signature,
                    style = NunchukTheme.typography.body,
                )

                Row(modifier = Modifier.padding(top = 16.dp)) {
                    NcOutlineButton(modifier = Modifier.weight(1f), onClick = {
                        context.copyToClipboard(
                            label = "Nunchuk",
                            text = signedMessage.signature
                        )
                        onCopySignature()
                    }) {
                        Icon(
                            modifier = Modifier.size(18.dp),
                            painter = painterResource(id = R.drawable.ic_copy),
                            contentDescription = ""
                        )
                        Text(
                            modifier = Modifier.padding(start = 6.dp),
                            text = stringResource(R.string.nc_signer_copy_signature),
                            style = NunchukTheme.typography.titleSmall
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    NcOutlineButton(
                        modifier = Modifier.weight(1f),
                        onClick = onExportSignature
                    ) {
                        Icon(
                            modifier = Modifier.size(18.dp),
                            painter = painterResource(id = R.drawable.ic_export),
                            contentDescription = ""
                        )
                        Text(
                            modifier = Modifier.padding(start = 6.dp),
                            text = stringResource(R.string.nc_signer_export_signature),
                            style = NunchukTheme.typography.titleSmall
                        )
                    }
                }
            }
        }
    }
}

@ExperimentalFoundationApi
@Preview
@Composable
fun SignMessageContentPreview() {
    SignMessageContent(
        signedMessage = SignedMessage(
            address = "kfdjsfkjdsklfjsdkfjdsklfjksdlfjkdslf",
            signature = "kdfsjkfjdskfjkdsfhkjdsfhjksdhfjkdshfjkdshfjkdshfjks"
        )
    )
}

private const val KEY_TREZOR_DEEPLINK = "sign_message_trezor_deeplink"
private const val KEY_LEDGER_MESSAGE = "sign_message_ledger_message"
private const val KEY_BITBOX_MESSAGE = "sign_message_bitbox_message"
private const val KEY_BITBOX_PATH = "sign_message_bitbox_path"
