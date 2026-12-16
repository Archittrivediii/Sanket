package org.sanket.app.debug

import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.sanket.core.mesh.MeshException
import org.sanket.core.mesh.ReceivedFrame
import org.sanket.core.protocol.Frame
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.Piece
import org.sanket.core.protocol.PieceType
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Rejoiner
import org.sanket.core.protocol.Sos
import org.sanket.core.protocol.Urgency
import org.sanket.core.protocol.minutesSinceEpoch
import org.sanket.core.ruledUrgency
import org.sanket.mesh.BleTransport
import org.sanket.mesh.RadioStatus
import java.time.Instant
import kotlin.random.Random

private const val BURST_MS = 3_000L
private const val ROUNDS = 10

data class Heard(val incidentId: Int, val sos: Sos?, val place: String?, val copies: Int, val rssi: Int)

/** Debug builds only. Checks that one phone receives a real SOS message from another. */
class BluetoothCheckModel(application: Application) : AndroidViewModel(application) {
    val transport = BleTransport(application)
    private val rejoiner = Rejoiner()

    var heard by mutableStateOf(emptyList<Heard>()); private set
    var sending by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    private var sendJob: Job? = null

    init {
        viewModelScope.launch { transport.received.collect(::onReceived) }
    }

    private fun onReceived(received: ReceivedFrame) {
        val frame = Frame.decode(received.bytes) ?: return
        val old = heard.find { it.incidentId == frame.incidentId } ?: Heard(frame.incidentId, null, null, 0, 0)
        val place = (frame as? Piece)?.takeIf { it.type == PieceType.PLACE }
            ?.let(rejoiner::add)?.let(PlaceText::decode)?.text
        val new = old.copy(
            sos = frame as? Sos ?: old.sos,
            place = place ?: old.place,
            copies = old.copies + 1,
            rssi = received.rssi,
        )
        heard = listOf(new) + (heard - old)
    }

    fun send() {
        if (sendJob?.isActive == true) return
        error = null
        sendJob = viewModelScope.launch {
            val sos = Sos(
                incidentId = Random.nextInt(),
                senderTag = Random.nextInt(0x10000),
                needs = setOf(Need.RESCUE, Need.MEDICAL),
                placeTextFollows = true,
                affected = 3,
                injured = 1,
                urgency = Urgency.CRITICAL,
                floor = 3,
                createdMinutes = minutesSinceEpoch(Instant.now()),
            )
            val place = PlaceText(0, "TEST ONLY, Near Shiv Mandir")
            val messages = listOf(sos.encode()) + place.toPieces(sos.incidentId)
            try {
                repeat(ROUNDS) { round ->
                    sending = "Broadcasting test SOS ${sos.incidentId.hex()}, round ${round + 1} of $ROUNDS"
                    messages.forEach { transport.broadcast(it, BURST_MS) }
                }
            } catch (e: MeshException) {
                error = e.message
            } finally {
                sending = null
            }
        }
    }

    override fun onCleared() = transport.stop()
}

class BluetoothCheckActivity : ComponentActivity() {
    private val model by viewModels<BluetoothCheckModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { CheckScreen(model) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.transport.start()
    }
}

@Composable
private fun CheckScreen(model: BluetoothCheckModel) {
    val status by model.transport.status.collectAsState()
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { model.transport.start() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Bluetooth check", style = MaterialTheme.typography.headlineSmall)
        Text(
            when (status) {
                RadioStatus.LISTENING -> "Listening automatically"
                RadioStatus.BLUETOOTH_OFF -> "Turn Bluetooth on"
                RadioStatus.NEEDS_PERMISSION -> "Allow Nearby devices to continue"
                RadioStatus.SCAN_FAILED -> "Listening failed. Trying again in 30 seconds."
                RadioStatus.UNSUPPORTED -> "This phone has no Bluetooth"
                RadioStatus.STOPPED -> "Stopped"
            },
        )
        if (status == RadioStatus.NEEDS_PERMISSION) {
            BigButton("Allow") { ask.launch(BleTransport.PERMISSIONS.toTypedArray()) }
        }
        BigButton("Send test SOS", status == RadioStatus.LISTENING && model.sending == null) { model.send() }
        model.sending?.let { Text(it) }
        model.error?.let { Text("Sending failed: $it", color = MaterialTheme.colorScheme.error) }

        Text("Received from other phones", style = MaterialTheme.typography.titleMedium)
        if (model.heard.isEmpty()) Text("Nothing heard yet.")
        model.heard.forEach { HeardCard(it) }
    }
}

@Composable
private fun HeardCard(heard: Heard) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
        val sos = heard.sos
        if (sos == null) {
            Text("SOS details not heard yet")
        } else {
            Text(
                "${sos.ruledUrgency}  ${sos.needs.joinToString(" + ") { it.name.lowercase() }}",
                style = MaterialTheme.typography.titleLarge,
            )
            Text("${sos.affected ?: "Unknown"} people, ${sos.injured} injured, floor ${sos.floor ?: "unknown"}")
        }
        Text("Place: ${heard.place ?: "not complete yet"}")
        Text(
            "SOS ${heard.incidentId.hex()}, ${heard.copies} copies, ${heard.rssi} dBm",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun BigButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp), enabled = enabled) { Text(label) }

private fun Int.hex() = "%08X".format(this)
