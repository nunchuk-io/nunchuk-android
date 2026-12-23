package com.nunchuk.android.core.ledger

import com.nunchuk.android.core.util.withAppLocale
import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.nunchuk.android.model.LedgerStep
import com.nunchuk.android.model.Wallet
import com.nunchuk.android.nativelib.NunchukNativeSdk
import com.nunchuk.android.type.AddressType
import com.nunchuk.android.type.LedgerStepType
import com.nunchuk.android.type.LedgerTransport
import com.nunchuk.android.type.LedgerUserInteraction
import com.nunchuk.android.type.WalletType
import com.nunchuk.android.core.hardware.HardwareDevice
import com.nunchuk.android.core.hardware.HardwareTransportKind
import timber.log.Timber
import java.util.ArrayDeque
import java.util.UUID
import java.util.regex.Pattern
import kotlin.concurrent.thread
import com.nunchuk.android.core.R

/**
 * Ledger's view of the shared device model. Aliases rather than its own types so the Ledger
 * and BitBox flows can share one device picker ([com.nunchuk.android.core.hardware.HardwareDeviceScanBody]).
 */
typealias LedgerTransportKind = HardwareTransportKind
typealias LedgerDevice = HardwareDevice

enum class LedgerRequest {
    MASTER_FINGERPRINT,
    XPUB,
    SIGN_MESSAGE,
    REGISTER_WALLET,
    SIGN_PSBT,
    GET_WALLET_ADDRESS,
}

/**
 * Drives the Ledger transports (BLE + USB-HID) and the native step loop for the
 * standalone add-key flow. Ported from the reference `ledger-android`, adapted to the
 * NunchukNativeSdk `ledger*` bindings.
 *
 * Contract highlights (Confluence "Implement"):
 * - Stable session_id per device: BLE address / USB deviceName.
 * - BLE write queue: one frame in flight, next only after onCharacteristicWrite.
 * - Commands run only after the transport is fully ready.
 * - APP_SWITCH resumes once ready again (reconnect if the transport dropped). resume() is
 *   only valid while that app switch is pending, so a drop during any other command is
 *   reported as an error rather than resumed.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class LedgerBleController(
    private val context: Context,
    private val nativeSdk: NunchukNativeSdk,
    private val listener: Listener,
) {
    interface Listener {
        fun onScanResults(devices: List<LedgerDevice>)
        fun onScanFinished(found: Int)
        fun onConnecting(device: LedgerDevice)
        fun onInteraction(interaction: LedgerUserInteraction)
        fun onCommandComplete(request: LedgerRequest, result: String)

        /**
         * A command reached FAILED. [statusWord] is the device status word (0 if unknown);
         * e.g. 0xB008 (SW_INVALID_SIGNATURE_OR_HMAC) signals a stale wallet registration.
         */
        fun onCommandFailed(request: LedgerRequest, statusWord: Int, message: String)
        fun onError(message: String)

        /** Bluetooth is off — the host should prompt the user to enable it. */
        fun onBluetoothDisabled()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bluetoothManager: BluetoothManager? =
        ContextCompat.getSystemService(context, BluetoothManager::class.java)
    private val usbManager: UsbManager? =
        ContextCompat.getSystemService(context, UsbManager::class.java)

    private var scanCallback: ScanCallback? = null
    private var scanning = false
    private val foundDevices = linkedMapOf<String, LedgerDevice>()

    /** When each BLE address last advertised in the current scan (elapsedRealtime). */
    private val bleLastSeenAt = mutableMapOf<String, Long>()

    private val pruneStaleBle = object : Runnable {
        override fun run() {
            if (!scanning) return
            pruneStaleBleDevices()
            mainHandler.postDelayed(this, BLE_PRUNE_INTERVAL_MS)
        }
    }

    private var connection: LedgerConnection? = null
    private var pendingReadyAction: (() -> Unit)? = null

    private var usbReceiverRegistered = false

    /** Pending "the BLE write callback never arrived" guard for the frame in flight. */
    private var bleWriteTimeout: Runnable? = null

    /** Pending "the Ledger never re-enumerated" fallback for a USB app switch. */
    private var usbAppSwitchGrace: Runnable? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val device = intent.usbDeviceExtra() ?: return
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        openUsbDevice(device)
                    } else {
                        listener.onError(context.withAppLocale().getString(R.string.nc_hardware_error_usb_permission_denied))
                    }
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> onUsbAttached(device)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> onUsbDetached(device)
            }
        }
    }

    // region permissions
    fun hasBlePermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    // endregion

    // region scanning
    fun startScan() {
        registerUsbReceiver()
        foundDevices.clear()
        bleLastSeenAt.clear()
        // USB Ledgers are already attached (no scan needed); list them up front.
        enumerateUsbDevices()
        // BLE Ledgers are listed only as the scan finds them (see seedCurrentBleConnection).
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            // Keep USB devices visible; ask the host to prompt the user to enable BT.
            if (foundDevices.isNotEmpty()) listener.onScanResults(foundDevices.values.toList())
            listener.onBluetoothDisabled()
            return
        }
        seedCurrentBleConnection()
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            if (foundDevices.isNotEmpty()) listener.onScanResults(foundDevices.values.toList())
            listener.onError(context.withAppLocale().getString(R.string.nc_hardware_error_ble_scanner_unavailable))
            return
        }
        if (scanning) return
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (!isLedgerBleScanResult(result)) return
                val name = result.scanRecord?.deviceName
                    ?: runCatching { result.device.name }.getOrNull()
                bleLastSeenAt[result.device.address] = SystemClock.elapsedRealtime()
                foundDevices[result.device.address] = LedgerDevice(
                    id = result.device.address,
                    name = name?.takeIf { it.isNotBlank() } ?: result.device.address,
                    transport = LedgerTransportKind.BLE,
                )
                listener.onScanResults(foundDevices.values.toList())
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                listener.onError(context.withAppLocale().getString(R.string.nc_hardware_error_ble_scan_failed, errorCode.toString()))
            }
        }
        scanCallback = callback
        scanning = true
        runCatching {
            scanner.startScan(
                null,
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                callback,
            )
        }.onFailure {
            scanning = false
            listener.onError(context.withAppLocale().getString(R.string.nc_hardware_error_ble_scan_failed, it.message ?: it.javaClass.simpleName))
            return
        }
        mainHandler.postDelayed(pruneStaleBle, BLE_PRUNE_INTERVAL_MS)
        mainHandler.postDelayed({
            if (scanning) {
                stopScan()
                listener.onScanFinished(foundDevices.size)
            }
        }, BLE_SCAN_TIMEOUT_MS)
    }

    /**
     * Keeps the Ledger this controller is connected to on a rescan — it stops advertising
     * while connected. Bonded devices are deliberately not listed: a forgotten and re-paired
     * Ledger comes back on a new address while the old entry lingers, showing it twice.
     */
    private fun seedCurrentBleConnection() {
        val device = connection?.takeIf { it.transport == LedgerTransportKind.BLE }?.bleDevice
            ?: return
        val name = runCatching { device.name }.getOrNull()
        foundDevices[device.address] = LedgerDevice(
            id = device.address,
            name = name?.takeIf { it.isNotBlank() } ?: device.address,
            transport = LedgerTransportKind.BLE,
        )
        listener.onScanResults(foundDevices.values.toList())
    }

    /**
     * Drops BLE Ledgers that stopped advertising (turned off, out of range) while the scan
     * runs, so the list shows only what is reachable now. The connected Ledger is kept: it
     * doesn't advertise while connected.
     */
    private fun pruneStaleBleDevices() {
        val now = SystemClock.elapsedRealtime()
        val connectedId = connection?.takeIf { it.transport == LedgerTransportKind.BLE }?.bleDevice?.address
        val removed = foundDevices.entries.removeAll { (id, device) ->
            device.transport == LedgerTransportKind.BLE && id != connectedId &&
                now - (bleLastSeenAt[id] ?: 0L) > BLE_DEVICE_STALE_MS
        }
        if (removed) listener.onScanResults(foundDevices.values.toList())
    }

    /**
     * Lists attached USB Ledgers only — no Bluetooth permission or scan. Used when the
     * user enters via "Add Ledger via USB", so we don't prompt for BT permission there.
     */
    fun refreshUsb() {
        registerUsbReceiver()
        foundDevices.entries.removeAll { it.value.transport == LedgerTransportKind.USB }
        enumerateUsbDevices()
        listener.onScanResults(foundDevices.values.toList())
    }

    private fun enumerateUsbDevices() {
        val devices = usbManager?.deviceList?.values.orEmpty()
            .filter { it.vendorId == LEDGER_USB_VENDOR_ID }
        devices.forEach { device ->
            foundDevices[device.deviceName] = LedgerDevice(
                id = device.deviceName,
                name = device.productName ?: context.withAppLocale().getString(R.string.nc_ledger_usb_device_name),
                transport = LedgerTransportKind.USB,
            )
        }
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        mainHandler.removeCallbacks(pruneStaleBle)
        val adapter = bluetoothManager?.adapter
        scanCallback?.let { cb -> runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) } }
        scanCallback = null
    }

    private fun isLedgerBleScanResult(result: ScanResult): Boolean {
        val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
        if (name != null && LEDGER_BLE_NAME_PATTERN.matcher(name).matches()) return true
        return result.scanRecord?.serviceUuids.orEmpty().any { uuid ->
            LEDGER_BLE_SPECS.any { spec -> spec.serviceUuid == uuid.uuid }
        }
    }
    // endregion

    // region connect (transport dispatch)
    fun connect(device: LedgerDevice) {
        Timber.tag(TAG).d("connect ${device.name} id=${device.id} transport=${device.transport}")
        stopScan()
        // Tear down a prior connection to a different device (avoid leaking its runtime).
        connection?.takeIf { it.id != device.id }?.let {
            teardown(it)
            connection = null
        }
        when (device.transport) {
            LedgerTransportKind.BLE -> connectBleById(device.id)
            LedgerTransportKind.USB -> connectUsbById(device.id)
        }
    }

    /** Runs [action] once the transport is ready, or immediately if it already is. */
    fun whenReady(action: () -> Unit) {
        val conn = connection
        val ready = conn != null && conn.isReady()
        Timber.tag(TAG).d("whenReady ready=$ready")
        if (ready) action() else pendingReadyAction = action
    }
    // endregion

    // region BLE
    private fun connectBleById(address: String) {
        val adapter: BluetoothAdapter = bluetoothManager?.adapter?.takeIf { it.isEnabled } ?: run {
            listener.onBluetoothDisabled()
            return
        }
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: run {
            listener.onError(context.withAppLocale().getString(R.string.nc_ledger_error_device_unavailable))
            return
        }
        connectBle(device, connection)
    }

    private fun connectBle(device: BluetoothDevice, existing: LedgerConnection? = null) {
        val conn = existing?.takeIf { it.transport == LedgerTransportKind.BLE }
            ?: LedgerConnection(device.address, LedgerTransportKind.BLE).also { connection = it }
        conn.bleDevice = device
        listener.onConnecting(LedgerDevice(device.address, device.name ?: device.address, LedgerTransportKind.BLE))
        conn.gatt?.let { old ->
            runCatching { old.disconnect() }
            runCatching { old.close() }
            cancelBleWriteTimeout()
            conn.clearBleRuntime()
        }
        conn.gatt = device.connectGatt(context, false, bleCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val bleCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            mainHandler.post { handleConnectionStateChange(gatt, newState) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mainHandler.post {
                connection?.bleMtuPayload = (mtu - 3).coerceAtLeast(20)
                gatt.discoverServices()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            mainHandler.post { handleServicesDiscovered(gatt) }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            mainHandler.post {
                val spec = LEDGER_BLE_SPECS.firstOrNull { gatt.getService(it.serviceUuid) != null }
                if (spec != null && status == BluetoothGatt.GATT_SUCCESS) completeBleReady(gatt)
                else fail(context.withAppLocale().getString(R.string.nc_ledger_error_ble_notification_setup_failed))
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            mainHandler.post { handleCharacteristicWrite(gatt, characteristic, status) }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val data = characteristic.value?.copyOf() ?: ByteArray(0)
            mainHandler.post { if (connection?.gatt === gatt) onData(data) }
        }
    }

    private fun handleConnectionStateChange(gatt: BluetoothGatt, newState: Int) {
        val conn = connection?.takeIf { it.transport == LedgerTransportKind.BLE } ?: return
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            if (!gatt.requestMtu(LEDGER_BLE_GATT_MTU)) gatt.discoverServices()
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            if (conn.gatt !== gatt && conn.gatt != null) {
                runCatching { gatt.close() }
                return
            }
            runCatching { gatt.close() }
            cancelBleWriteTimeout()
            conn.clearBleRuntime()
            when {
                // Dropped while the device opens the Bitcoin app: reconnect, and
                // onTransportReady() resumes the queued command once we're back.
                conn.resumePending -> connectBle(gatt.device, conn)
                // Any other mid-command drop cannot be resumed: LedgerSession only accepts
                // resume() while an app switch is pending (once the command itself has been
                // written, resume() answers "no command to resume after app switch"). Fail
                // the command instead so the user can reconnect and retry.
                conn.commandActive -> fail(context.withAppLocale().getString(R.string.nc_ledger_error_disconnected))
                // Never became ready (device off, out of range): nothing else would tell the host
                // that the connection it is waiting for is gone.
                pendingReadyAction != null ->
                    fail(context.withAppLocale().getString(R.string.nc_ledger_error_disconnected))
            }
        }
    }

    private fun handleServicesDiscovered(gatt: BluetoothGatt) {
        val conn = connection ?: return
        val match = LEDGER_BLE_SPECS.firstNotNullOfOrNull { spec ->
            gatt.getService(spec.serviceUuid)?.let { spec to it }
        }
        if (match == null) {
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_ble_service_not_found))
            return
        }
        val (spec, service) = match
        val notify = service.getCharacteristic(spec.notifyUuid)
        val writeWithResponse = service.getCharacteristic(spec.writeUuid)
        val write = writeWithResponse ?: service.getCharacteristic(spec.writeCmdUuid)
        if (notify == null || write == null) {
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_ble_characteristics_missing))
            return
        }
        conn.writeCharacteristic = write
        conn.bleWriteType = if (writeWithResponse != null) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        gatt.setCharacteristicNotification(notify, true)
        val cccd = notify.getDescriptor(CCCD_UUID)
        if (cccd != null) {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (gatt.writeDescriptor(cccd)) return
        }
        completeBleReady(gatt)
    }

    private fun completeBleReady(gatt: BluetoothGatt) {
        val conn = connection ?: return
        if (conn.gatt !== gatt || conn.writeCharacteristic == null) return
        conn.bleNotifyReady = true
        onTransportReady()
    }

    private fun handleCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        val conn = connection ?: return
        // An ack from a GATT we have already replaced would clear the new in-flight frame and
        // drop the new queue head, so only the live one may touch the queue.
        if (conn.gatt !== gatt || conn.writeCharacteristic?.uuid != characteristic.uuid) return
        cancelBleWriteTimeout()
        val acked = conn.bleWriteInFlight
        conn.bleWriteInFlight = null
        if (status == BluetoothGatt.GATT_SUCCESS) {
            conn.bleWriteRetries = 0
            // Drop the head only when it really is the frame being acked. An ack that arrives
            // after the queue moved on (a command boundary drained it) must not consume a frame
            // that was never written.
            if (conn.bleWriteQueue.firstOrNull() === acked) conn.bleWriteQueue.removeFirst()
            writeNextBleFrame()
        } else {
            retryBleWrite()
        }
    }

    /**
     * Queues one APDU's frames. Never drop the in-flight one: the device can answer before the
     * stack acks our last write, and its late ack would then remove a *new* frame from the queue.
     */
    private fun writeBleFrames(frames: List<ByteArray>) {
        val conn = connection ?: return
        if (conn.bleWriteInFlight == null && conn.bleWriteQueue.isEmpty()) {
            conn.bleWriteRetries = 0
        }
        conn.bleWriteQueue.addAll(frames)
        writeNextBleFrame()
    }

    private fun writeNextBleFrame() {
        val conn = connection ?: return
        if (conn.bleWriteInFlight != null || conn.bleWriteQueue.isEmpty()) return
        val frame = conn.bleWriteQueue.first()
        val gatt = conn.gatt ?: return
        val characteristic = conn.writeCharacteristic ?: return
        characteristic.value = frame
        characteristic.writeType = conn.bleWriteType
        conn.bleWriteInFlight = frame
        if (gatt.writeCharacteristic(characteristic)) {
            armBleWriteTimeout(conn)
        } else {
            conn.bleWriteInFlight = null
            retryBleWrite()
        }
    }

    private fun retryBleWrite() {
        val conn = connection ?: return
        if (conn.bleWriteQueue.isEmpty()) return
        if (conn.bleWriteRetries >= BLE_WRITE_RETRY_ATTEMPTS) {
            conn.bleWriteQueue.clear()
            conn.finishCommand()
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_ble_write_failed))
            return
        }
        conn.bleWriteRetries += 1
        // Bind the retry to this connection: after a reconnect or device switch it would
        // otherwise pump frames into whatever session is current when it fires.
        mainHandler.postDelayed(
            { if (connection === conn && conn.canWriteBle()) writeNextBleFrame() },
            BLE_WRITE_RETRY_DELAY_MS,
        )
    }

    /**
     * A write that starts but never gets its callback would pin [LedgerConnection.bleWriteInFlight]
     * forever and stall the command with nothing on screen. Fail it instead so the sheet can retry.
     */
    private fun armBleWriteTimeout(conn: LedgerConnection) {
        cancelBleWriteTimeout()
        val timeout = Runnable {
            bleWriteTimeout = null
            if (connection !== conn || conn.bleWriteInFlight == null) return@Runnable
            Timber.tag(TAG).e("no BLE write callback after ${BLE_WRITE_TIMEOUT_MS}ms")
            conn.bleWriteQueue.clear()
            conn.bleWriteInFlight = null
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_not_responding))
        }
        bleWriteTimeout = timeout
        mainHandler.postDelayed(timeout, BLE_WRITE_TIMEOUT_MS)
    }

    private fun cancelBleWriteTimeout() {
        bleWriteTimeout?.let { mainHandler.removeCallbacks(it) }
        bleWriteTimeout = null
    }

    /**
     * A top-level command starts a fresh APDU stream, so nothing from the previous one may still
     * be queued: an unacked frame left behind either prefixes the next command's APDU (the device
     * then misreads it - e.g. answers the app check with garbage and quits the Bitcoin app) or
     * blocks it forever, since [writeBleFrames] now waits for the in-flight frame.
     */
    private fun resetBleWriteState(conn: LedgerConnection) {
        if (conn.bleWriteInFlight != null || conn.bleWriteQueue.isNotEmpty()) {
            Timber.tag(TAG).w("dropping ${conn.bleWriteQueue.size} stale BLE frame(s)")
        }
        conn.bleWriteQueue.clear()
        conn.bleWriteRetries = 0
        // bleWriteInFlight and its timeout stay: a frame already handed to the stack cannot be
        // un-sent, so it has to be drained by its ack (or time out) before the next one goes out.
        // Starting a second write now is what corrupts the stream.
    }
    // endregion

    // region USB
    private fun connectUsbById(deviceName: String) {
        val device = usbManager?.deviceList?.get(deviceName) ?: run {
            listener.onError(context.withAppLocale().getString(R.string.nc_ledger_error_usb_device_unavailable))
            return
        }
        val conn = connection?.takeIf { it.id == deviceName && it.transport == LedgerTransportKind.USB }
            ?: LedgerConnection(deviceName, LedgerTransportKind.USB).also { connection = it }
        conn.usbDevice = device
        listener.onConnecting(LedgerDevice(deviceName, device.productName ?: deviceName, LedgerTransportKind.USB))
        if (usbManager.hasPermission(device)) {
            openUsbDevice(device)
        } else {
            requestUsbPermission(device)
        }
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), flags,
        )
        usbManager?.requestPermission(device, intent)
    }

    private fun openUsbDevice(device: UsbDevice) {
        val conn = connection?.takeIf { it.transport == LedgerTransportKind.USB } ?: return
        val hidInterface = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_HID }
        if (hidInterface == null) {
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_hid_interface_not_found))
            return
        }
        var inEndpoint: UsbEndpoint? = null
        var outEndpoint: UsbEndpoint? = null
        for (i in 0 until hidInterface.endpointCount) {
            val endpoint = hidInterface.getEndpoint(i)
            if (endpoint.direction == UsbConstants.USB_DIR_IN) inEndpoint = endpoint
            if (endpoint.direction == UsbConstants.USB_DIR_OUT) outEndpoint = endpoint
        }
        if (inEndpoint == null || outEndpoint == null) {
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_hid_endpoints_not_found))
            return
        }
        conn.clearUsbRuntime()
        val usbConnection = usbManager?.openDevice(device)
        if (usbConnection == null || !usbConnection.claimInterface(hidInterface, true)) {
            runCatching { usbConnection?.close() }
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_usb_open_failed))
            return
        }
        conn.usbConnection = usbConnection
        conn.usbInterface = hidInterface
        conn.usbInEndpoint = inEndpoint
        conn.usbOutEndpoint = outEndpoint
        startUsbReader(conn)
        // The handle is live again, so the "never re-enumerated" fallback must not fire and
        // resume a second time.
        cancelUsbAppSwitchGrace()
        onTransportReady()
    }

    /**
     * The Ledger re-enumerates while it opens the Bitcoin app: the handle we hold dies and the
     * device comes back as a different [UsbDevice]. Rebind to it — keeping [LedgerConnection.id]
     * so the native session (and the command queued behind the app switch) stays the same — and
     * let [onTransportReady] resume once the HID endpoints are open again.
     */
    private fun onUsbAttached(device: UsbDevice) {
        if (device.vendorId != LEDGER_USB_VENDOR_ID) return
        foundDevices[device.deviceName] = LedgerDevice(
            id = device.deviceName,
            name = device.productName ?: context.withAppLocale().getString(R.string.nc_ledger_usb_device_name),
            transport = LedgerTransportKind.USB,
        )
        listener.onScanResults(foundDevices.values.toList())

        val conn = connection?.takeIf {
            it.transport == LedgerTransportKind.USB && it.resumePending && it.usbConnection == null
        } ?: return
        Timber.tag(TAG).d("USB re-attached as ${device.deviceName}; rebinding session ${conn.id}")
        cancelUsbAppSwitchGrace()
        conn.usbDevice = device
        listener.onConnecting(
            LedgerDevice(conn.id, device.productName ?: conn.id, LedgerTransportKind.USB)
        )
        if (usbManager?.hasPermission(device) == true) {
            openUsbDevice(device)
        } else {
            requestUsbPermission(device)
        }
    }

    private fun onUsbDetached(device: UsbDevice) {
        foundDevices.remove(device.deviceName)
        listener.onScanResults(foundDevices.values.toList())

        val conn = connection?.takeIf { it.transport == LedgerTransportKind.USB } ?: return
        if (conn.usbDevice?.deviceName != device.deviceName) return
        Timber.tag(TAG).d("USB detached ${device.deviceName} resumePending=${conn.resumePending}")
        conn.clearUsbRuntime()
        when {
            // Detached because of the app switch — onUsbAttached() picks it back up.
            conn.resumePending -> Unit
            conn.commandActive -> fail(context.withAppLocale().getString(R.string.nc_ledger_error_disconnected))
        }
    }

    /**
     * Fallback for a USB app switch on a device that keeps its USB configuration: if nothing
     * detached within the grace period, resume on the handle we already have.
     */
    private fun scheduleUsbAppSwitchResume(conn: LedgerConnection) {
        cancelUsbAppSwitchGrace()
        val grace = Runnable {
            usbAppSwitchGrace = null
            if (connection !== conn || !conn.resumePending || !conn.isReady()) return@Runnable
            Timber.tag(TAG).d("USB app switch: no re-enumeration, resuming on the open handle")
            onTransportReady()
        }
        usbAppSwitchGrace = grace
        mainHandler.postDelayed(grace, USB_APP_SWITCH_GRACE_MS)
    }

    private fun cancelUsbAppSwitchGrace() {
        usbAppSwitchGrace?.let { mainHandler.removeCallbacks(it) }
        usbAppSwitchGrace = null
    }

    private fun writeUsbFrames(frames: List<ByteArray>) {
        val conn = connection
        val usbConnection = conn?.usbConnection
        val endpoint = conn?.usbOutEndpoint
        if (usbConnection == null || endpoint == null) {
            // Writing with no open handle used to return silently, leaving the command hanging
            // with nothing on screen.
            fail(context.withAppLocale().getString(R.string.nc_ledger_error_usb_not_open))
            return
        }
        frames.forEach { frame ->
            val wrote = usbConnection.bulkTransfer(endpoint, frame, frame.size, USB_TIMEOUT_MS)
            // A short write leaves half a frame on the wire; the device just drops it.
            if (wrote != frame.size) {
                fail(context.withAppLocale().getString(R.string.nc_hardware_error_usb_write_failed, wrote, frame.size))
                return
            }
        }
    }

    private fun startUsbReader(conn: LedgerConnection) {
        val usbConnection = conn.usbConnection ?: return
        val endpoint = conn.usbInEndpoint ?: return
        conn.usbReaderRunning = true
        thread(name = "ledger-usb-reader-${conn.id}") {
            val buffer = ByteArray(endpoint.maxPacketSize.coerceAtLeast(1))
            // Also stop once this handle is replaced — after a re-enumeration the old reader
            // would otherwise keep pulling frames off the new connection alongside its reader.
            while (conn.usbReaderRunning && conn.usbConnection === usbConnection) {
                val read = usbConnection.bulkTransfer(endpoint, buffer, buffer.size, USB_TIMEOUT_MS)
                if (read > 0) {
                    val frame = buffer.copyOf(read)
                    mainHandler.post { onData(frame) }
                }
            }
        }
    }

    private fun registerUsbReceiver() {
        if (usbReceiverRegistered) return
        // ATTACHED/DETACHED keep the picker in sync and drive the re-enumeration that follows
        // an app switch; both are protected system broadcasts, so NOT_EXPORTED still receives
        // them while keeping our own permission action app-private.
        val filter = IntentFilter(ACTION_USB_PERMISSION).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(usbReceiver, filter)
        }
        usbReceiverRegistered = true
    }

    private fun unregisterUsbReceiver() {
        if (!usbReceiverRegistered) return
        runCatching { context.unregisterReceiver(usbReceiver) }
        usbReceiverRegistered = false
    }
    // endregion

    // region commands + step loop (transport-agnostic)
    fun getMasterFingerprint() = startCommand(LedgerRequest.MASTER_FINGERPRINT) { id, transport ->
        nativeSdk.ledgerGetMasterFingerprint(id, transport)
    }

    fun getExtendedPublicKey(walletType: WalletType, addressType: AddressType, index: Int) =
        startCommand(LedgerRequest.XPUB) { id, transport ->
            nativeSdk.ledgerGetExtendedPublicKey(id, transport, walletType, addressType, index)
        }

    /**
     * Confluence "Sign message" — signs [message] with the key at [derivationPath].
     * Used for the standalone health check: the resulting signature is delivered via
     * [Listener.onCommandComplete] and verified with `HealthCheckSingleSigner`.
     */
    fun signMessage(derivationPath: String, message: String) =
        startCommand(LedgerRequest.SIGN_MESSAGE) { id, transport ->
            nativeSdk.ledgerSignMessage(id, transport, derivationPath, message)
        }

    /**
     * Confluence "Sign transaction" — registers [wallet] on the device. The completion
     * result (via [Listener.onCommandComplete]) is the wallet HMAC to cache and reuse.
     */
    fun registerWallet(wallet: Wallet) =
        startCommand(LedgerRequest.REGISTER_WALLET) { id, transport ->
            nativeSdk.ledgerRegisterWallet(id, transport, wallet)
        }

    /**
     * Confluence "Sign transaction" — signs [psbt] with the registered [wallet]. Requires the
     * wallet [hmac] from a prior registration. The completion result is the signed PSBT.
     */
    fun signPsbt(wallet: Wallet, hmac: String, psbt: String) =
        startCommand(LedgerRequest.SIGN_PSBT) { id, transport ->
            nativeSdk.ledgerSignPsbt(id, transport, wallet, hmac, psbt)
        }

    /**
     * Confluence "Show address on device" — shows the registered [wallet]'s address at
     * [addressIndex] on the device screen. Requires the wallet [hmac] from a prior
     * registration. The completion result is the address the device derived.
     */
    fun getWalletAddress(wallet: Wallet, hmac: String, addressIndex: Int, change: Boolean) =
        startCommand(LedgerRequest.GET_WALLET_ADDRESS) { id, transport ->
            nativeSdk.ledgerGetWalletAddress(id, transport, wallet, hmac, addressIndex, change)
        }

    private fun startCommand(request: LedgerRequest, block: (String, LedgerTransport) -> LedgerStep) {
        val conn = connection ?: run {
            Timber.tag(TAG).e("startCommand($request): no connection")
            listener.onError(context.withAppLocale().getString(R.string.nc_ledger_error_not_connected))
            return
        }
        if (conn.commandActive) {
            // The coordinators run one command at a time; enforce it here too so two commands
            // can never interleave their frames in the same queue.
            Timber.tag(TAG).e("startCommand($request) while ${conn.activeRequest} is still active")
            listener.onError(context.withAppLocale().getString(R.string.nc_ledger_error_busy))
            return
        }
        Timber.tag(TAG).d("startCommand($request) session=${conn.id} transport=${conn.transport}")
        if (conn.transport == LedgerTransportKind.BLE) resetBleWriteState(conn)
        conn.activeRequest = request
        conn.commandActive = true
        runLedger { handleStep(block(conn.id, conn.transport.toNative())) }
    }

    private fun onTransportReady() {
        val conn = connection ?: return
        Timber.tag(TAG).d("onTransportReady resumePending=${conn.resumePending} pendingReadyAction=${pendingReadyAction != null}")
        if (conn.resumePending) {
            runLedger { handleStep(nativeSdk.ledgerResume(conn.id)) }
        } else {
            pendingReadyAction?.let { action ->
                pendingReadyAction = null
                action()
            }
        }
    }

    private fun onData(data: ByteArray) {
        val conn = connection ?: return
        runLedger { handleStep(nativeSdk.ledgerOnData(conn.id, data)) }
    }

    private fun handleStep(step: LedgerStep) {
        listener.onInteraction(step.userInteraction)
        val conn = connection ?: return
        when (step.stepType) {
            LedgerStepType.WRITE -> {
                conn.commandActive = true
                writeFrames(step.writes)
            }
            LedgerStepType.READ_MORE -> {
                conn.commandActive = true
            }
            LedgerStepType.COMPLETE -> {
                val request = conn.activeRequest
                val result = runCatching { nativeSdk.ledgerResultString(conn.id) }.getOrDefault("")
                Timber.tag(TAG).d("COMPLETE request=$request resultLength=${result.length}")
                conn.finishCommand()
                if (request != null) listener.onCommandComplete(request, result)
            }
            LedgerStepType.FAILED -> {
                val request = conn.activeRequest
                val statusWord = step.error?.statusWord ?: 0
                val message = step.error?.message?.takeIf { it.isNotBlank() } ?: context.withAppLocale().getString(R.string.nc_ledger_error_generic)
                Timber.tag(TAG).e(
                    "FAILED request=$request statusWord=0x%04X code=%d message=%s",
                    statusWord, step.error?.code ?: 0, message,
                )
                conn.finishCommand()
                if (request != null) {
                    listener.onCommandFailed(request, statusWord, message)
                } else {
                    listener.onError(message)
                }
            }
            LedgerStepType.APP_SWITCH -> {
                Timber.tag(TAG).d("APP_SWITCH")
                handleAppSwitch()
            }
        }
    }

    private fun handleAppSwitch() {
        val conn = connection ?: return
        conn.commandActive = true
        conn.resumePending = true
        when (conn.transport) {
            // BLE: resume straight away if the link survived, otherwise on reconnect.
            LedgerTransportKind.BLE -> if (conn.isReady()) {
                onTransportReady()
            } else {
                val device = conn.bleDevice ?: conn.gatt?.device
                if (device == null) fail(context.withAppLocale().getString(R.string.nc_ledger_error_ble_device_unavailable)) else connectBle(device, conn)
            }

            LedgerTransportKind.USB -> handleUsbAppSwitch(conn)
        }
    }

    /**
     * APP_SWITCH over USB: the handle we hold is about to die because the Ledger re-enumerates
     * while it opens the Bitcoin app, so never resume on it straight away — wait for the
     * detach/attach pair ([onUsbAttached] resumes), with [scheduleUsbAppSwitchResume] covering
     * a device that stays enumerated.
     */
    private fun handleUsbAppSwitch(conn: LedgerConnection) {
        listener.onConnecting(
            LedgerDevice(conn.id, conn.usbDevice?.productName ?: conn.id, LedgerTransportKind.USB)
        )
        scheduleUsbAppSwitchResume(conn)
    }

    private fun writeFrames(frames: List<ByteArray>) {
        when (connection?.transport) {
            LedgerTransportKind.BLE -> writeBleFrames(frames)
            LedgerTransportKind.USB -> writeUsbFrames(frames)
            null -> Unit
        }
    }

    private inline fun runLedger(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Timber.e(e, "Ledger native error")
            connection?.finishCommand()
            listener.onError(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun fail(message: String) {
        Timber.tag(TAG).e("fail: $message (activeRequest=${connection?.activeRequest})")
        connection?.finishCommand()
        pendingReadyAction = null
        listener.onError(message)
    }
    // endregion

    private fun teardown(conn: LedgerConnection) {
        cancelBleWriteTimeout()
        runCatching { conn.gatt?.disconnect() }
        runCatching { conn.gatt?.close() }
        conn.clearBleRuntime()
        conn.clearUsbRuntime()
        conn.finishCommand()
    }

    fun close() {
        stopScan()
        cancelUsbAppSwitchGrace()
        unregisterUsbReceiver()
        // Drop pending scan-timeout / write-retry callbacks so they can't keep this
        // controller (and the Activity it references) alive after teardown.
        mainHandler.removeCallbacksAndMessages(null)
        pendingReadyAction = null
        connection?.let { teardown(it) }
        connection = null
    }

    private fun Intent.usbDeviceExtra(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION") getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    private fun LedgerTransportKind.toNative(): LedgerTransport = when (this) {
        LedgerTransportKind.BLE -> LedgerTransport.BLE
        LedgerTransportKind.USB -> LedgerTransport.USB_HID
    }

    companion object {
        private const val TAG = "LedgerBle"
        private const val BLE_SCAN_TIMEOUT_MS = 12_000L
        private const val BLE_PRUNE_INTERVAL_MS = 1_000L
        private const val BLE_DEVICE_STALE_MS = 5_000L
        private const val LEDGER_BLE_GATT_MTU = 156
        private const val BLE_WRITE_RETRY_ATTEMPTS = 8
        private const val BLE_WRITE_RETRY_DELAY_MS = 120L
        // The ack is an ATT response, not the device answering the APDU, so it is always prompt.
        private const val BLE_WRITE_TIMEOUT_MS = 10_000L
        private const val USB_TIMEOUT_MS = 5_000
        // How long to wait for the Ledger to re-enumerate after a USB app switch before
        // assuming it kept its USB configuration and resuming on the handle we already have.
        private const val USB_APP_SWITCH_GRACE_MS = 2_500L
        // Every Ledger model shares this vendor id, so matching on it alone covers them all.
        // Mirrored in decimal by nunchuk-app's res/xml/ledger_usb_device_filter.xml, which
        // decides whether Nunchuk is offered when one is plugged in — change both together.
        private const val LEDGER_USB_VENDOR_ID = 0x2c97
        private const val ACTION_USB_PERMISSION = "com.nunchuk.android.signer.ledger.USB_PERMISSION"
        private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val LEDGER_BLE_NAME_PATTERN = Pattern.compile("(?i).*(ledger|nano|stax|flex).*")

        private val LEDGER_BLE_SPECS = listOf("0004", "6004", "3004", "8004", "9004").map { model ->
            BleSpec(
                serviceUuid = UUID.fromString("13d63400-2c97-$model-0000-4c6564676572"),
                notifyUuid = UUID.fromString("13d63400-2c97-$model-0001-4c6564676572"),
                writeUuid = UUID.fromString("13d63400-2c97-$model-0002-4c6564676572"),
                writeCmdUuid = UUID.fromString("13d63400-2c97-$model-0003-4c6564676572"),
            )
        }

        private data class BleSpec(
            val serviceUuid: UUID,
            val notifyUuid: UUID,
            val writeUuid: UUID,
            val writeCmdUuid: UUID,
        )
    }
}

/** Per-device runtime state + BLE write queue (BLE + USB port of the reference LedgerConnection). */
@Suppress("DEPRECATION")
internal class LedgerConnection(val id: String, val transport: LedgerTransportKind) {
    var commandActive = false
    var resumePending = false
    var activeRequest: LedgerRequest? = null

    // BLE
    var bleDevice: BluetoothDevice? = null
    var gatt: BluetoothGatt? = null
    var writeCharacteristic: BluetoothGattCharacteristic? = null
    var bleWriteType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    val bleWriteQueue = ArrayDeque<ByteArray>()
    var bleWriteInFlight: ByteArray? = null
    var bleWriteRetries = 0
    var bleMtuPayload = 20
    var bleNotifyReady = false

    // USB
    var usbDevice: UsbDevice? = null
    var usbConnection: UsbDeviceConnection? = null
    var usbInterface: UsbInterface? = null
    var usbInEndpoint: UsbEndpoint? = null
    var usbOutEndpoint: UsbEndpoint? = null
    var usbReaderRunning = false

    fun isReady(): Boolean = when (transport) {
        LedgerTransportKind.BLE -> canWriteBle()
        LedgerTransportKind.USB -> usbConnection != null && usbInEndpoint != null && usbOutEndpoint != null
    }

    fun canWriteBle(): Boolean = gatt != null && writeCharacteristic != null && bleNotifyReady

    fun finishCommand() {
        commandActive = false
        resumePending = false
        activeRequest = null
    }

    fun clearBleRuntime() {
        gatt = null
        writeCharacteristic = null
        bleWriteType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        bleWriteQueue.clear()
        bleWriteInFlight = null
        bleWriteRetries = 0
        bleNotifyReady = false
    }

    fun clearUsbRuntime() {
        usbReaderRunning = false
        val conn = usbConnection
        val iface = usbInterface
        if (conn != null && iface != null) runCatching { conn.releaseInterface(iface) }
        runCatching { conn?.close() }
        usbConnection = null
        usbInterface = null
        usbInEndpoint = null
        usbOutEndpoint = null
    }
}
