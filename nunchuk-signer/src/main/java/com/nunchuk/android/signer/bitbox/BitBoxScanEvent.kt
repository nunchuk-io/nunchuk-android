package com.nunchuk.android.signer.bitbox

import com.nunchuk.android.core.util.UiText
import com.nunchuk.android.model.SingleSigner
import com.nunchuk.android.model.inheritance.RecoveredKey

/** One-shot events emitted by [BitBoxViewModel] for the BitBox add-key flow to act on. */
sealed class BitBoxScanEvent {

    /**
     * Pairing resolved — answered, or (over BLE) authenticated by bonding without the user ever
     * answering — so take the code screen down if it is still showing.
     */
    data object DismissConfirmPairing : BitBoxScanEvent()

    /** A new pairing needs the code comparing — design screen 05. */
    data class NavigateToConfirmPairing(val pairingCode: String) : BitBoxScanEvent()

    /** Uninitialized / upgrade-only / bootloader — design screen 05B. */
    data object NavigateToBitBoxAppRequired : BitBoxScanEvent()

    /** Attestation came back INVALID — design screen 05C. */
    data object NavigateToAttestationWarning : BitBoxScanEvent()

    /** Standalone add-key: let the user name the key — design screen 06. */
    data object NavigateToSetKeyName : BitBoxScanEvent()

    data class OpenSignerInfo(val signer: SingleSigner) : BitBoxScanEvent()

    /** Verify mode: the restored device matched; [key] is null when the account wasn't read. */
    data class Verified(val xfp: String, val key: RecoveredKey?) : BitBoxScanEvent()

    /**
     * Verify mode read a device other than the one being verified. The host hands [actualXfp]
     * back as a stand-in key so the seed-phrase host can show "This key doesn't match".
     */
    data class MismatchedDevice(val actualXfp: String) : BitBoxScanEvent()

    /** Bluetooth is off; the host owns the "enable Bluetooth" launcher. */
    data object RequestEnableBluetooth : BitBoxScanEvent()

    data class Error(val message: UiText) : BitBoxScanEvent()
}
