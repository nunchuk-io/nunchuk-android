package com.nunchuk.android.main.membership.key

import com.nunchuk.android.core.signer.SignerModel
import com.nunchuk.android.main.membership.model.AddKeyData
import com.nunchuk.android.main.membership.model.owesEncryptedBackup
import com.nunchuk.android.model.MembershipStep
import com.nunchuk.android.model.SignerExtra
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Satochip inheritance key never owes an encrypted backup: its backup is the seed phrase. */
class SatochipInheritanceBackupTest {
    private fun key(type: SignerType) = AddKeyData(
        type = MembershipStep.HONEY_ADD_INHERITANCE_KEY,
        signer = SignerModel(id = "73c5da0a", name = "Key", derivationPath = "", fingerPrint = "73c5da0a", type = type, isMasterSigner = true),
    )

    private val noBackupFile = SignerExtra(derivationPath = "m/48h/1h/0h/2h", isAddNew = false, signerType = SignerType.SATOCHIP_NFC, userKeyFileName = "")

    @Test
    fun `a Satochip inheritance key on a legacy plan does not block Continue for a backup`() {
        assertFalse(key(SignerType.SATOCHIP_NFC).owesEncryptedBackup(noBackupFile))
    }

    @Test
    fun `a Coldcard inheritance key on a legacy plan still owes its backup`() {
        assertTrue(key(SignerType.COLDCARD_NFC).owesEncryptedBackup(noBackupFile.copy(signerType = SignerType.COLDCARD_NFC)))
    }
}
