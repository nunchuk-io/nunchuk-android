package com.nunchuk.android.core.nfc

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nunchuk.android.core.satochip.ui.SatochipNfcController
import com.nunchuk.android.widget.NCToastMessage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Connects [SatochipNfcController] to the scan dialog of an NFC base activity: the dialog stays up
 * while the card is read and shows the progress, and closes when the command ends. Also runs the
 * controller's scan requests ([startScan]) and shows its toasts.
 */
internal class SatochipScanDialogDelegate(
    private val activity: ComponentActivity,
    private val controller: () -> SatochipNfcController,
    private val scanDialog: () -> NfcScanDialog,
    private val startScan: (requestCode: Int) -> Unit,
) {
    /** True while a Satochip command runs, so the scan dialog must not arm discovery again. */
    val isCommandRunning: Boolean
        get() = controller().state.value.scan is SatochipNfcController.Scan.InProgress

    fun observe() {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch {
                    controller().state.map { it.scan }.distinctUntilChanged().collect(::render)
                }
                launch {
                    controller().event.collect { event ->
                        when (event) {
                            is SatochipNfcController.Event.StartScan -> startScan(event.requestCode)
                            is SatochipNfcController.Event.Message ->
                                NCToastMessage(activity).showError(activity.getString(event.messageRes))
                        }
                    }
                }
            }
        }
    }

    /**
     * Called when a tag is found. True when it starts a Satochip command: the scan dialog then
     * stays up for the progress instead of being dismissed.
     */
    fun onTagDiscovered(requestCode: Int): Boolean {
        if (!isSatochipRequest(requestCode) || controller().state.value.scan != SatochipNfcController.Scan.Waiting) {
            return false
        }
        controller().onTagDiscovered()
        return true
    }

    /** The scan dialog was dismissed (Cancel, or the command ended). */
    fun onScanDialogDismissed() = controller().onScanCancelled()

    private fun render(scan: SatochipNfcController.Scan) {
        val dialog = scanDialog()
        when (scan) {
            is SatochipNfcController.Scan.InProgress -> if (dialog.isShowing) dialog.updateProgress(scan.percent)
            SatochipNfcController.Scan.Idle -> if (dialog.isShowing) dialog.dismiss()
            SatochipNfcController.Scan.Waiting -> Unit
        }
    }
}
