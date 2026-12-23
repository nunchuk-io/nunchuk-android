package com.nunchuk.android.core.scanner

import android.content.Intent
import android.view.ViewTreeObserver
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.DecoratedBarcodeView

class BarcodeCameraScanController(
    private val barcodeView: DecoratedBarcodeView,
) : CameraScanController {

    private var listener: ((String) -> Unit)? = null
    private var isScanning = false
    private var lostWindowFocus = false

    // In multi-window every visible activity stays resumed, so onResume does not run when the
    // user comes back after another app took the camera. Reopen it when the window regains focus.
    private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
        if (!hasFocus) {
            lostWindowFocus = isScanning
        } else if (lostWindowFocus) {
            lostWindowFocus = false
            if (isScanning) {
                barcodeView.pause()
                barcodeView.resume()
            }
        }
    }

    init {
        barcodeView.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
    }

    override fun setOnBarcodeResultListener(listener: (String) -> Unit) {
        this.listener = listener
    }

    override fun startScanning(intent: Intent) {
        val barcodeViewIntent = intent
        barcodeViewIntent.putExtra(Intents.Scan.MODE, Intents.Scan.QR_CODE_MODE)
        barcodeView.initializeFromIntent(barcodeViewIntent)
        barcodeView.decodeContinuous { result ->
            listener?.invoke(result.text)
        }
        barcodeView.resume()
        isScanning = true
    }

    override fun stopScanning() {
        // A normal pause/resume cycle reopens the camera itself; don't reopen it twice.
        isScanning = false
        lostWindowFocus = false
        barcodeView.pause()
    }

    override fun resumeScanning() {
        barcodeView.resume()
        isScanning = true
    }

    override fun onDestroy() {
        isScanning = false
        if (barcodeView.viewTreeObserver.isAlive) {
            barcodeView.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }

    override fun torchState(isOn: Boolean) {
        if (isOn) {
            barcodeView.setTorchOn()
        } else {
            barcodeView.setTorchOff()
        }
    }
}