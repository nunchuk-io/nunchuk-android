package com.nunchuk.android.signer.components.details.exportxpub.exporter

import com.nunchuk.android.core.constants.NativeErrorCode
import com.nunchuk.android.core.domain.satochip.GetSatochipSignerUseCase
import com.nunchuk.android.core.satochip.NfcXpubScan
import com.nunchuk.android.core.satochip.nfcXpubScanFor
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.SignerType
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.usecase.GetSignerFromMasterSignerUseCase
import javax.inject.Inject

/**
 * A Satochip answers from the xpubs the phone cached; a path it hasn't seen comes back as
 * [NativeErrorCode.XPUB_NOT_CACHED] and is read off the card (PIN, one scan) instead.
 */
internal class SatochipXpubExporter @Inject constructor(
    private val getSignerFromMasterSignerUseCase: GetSignerFromMasterSignerUseCase,
    private val getSatochipSignerUseCase: GetSatochipSignerUseCase,
) : XpubExporter {
    override fun supports(key: XpubKey) = key.isMasterSigner && key.type == SignerType.SATOCHIP_NFC

    override val selectsAccount = true

    override suspend fun export(request: XpubRequest): XpubStep =
        getSignerFromMasterSignerUseCase(
            GetSignerFromMasterSignerUseCase.Params(
                masterSignerId = request.masterSignerId,
                newPath = request.path.orEmpty(),
            )
        ).fold(
            onSuccess = { XpubStep.Done(it.descriptor) },
            onFailure = {
                if (nfcXpubScanFor(SignerType.SATOCHIP_NFC, it) == NfcXpubScan.SATOCHIP) {
                    XpubStep.NeedInput(XpubAction.SatochipTap)
                } else {
                    XpubStep.Failed(it)
                }
            },
        )

    override suspend fun resume(request: XpubRequest, input: XpubInput): XpubStep {
        if (input !is XpubInput.Satochip) return export(request)
        return getSatochipSignerUseCase(
            GetSatochipSignerUseCase.Data(
                isoDep = input.isoDep,
                pin = input.pin,
                masterId = request.masterSignerId,
                // Not used for a path read: the path carries its own script type.
                walletType = WalletType.MULTI_SIG,
                addressType = AddressType.ANY,
                index = 0,
                onProgress = input.onProgress,
                path = request.path.orEmpty(),
            )
        ).map { it.descriptor }.toXpubStep()
    }
}
