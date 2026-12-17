package org.sanket.mesh

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.sanket.core.mesh.MeshException
import org.sanket.core.mesh.MeshTransport
import org.sanket.core.mesh.ReceivedFrame

/** For testing only. A public release needs an assigned company ID. */
internal const val COMPANY_ID = 0xFFFF

/** 31 bytes in an ordinary broadcast, less 4 of header. */
private const val MAX_FRAME = 27

private const val SCAN_RESTART_MS = 8 * 60_000L // Android downgrades very long scans
private const val SCAN_RETRY_MS = 30_000L
private const val MIN_SCAN_GAP_MS = 7_000L // Android blocks more than 5 starts in 30 seconds

enum class RadioStatus { STOPPED, UNSUPPORTED, NEEDS_PERMISSION, BLUETOOTH_OFF, LISTENING, SCAN_FAILED }

/** Sends and receives over ordinary Bluetooth broadcasts. All its state is used on the main thread. */
@SuppressLint("MissingPermission") // hasPermissions() guards every path
class BleTransport(context: Context) : MeshTransport {
    private val context = context.applicationContext
    private val adapter: BluetoothAdapter? =
        this.context.getSystemService(BluetoothManager::class.java)?.adapter
    private val advertiser = adapter?.let(::BleAdvertiser)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sendTurn = Mutex()

    private val frames = MutableSharedFlow<ReceivedFrame>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val received: Flow<ReceivedFrame> = frames

    private val currentStatus = MutableStateFlow(RadioStatus.STOPPED)
    val status: StateFlow<RadioStatus> = currentStatus

    private var started = false
    private var scanJob: Job? = null
    private var lastScanStart = -MIN_SCAN_GAP_MS

    private val bluetoothChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = update()
    }

    /** Safe to call again, for example after the person grants a permission. */
    override fun start() {
        scope.launch {
            if (!started) {
                started = true
                // Only the system can send this broadcast, so no export flag is needed.
                context.registerReceiver(bluetoothChanges, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
            }
            update()
        }
    }

    override fun stop() {
        scope.launch {
            if (!started) return@launch
            started = false
            context.unregisterReceiver(bluetoothChanges)
            update()
        }
    }

    private fun update() {
        val blocked = when {
            !started -> RadioStatus.STOPPED
            adapter == null -> RadioStatus.UNSUPPORTED
            !hasPermissions() -> RadioStatus.NEEDS_PERMISSION
            !adapter.isEnabled -> RadioStatus.BLUETOOTH_OFF
            else -> null
        }
        if (blocked == null) {
            if (scanJob?.isActive != true) scanJob = scope.launch { keepScanning(adapter!!) }
        } else {
            scanJob?.cancel()
            scanJob = null
            if (hasPermissions()) advertiser?.close()
            currentStatus.value = blocked
        }
    }

    private suspend fun keepScanning(adapter: BluetoothAdapter) {
        while (true) {
            delay(lastScanStart + MIN_SCAN_GAP_MS - SystemClock.elapsedRealtime())
            lastScanStart = SystemClock.elapsedRealtime()
            val failed = CompletableDeferred<Int>()
            val callback = scanCallback(failed)
            val scanner = adapter.bluetoothLeScanner
            if (scanner != null) {
                try {
                    scanner.startScan(listOf(SCAN_FILTER), SCAN_SETTINGS, callback)
                    currentStatus.value = RadioStatus.LISTENING
                    val noFailure = withTimeoutOrNull(SCAN_RESTART_MS) { failed.await() } == null
                    if (noFailure) continue
                } finally {
                    if (adapter.isEnabled) scanner.stopScan(callback)
                }
            }
            currentStatus.value = RadioStatus.SCAN_FAILED
            delay(SCAN_RETRY_MS)
        }
    }

    private fun scanCallback(failed: CompletableDeferred<Int>) = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val bytes = result.scanRecord?.getManufacturerSpecificData(COMPANY_ID) ?: return
            frames.tryEmit(
                ReceivedFrame(bytes, result.rssi, result.device.address, SystemClock.elapsedRealtime()),
            )
        }

        override fun onScanFailed(errorCode: Int) {
            failed.complete(errorCode)
        }
    }

    override suspend fun broadcast(frame: ByteArray, durationMs: Long) {
        require(frame.size in 1..MAX_FRAME)
        withContext(Dispatchers.Main.immediate) {
            sendTurn.withLock {
                if (!started) throw MeshException("The radio is stopped")
                if (!hasPermissions()) throw MeshException("Nearby devices permission is missing")
                if (advertiser == null || adapter?.isEnabled != true) throw MeshException("Bluetooth is off")
                advertiser.onAir(frame)
                try {
                    delay(durationMs)
                } finally {
                    advertiser.offAir()
                }
            }
        }
    }

    private fun hasPermissions() = isAllowed(context)

    companion object {
        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)

        fun isAllowed(context: Context) = PERMISSIONS.all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }

        /** Without a filter, Android stops scanning when the screen turns off. */
        private val SCAN_FILTER = ScanFilter.Builder().setManufacturerData(COMPANY_ID, byteArrayOf()).build()

        private val SCAN_SETTINGS = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0)
            .build()
    }
}
