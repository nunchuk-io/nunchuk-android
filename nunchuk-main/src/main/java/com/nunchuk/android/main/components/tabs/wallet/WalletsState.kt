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

package com.nunchuk.android.main.components.tabs.wallet

import com.nunchuk.android.core.domain.membership.WalletsExistingKey
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.ByzantineGroup
import com.nunchuk.android.model.ByzantineMember
import com.nunchuk.android.model.GroupSandbox
import com.nunchuk.android.model.InheritanceStatus
import com.nunchuk.android.model.MembershipPlan
import com.nunchuk.android.model.MembershipStage
import com.nunchuk.android.model.MembershipStepInfo
import com.nunchuk.android.model.SatsCardStatus
import com.nunchuk.android.model.TapSignerStatus
import com.nunchuk.android.model.WalletExtended
import com.nunchuk.android.model.banner.Banner
import com.nunchuk.android.model.byzantine.AssistedWalletRole
import com.nunchuk.android.model.byzantine.KeyHealthStatus
import com.nunchuk.android.model.campaigns.Campaign
import com.nunchuk.android.model.campaigns.ReferrerCode
import com.nunchuk.android.model.membership.AssistedWalletBrief
import com.nunchuk.android.model.setting.HomeDisplaySetting
import com.nunchuk.android.model.setting.WalletSecuritySetting
import com.nunchuk.android.model.wallet.Invitation
import com.nunchuk.android.type.Chain
import com.nunchuk.android.type.ConnectionStatus

internal data class WalletsState(
    val wallets: List<WalletExtended> = emptyList(),
    val connectionStatus: ConnectionStatus? = null,
    val plans: List<MembershipPlan>? = null,
    val remainingTime: Int = 0,
    val assistedWallets: List<AssistedWalletBrief> = emptyList(),
    val isSetupInheritance: Boolean = false,
    val isHideUpsellBanner: Boolean = false,
    val banner: Banner? = null,
    val walletSecuritySetting: WalletSecuritySetting = WalletSecuritySetting.DEFAULT,
    val allGroups: List<ByzantineGroup> = emptyList(),
    val groupWalletUis: List<GroupWalletUi> = emptyList(),
    val alerts: Map<String, Int> = emptyMap(),
    val keyHealthStatus: Map<String, List<KeyHealthStatus>> = emptyMap(),
    val personalSteps: List<MembershipStepInfo>? = null,
    val campaign: Campaign? = null,
    val localReferrerCode: ReferrerCode? = null,
    val homeDisplaySetting: HomeDisplaySetting = HomeDisplaySetting(),
    val isLeaveRoom: Boolean = false,
    val pendingGroupSandboxes: List<GroupSandbox> = mutableListOf(),
    val groupSandboxWalletIds: Set<String> = emptySet(),
    val deprecatedGroupWalletIds: Set<String> = emptySet(),
    val isWalletLoading: Boolean = true,
    val chain: Chain = Chain.MAIN,
    val hasSigner: Boolean = false,
    val totalArchivedWallet: Int = 0,
    val stage: MembershipStage = MembershipStage.NONE,
    val inheritances: Map<String, InheritanceStatus> = mutableMapOf(),
    val claimWallet: ClaimWalletInfo? = null,
    val sharedWalletInvitations: List<Invitation> = emptyList(),
)

internal data class ClaimWalletInfo(
    val walletId: String,
    val bsms: String
)

internal sealed class WalletsEvent {
    data class Loading(val loading: Boolean) : WalletsEvent()
    data class ShowErrorEvent(val e: Throwable?) : WalletsEvent()
    data object AddWalletEvent : WalletsEvent()
    data object WalletEmptySignerEvent : WalletsEvent()
    class NeedSetupSatsCard(val status: SatsCardStatus) : WalletsEvent()
    class NfcLoading(val loading: Boolean) : WalletsEvent()
    class GoToSatsCardScreen(val status: SatsCardStatus) : WalletsEvent()
    class GetTapSignerStatusSuccess(val status: TapSignerStatus) : WalletsEvent()
    /** The Home NFC scan found a Satochip card. */
    data class OpenSatochip(val status: com.nunchuk.android.core.satochip.SatochipScannedStatus) : WalletsEvent()
    data class ShowErrorRes(val messageRes: Int) : WalletsEvent()
    class SatsCardUsedUp(val numberOfSlot: Int) : WalletsEvent()
    data object DenyWalletInvitationSuccess : WalletsEvent()
    data object None : WalletsEvent()
    data object JoinFreeGroupWalletFailed : WalletsEvent()
    data class JoinFreeGroupWalletSuccess(val groupId: String) : WalletsEvent()
    data class AcceptWalletInvitationSuccess(
        val walletId: String?,
        val groupId: String,
        val role: String,
        val isPendingWallet: Boolean
    ) : WalletsEvent()

    data class ShowExistingKeyDialog(val key: WalletsExistingKey) : WalletsEvent()
    data class CheckLeaveRoom(val isLeaveRoom: Boolean, val walletExtended: WalletExtended) :
        WalletsEvent()
}

internal data class GroupWalletUi(
    val wallet: WalletExtended? = null,
    val group: ByzantineGroup? = null,
    val sandbox: GroupSandbox? = null,
    val sharedWalletInvitation: Invitation? = null,
    val role: String = AssistedWalletRole.NONE.name,
    val inviterName: String = "",
    val badgeCount: Int = 0,
    val primaryOwnerMember: ByzantineMember? = null,
    val keyStatus: Map<String, KeyHealthStatus> = emptyMap(),
    val signers: List<SignerModel> = emptyList(),
    val isPendingPersonalWallet: Boolean = false,
    val isSandboxWallet: Boolean = false,
) {
    val id: String
        get() = sharedWalletInvitation?.id?.let { "shared_invite_$it" }
            ?: wallet?.wallet?.id
            ?: group?.id
            ?: sandbox?.id
            ?: ""
}
