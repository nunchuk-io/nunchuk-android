package com.nunchuk.android.signer.satochip.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nunchuk.android.compose.NcHintMessage
import com.nunchuk.android.compose.NcImageAppBar
import com.nunchuk.android.compose.NcOutlineButton
import com.nunchuk.android.compose.NcPasswordTextField
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcRadioButton
import com.nunchuk.android.compose.NcRadioOption
import com.nunchuk.android.compose.NcScaffold
import com.nunchuk.android.compose.NcTextField
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.controlFillPrimary
import com.nunchuk.android.compose.controlTextPrimary
import com.nunchuk.android.compose.textPrimary
import com.nunchuk.android.core.satochip.SATOCHIP_DEFAULT_PIN_RETRIES
import com.nunchuk.android.core.satochip.SatochipPinValidator
import com.nunchuk.android.core.util.ClickAbleText
import com.nunchuk.android.signer.R
import com.nunchuk.android.signer.satochip.setup.SatochipSetupViewModel.PassphraseError
import com.nunchuk.android.core.R as CoreR

internal const val SATOCHIP_PIN_FIELD_TAG = "satochip_setup_pin"
internal const val SATOCHIP_CONFIRM_PIN_FIELD_TAG = "satochip_setup_confirm_pin"
internal const val SATOCHIP_ATTEMPT_LIMIT_TAG = "satochip_attempt_limit"
internal const val SATOCHIP_PASSPHRASE_FIELD_TAG = "satochip_passphrase"
internal const val SATOCHIP_CONFIRM_PASSPHRASE_FIELD_TAG = "satochip_confirm_passphrase"
internal const val SATOCHIP_SEED_FIELD_TAG = "satochip_seed_phrase"

private const val BACKUP_SEED_COLUMNS = 3

// region Set up PIN (SETUP-04)

/**
 * "Set up PIN" of a blank card. [onContinue] returns the validation error, or null when the PIN was
 * taken. The fields are not saveable: the PIN never reaches the saved instance state.
 */
@Composable
internal fun SatochipSetupPinScreen(
    retries: Int = SATOCHIP_DEFAULT_PIN_RETRIES,
    initialPin: String = "",
    initialConfirm: String = "",
    onRetriesSelected: (Int) -> Unit = {},
    onBack: () -> Unit = {},
    onContinue: (pin: String, confirm: String) -> SatochipPinValidator.PinError? = { _, _ -> null },
) {
    var pin by remember { mutableStateOf(initialPin) }
    var confirm by remember { mutableStateOf(initialConfirm) }
    var error by remember { mutableStateOf<SatochipPinValidator.PinError?>(null) }
    var showAttemptLimit by rememberSaveable { mutableStateOf(false) }
    NcScaffold(
        modifier = Modifier
            .navigationBarsPadding()
            .imePadding(),
        bottomBar = {
            BottomActions {
                NcPrimaryDarkButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = pin.isNotEmpty() && confirm.isNotEmpty(),
                    onClick = { error = onContinue(pin, confirm) },
                ) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) { innerPadding ->
        // The illustration scrolls with the form, so the fields stay reachable above the keyboard.
        Column(
            modifier = Modifier
                // Only the bottom bar: the illustration goes behind the status bar, as an image top bar does.
                .padding(bottom = innerPadding.calculateBottomPadding())
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            NcImageAppBar(
                backgroundRes = R.drawable.nc_bg_satochip_pin,
                contentScale = ContentScale.FillWidth,
                title = stringResource(CoreR.string.nc_satochip_setup_pin_title),
                titleStyle = NunchukTheme.typography.titleLarge,
                onClosedClicked = onBack,
            )
            SatochipPinForm(
                pin = pin,
                confirm = confirm,
                error = error,
                retries = retries,
                onPinChange = { pin = it; error = null },
                onConfirmChange = { confirm = it; error = null },
                onAttemptLimitClick = { showAttemptLimit = true },
            )
        }
    }
    if (showAttemptLimit) {
        SatochipAttemptLimitDialog(
            selected = retries,
            onDone = {
                onRetriesSelected(it)
                showAttemptLimit = false
            },
            onDismiss = { showAttemptLimit = false },
        )
    }
}

@Composable
private fun SatochipPinForm(
    pin: String,
    confirm: String,
    error: SatochipPinValidator.PinError?,
    retries: Int,
    onPinChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onAttemptLimitClick: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(CoreR.string.nc_satochip_setup_pin_desc),
            style = NunchukTheme.typography.body,
        )
        NcPasswordTextField(
            modifier = Modifier.testTag(SATOCHIP_PIN_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_pin),
            value = pin,
            singleLine = true,
            maxLines = 1,
            error = stringResource(CoreR.string.nc_satochip_pin_invalid).takeIf {
                error != null && error != SatochipPinValidator.PinError.MISMATCH
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            onValueChange = onPinChange,
        )
        NcPasswordTextField(
            modifier = Modifier.testTag(SATOCHIP_CONFIRM_PIN_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_confirm_pin),
            value = confirm,
            singleLine = true,
            maxLines = 1,
            error = stringResource(CoreR.string.nc_satochip_pin_mismatch).takeIf {
                error == SatochipPinValidator.PinError.MISMATCH
            },
            onValueChange = onConfirmChange,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onAttemptLimitClick)
                .testTag(SATOCHIP_ATTEMPT_LIMIT_TAG)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(CoreR.string.nc_satochip_pin_attempt_limit),
                style = NunchukTheme.typography.title,
            )
            Text(
                text = stringResource(CoreR.string.nc_satochip_attempts, retries) + " ›",
                style = NunchukTheme.typography.body,
            )
        }
        NcHintMessage(messages = listOf(ClickAbleText(stringResource(CoreR.string.nc_satochip_pin_attempt_hint))))
    }
}

/** "PIN attempt limit": 3 / 5 (default) / 10. */
@Composable
internal fun SatochipAttemptLimitDialog(
    selected: Int,
    onDone: (Int) -> Unit,
    onDismiss: () -> Unit = {},
) {
    Dialog(onDismissRequest = onDismiss) {
        SatochipAttemptLimitContent(selected = selected, onDone = onDone)
    }
}

@Composable
internal fun SatochipAttemptLimitContent(selected: Int, onDone: (Int) -> Unit = {}) {
    var choice by rememberSaveable { mutableIntStateOf(selected) }
    Column(
        modifier = Modifier
            .background(color = MaterialTheme.colorScheme.background, shape = RoundedCornerShape(24.dp))
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(CoreR.string.nc_satochip_pin_attempt_limit),
            style = NunchukTheme.typography.title,
            fontWeight = FontWeight.Bold,
        )
        Text(
            modifier = Modifier.padding(top = 12.dp),
            text = stringResource(CoreR.string.nc_satochip_pin_attempt_limit_desc),
            style = NunchukTheme.typography.body,
            textAlign = TextAlign.Center,
        )
        Column(modifier = Modifier.padding(top = 8.dp)) {
            SatochipSetupViewModel.PIN_ATTEMPT_OPTIONS.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == choice, role = Role.RadioButton) { choice = option }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NcRadioButton(selected = option == choice, onClick = null)
                    Text(
                        modifier = Modifier.padding(start = 12.dp),
                        text = stringResource(
                            if (option == SATOCHIP_DEFAULT_PIN_RETRIES) CoreR.string.nc_satochip_attempts_default
                            else CoreR.string.nc_satochip_attempts,
                            option,
                        ),
                        style = NunchukTheme.typography.title,
                    )
                }
            }
        }
        NcPrimaryDarkButton(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            onClick = { onDone(choice) },
        ) {
            Text(text = stringResource(CoreR.string.nc_text_done))
        }
    }
}

// endregion

// region Seed source and length (SETUP-05 / 06)

@Composable
internal fun SatochipSeedSourceScreen(
    onBack: () -> Unit = {},
    onCreate: () -> Unit = {},
    onImport: () -> Unit = {},
) {
    var create by rememberSaveable { mutableStateOf(true) }
    SetupScaffold(
        title = stringResource(CoreR.string.nc_satochip_setup_seed_title),
        onBack = onBack,
        bottomBar = {
            BottomActions(hint = stringResource(CoreR.string.nc_satochip_setup_seed_hint)) {
                NcPrimaryDarkButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (create) onCreate() else onImport() },
                ) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) {
        NcRadioOption(modifier = Modifier.fillMaxWidth(), isSelected = create, onClick = { create = true }) {
            Text(text = stringResource(CoreR.string.nc_satochip_create_seed), style = NunchukTheme.typography.title)
            Text(text = stringResource(CoreR.string.nc_satochip_create_seed_desc), style = NunchukTheme.typography.body)
        }
        NcRadioOption(modifier = Modifier.fillMaxWidth(), isSelected = !create, onClick = { create = false }) {
            Text(text = stringResource(CoreR.string.nc_satochip_import_seed), style = NunchukTheme.typography.title)
            Text(text = stringResource(CoreR.string.nc_satochip_import_seed_desc), style = NunchukTheme.typography.body)
        }
    }
}

@Composable
internal fun SatochipSeedLengthScreen(
    onBack: () -> Unit = {},
    onContinue: (Int) -> Unit = {},
) {
    var wordCount by rememberSaveable { mutableIntStateOf(12) }
    SetupScaffold(
        title = stringResource(CoreR.string.nc_satochip_seed_phrase_title),
        onBack = onBack,
        bottomBar = {
            BottomActions {
                NcPrimaryDarkButton(modifier = Modifier.fillMaxWidth(), onClick = { onContinue(wordCount) }) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) {
        Text(text = stringResource(CoreR.string.nc_satochip_seed_length_question), style = NunchukTheme.typography.body)
        NcRadioOption(modifier = Modifier.fillMaxWidth(), isSelected = wordCount == 12, onClick = { wordCount = 12 }) {
            Text(text = stringResource(CoreR.string.nc_satochip_12_words_recommended), style = NunchukTheme.typography.title)
        }
        NcRadioOption(modifier = Modifier.fillMaxWidth(), isSelected = wordCount == 24, onClick = { wordCount = 24 }) {
            Text(text = stringResource(CoreR.string.nc_satochip_24_words), style = NunchukTheme.typography.title)
        }
    }
}

// endregion

// region Back up and verify (SETUP-07 / 08); the activity sets FLAG_SECURE on these

@Composable
internal fun SatochipBackupSeedScreen(
    words: List<String>,
    onBack: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    SetupScaffold(
        title = stringResource(CoreR.string.nc_satochip_backup_seed_title),
        onBack = onBack,
        bottomBar = {
            BottomActions(hint = stringResource(CoreR.string.nc_satochip_backup_seed_hint)) {
                NcPrimaryDarkButton(modifier = Modifier.fillMaxWidth(), enabled = words.isNotEmpty(), onClick = onContinue) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) {
        Text(text = stringResource(CoreR.string.nc_satochip_backup_seed_desc), style = NunchukTheme.typography.body)
        // Three columns, numbered across each row (01 02 03 / 04 05 06 …), like the software-key backup.
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            words.withIndex().chunked(BACKUP_SEED_COLUMNS).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(BACKUP_SEED_COLUMNS) { column ->
                        val word = row.getOrNull(column)
                        Text(
                            modifier = Modifier.weight(1f),
                            text = word?.let { "%02d. %s".format(it.index + 1, it.value) }.orEmpty(),
                            style = NunchukTheme.typography.body,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SatochipVerifySeedScreen(
    questions: List<SeedWordQuestion>,
    selections: Map<Int, String>,
    onSelect: (position: Int, word: String) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    SetupScaffold(
        title = stringResource(CoreR.string.nc_satochip_confirm_seed_title),
        onBack = onBack,
        bottomBar = {
            BottomActions {
                NcPrimaryDarkButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = questions.isNotEmpty() && questions.all { selections.containsKey(it.position) },
                    onClick = onContinue,
                ) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) {
        Text(text = stringResource(CoreR.string.nc_satochip_confirm_seed_desc), style = NunchukTheme.typography.body)
        questions.forEach { question ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(CoreR.string.nc_satochip_word_number, question.position),
                    style = NunchukTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    question.options.forEach { word ->
                        WordChip(
                            modifier = Modifier.weight(1f),
                            word = word,
                            selected = selections[question.position] == word,
                            onClick = { onSelect(question.position, word) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WordChip(modifier: Modifier, word: String, selected: Boolean, onClick: () -> Unit) {
    // Selected: filled; otherwise outlined (Figma SETUP-08).
    val shape = RoundedCornerShape(8.dp)
    val textColor = if (selected) MaterialTheme.colorScheme.controlTextPrimary else MaterialTheme.colorScheme.textPrimary
    Box(
        modifier = modifier
            .height(48.dp)
            .then(
                if (selected) {
                    Modifier.background(color = MaterialTheme.colorScheme.controlFillPrimary, shape = shape)
                } else {
                    Modifier.border(width = 1.dp, color = MaterialTheme.colorScheme.textPrimary, shape = shape)
                }
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = word, style = NunchukTheme.typography.body, color = textColor)
    }
}

// endregion

// region Import (SETUP-05a)

/** [phrase] is held by the activity-scoped setup ViewModel (memory only), not in saved state. */
@Composable
internal fun SatochipImportSeedScreen(
    phrase: String = "",
    showInvalidError: Boolean = false,
    onPhraseChange: (String) -> Unit = {},
    onBack: () -> Unit = {},
    onContinue: (String) -> Unit = {},
) {
    SetupScaffold(
        title = stringResource(CoreR.string.nc_satochip_import_seed_title),
        onBack = onBack,
        bottomBar = {
            BottomActions {
                NcPrimaryDarkButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = phrase.isNotBlank(),
                    onClick = { onContinue(phrase) },
                ) {
                    Text(text = stringResource(CoreR.string.nc_text_continue))
                }
            }
        },
    ) {
        Text(text = stringResource(CoreR.string.nc_satochip_import_seed_desc_long), style = NunchukTheme.typography.body)
        NcTextField(
            modifier = Modifier.testTag(SATOCHIP_SEED_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_seed_phrase),
            value = phrase,
            minLines = 5,
            error = stringResource(CoreR.string.nc_satochip_invalid_seed).takeIf { showInvalidError },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            onValueChange = onPhraseChange,
        )
    }
}

// endregion

// region Passphrase (SETUP-09 / 09a)

@Composable
internal fun SatochipPassphraseScreen(
    isAssisted: Boolean = false,
    onBack: () -> Unit = {},
    onSkip: () -> Unit = {},
    onSubmit: (passphrase: String, confirm: String) -> PassphraseError? = { _, _ -> null },
) {
    // Not saveable: the passphrase must not end up in the saved instance state.
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<PassphraseError?>(null) }
    SetupScaffold(
        title = stringResource(
            if (isAssisted) CoreR.string.nc_satochip_set_passphrase_optional_title else CoreR.string.nc_satochip_set_passphrase_title
        ),
        onBack = onBack,
        bottomBar = {
            BottomActions(hint = stringResource(CoreR.string.nc_satochip_passphrase_hint)) {
                NcPrimaryDarkButton(modifier = Modifier.fillMaxWidth(), onClick = onSkip) {
                    Text(text = stringResource(CoreR.string.nc_satochip_no_passphrase))
                }
                NcOutlineButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = passphrase.isNotEmpty(),
                    onClick = { error = onSubmit(passphrase, confirm) },
                ) {
                    Text(text = stringResource(CoreR.string.nc_satochip_set_passphrase))
                }
            }
        },
    ) {
        if (isAssisted) {
            Text(
                text = stringResource(CoreR.string.nc_satochip_set_passphrase_assisted_warning),
                style = NunchukTheme.typography.title,
            )
            Text(text = stringResource(CoreR.string.nc_satochip_set_passphrase_assisted_desc), style = NunchukTheme.typography.body)
        } else {
            Text(text = stringResource(CoreR.string.nc_satochip_set_passphrase_desc), style = NunchukTheme.typography.body)
        }
        Text(text = stringResource(CoreR.string.nc_satochip_set_passphrase_card_pin_note), style = NunchukTheme.typography.body)
        val passphraseKeyboard = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        )
        NcTextField(
            modifier = Modifier.testTag(SATOCHIP_PASSPHRASE_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_passphrase),
            titleHint = stringResource(CoreR.string.nc_satochip_optional),
            value = passphrase,
            singleLine = true,
            error = stringResource(CoreR.string.nc_satochip_passphrase_unsupported)
                .takeIf { error == PassphraseError.UNSUPPORTED_CHARACTERS },
            keyboardOptions = passphraseKeyboard,
            onValueChange = {
                passphrase = it
                error = null
            },
        )
        NcTextField(
            modifier = Modifier.testTag(SATOCHIP_CONFIRM_PASSPHRASE_FIELD_TAG),
            title = stringResource(CoreR.string.nc_satochip_confirm_passphrase),
            value = confirm,
            singleLine = true,
            error = stringResource(CoreR.string.nc_satochip_passphrase_mismatch)
                .takeIf { error == PassphraseError.MISMATCH },
            keyboardOptions = passphraseKeyboard.copy(imeAction = ImeAction.Done),
            onValueChange = {
                confirm = it
                error = null
            },
        )
    }
}

// endregion

@Composable
private fun SetupScaffold(
    title: String,
    onBack: () -> Unit,
    bottomBar: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    NcScaffold(
        modifier = Modifier
            .navigationBarsPadding()
            .imePadding(),
        topBar = {
            NcTopAppBar(modifier = Modifier.statusBarsPadding(), title = title, textStyle = NunchukTheme.typography.titleLarge, onBackPress = onBack)
        },
        bottomBar = bottomBar,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/** The bottom bar: an optional hint above the buttons. */
@Composable
private fun BottomActions(hint: String? = null, buttons: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        hint?.let { NcHintMessage(messages = listOf(ClickAbleText(it))) }
        buttons()
    }
}

// region Previews

private val previewWords = listOf(
    "legal", "winner", "thank", "year", "wave", "sausage", "worth", "useful", "legal", "winner", "thank", "yellow",
)

@PreviewLightDark
@Composable
private fun SatochipSetupPinScreenPreview() {
    NunchukTheme { SatochipSetupPinScreen() }
}

@PreviewLightDark
@Composable
private fun SatochipAttemptLimitPreview() {
    NunchukTheme { SatochipAttemptLimitContent(selected = SATOCHIP_DEFAULT_PIN_RETRIES) }
}

@PreviewLightDark
@Composable
private fun SatochipSeedSourcePreview() {
    NunchukTheme { SatochipSeedSourceScreen() }
}

@PreviewLightDark
@Composable
private fun SatochipSeedLengthPreview() {
    NunchukTheme { SatochipSeedLengthScreen() }
}

@PreviewLightDark
@Composable
private fun SatochipBackupSeedPreview() {
    NunchukTheme { SatochipBackupSeedScreen(words = previewWords) }
}

@PreviewLightDark
@Composable
private fun SatochipVerifySeedPreview() {
    NunchukTheme {
        SatochipVerifySeedScreen(
            questions = listOf(
                SeedWordQuestion(3, listOf("thank", "wave", "legal"), "thank"),
                SeedWordQuestion(7, listOf("winner", "worth", "useful"), "worth"),
                SeedWordQuestion(11, listOf("year", "yellow", "thank"), "thank"),
            ),
            selections = mapOf(3 to "thank"),
        )
    }
}

@PreviewLightDark
@Composable
private fun SatochipImportSeedPreview() {
    NunchukTheme { SatochipImportSeedScreen(phrase = "exampl", showInvalidError = true) }
}

@PreviewLightDark
@Composable
private fun SatochipPassphrasePreview() {
    NunchukTheme { SatochipPassphraseScreen() }
}

@PreviewLightDark
@Composable
private fun SatochipPassphraseAssistedPreview() {
    NunchukTheme { SatochipPassphraseScreen(isAssisted = true) }
}

// endregion
