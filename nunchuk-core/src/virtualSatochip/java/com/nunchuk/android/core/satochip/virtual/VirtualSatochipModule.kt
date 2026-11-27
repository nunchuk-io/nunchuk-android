package com.nunchuk.android.core.satochip.virtual

import android.content.Context
import com.nunchuk.android.core.satochip.SatochipCardConnector
import com.nunchuk.android.core.satochip.SatochipCardConnectorOverride
import com.nunchuk.android.core.satochip.ui.SatochipScanShortcut
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Debug builds with -PvirtualSatochip=true only: the virtual Satochip cards behind "Use virtual card". */
@Module
@InstallIn(SingletonComponent::class)
internal interface VirtualSatochipModule {
    @Binds
    @SatochipCardConnectorOverride
    fun connector(connector: VirtualSatochipConnector): SatochipCardConnector

    @Binds
    fun scanShortcut(shortcut: VirtualSatochipShortcut): SatochipScanShortcut

    companion object {
        /** Each card keeps its state in its own prefs file. */
        @Provides
        @Singleton
        fun cards(@ApplicationContext context: Context) = VirtualSatochipCards(
            first = VirtualSatochipCard(
                PrefsVirtualSatochipStore(context, VirtualSatochipCards.FIRST_PREFS),
                VirtualSatochipCard.TEST_MNEMONIC,
            ),
            second = VirtualSatochipCard(
                PrefsVirtualSatochipStore(context, VirtualSatochipCards.SECOND_PREFS),
                VirtualSatochipCard.SECOND_TEST_MNEMONIC,
            ),
        )
    }
}
