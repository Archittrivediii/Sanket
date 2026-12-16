package org.sanket.rangetest

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.random.Random

val BLUETOOTH_PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)

private const val SCAN_RESTART_MS = 8 * 60_000L // Android downgrades very long scans
private const val AUTOSAVE_MS = 5_000L

data class SendProgress(val message: Int, val second: Int)

class RangeViewModel(application: Application) : AndroidViewModel(application) {
    private val radio = RangeRadio(application)
    private val tally = Tally()
    private var sent = emptyList<SentMessage>()

    val phone = PhoneInfo(
        tag = Random.nextInt(0x10000),
        model = "${Build.MANUFACTURER} ${Build.MODEL}",
        androidVersion = Build.VERSION.RELEASE,
    )

    var permitted by mutableStateOf(false); private set
    var bluetoothOn by mutableStateOf(false); private set
    var support by mutableStateOf<Support?>(null); private set
    var listening by mutableStateOf(false); private set
    var setup by mutableStateOf(RunSetup(Condition.TRIAL, 25, longRange = false)); private set
    var progress by mutableStateOf<SendProgress?>(null); private set
    var heard by mutableStateOf(emptyList<HeardRun>()); private set
    var sentCount by mutableStateOf(0); private set
    var notice by mutableStateOf<String?>(null); private set

    private var scanJob: Job? = null
    private var sendJob: Job? = null
    private var unsaved = false
    private val autosaveFile =
        File(application.getExternalFilesDir(null), "range-${System.currentTimeMillis()}-${phone.tag.hex4()}.csv")

    private val bluetoothChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    init {
        // Only the system can send this broadcast, so no export flag is needed.
        application.registerReceiver(bluetoothChanges, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        viewModelScope.launch {
            while (true) {
                delay(AUTOSAVE_MS)
                if (unsaved) autosave()
            }
        }
    }

    /** Call when the screen opens, after a permission answer, and when Bluetooth changes. */
    fun refresh() {
        permitted = BLUETOOTH_PERMISSIONS.all {
            getApplication<Application>().checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        bluetoothOn = radio.isOn
        support = radio.support()
        if (permitted && bluetoothOn) {
            if (scanJob?.isActive != true) listen()
        } else {
            scanJob?.cancel()
            if (permitted) radio.stopScan()
            listening = false
            if (sendJob?.isActive == true) {
                sendJob?.cancel()
                notice = "Sending stopped because Bluetooth went off. Start the run again."
            }
        }
    }

    fun choose(next: RunSetup) {
        if (progress != null) return
        val modeChanged = next.longRange != setup.longRange
        setup = next
        if (modeChanged && permitted && bluetoothOn) listen()
    }

    private fun listen() {
        scanJob?.cancel()
        val longRange = setup.longRange
        scanJob = viewModelScope.launch {
            try {
                while (true) {
                    radio.startScan(longRange, ::onFrame) { code ->
                        listening = false
                        notice = "Listening failed, code $code. Turn Bluetooth off and on."
                    }
                    listening = true
                    delay(SCAN_RESTART_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listening = false
                notice = "Listening failed: ${e.message}"
            }
        }
    }

    private fun onFrame(frame: TestFrame, rssi: Int) {
        if (frame.senderTag == phone.tag) return
        tally.add(frame, rssi, System.currentTimeMillis())
        heard = tally.runs
        unsaved = true
    }

    fun send() {
        if (sendJob?.isActive == true) return
        notice = null
        val run = if (setup.condition == Condition.TRIAL) setup.copy(distanceMetres = 0) else setup
        val runId = Random.nextInt(0x10000)
        progress = SendProgress(1, 0)
        sendJob = viewModelScope.launch {
            var broadcast: RangeRadio.Broadcast? = null
            try {
                broadcast = radio.startBroadcast(run.longRange, TestFrame(phone.tag, runId, 1, run, 0))
                for (message in 1..MESSAGES_PER_RUN) sendOne(broadcast, run, runId, message)
                notice = "All $MESSAGES_PER_RUN messages sent."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Sending failed: ${e.message}"
            } finally {
                broadcast?.stop?.invoke()
                progress = null
            }
        }
    }

    private suspend fun sendOne(broadcast: RangeRadio.Broadcast, run: RunSetup, runId: Int, message: Int) {
        val startedAt = SystemClock.elapsedRealtime()
        var record = SentMessage(runId, run, message, System.currentTimeMillis())
        sent = sent + record
        sentCount = sent.size
        while (true) {
            val second = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
            if (second >= SECONDS_PER_MESSAGE) return
            progress = SendProgress(message, second)
            if (!broadcast.update(TestFrame(phone.tag, runId, message, run, second))) {
                record = record.copy(sendErrors = record.sendErrors + 1)
                sent = sent.dropLast(1) + record
            }
            unsaved = true
            val nextTick = startedAt + (second + 1) * 1000L
            delay(nextTick - SystemClock.elapsedRealtime())
        }
    }

    fun stopSending() {
        sendJob?.cancel()
        notice = "Run stopped early. Do not count it."
    }

    fun clear() {
        tally.clear()
        heard = emptyList()
        sent = emptyList()
        sentCount = 0
        notice = null
    }

    private fun csv() = buildCsv(phone, tally.runs, sent)

    /** A safety copy in the app's own folder, in case the app closes during a run. */
    private suspend fun autosave() {
        unsaved = false
        val text = csv()
        withContext(Dispatchers.IO) { runCatching { autosaveFile.writeText(text) } }
    }

    fun export(uri: Uri) {
        val text = csv()
        viewModelScope.launch {
            notice = try {
                withContext(Dispatchers.IO) {
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("the file could not be opened")
                    stream.use { it.write(text.toByteArray()) }
                }
                "Results saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Saving failed: ${e.message}"
            }
        }
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(bluetoothChanges)
        radio.stopScan()
    }
}
