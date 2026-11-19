package com.nunchuk.android.core.satochip

import com.nunchuk.android.core.satochip.ui.SatochipScanShortcut
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Optional

@Module
@InstallIn(SingletonComponent::class)
internal interface SatochipCardModule {
    @BindsOptionalOf
    @SatochipCardConnectorOverride
    fun connectorOverride(): SatochipCardConnector

    @BindsOptionalOf
    fun scanShortcut(): SatochipScanShortcut

    companion object {
        @Provides
        fun connector(
            @SatochipCardConnectorOverride override: Optional<SatochipCardConnector>,
            nfc: NfcSatochipCardConnector,
        ): SatochipCardConnector = override.orElse(nfc)
    }
}
