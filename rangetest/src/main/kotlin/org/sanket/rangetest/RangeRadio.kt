package org.sanket.rangetest

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Company ID reserved for testing. */
private const val COMPANY_ID = 0xFFFF

data class Support(val broadcast: Boolean, val extended: Boolean, val longRange: Boolean)

class RadioException(message: String) : Exception(message)

/** Every call needs the Nearby devices permission; the view model checks it first. */
@SuppressLint("MissingPermission")
class RangeRadio(context: Context) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    val isOn get() = adapter?.isEnabled == true

    /** Null while Bluetooth is off, because Android then reports everything as unsupported. */
    fun support(): Support? = adapter?.takeIf { it.isEnabled }?.let {
        Support(
            broadcast = it.isMultipleAdvertisementSupported,
            extended = it.isLeExtendedAdvertisingSupported,
            longRange = it.isLeExtendedAdvertisingSupported && it.isLeCodedPhySupported,
        )
    }

    private var scanCallback: ScanCallback? = null

    fun startScan(longRange: Boolean, onFrame: (TestFrame, Int) -> Unit, onFailure: (Int) -> Unit) {
        stopScan()
        val scanner = adapter?.bluetoothLeScanner ?: throw RadioException("Bluetooth is off")
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0)
        if (longRange) settings.setLegacy(false).setPhy(BluetoothDevice.PHY_LE_CODED)
        val filter = ScanFilter.Builder().setManufacturerData(COMPANY_ID, byteArrayOf()).build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                TestFrame.decode(result.scanRecord?.getManufacturerSpecificData(COMPANY_ID))
                    ?.let { onFrame(it, result.rssi) }
            }

            override fun onScanFailed(errorCode: Int) = onFailure(errorCode)
        }
        scanner.startScan(listOf(filter), settings.build(), callback)
        scanCallback = callback
    }

    fun stopScan() {
        val callback = scanCallback ?: return
        scanCallback = null
        if (isOn) adapter?.bluetoothLeScanner?.stopScan(callback)
    }

    /** Starts one broadcast set and returns once the phone confirms that it is on air. */
    suspend fun startBroadcast(longRange: Boolean, first: TestFrame): Broadcast {
        val advertiser = adapter?.bluetoothLeAdvertiser ?: throw RadioException("Bluetooth is off")
        val parameters = AdvertisingSetParameters.Builder()
            .setLegacyMode(!longRange)
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_HIGH) // about 100 ms
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
        if (longRange) {
            parameters.setPrimaryPhy(BluetoothDevice.PHY_LE_CODED).setSecondaryPhy(BluetoothDevice.PHY_LE_CODED)
        }
        val started = CompletableDeferred<Pair<AdvertisingSet?, Int>>()
        val callback = object : AdvertisingSetCallback() {
            var dataSet: CompletableDeferred<Int>? = null

            override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                started.complete(set to status)
            }

            override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) {
                dataSet?.complete(status)
            }
        }
        val stop = { if (isOn) advertiser.stopAdvertisingSet(callback) }
        var running = false
        try {
            advertiser.startAdvertisingSet(parameters.build(), first.toData(), null, null, null, callback)
            val (set, status) = withTimeoutOrNull(5_000) { started.await() }
                ?: throw RadioException("The phone did not start broadcasting")
            if (set == null || status != AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                throw RadioException("Broadcast failed, code $status")
            }
            running = true
            return Broadcast(
                update = { frame ->
                    val done = CompletableDeferred<Int>()
                    callback.dataSet = done
                    set.setAdvertisingData(frame.toData())
                    withTimeoutOrNull(900) { done.await() } == AdvertisingSetCallback.ADVERTISE_SUCCESS
                },
                stop = stop,
            )
        } finally {
            if (!running) stop()
        }
    }

    /** [update] swaps the message on air and returns whether the phone confirmed it. */
    class Broadcast(val update: suspend (TestFrame) -> Boolean, val stop: () -> Unit)

    private fun TestFrame.toData() = AdvertiseData.Builder()
        .setIncludeDeviceName(false)
        .setIncludeTxPowerLevel(false)
        .addManufacturerData(COMPANY_ID, encode())
        .build()
}
