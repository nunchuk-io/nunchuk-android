package com.nunchuk.android.core.domain.satochip

import android.nfc.tech.IsoDep
import com.nunchuk.android.core.satochip.SatochipCardChannel
import com.nunchuk.android.core.satochip.SatochipCardSession
import com.nunchuk.android.core.satochip.SatochipCardStatus
import com.nunchuk.android.core.satochip.SatochipCrypto
import io.mockk.mockk
import org.junit.Assert.fail
import org.satochip.client.SatochipCommandSet

/** Inputs for running a use case's card step directly ([BaseSatochipUseCase.runOnCard]). */
internal object SatochipTestCard {
    val isoDep: IsoDep = mockk(relaxed = true)

    /** A session whose card answers "unsupported" to everything: the fake repository never uses it. */
    fun session(): SatochipCardSession {
        SatochipCrypto.ensureProvider()
        val channel = object : SatochipCardChannel() {
            override fun transceive(apdu: ByteArray) = byteArrayOf(0x6D, 0x00)
            override fun isConnected() = true
        }
        return SatochipCardSession(SatochipCommandSet(channel), channel) { true }
    }

    fun status(
        setupDone: Boolean = true,
        seeded: Boolean = true,
        taproot: Boolean = false,
        taprootMultisig: Boolean = false,
    ) = SatochipCardStatus(
        setupDone = setupDone,
        seeded = seeded,
        needs2FA = false,
        pinRemaining = 5,
        supportsTaproot = taproot,
        supportsTaprootMultisig = taprootMultisig,
        supportsFactoryReset = true,
    )
}

internal inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
    try {
        block()
    } catch (e: Throwable) {
        if (e is T) return e
        throw AssertionError("Expected ${T::class.simpleName}, got $e", e)
    }
    fail("Expected ${T::class.simpleName}")
    throw AssertionError()
}
