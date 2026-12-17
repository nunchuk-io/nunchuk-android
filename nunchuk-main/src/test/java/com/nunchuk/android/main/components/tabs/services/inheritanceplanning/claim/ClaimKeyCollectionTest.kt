package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.claim

import com.nunchuk.android.core.signer.SignerIntroFlow
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.model.KeyOrigin
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaimKeyCollectionTest {

    private fun path(account: Int) = "m/48'/0'/$account'/2'"

    private fun signer(xfp: String, account: Int = 0, type: SignerType = SignerType.AIRGAP) = SignerModel(
        id = xfp,
        name = xfp,
        derivationPath = path(account),
        fingerPrint = xfp,
        type = type,
        tags = if (type == SignerType.AIRGAP) listOf(SignerTag.JADE) else emptyList(),
        isMasterSigner = type == SignerType.SOFTWARE,
    )

    private fun origin(xfp: String, account: Int) = KeyOrigin(xfp = xfp, derivationPath = path(account))

    /** A and B added at account 0; download-wallet asked for A/account 2 and B/account 3. */
    private val twoPending = ClaimData(
        signers = linkedSetOf(signer("aaaa"), signer("bbbb")),
        requiredKeyCounts = listOf(2),
        requiredKeyCount = 2,
        pendingKeyOrigins = listOf(origin("aaaa", 2), origin("bbbb", 3)),
    )

    @Test
    fun `a new device starts at account 0, not another device's requested account`() {
        assertEquals(-1, twoPending.nextKeyAccountIndex)
    }

    @Test
    fun `a new device is added as a new key, not as a pending account`() {
        val step = twoPending.addOnChainSigner(signer("cccc"))
        assertTrue(step is OnChainKeyStep.Download)
        val data = (step as OnChainKeyStep.Download).data
        assertEquals(twoPending.pendingKeyOrigins, data.pendingKeyOrigins)
    }

    @Test
    fun `each requested account is submitted at once, even with others still pending`() {
        val step = twoPending.addOnChainSigner(signer("aaaa", 2))
        assertTrue(step is OnChainKeyStep.Download)
        assertEquals(listOf(origin("bbbb", 3)), (step as OnChainKeyStep.Download).data.pendingKeyOrigins)
    }

    @Test
    fun `a pending device with the wrong account is asked again`() {
        assertEquals(OnChainKeyStep.WrongAccount(origin("aaaa", 2)), twoPending.addOnChainSigner(signer("aaaa", 1)))
    }

    @Test
    fun `a pending device back at account 0 is asked again, not reported as already added`() {
        assertEquals(OnChainKeyStep.WrongAccount(origin("aaaa", 2)), twoPending.addOnChainSigner(signer("aaaa", 0)))
    }

    @Test
    fun `an account already in is reported when its device has nothing pending`() {
        val data = twoPending.copy(pendingKeyOrigins = listOf(origin("bbbb", 3)))
        assertEquals(OnChainKeyStep.AlreadyAdded, data.addOnChainSigner(signer("aaaa", 0)))
    }

    @Test
    fun `a pending software key is never prompted, its account is derived`() {
        val data = ClaimData(
            signers = linkedSetOf(signer("ssss", type = SignerType.SOFTWARE)),
            requiredKeyCounts = listOf(2),
            requiredKeyCount = 2,
            pendingKeyOrigins = listOf(origin("ssss", 2)),
        )
        assertEquals(OnChainKeyStep.AlreadyAdded, data.addOnChainSigner(signer("ssss", type = SignerType.SOFTWARE)))
    }

    @Test
    fun `a requested account is accepted even when init key origins list only account 0`() {
        val data = twoPending.copy(keyOrigins = listOf(origin("aaaa", 0), origin("bbbb", 0)))
        assertTrue(data.addOnChainSigner(signer("aaaa", 2)) is OnChainKeyStep.Download)
        assertEquals(OnChainKeyStep.NotInPlan, data.addOnChainSigner(signer("cccc")))
    }

    @Test
    fun `paths compare across h and apostrophe notation`() {
        val data = ClaimData(
            signers = linkedSetOf(signer("aaaa")),
            keyOrigins = listOf(KeyOrigin(xfp = "AAAA", derivationPath = "m/48h/0h/0h/2h")),
        )
        assertTrue(data.isInPlanOrigins(signer("aaaa")))
        assertEquals(OnChainKeyStep.AlreadyAdded, data.addOnChainSigner(signer("aaaa").copy(derivationPath = "m/48h/0h/0h/2h")))
    }

    @Test
    fun `collection continues until the chosen count`() {
        val data = ClaimData(requiredKeyCounts = listOf(1, 2), requiredKeyCount = 2)
        assertTrue(data.addOnChainSigner(signer("aaaa")) is OnChainKeyStep.AddMore)
    }

    @Test
    fun `software accounts are derived first, devices are asked for`() {
        val data = ClaimData(
            signers = linkedSetOf(signer("aaaa"), signer("ssss", type = SignerType.SOFTWARE)),
            pendingKeyOrigins = listOf(origin("aaaa", 2), origin("ssss", 2)),
        )
        assertEquals(AccountImportStep.Derive(origin("ssss", 2)), data.nextAccountImport(emptySet()))
        val ask = data.nextAccountImport(setOf(origin("ssss", 2)))
        assertEquals(AccountImportStep.AskDevice(origin("aaaa", 2), signer("aaaa"), 2), ask)
    }

    @Test
    fun `a failed derivation stays retryable, a rejected one is not derived again`() {
        val data = ClaimData(
            signers = linkedSetOf(signer("ssss", type = SignerType.SOFTWARE)),
            pendingKeyOrigins = listOf(origin("ssss", 2)),
        )
        // Not recorded as submitted (derivation failed): derive again.
        assertEquals(AccountImportStep.Derive(origin("ssss", 2)), data.nextAccountImport(emptySet()))
        // Submitted and asked for again: rejected, so another key is needed.
        assertEquals(AccountImportStep.AddAnotherKey, data.nextAccountImport(setOf(origin("ssss", 2))))
    }

    @Test
    fun `cancelling a requested account returns to adding keys with accepted keys kept`() {
        val onChain = twoPending.copy(walletType = WalletType.MINISCRIPT)
        assertTrue(onChain.returnsToKeyCollectionOnCancel)
        // Cancelling changes no claim data: the next-key screen counts the keys already accepted.
        assertEquals(listOf("aaaa", "bbbb"), onChain.signers.map { it.fingerPrint })
        assertEquals(2, onChain.addedKeyCount)
        // A cancelled new-key pick with nothing requested stays on the screen that launched it.
        assertFalse(onChain.copy(pendingKeyOrigins = emptyList()).returnsToKeyCollectionOnCancel)
    }

    @Test
    fun `add account opens the identified device at the requested account`() {
        val device = signer("aaaa")
        val request = AddAccountPrompt(account = 2, device = device)
            .signerIntroRequest(ClaimData(magic = "magic", walletType = WalletType.MINISCRIPT))
        assertEquals(
            SignerIntroFlow.ClaimInheritance(magic = "magic", isOnChain = true, keyIndex = 2, accountDevice = device),
            request.flow,
        )
        assertEquals(WalletType.MINISCRIPT, request.walletType)
    }

    @Test
    fun `the switch offers the smallest compatible total, unless the chosen one fits`() {
        val three = ClaimData(requiredKeyCount = 3)
        assertEquals(2, three.keyCountToSwitchTo(listOf(2)))
        assertEquals(1, three.keyCountToSwitchTo(listOf(1)))
        assertEquals(1, three.keyCountToSwitchTo(listOf(2, 1)))
        assertNull(three.keyCountToSwitchTo(listOf(2, 3)))
        assertNull(three.keyCountToSwitchTo(emptyList()))
        assertEquals(2, ClaimData(requiredKeyCount = 1).keyCountToSwitchTo(listOf(2)))
    }

    @Test
    fun `a key is rejected only when none of its accounts is accepted`() {
        val before = twoPending.copy(signers = linkedSetOf(signer("aaaa"), signer("bbbb"), signer("aaaa", 2)))
        assertTrue(before.copy(signers = linkedSetOf(signer("bbbb"), signer("AAAA", 2))).hasEveryKeyOf(before))
        assertFalse(before.copy(signers = linkedSetOf(signer("aaaa"), signer("aaaa", 2))).hasEveryKeyOf(before))
    }

    @Test
    fun `cancelling the switch drops only the latest key`() {
        val data = twoPending.withoutLatestKey()
        assertEquals(listOf("aaaa"), data.signers.map { it.fingerPrint })
        assertEquals(listOf(origin("aaaa", 2)), data.pendingKeyOrigins)
        assertEquals(2, data.requiredKeyCount)
        assertTrue(data.withoutLatestKey().signers.isEmpty())
        assertTrue(ClaimData().withoutLatestKey().signers.isEmpty())
    }

    @Test
    fun `an account imported later for an earlier key does not make it the latest key`() {
        val data = twoPending.copy(signers = linkedSetOf(signer("aaaa"), signer("bbbb"), signer("AAAA", 2)))
        assertEquals(listOf("aaaa", "AAAA"), data.withoutLatestKey().signers.map { it.fingerPrint })
    }

    @Test
    fun `the latest key is dropped with all its accounts`() {
        val data = twoPending.copy(signers = linkedSetOf(signer("aaaa"), signer("bbbb"), signer("bbbb", 3)))
        assertEquals(listOf("aaaa"), data.withoutLatestKey().signers.map { it.fingerPrint })
    }
}
