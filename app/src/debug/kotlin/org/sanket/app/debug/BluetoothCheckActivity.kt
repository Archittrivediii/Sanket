package org.sanket.app.debug

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.sanket.app.SanketApp
import org.sanket.app.relay.FrameRow
import org.sanket.app.relay.RelayNode
import org.sanket.app.relay.RelayService
import org.sanket.app.linePositionSetting
import org.sanket.app.relay.SanketDatabase
import org.sanket.core.protocol.Ack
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
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import kotlin.random.Random

/** Debug builds only. Checks the radio, the background relay and saved messages. */
class BluetoothCheckActivity : ComponentActivity() {
    private var unrestricted by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val node = (application as SanketApp).node
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    CheckScreen(node, unrestricted, { RelayService.start(this) }, ::allowBackground, ::clearTestData)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        unrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        RelayService.start(this)
    }

    @SuppressLint("BatteryLife") // relaying in the background is the purpose of the app
    private fun allowBackground() = startActivity(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null)),
    )

    private fun clearTestData() {
        stopService(Intent(this, RelayService::class.java))
        deleteDatabase(SanketDatabase.NAME)
        finishAndRemoveTask()
        Process.killProcess(Process.myPid())
    }
}

@Composable
private fun CheckScreen(
    node: RelayNode,
    unrestricted: Boolean,
    startRelay: () -> Unit,
    allowBackground: () -> Unit,
    clearTestData: () -> Unit,
) {
    val status by node.status.collectAsState()
    val rows by node.frames.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var permissionAsked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        permissionAsked = true
        startRelay()
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Relay check", style = MaterialTheme.typography.headlineSmall)
        Text(
            when (status) {
                RadioStatus.LISTENING -> "Relaying in the background"
                RadioStatus.BLUETOOTH_OFF -> "Turn Bluetooth on"
                RadioStatus.SCAN_FAILED -> "Listening failed. Trying again in 30 seconds."
                RadioStatus.UNSUPPORTED -> "This phone has no Bluetooth"
                RadioStatus.STOPPED, RadioStatus.NEEDS_PERMISSION -> "Not relaying. Allow Nearby devices."
            },
        )
        if (status == RadioStatus.STOPPED || status == RadioStatus.NEEDS_PERMISSION) {
            BigButton("Allow") {
                val notifications =
                    if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
                ask.launch((BleTransport.PERMISSIONS + notifications).toTypedArray())
            }
            if (permissionAsked) Text("If nothing happens, allow Nearby devices in the phone's app settings.")
        }
        if (unrestricted) Text("Battery: unrestricted") else BigButton("Allow unrestricted battery", onClick = allowBackground)
        LinePicker()
        BigButton("Send test SOS", status == RadioStatus.LISTENING) { scope.launch { node.send(testSos()) } }

        val reports = rows.mapNotNull { row -> (Frame.decode(row.bytes) as? Sos)?.let { row to it } }
        val places = remember(rows) { placesIn(rows) }
        val replies = remember(rows) { repliesIn(rows) }
        Text("Sent from this phone", style = MaterialTheme.typography.titleMedium)
        reports.filter { it.first.own }.forEach { (row, sos) ->
            ReportCard(row, sos, places[sos.incidentId], replies[sos.incidentId].orEmpty())
        }
        Text("Received from other phones", style = MaterialTheme.typography.titleMedium)
        reports.filter { !it.first.own }.forEach { (row, sos) ->
            ReportCard(row, sos, places[sos.incidentId], replies[sos.incidentId].orEmpty()) {
                scope.launch { node.send(fakeReply(sos, minutesSinceEpoch(Instant.now()))) }
            }
        }

        OutlinedButton(clearTestData) { Text("Clear test data and close") }
    }
}

private fun testSos(): List<ByteArray> {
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
    return listOf(sos.encode()) + PlaceText(0, "TEST ONLY, Near Shiv Mandir").toPieces(sos.incidentId)
}

private fun placesIn(rows: List<FrameRow>): Map<Int, String> {
    val rejoiner = Rejoiner()
    return rows.mapNotNull { Frame.decode(it.bytes) as? Piece }.filter { it.type == PieceType.PLACE }
        .mapNotNull { piece -> rejoiner.add(piece)?.let(PlaceText::decode)?.let { piece.incidentId to it.text } }
        .toMap()
}

/** A reply this phone received, with the number of hops it took. */
private class ReceivedReply(val ack: Ack, val hops: Int)

private fun repliesIn(rows: List<FrameRow>): Map<Int, List<ReceivedReply>> {
    val rejoiner = Rejoiner()
    return rows.filter { !it.own }.mapNotNull { Frame.decode(it.bytes) as? Piece }.filter { it.type == PieceType.ACK }
        .mapNotNull { piece ->
            rejoiner.add(piece)?.let { Ack.decode(it, piece.incidentId) }?.let { ReceivedReply(it, piece.hops.taken) }
        }
        .groupBy { it.ack.incidentId }
}

@Composable
private fun LinePicker() {
    val setting = linePositionSetting(LocalContext.current)
    var position by remember { mutableStateOf(setting.position) }
    Text("Demo line position", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LinePosition.entries.forEach { option ->
            FilterChip(
                selected = position == option,
                onClick = {
                    setting.position = option
                    position = option
                },
                label = { Text(if (option == LinePosition.OFF) "Off" else option.name) },
            )
        }
    }
    if (position != LinePosition.OFF) {
        val heard = LinePosition.entries.filter(position::hears).joinToString(" and ")
        Text("NEIGHBOUR FILTER ON: hears only $heard", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun ReportCard(
    row: FrameRow,
    sos: Sos,
    place: String?,
    replies: List<ReceivedReply>,
    sendFakeReply: (() -> Unit)? = null,
) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
        Text(
            "${sos.ruledUrgency}  ${sos.needs.joinToString(" + ") { it.name.lowercase() }}",
            style = MaterialTheme.typography.titleLarge,
        )
        Text("${sos.affected ?: "Unknown"} people, ${sos.injured} injured, floor ${sos.floor ?: "unknown"}")
        Text("Place: ${place ?: "not complete yet"}")
        if (row.own) {
            Text("Sent ${time(row.receivedAt)}")
            Text(row.repeatedAt?.let { "Another phone repeated it ${time(it)}" } ?: "No other phone heard repeating it yet")
        } else {
            Text("Hops: ${sos.hops.taken}", style = MaterialTheme.typography.titleMedium)
            Text("Received ${time(row.receivedAt)}")
        }
        // No responder can be enrolled until T11, so no reply can be verified yet.
        replies.forEach {
            Text(
                "Unverified reply, ${it.hops} hops, key ${"%04X".format(it.ack.keyId)}. Status unchanged.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text("SOS ${"%08X".format(sos.incidentId)}", style = MaterialTheme.typography.bodySmall)
        if (sendFakeReply != null) OutlinedButton(sendFakeReply) { Text("Send fake reply") }
    }
}

private fun time(millis: Long) = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(millis))

@Composable
private fun BigButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp), enabled = enabled) { Text(label) }
