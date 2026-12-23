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

package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.notificationsettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nunchuk.android.compose.NcPrimaryDarkButton
import com.nunchuk.android.compose.NcTopAppBar
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.compose.greyLight
import com.nunchuk.android.core.util.InheritancePlanFlow
import com.nunchuk.android.main.R
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.InheritancePlanningViewModel
import com.nunchuk.android.main.components.tabs.services.inheritanceplanning.reviewplan.formatDateTimeInTimezone
import com.nunchuk.android.model.inheritance.EmailNotificationSettings
import com.nunchuk.android.model.inheritance.InheritanceNotificationSettings
import com.nunchuk.android.share.membership.MembershipStepManager

@Composable
fun InheritanceNotificationSettingsScreen(
    isUpdateRequest: Boolean,
    inheritanceViewModel: InheritancePlanningViewModel,
    onContinueClick: (List<EmailNotificationSettings>, Boolean) -> Unit,
    membershipStepManager: MembershipStepManager
) {
    val remainTime by membershipStepManager.remainingTime.collectAsStateWithLifecycle()
    val sharedUiState by inheritanceViewModel.state.collectAsStateWithLifecycle()

    // Internal state for owner's email settings
    val initialSettings = inheritanceViewModel.setupOrReviewParam.notificationSettings
        ?: InheritanceNotificationSettings()
    val perEmailSettingsMap =
        remember(inheritanceViewModel.setupOrReviewParam.notificationSettings) {
            initialSettings.perEmailSettings.associateBy { it.email }
        }
    var emailMeWalletConfig by rememberSaveable {
        mutableStateOf(initialSettings.emailMeWalletConfig)
    }

    val fallbacks = if (sharedUiState.isMiniscriptWallet) sharedUiState.fallbackInheritances else emptyList()
    val unlockNoticeOptions = if (fallbacks.isEmpty()) emptyList() else buildList {
        add(
            UnlockNoticeOption(
                route = UnlockNoticeRoute.Primary,
                unlocksAfter = formatDateTimeInTimezone(
                    timestamp = sharedUiState.setupOrReviewParam.activationDate,
                    isOnChainTimelock = true,
                    timeZoneId = sharedUiState.setupOrReviewParam.selectedZoneId,
                ),
            )
        )
        fallbacks.forEach { fallback ->
            add(
                UnlockNoticeOption(
                    route = UnlockNoticeRoute.Fallback(fallback.index),
                    unlocksAfter = formatDateTimeInTimezone(
                        timestamp = (fallback.timelock?.timelockValue ?: 0L) * 1000,
                        isOnChainTimelock = true,
                        timeZoneId = fallback.timelock?.timezone.orEmpty()
                            .ifEmpty { sharedUiState.setupOrReviewParam.selectedZoneId },
                    ),
                )
            )
        }
    }

    val emails = inheritanceViewModel.setupOrReviewParam.emails
    // Keyed by the fallback count: the wallet (and so its fallbacks) can arrive after the first frame.
    var emailSettingsList by rememberSaveable(fallbacks.size) {
        mutableStateOf(
            emails.map { email ->
                val saved = perEmailSettingsMap[email]
                EmailNotificationSettings(
                    email = email,
                    notifyOnTimelockExpiry = saved?.notifyOnTimelockExpiry
                        ?: true,
                    notifyOnWalletChanges = saved?.notifyOnWalletChanges
                        ?: true,
                    includeWalletConfiguration = saved?.includeWalletConfiguration
                        ?: true,
                    // Kept as the server sent it (null = not sent, so an update keeps the selection).
                    // A new recipient starts on every timelock, like the primary notice above.
                    notifyFallbacks = if (saved != null) saved.notifyFallbacks
                    else List(fallbacks.size) { it }.takeIf { fallbacks.isNotEmpty() },
                )
            }
        )
    }

    InheritanceNotificationSettingsScreenContent(
        userEmail = sharedUiState.userEmail,
        remainTime = remainTime,
        emailSettingsList = emailSettingsList,
        unlockNoticeOptions = unlockNoticeOptions,
        planFlow = inheritanceViewModel.setupOrReviewParam.planFlow,
        isUpdateRequest = isUpdateRequest,
        emailMeWalletConfig = emailMeWalletConfig,
        onEmailSettingsChange = { index, settings ->
            emailSettingsList = emailSettingsList.toMutableList().apply {
                set(index, settings)
            }
        },
        onEmailMeWalletConfigChange = { emailMeWalletConfig = it },
        onContinueClick = {
            // Pass the list of email settings and owner's email config
            onContinueClick(emailSettingsList, emailMeWalletConfig)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InheritanceNotificationSettingsScreenContent(
    userEmail: String = "",
    remainTime: Int = 0,
    emailSettingsList: List<EmailNotificationSettings> = emptyList(),
    unlockNoticeOptions: List<UnlockNoticeOption> = emptyList(),
    planFlow: Int = InheritancePlanFlow.NONE,
    isUpdateRequest: Boolean = false,
    emailMeWalletConfig: Boolean = true,
    onEmailSettingsChange: (Int, EmailNotificationSettings) -> Unit = { _, _ -> },
    onEmailMeWalletConfigChange: (Boolean) -> Unit = {},
    onContinueClick: () -> Unit = {},
) {
    val isSetupFlow = planFlow == InheritancePlanFlow.SETUP && isUpdateRequest.not()

    NunchukTheme {
        Scaffold(
            modifier = Modifier.navigationBarsPadding(),
            topBar = {
                val title = if (isSetupFlow) stringResource(
                    id = R.string.nc_estimate_remain_time,
                    remainTime
                ) else ""
                NcTopAppBar(title = title, actions = {
                    Spacer(modifier = Modifier.size(LocalViewConfiguration.current.minimumTouchTargetSize))
                })
            },
            bottomBar = {
                NcPrimaryDarkButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    onClick = onContinueClick
                ) {
                    Text(text = stringResource(id = R.string.nc_text_continue))
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    modifier = Modifier.padding(top = 0.dp, start = 16.dp, end = 16.dp),
                    text = stringResource(R.string.nc_notification_preferences),
                    style = NunchukTheme.typography.heading
                )

                // Your notifications section
                Text(
                    modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp),
                    text = stringResource(R.string.nc_your_notifications),
                    style = NunchukTheme.typography.body
                )

                // Owner notifications container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .background(
                            color = MaterialTheme.colorScheme.greyLight,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(12.dp)
                ) {
                    // Owner email display
                    Text(
                        text = userEmail,
                        style = NunchukTheme.typography.body,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        thickness = 1.dp
                    )

                    // Owner's email setting
                    NotificationToggleItem(
                        title = stringResource(R.string.nc_email_me_wallet_config_when_changes),
                        description = stringResource(R.string.nc_email_me_wallet_config_when_changes_desc),
                        checked = emailMeWalletConfig,
                        onCheckedChange = onEmailMeWalletConfigChange
                    )
                }

                // Beneficiary and Trustee notifications section
                if (emailSettingsList.isNotEmpty()) {
                    Text(
                        modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp),
                        text = stringResource(R.string.nc_beneficiary_trustee_notifications),
                        style = NunchukTheme.typography.body
                    )

                    // Display each email with its own settings
                    emailSettingsList.forEachIndexed { index, emailSettings ->
                        EmailNotificationSection(
                            emailSettings = emailSettings,
                            unlockNoticeOptions = unlockNoticeOptions,
                            onSettingsChange = { newSettings ->
                                onEmailSettingsChange(index, newSettings)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1.0f))
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun InheritanceNotificationSettingsScreenPreview() {
    InheritanceNotificationSettingsScreenContent(
        userEmail = "jayce@nunchuk.io",
        emailSettingsList = listOf(
            EmailNotificationSettings(
                email = "alice@gmail.com",
                notifyOnTimelockExpiry = false,
                notifyOnWalletChanges = false,
                includeWalletConfiguration = false
            ),
            EmailNotificationSettings(
                email = "bob245@gmail.com",
                notifyOnTimelockExpiry = false,
                notifyOnWalletChanges = false,
                includeWalletConfiguration = true
            )
        ),
    )
}

@PreviewLightDark
@Composable
private fun InheritanceNotificationSettingsWithFallbacksPreview() {
    InheritanceNotificationSettingsScreenContent(
        userEmail = "owner123@gmail.com",
        unlockNoticeOptions = listOf(
            UnlockNoticeOption(UnlockNoticeRoute.Primary, "05/29/2035 01:25"),
            UnlockNoticeOption(UnlockNoticeRoute.Fallback(0), "05/29/2040 01:25"),
            UnlockNoticeOption(UnlockNoticeRoute.Fallback(1), "05/29/2045 01:25"),
        ),
        emailSettingsList = listOf(
            EmailNotificationSettings(email = "alice@gmail.com", notifyFallbacks = emptyList()),
            EmailNotificationSettings(
                email = "bob245@gmail.com",
                notifyOnTimelockExpiry = false,
                notifyFallbacks = listOf(0, 1),
            ),
        ),
    )
}
