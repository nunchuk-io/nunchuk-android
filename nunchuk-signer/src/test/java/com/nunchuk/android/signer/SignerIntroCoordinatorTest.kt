package com.nunchuk.android.signer

import com.nunchuk.android.core.signer.OnChainAddSignerParam
import com.nunchuk.android.core.signer.OnChainInheritanceGuide
import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.core.signer.SignerIntroFlow
import com.nunchuk.android.core.signer.SignerIntroRequest
import com.nunchuk.android.model.inheritance.ClaimOption
import com.nunchuk.android.type.SignerTag
import com.nunchuk.android.type.SignerType
import org.junit.Assert.*
import org.junit.Test

class SignerIntroCoordinatorTest {
    private val hardware = listOf(
        KeyType.LEDGER to SignerHardwareDevice.LEDGER,
        KeyType.BITBOX to SignerHardwareDevice.BITBOX,
        KeyType.TREZOR to SignerHardwareDevice.TREZOR,
    )
    private fun router(flow: SignerIntroFlow) = SignerIntroCoordinator(SignerIntroRequest(flow))

    @Test fun `ordinary assisted keys use the normal device flow without inheritance reuse`() {
        val normal = router(SignerIntroFlow.AddKey)
        for (flow in listOf(SignerIntroFlow.AddAssistedWalletKey, SignerIntroFlow.AddWalletKey, SignerIntroFlow.ReplaceWalletKey)) {
            for (key in KeyType.entries) assertEquals("$flow / $key", normal.select(key), router(flow).select(key))
        }
        for ((key, device) in hardware) {
            assertEquals(SignerIntroAction.Hardware(device, HardwareMode.Add), normal.select(key))
        }
    }

    @Test fun `assisted off-chain regular key offers existing keys then hands the type back`() {
        for (flow in listOf(SignerIntroFlow.OffChainAssistedKey(), SignerIntroFlow.OffChainAssistedKey(isKeyHolderLimited = true))) {
            val router = router(flow)
            for (key in KeyType.entries - KeyType.SOFTWARE - KeyType.PLATFORM_KEY) {
                assertEquals("$flow / $key", SignerIntroAction.OfferExisting(key), router.select(key))
            }
            // The key list checks software keys itself, so the picker hands that type straight back.
            assertEquals(SignerIntroAction.ReturnKeyType(KeyType.SOFTWARE), router.select(KeyType.SOFTWARE))
            for (key in KeyType.entries) assertEquals("$flow / $key", SignerIntroAction.ReturnKeyType(key), router.createNew(key))
        }
    }

    @Test fun `owner inheritance setup offers existing keys then opens device exactly once`() {
        val router = router(SignerIntroFlow.OffChainInheritanceKey())
        assertTrue(router.isInheritanceSetup)
        for (key in KeyType.entries) assertEquals(SignerIntroAction.OfferExisting(key), router.guideCompleted(key))
        assertEquals(SignerIntroAction.Tapsigner(true), router.createNew(KeyType.TAPSIGNER))
        assertEquals(SignerIntroAction.Coldcard(true), router.createNew(KeyType.COLDCARD))
        assertEquals(SignerIntroAction.Airgap(SignerTag.JADE, true, null), router.createNew(KeyType.JADE))
        for ((key, device) in hardware) assertEquals(SignerIntroAction.ReturnHardwareTag(device.tag), router.createNew(key))
    }

    private val inheritanceFlows = listOf(
        SignerIntroFlow.OffChainInheritanceKey(),
        SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true),
    )
    private val seedPhraseKeys = KeyType.entries - KeyType.TAPSIGNER - KeyType.PLATFORM_KEY

    @Test fun `adding an inheritance key shows the guides first for every key with a seed phrase`() {
        for (flow in inheritanceFlows) {
            val router = router(flow)
            for (key in seedPhraseKeys) {
                assertEquals("$flow / $key", SignerIntroAction.ShowInheritanceGuide(key), router.select(key))
            }
            // TAPSIGNER has no seed phrase to back up, so it skips straight to the device flow.
            assertEquals("$flow", router.guideCompleted(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
            assertNotEquals(SignerIntroAction.ShowInheritanceGuide(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
        }
    }

    @Test fun `no other flow shows the inheritance guides`() {
        val flows = listOf(
            SignerIntroFlow.AddKey, SignerIntroFlow.AddWalletKey, SignerIntroFlow.AddAssistedWalletKey,
            SignerIntroFlow.ReplaceWalletKey, SignerIntroFlow.OnChainTimelockKey(),
            SignerIntroFlow.ClaimInheritance("claim", true), SignerIntroFlow.ClaimInheritance("claim", false),
            SignerIntroFlow.VerifyBackup(currentSigner = null),
        )
        for (flow in flows) for (key in KeyType.entries) {
            assertFalse("$flow / $key", router(flow).select(key) is SignerIntroAction.ShowInheritanceGuide)
        }
    }

    @Test fun `on-chain inheritance key resumes the picked device after the guides`() {
        val router = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true))
        assertEquals(SignerIntroAction.CheckFirmware(SignerFirmwareDevice.COLDCARD), router.guideCompleted(KeyType.COLDCARD))
        assertEquals(SignerIntroAction.CheckFirmware(SignerFirmwareDevice.JADE), router.guideCompleted(KeyType.JADE))
        assertEquals(SignerIntroAction.Airgap(SignerTag.SEEDSIGNER, true, null), router.guideCompleted(KeyType.SEEDSIGNER))
        for ((key, device) in hardware) {
            assertEquals(SignerIntroAction.ReturnHardwareTag(device.tag), router.guideCompleted(key))
        }
        assertEquals(SignerIntroAction.OfferExisting(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
    }

    @Test fun `off-chain inheritance key offers existing keys after the guides`() {
        val router = router(SignerIntroFlow.OffChainInheritanceKey())
        for (key in seedPhraseKeys) {
            assertEquals(SignerIntroAction.ShowInheritanceGuide(key), router.select(key))
            assertEquals(SignerIntroAction.OfferExisting(key), router.guideCompleted(key))
        }
        assertEquals(SignerIntroAction.OfferExisting(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
    }

    @Test fun `replacing an inheritance key keeps the replaced key through the guides`() {
        val replace = OnChainAddSignerParam.ReplaceInfo(replacedXfp = "abcd1234", step = null)
        val flows = listOf(
            SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true, replaceInfo = replace),
            SignerIntroFlow.OffChainInheritanceKey(replaceInfo = replace),
        )
        for (flow in flows) {
            val router = router(flow)
            assertEquals(SignerIntroAction.ShowInheritanceGuide(KeyType.KEYSTONE), router.select(KeyType.KEYSTONE))
            // The device screen owns the replacement, so the airgap flow must not also return a signer.
            val airgap = SignerIntroAction.Airgap(SignerTag.KEYSTONE, false, "abcd1234")
            val next = router.guideCompleted(KeyType.KEYSTONE)
            if (flow is SignerIntroFlow.OffChainInheritanceKey) {
                assertEquals(SignerIntroAction.OfferExisting(KeyType.KEYSTONE), next)
                assertEquals(airgap, router.createNew(KeyType.KEYSTONE))
            } else {
                assertEquals(airgap, next)
            }
        }
    }


    @Test fun `claim pairs every in-app hardware device using the plan account`() {
        for (onChain in listOf(true, false)) {
            val flow = SignerIntroFlow.ClaimInheritance("claim", onChain, keyIndex = 7)
            for ((key, device) in hardware) {
                assertEquals(SignerIntroAction.Hardware(device, HardwareMode.Claim(7)), router(flow).select(key))
            }
            assertFalse(router(flow).isInheritanceSetup)
        }
    }

    @Test fun `unspecified claim account defaults to zero`() {
        val router = router(SignerIntroFlow.ClaimInheritance("claim", false))
        for ((key, device) in hardware) {
            assertEquals(SignerIntroAction.Hardware(device, HardwareMode.Claim(0)), router.select(key))
        }
    }

    @Test fun `only on-chain flows require Coldcard and Jade firmware gates`() {
        val gated = listOf(SignerIntroFlow.OnChainTimelockKey(), SignerIntroFlow.ClaimInheritance("claim", true))
        for (flow in gated) {
            assertEquals(SignerIntroAction.CheckFirmware(SignerFirmwareDevice.COLDCARD), router(flow).select(KeyType.COLDCARD))
            assertEquals(SignerIntroAction.CheckFirmware(SignerFirmwareDevice.JADE), router(flow).select(KeyType.JADE))
        }
        val claim = router(SignerIntroFlow.ClaimInheritance("claim", false))
        assertEquals(SignerIntroAction.OfferExisting(KeyType.COLDCARD), claim.select(KeyType.COLDCARD))
        assertEquals(SignerIntroAction.Coldcard(true), claim.createNew(KeyType.COLDCARD))
        assertEquals(SignerIntroAction.Airgap(SignerTag.JADE, false, null), claim.createNew(KeyType.JADE))
    }

    @Test fun `off-chain claim offers reusable airgap keys and software recovery`() {
        val router = router(SignerIntroFlow.ClaimInheritance("claim", false))
        for (key in listOf(KeyType.JADE, KeyType.SEEDSIGNER, KeyType.KEYSTONE, KeyType.FOUNDATION, KeyType.KRUX, KeyType.SOFTWARE)) {
            assertEquals(SignerIntroAction.OfferExisting(key), router.select(key))
        }
        assertEquals(SignerIntroAction.RecoverSoftware, router.createNew(KeyType.SOFTWARE))
        assertEquals(SignerIntroAction.Airgap(SignerTag.KRUX, true, null), router.createNew(KeyType.KRUX))
    }

    @Test fun `backup verification never offers an already imported key`() {
        for ((key, device) in hardware) {
            val router = router(SignerIntroFlow.VerifyBackup(signer(SignerType.HARDWARE, listOf(device.tag))))
            assertEquals(key, router.verifyingKeyType)
            assertEquals(SignerIntroAction.Hardware(device, HardwareMode.Verify("1234abcd")), router.select(key))
        }
        val router = router(SignerIntroFlow.VerifyBackup(signer(SignerType.NFC)))
        assertEquals(KeyType.TAPSIGNER, router.verifyingKeyType)
        assertEquals(SignerIntroAction.Tapsigner(true), router.select(KeyType.TAPSIGNER))
    }

    @Test fun `verification without fingerprint does not accept an arbitrary hardware key`() {
        val router = router(SignerIntroFlow.VerifyBackup(null))
        assertNull(router.verifyingKeyType)
        assertEquals(SignerIntroAction.ReturnHardwareTag(SignerTag.LEDGER), router.select(KeyType.LEDGER))
    }

    @Test fun `replace is owned by airgap screen while verification returns a signer`() {
        val replace = OnChainAddSignerParam.ReplaceInfo("abcd1234", null)
        for (flow in listOf(SignerIntroFlow.OnChainTimelockKey(replaceInfo = replace), SignerIntroFlow.OffChainInheritanceKey(replaceInfo = replace))) {
            assertEquals(SignerIntroAction.Airgap(SignerTag.KEYSTONE, false, "abcd1234"), router(flow).createNew(KeyType.KEYSTONE))
        }
        val verify = router(SignerIntroFlow.VerifyBackup(signer(SignerType.AIRGAP, listOf(SignerTag.KEYSTONE)), replace))
        assertEquals(SignerIntroAction.Airgap(SignerTag.KEYSTONE, true, null), verify.select(KeyType.KEYSTONE))
    }

    @Test fun `generic airgap returns to owner setup and backup verification only`() {
        assertEquals(SignerIntroAction.Airgap(null, false, null), router(SignerIntroFlow.AddKey).select(KeyType.GENERIC_AIRGAP))
        assertEquals(SignerIntroAction.Airgap(null, true, null), router(SignerIntroFlow.OffChainInheritanceKey()).createNew(KeyType.GENERIC_AIRGAP))
        val verify = router(SignerIntroFlow.VerifyBackup(signer(SignerType.AIRGAP)))
        assertEquals(KeyType.GENERIC_AIRGAP, verify.verifyingKeyType)
        assertEquals(SignerIntroAction.Airgap(null, true, null), verify.select(KeyType.GENERIC_AIRGAP))
    }

    @Test fun `typed requests preserve downstream device parameters`() {
        val replace = OnChainAddSignerParam.ReplaceInfo("abcd1234", null)
        val existing = listOf(signer(SignerType.NFC))
        val flow = SignerIntroFlow.OnChainTimelockKey(true, 3, existing[0], existing, replace)
        assertEquals(OnChainAddSignerParam(
            flags = OnChainAddSignerParam.FLAG_ADD_INHERITANCE_SIGNER,
            keyIndex = 3, currentSigner = existing[0], existingSigners = existing, replaceInfo = replace,
        ), SignerIntroRequest(flow).deviceParams)
        val claim = SignerIntroRequest(SignerIntroFlow.ClaimInheritance("claim", false, 5)).deviceParams!!
        assertTrue(claim.isClaiming)
        assertTrue(claim.isAddInheritanceSigner())
        assertTrue(claim.isAddInheritanceOffChainSigner())
        assertEquals(5, claim.keyIndex)
        assertNull(SignerIntroRequest(SignerIntroFlow.AddAssistedWalletKey).deviceParams)
    }

    @Test fun `on-chain hardware selection returns tag to the wallet wizard`() {
        for (inheritance in listOf(false, true)) {
            val router = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = inheritance))
            for ((key, device) in hardware) {
                assertEquals(SignerIntroAction.ReturnHardwareTag(device.tag), router.guideCompleted(key))
            }
        }
    }

    @Test fun `firmware continuation preserves Jade replacement ownership`() {
        val replace = OnChainAddSignerParam.ReplaceInfo("abcd1234", null)
        val router = router(SignerIntroFlow.OnChainTimelockKey(replaceInfo = replace))
        assertEquals(SignerIntroAction.Airgap(SignerTag.JADE, false, "abcd1234"), router.firmwareChecked(SignerFirmwareDevice.JADE))
        assertEquals(SignerIntroAction.Coldcard(true), router.firmwareChecked(SignerFirmwareDevice.COLDCARD))
    }

    @Test fun `verification adapter preserves sharing method and replacement context`() {
        val key = signer(SignerType.NFC)
        val replace = OnChainAddSignerParam.ReplaceInfo("abcd1234", null)
        for (option in listOf(null, ClaimOption.SEED_PHRASE, ClaimOption.ENCRYPTED_BACKUP)) {
            val params = SignerIntroRequest(SignerIntroFlow.VerifyBackup(key, replace, option)).deviceParams!!
            assertTrue(params.isVerifyBackupSeedPhrase())
            assertEquals(key, params.currentSigner)
            assertEquals(replace, params.replaceInfo)
            assertEquals(option, params.claimOption)
            assertFalse(params.isClaiming)
        }
    }

    @Test fun `every hardware key type routes to a supported device`() {
        val router = router(SignerIntroFlow.AddKey)
        val devices = KeyType.entries
            .filter { it.toSignerTypeAndTag().first == SignerType.HARDWARE }
            .map { key -> (router.select(key) as SignerIntroAction.Hardware).device }
        assertEquals(SignerHardwareDevice.entries.toSet(), devices.toSet())
    }

    @Test fun `claim account of an added device opens that device directly at the account`() {
        for ((key, device) in hardware) {
            val router = router(SignerIntroFlow.ClaimInheritance("claim", true, keyIndex = 2,
                accountDevice = signer(SignerType.HARDWARE, listOf(device.tag))))
            assertEquals(key, router.directKeyType)
            // Wired devices connect and read Account 2 themselves.
            assertEquals(SignerIntroAction.Hardware(device, HardwareMode.Claim(2)), router.select(key))
        }
        // Air-gapped devices go to their guided export without the firmware gate or a saved-key offer.
        val jade = router(SignerIntroFlow.ClaimInheritance("claim", true, keyIndex = 2,
            accountDevice = signer(SignerType.AIRGAP, listOf(SignerTag.JADE))))
        assertEquals(KeyType.JADE, jade.directKeyType)
        assertEquals(SignerIntroAction.Airgap(SignerTag.JADE, true, null), jade.select(KeyType.JADE))
        val coldcard = router(SignerIntroFlow.ClaimInheritance("claim", true, keyIndex = 2,
            accountDevice = signer(SignerType.COLDCARD_NFC, listOf(SignerTag.COLDCARD))))
        assertEquals(KeyType.COLDCARD, coldcard.directKeyType)
        assertEquals(SignerIntroAction.Coldcard(true), coldcard.select(KeyType.COLDCARD))
        // TAPSIGNER must be tapped for the account, never picked from saved keys.
        val tapsigner = router(SignerIntroFlow.ClaimInheritance("claim", true, keyIndex = 2,
            accountDevice = signer(SignerType.NFC)))
        assertEquals(SignerIntroAction.Tapsigner(true), tapsigner.select(KeyType.TAPSIGNER))
    }

    @Test fun `a claim offers saved Satochips (on- and off-chain), then the add flow that hands the key back`() {
        for (onChain in listOf(true, false)) {
            val router = router(SignerIntroFlow.ClaimInheritance("claim", onChain))
            assertEquals("$onChain", SignerIntroAction.OfferExisting(KeyType.SATOCHIP), router.select(KeyType.SATOCHIP))
            assertEquals("$onChain", SignerIntroAction.Satochip(returnResult = true), router.createNew(KeyType.SATOCHIP))
        }
    }

    @Test fun `a new claim key still uses the picker, firmware gate and saved-key offer`() {
        val router = router(SignerIntroFlow.ClaimInheritance("claim", true))
        assertNull(router.directKeyType)
        assertEquals(SignerIntroAction.CheckFirmware(SignerFirmwareDevice.JADE), router.select(KeyType.JADE))
        assertEquals(SignerIntroAction.OfferExisting(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
    }

    private fun signer(type: SignerType, tags: List<SignerTag> = emptyList()) = SignerModel(
        id = "key", name = "Key", derivationPath = "m/48h/0h/0h/2h",
        fingerPrint = "1234abcd", type = type, tags = tags, isMasterSigner = true,
    )

    @Test fun `configurable draft - the guides run before the picker, then the pick opens without them`() {
        for (guide in OnChainInheritanceGuide.entries - OnChainInheritanceGuide.LEGACY) {
            val first = router(
                SignerIntroFlow.OnChainTimelockKey(
                    isInheritanceKey = true,
                    inheritanceGuide = guide,
                    fallbackNumber = if (guide == OnChainInheritanceGuide.FALLBACK) 1 else 0,
                    showDeviceSafety = true,
                )
            )
            assertTrue("$guide", first.showsGuidesBeforePicker)
            assertTrue("$guide", first.guidesBeforePickerIncludeDeviceSafety)
            // Intro, passphrase notice and device safety already ran: a device goes straight to the
            // keys already on this phone, and "Add new key" opens it (Jade: its firmware gate).
            assertEquals(SignerIntroAction.OfferExisting(KeyType.JADE), first.select(KeyType.JADE))
            val legacy = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true))
            assertEquals(legacy.guideCompleted(KeyType.JADE), first.createNew(KeyType.JADE))
            for (key in KeyType.entries) {
                val next = first.select(key)
                assertFalse("$guide / $key", next is SignerIntroAction.ShowInheritanceGuide)
                assertFalse("$guide / $key", next is SignerIntroAction.ShowDeviceSafety)
            }
            // No device involved: same as without any notice.
            assertEquals(first.guideCompleted(KeyType.SOFTWARE), first.select(KeyType.SOFTWARE))
        }
    }

    @Test fun `configurable draft - guides before the picker only for an inheritance slot whose guide has not run`() {
        val primary = OnChainInheritanceGuide.DEFAULT_PRIMARY
        assertFalse(router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true)).showsGuidesBeforePicker)
        assertFalse(router(SignerIntroFlow.OnChainTimelockKey(inheritanceGuide = primary, showDeviceSafety = true)).showsGuidesBeforePicker)
        assertFalse(
            router(
                SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true, inheritanceGuide = primary, showInheritanceGuide = false)
            ).showsGuidesBeforePicker
        )
        assertFalse(router(SignerIntroFlow.OffChainInheritanceKey()).showsGuidesBeforePicker)
        // Without device safety requested, the guides stop at the passphrase notice.
        val noSafety = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true, inheritanceGuide = primary))
        assertTrue(noSafety.showsGuidesBeforePicker)
        assertFalse(noSafety.guidesBeforePickerIncludeDeviceSafety)
        assertEquals(noSafety.guideCompleted(KeyType.COLDCARD), noSafety.select(KeyType.COLDCARD))
    }

    @Test fun `configurable draft - once the guide ran, device safety follows the pick`() {
        val later = router(
            SignerIntroFlow.OnChainTimelockKey(
                isInheritanceKey = true,
                inheritanceGuide = OnChainInheritanceGuide.PRIMARY,
                showInheritanceGuide = false,
                showDeviceSafety = true,
            )
        )
        assertFalse(later.showsGuidesBeforePicker)
        assertEquals(SignerIntroAction.ShowDeviceSafety(KeyType.JADE), later.select(KeyType.JADE))
        assertEquals(SignerIntroAction.OfferExisting(KeyType.JADE), later.deviceSafetyCompleted(KeyType.JADE))
        assertEquals(SignerIntroAction.ShowDeviceSafety(KeyType.LEDGER), later.select(KeyType.LEDGER))
        // A software key involves no device.
        assertNotEquals(SignerIntroAction.ShowDeviceSafety(KeyType.SOFTWARE), later.select(KeyType.SOFTWARE))
    }

    @Test fun `spending account of a new device also gets device safety, without the inheritance guide`() {
        val router = router(SignerIntroFlow.OnChainTimelockKey(keyIndex = 1, showDeviceSafety = true))
        assertEquals(SignerIntroAction.ShowDeviceSafety(KeyType.COLDCARD), router.select(KeyType.COLDCARD))
    }

    @Test fun `configurable draft - every device offers existing keys after device safety`() {
        val router = router(SignerIntroFlow.OnChainTimelockKey(showDeviceSafety = true))
        for ((key, device) in hardware) {
            assertEquals(SignerIntroAction.ShowDeviceSafety(key), router.select(key))
            assertEquals(SignerIntroAction.OfferExisting(key), router.deviceSafetyCompleted(key))
            assertEquals(SignerIntroAction.ReturnHardwareTag(device.tag), router.createNew(key))
        }
        // TAPSIGNER waits for the notice too, instead of being offered before it.
        assertEquals(SignerIntroAction.ShowDeviceSafety(KeyType.TAPSIGNER), router.select(KeyType.TAPSIGNER))
    }

    @Test fun `legacy on-chain flow is unchanged - no device safety`() {
        val router = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true))
        for (key in seedPhraseKeys) {
            assertFalse("$key", router.guideCompleted(key) is SignerIntroAction.ShowDeviceSafety)
        }
    }

    @Test fun `off-chain inheritance Satochip shows the guide, offers existing keys, then opens the assisted add flow`() {
        val router = router(SignerIntroFlow.OffChainInheritanceKey())
        assertEquals(SignerIntroAction.ShowInheritanceGuide(KeyType.SATOCHIP), router.select(KeyType.SATOCHIP))
        assertEquals(SignerIntroAction.OfferExisting(KeyType.SATOCHIP), router.guideCompleted(KeyType.SATOCHIP))
        // Hands the key back so the key list derives and uploads the wallet's account.
        assertEquals(SignerIntroAction.Satochip(returnResult = true), router.createNew(KeyType.SATOCHIP))
    }

    @Test fun `on-chain timelock Satochip offers existing keys, then opens the add flow that hands the key back`() {
        val replace = OnChainAddSignerParam.ReplaceInfo("abcd1234", null)
        for (flow in listOf(
            SignerIntroFlow.OnChainTimelockKey(),
            SignerIntroFlow.OnChainTimelockKey(replaceInfo = replace),
        )) {
            val router = router(flow)
            assertEquals("$flow", SignerIntroAction.OfferExisting(KeyType.SATOCHIP), router.select(KeyType.SATOCHIP))
            assertEquals("$flow", SignerIntroAction.Satochip(returnResult = true), router.createNew(KeyType.SATOCHIP))
        }
        // An inheritance slot runs the seed-phrase guides first, then the same offer.
        val inheritance = router(SignerIntroFlow.OnChainTimelockKey(isInheritanceKey = true))
        assertEquals(SignerIntroAction.ShowInheritanceGuide(KeyType.SATOCHIP), inheritance.select(KeyType.SATOCHIP))
        assertEquals(SignerIntroAction.OfferExisting(KeyType.SATOCHIP), inheritance.guideCompleted(KeyType.SATOCHIP))
    }

    @Test fun `verifying a Satochip inheritance key re-adds it from the restored card and hands it back`() {
        val satochip = SignerModel(
            id = "73c5da0a", name = "Satochip", derivationPath = "", fingerPrint = "73c5da0a",
            type = SignerType.SATOCHIP_NFC, isMasterSigner = true,
        )
        val router = router(SignerIntroFlow.VerifyBackup(currentSigner = satochip))
        assertEquals(KeyType.SATOCHIP, router.directKeyType)
        assertEquals(SignerIntroAction.Satochip(returnResult = true), router.select(KeyType.SATOCHIP))
    }
}
