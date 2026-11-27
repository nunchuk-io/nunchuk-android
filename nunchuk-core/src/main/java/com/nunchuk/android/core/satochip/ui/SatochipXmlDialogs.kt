package com.nunchuk.android.core.satochip.ui

import android.app.Activity
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.nunchuk.android.compose.NunchukTheme
import com.nunchuk.android.core.nfc.NfcViewModel

/** Adds [SatochipNfcDialogs] (PIN, blocked and factory-reset dialogs) over an XML layout. */
fun Activity.addSatochipNfcDialogs(nfcViewModel: NfcViewModel, onSetUpCard: () -> Unit) {
    addContentView(
        ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                NunchukTheme {
                    SatochipNfcDialogs(nfcViewModel = nfcViewModel, onSetUpCard = onSetUpCard)
                }
            }
        },
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
    )
}
