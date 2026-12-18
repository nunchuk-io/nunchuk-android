package com.nunchuk.android.main.membership.backupseedphrase

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcRadioOption
import com.nunchuk.android.compose.NcTag
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.main.R
import com.nunchuk.android.model.inheritance.ClaimOption
import kotlinx.serialization.Serializable

@Serializable
object BackUpSeedPhraseOption

fun NavGraphBuilder.backUpSeedPhraseOptionDestination(
    walletId: String = "",
    groupId: String = "",
    masterSignerId: String = "",
    replacedXfp: String = "",
    claimOption: ClaimOption? = null,
    fallbackNumber: Int? = null,
    onContinue: () -> Unit = {},
    onSkip: () -> Unit = {},
    onMoreClicked: () -> Unit = {}
) {
    composable<BackUpSeedPhraseOption> {
        BackUpSeedPhraseOptionScreen(
            walletId = walletId,
            groupId = groupId,
            masterSignerId = masterSignerId,
            replacedXfp = replacedXfp,
            claimOption = claimOption,
            fallbackNumber = fallbackNumber,
            onContinue = onContinue,
            onSkip = onSkip,
            onMoreClicked = onMoreClicked
        )
    }
}

@Composable
private fun BackUpSeedPhraseOptionScreen(
    walletId: String = "",
    groupId: String = "",
    masterSignerId: String = "",
    replacedXfp: String = "",
    claimOption: ClaimOption? = null,
    fallbackNumber: Int? = null,
    viewModel: BackUpSeedPhraseSharedViewModel = hiltViewModel(),
    onContinue: () -> Unit = {},
    onSkip: () -> Unit = {},
    onMoreClicked: () -> Unit = {},
) {
    val remainTime by viewModel.remainTime.collectAsStateWithLifecycle()
    
    androidx.compose.runtime.LaunchedEffect(viewModel) {
        viewModel.event.collect { event ->
            when (event) {
                is BackUpSeedPhraseEvent.SkipVerificationSuccess -> {
                    onSkip()
                }
                is BackUpSeedPhraseEvent.SkipVerificationError -> {
                    // Handle error if needed
                    onSkip()
                }

                else -> {}
            }
        }
    }
    
    BackUpSeedPhraseOptionContent(
        fallbackNumber = fallbackNumber,
        onContinueClicked = onContinue,
        onSkipClicked = {
            viewModel.skipVerification(
                groupId = groupId,
                masterSignerId = masterSignerId,
                replacedXfp = replacedXfp,
                walletId = walletId,
                verificationMethod = claimOption,
            )
        },
        remainTime = remainTime,
        onMoreClicked = onMoreClicked
    )
}

@Composable
private fun BackUpSeedPhraseOptionContent(
    fallbackNumber: Int? = null,
    remainTime: Int = 0,
    onContinueClicked: () -> Unit = {},
    onSkipClicked: () -> Unit = {},
    onMoreClicked: () -> Unit = {},
) {
    var verifyNow by rememberSaveable { mutableStateOf(true) }
    NunchukTheme {
        Scaffold(topBar = {
            NcTopAppBar(
                title = if (remainTime <= 0) "" else stringResource(
                    id = R.string.nc_estimate_remain_time,
                    remainTime
                ),
                actions = {
                    IconButton(onClick = onMoreClicked) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_more),
                            contentDescription = stringResource(R.string.nc_membership_cd_more_icon)
                        )
                    }
                }
            )
        }) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    modifier = Modifier.padding(top = 24.dp, start = 16.dp, end = 16.dp),
                    text = if (fallbackNumber != null) {
                        stringResource(R.string.nc_membership_verify_fallback_seed_phrase_title, fallbackNumber)
                    } else {
                        stringResource(R.string.nc_membership_verify_seed_phrase_title)
                    },
                    style = NunchukTheme.typography.heading
                )
                Text(
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                    text = stringResource(R.string.nc_membership_verify_seed_phrase_recommend),
                    style = NunchukTheme.typography.body
                )
                Text(
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                    text = if (fallbackNumber != null) {
                        stringResource(R.string.nc_membership_verify_fallback_seed_phrase_ensure, fallbackNumber)
                    } else {
                        stringResource(R.string.nc_membership_verify_seed_phrase_ensure)
                    },
                    style = NunchukTheme.typography.body
                )
                Text(
                    modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 16.dp),
                    text = stringResource(R.string.nc_membership_verify_backup_now_question),
                    style = NunchukTheme.typography.body
                )
                
                NcRadioOption(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                    isSelected = verifyNow,
                    onClick = { verifyNow = true }
                ) {
                    Row {
                        Text(
                            text = stringResource(R.string.nc_membership_verify_now),
                            style = NunchukTheme.typography.title
                        )
                        NcTag(
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .padding(start = 8.dp),
                            label = stringResource(R.string.nc_recommended)
                        )
                    }
                }
                
                NcRadioOption(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                    isSelected = !verifyNow,
                    onClick = { verifyNow = false }
                ) {
                    Text(
                        text = stringResource(R.string.nc_skip_verification),
                        style = NunchukTheme.typography.title
                    )
                }


                Spacer(modifier = Modifier.weight(1.0f))
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    onClick = {
                        if (verifyNow) {
                            onContinueClicked()
                        } else {
                            onSkipClicked()
                        }
                    },
                ) {
                    Text(text = stringResource(id = com.nunchuk.android.signer.R.string.nc_text_continue))
                }
            }
        }
    }
}

@Preview
@Composable
private fun BackUpSeedPhraseOptionScreenPreview() {
    BackUpSeedPhraseOptionContent(

    )
}