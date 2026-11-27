package com.nunchuk.android.core.gateway

import com.nunchuk.android.core.data.model.membership.SignerServerDto
import com.nunchuk.android.core.signer.toSignerTag
import com.nunchuk.android.model.MasterSigner
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.SignerType
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SignerGateway @Inject constructor(
    private val nunchukNativeSdk: NunchukNativeSdk,
) {

    /**
     * Return signer exist in local
     */
    fun saveServerSignerIfNeed(signer: SignerServerDto): Boolean {
        if (signer.type == SignerType.SATOCHIP_NFC.name) {
            return saveSatochipSigner(
                xfp = signer.xfp,
                name = signer.name,
                tags = signer.tags.orEmpty(),
                isVisible = signer.isVisible,
                replace = false,
                derivationPath = signer.derivationPath,
                xpub = signer.xpub,
                publicKey = signer.pubkey,
            )
        }
        val hasSigner = nunchukNativeSdk.hasSigner(
            SingleSigner(
                name = signer.name.orEmpty(),
                xpub = signer.xpub.orEmpty(),
                publicKey = signer.pubkey.orEmpty(),
                derivationPath = signer.derivationPath.orEmpty(),
                masterFingerprint = signer.xfp.orEmpty(),
            )
        )
        if (hasSigner) return true
        val tapsigner = signer.tapsigner
        if (tapsigner != null) {
            nunchukNativeSdk.addTapSigner(
                cardId = tapsigner.cardId,
                name = signer.name.orEmpty(),
                xfp = signer.xfp.orEmpty(),
                version = tapsigner.version.orEmpty(),
                brithHeight = tapsigner.birthHeight,
                isTestNet = tapsigner.isTestnet,
                replace = false
            )
        } else {
            val type = nunchukNativeSdk.signerTypeFromStr(signer.type.orEmpty())
            nunchukNativeSdk.createSigner(
                name = signer.name.orEmpty(),
                xpub = signer.xpub.orEmpty(),
                publicKey = signer.pubkey.orEmpty(),
                derivationPath = signer.derivationPath.orEmpty(),
                masterFingerprint = signer.xfp.orEmpty(),
                type = type,
                tags = signer.tags.orEmpty().mapNotNull { tag -> tag.toSignerTag() },
                replace = false
            )
        }
        return false
    }

    /**
     * Saves a Satochip key synced from the server as a Satochip master signer (never as a plain
     * single signer), then applies the server name, tags and visibility (OR'd with the visibility
     * of the key already on this device, whatever its type).
     *
     * A master signer of another type with the same fingerprint is a conflict: without [replace]
     * it is left as is for the existing-key flow ([com.nunchuk.android.core.domain.membership.CheckWalletsExistingKeyUseCase]);
     * with [replace] it is deleted first and its cached xpubs, plus the server's one
     * ([derivationPath] / [xpub]), are kept as remote keys that the Satochip master signer imports.
     * A remote (single) key with the same fingerprint is converted in place by the native layer,
     * keeping its xpubs.
     *
     * @return true when a key with this fingerprint already existed locally.
     */
    fun saveSatochipSigner(
        xfp: String?,
        name: String?,
        tags: List<String>,
        isVisible: Boolean,
        replace: Boolean,
        derivationPath: String? = null,
        xpub: String? = null,
        publicKey: String? = null,
    ): Boolean {
        val id = xfp.orEmpty().lowercase()
        if (!XFP_REGEX.matches(id)) {
            Timber.w("Skip Satochip key with invalid fingerprint '%s'", xfp)
            return false
        }
        val existing = findMasterSigner(id)
        val remotes = if (existing == null) findRemoteSigners(id) else emptyList()
        val priorVisible = existing?.isVisible ?: remotes.any { it.isVisible }
        if (existing != null && existing.type != SignerType.SATOCHIP_NFC) {
            if (!replace) {
                Timber.w("Satochip key %s already exists as %s", id, existing.type)
                return true
            }
            val serverKey = SingleSigner(
                derivationPath = derivationPath.orEmpty(),
                xpub = xpub.orEmpty(),
                publicKey = publicKey.orEmpty(),
            )
            // Read before deleting: a failed read aborts the replace with the old key untouched.
            val keptKeys = nunchukNativeSdk.getSignersFromMasterSigner(id) + serverKey
            nunchukNativeSdk.deleteMasterSigner(id)
            keepAsRemoteKeys(id, name.orEmpty(), keptKeys)
        }
        if (existing?.type != SignerType.SATOCHIP_NFC) {
            nunchukNativeSdk.addSatochip(id, name.orEmpty())
        }
        val masterSigner = nunchukNativeSdk.getMasterSigner(id)
        val serverTags = tags.mapNotNull { it.toSignerTag() }
        val updated = masterSigner.copy(
            name = name?.takeIf { it.isNotBlank() } ?: masterSigner.name,
            tags = serverTags.ifEmpty { masterSigner.tags },
            isVisible = priorVisible || isVisible,
        )
        if (updated != masterSigner) {
            nunchukNativeSdk.updateMasterSigner(updated)
        }
        return existing != null || remotes.isNotEmpty()
    }

    private fun keepAsRemoteKeys(id: String, name: String, keys: List<SingleSigner>) {
        keys.filter { it.derivationPath.isNotBlank() && it.xpub.isNotBlank() }
            .distinctBy { it.derivationPath }
            .forEach { key ->
                runCatching {
                    nunchukNativeSdk.createSigner(
                        name = name.ifBlank { id },
                        xpub = key.xpub,
                        publicKey = key.publicKey,
                        derivationPath = key.derivationPath,
                        masterFingerprint = id,
                        type = SignerType.SATOCHIP_NFC,
                        tags = emptyList(),
                        replace = false,
                    )
                }.onFailure { Timber.w(it, "Could not keep xpub %s of %s", key.derivationPath, id) }
            }
    }

    // getMasterSigner(id) also answers for a remote (single) key, so look in the master list.
    private fun findMasterSigner(id: String): MasterSigner? =
        nunchukNativeSdk.getMasterSigners().firstOrNull { it.id.equals(id, ignoreCase = true) }

    private fun findRemoteSigners(id: String): List<SingleSigner> =
        nunchukNativeSdk.getRemoteSigners().filter { it.masterFingerprint.equals(id, ignoreCase = true) }

    private companion object {
        val XFP_REGEX = Regex("^[0-9a-f]{8}$")
    }
}
