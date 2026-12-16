package org.sanket.mesh

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.sanket.core.mesh.MeshException

private const val CONFIRM_MS = 5_000L

/**
 * Keeps one broadcast set and swaps its contents. Starting a new set for each message would change
 * this phone's radio address every time, and other phones count addresses. Use from one thread.
 */
@SuppressLint("MissingPermission") // BleTransport checks before calling
internal class BleAdvertiser(private val adapter: BluetoothAdapter) {
    private class Live(val advertiser: BluetoothLeAdvertiser) {
        val started = CompletableDeferred<Int>()
        var dataSet = CompletableDeferred<Int>()
        var enabled = CompletableDeferred<Int>()
        var set: AdvertisingSet? = null

        val callback = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                this@Live.set = set
                started.complete(status)
            }

            override fun onAdvertisingDataSet(set: AdvertisingSet?, status: Int) {
                dataSet.complete(status)
            }

            override fun onAdvertisingEnabled(set: AdvertisingSet?, enable: Boolean, status: Int) {
                if (enable) enabled.complete(status)
            }
        }
    }

    private var live: Live? = null

    /** Returns once the phone confirms that [frame] is being broadcast. */
    suspend fun onAir(frame: ByteArray) {
        var confirmed = false
        try {
            val current = live
            if (current == null) startSet(frame) else swap(current, frame)
            confirmed = true
        } finally {
            if (!confirmed) close() // begin again with a fresh set next time
        }
    }

    fun offAir() {
        if (adapter.isEnabled) live?.set?.enableAdvertising(false, 0, 0)
    }

    fun close() {
        val old = live ?: return
        live = null
        if (adapter.isEnabled) old.advertiser.stopAdvertisingSet(old.callback)
    }

    private suspend fun startSet(frame: ByteArray) {
        val advertiser = adapter.bluetoothLeAdvertiser ?: throw MeshException("Bluetooth is off")
        val parameters = AdvertisingSetParameters.Builder()
            .setLegacyMode(true)
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_HIGH) // about 100 ms
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
            .build()
        val next = Live(advertiser)
        live = next
        advertiser.startAdvertisingSet(parameters, data(frame), null, null, null, next.callback)
        confirm(next.started, "start")
    }

    private suspend fun swap(current: Live, frame: ByteArray) {
        val set = current.set ?: throw MeshException("Broadcasting has not started")
        current.dataSet = CompletableDeferred()
        set.setAdvertisingData(data(frame))
        confirm(current.dataSet, "change message")
        current.enabled = CompletableDeferred()
        set.enableAdvertising(true, 0, 0)
        confirm(current.enabled, "resume")
    }

    private suspend fun confirm(answer: CompletableDeferred<Int>, step: String) {
        val status = withTimeoutOrNull(CONFIRM_MS) { answer.await() }
            ?: throw MeshException("Broadcast: no answer to $step")
        if (status != AdvertisingSetCallback.ADVERTISE_SUCCESS) {
            throw MeshException("Broadcast: $step failed, code $status")
        }
    }

    private fun data(frame: ByteArray) = AdvertiseData.Builder()
        .setIncludeDeviceName(false)
        .setIncludeTxPowerLevel(false)
        .addManufacturerData(COMPANY_ID, frame)
        .build()
}
