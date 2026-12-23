package com.nunchuk.android.core.constants

object NativeErrorCode {
    const val INVALID_FEE_RATE = -1005
    const val COIN_SELECTION_ERROR = -1011
    const val WALLET_EXISTS = -2008
    const val SIGNER_EXISTS = -2009
    const val GROUP_WALLET_JOINED = -7012
    const val INVALID_SIGNED_MESSAGE = -1017
    const val INVALID_FORMAT = -1020

    /** No key on this device can open the encrypted (BIP-138) backup. */
    const val DECRYPT_FAIL = -1025

    /** The device firmware cannot do what was asked (e.g. a Satochip without Taproot support). */
    const val VERSION_NOT_SUPPORTED = -1023

    /** A TAPSIGNER's xpub for the requested path is not cached; the card has to be tapped. */
    const val XPUB_NOT_CACHED = -1009

    // Jade (JadeException in the native SDK)
    const val JADE_QR_PIN_UNLOCK = -8000
    const val JADE_INVALID_PARAMETER = -8001
    const val JADE_SERVER_REQUEST_ERROR = -8002
}