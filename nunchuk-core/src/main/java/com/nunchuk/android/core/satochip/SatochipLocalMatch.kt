package com.nunchuk.android.core.satochip

import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.type.SignerType

/** How the key on a scanned Satochip relates to the keys already in the app. */
sealed interface SatochipLocalMatch {
    /** Lowercase master fingerprint of the card's seed. */
    val xfp: String

    /**
     * No key with this fingerprint is in the app yet. [masterSigner] is the key that was just
     * created, or null when the caller did not ask to create it (it has to name it first).
     */
    data class New(override val xfp: String, val masterSigner: MasterSigner? = null) : SatochipLocalMatch

    /** The card is already in the app as a Satochip. */
    data class AlreadySatochip(val masterSigner: MasterSigner) : SatochipLocalMatch {
        override val xfp: String get() = masterSigner.id.lowercase()
    }

    /**
     * The fingerprint belongs to a key of another type. Nothing was created: the user has to
     * confirm the type change first ([isSoftware]: the existing key is a software key, whose seed
     * would be deleted). [isMasterSigner]: the existing key is a master signer, which a type change
     * deletes; a remote (xpub-only) key is taken over with its xpubs instead.
     */
    data class DifferentType(
        override val xfp: String,
        val existingName: String,
        val existingType: SignerType,
        val isSoftware: Boolean,
        val isMasterSigner: Boolean,
    ) : SatochipLocalMatch
}

/**
 * Matches [xfp] against the app's master signers (id = lowercase xfp) and remote signers.
 *
 * A remote signer of any type counts as a different type, except a remote Satochip key (synced
 * from the server), which the master signer simply takes over.
 */
fun resolveSatochipLocalMatch(
    xfp: String,
    masterSigners: List<MasterSigner>,
    remoteSigners: List<SingleSigner>,
): SatochipLocalMatch {
    val id = xfp.lowercase()
    masterSigners.firstOrNull { it.id.equals(id, ignoreCase = true) }?.let { master ->
        return if (master.type == SignerType.SATOCHIP_NFC) {
            SatochipLocalMatch.AlreadySatochip(master)
        } else {
            SatochipLocalMatch.DifferentType(
                xfp = id,
                existingName = master.name,
                existingType = master.type,
                isSoftware = master.software || master.type == SignerType.SOFTWARE,
                isMasterSigner = true,
            )
        }
    }
    remoteSigners.firstOrNull {
        it.masterFingerprint.equals(id, ignoreCase = true) && it.type != SignerType.SATOCHIP_NFC
    }?.let { remote ->
        return SatochipLocalMatch.DifferentType(
            xfp = id,
            existingName = remote.name,
            existingType = remote.type,
            isSoftware = false,
            isMasterSigner = false,
        )
    }
    return SatochipLocalMatch.New(id)
}
