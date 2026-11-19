package com.nunchuk.android.core.satochip.virtual

import com.nunchuk.android.core.satochip.SatochipCardConnector
import com.nunchuk.android.core.satochip.SatochipCardConnectorOverride
import com.nunchuk.android.core.satochip.ui.SatochipScanShortcut
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Debug builds only: the virtual Satochip card behind "Use virtual card". */
@Module
@InstallIn(SingletonComponent::class)
internal interface VirtualSatochipModule {
    @Binds
    @SatochipCardConnectorOverride
    fun connector(connector: VirtualSatochipConnector): SatochipCardConnector

    @Binds
    fun scanShortcut(shortcut: VirtualSatochipShortcut): SatochipScanShortcut

    @Binds
    fun store(store: PrefsVirtualSatochipStore): VirtualSatochipStore
}
