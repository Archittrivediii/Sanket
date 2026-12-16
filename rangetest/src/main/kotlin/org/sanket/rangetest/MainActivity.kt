package org.sanket.rangetest

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val model by viewModels<RangeViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phones slow down scanning when the screen is off, which would spoil the measurement.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val progress = model.progress
                    if (progress == null) SetupScreen(model, ::openAppSettings) else SendingScreen(model, progress)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun openAppSettings() = startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
    )
}

@Composable
private fun SetupScreen(model: RangeViewModel, openSettings: () -> Unit) {
    var refused by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        refused = answers.values.any { !it }
        model.refresh()
    }
    val saveFile = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri -> uri?.let(model::export) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sanket range test", style = MaterialTheme.typography.headlineSmall)
        Text("This phone: ${model.phone.tag.hex4()}\n${model.phone.model}, Android ${model.phone.androidVersion}")

        Section("Support check") {
            val support = model.support
            if (support == null) {
                Text("Turn Bluetooth on to see the results.")
            } else {
                SupportRow("Broadcasting", support.broadcast)
                SupportRow("Extended broadcasting", support.extended)
                SupportRow("Long-range mode", support.longRange)
            }
        }

        if (!model.permitted) {
            Text("Allow Nearby devices so this phone can send and listen.")
            BigButton(if (refused) "Open settings" else "Allow") {
                if (refused) openSettings() else askPermission.launch(BLUETOOTH_PERMISSIONS)
            }
        }

        model.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

        Section("Received") {
            Text(
                when {
                    !model.permitted || !model.bluetoothOn -> "Not listening"
                    model.listening -> "Listening automatically"
                    else -> "Not listening. Turn Bluetooth off and on."
                },
            )
            if (model.heard.isEmpty()) Text("Nothing heard yet.")
            model.heard.asReversed().forEach { HeardRunRow(it) }
        }

        Section("This run") {
            val setup = model.setup
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Condition.entries.forEach {
                    FilterChip(setup.condition == it, { model.choose(setup.copy(condition = it)) }, { Text(it.label) })
                }
            }
            if (setup.condition != Condition.TRIAL) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(25, 50, 75, 100).forEach {
                        FilterChip(
                            setup.distanceMetres == it,
                            { model.choose(setup.copy(distanceMetres = it)) },
                            { Text("$it m") },
                        )
                    }
                }
            }
            if (model.support?.longRange == true) {
                FilterChip(
                    setup.longRange,
                    { model.choose(setup.copy(longRange = !setup.longRange)) },
                    { Text("Long-range mode (set on both phones)") },
                )
            }
        }

        BigButton("Send $MESSAGES_PER_RUN messages", enabled = model.permitted && model.bluetoothOn) { model.send() }
        Text("Takes 20 minutes. Keep this app open on both phones.", style = MaterialTheme.typography.bodySmall)

        val hasResults = model.heard.isNotEmpty() || model.sentCount > 0
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ saveFile.launch("range-${model.phone.tag.hex4()}.csv") }, enabled = hasResults) {
                Text("Save CSV")
            }
            TextButton({ confirmClear = true }, enabled = hasResults) { Text("Clear results") }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all results?") },
            text = { Text("Save the CSV first if you need them.") },
            confirmButton = {
                TextButton({ confirmClear = false; model.clear() }) { Text("Clear") }
            },
            dismissButton = { TextButton({ confirmClear = false }) { Text("Keep") } },
        )
    }
}

/** Has no tap targets, so a phone in a pocket cannot stop its own run by accident. */
@Composable
private fun SendingScreen(model: RangeViewModel, progress: SendProgress) {
    BackHandler {}
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Sending ${progress.message} of $MESSAGES_PER_RUN",
            style = MaterialTheme.typography.headlineMedium,
        )
        val setup = model.setup
        Text("${describe(setup)}\n${progress.second} s of $SECONDS_PER_MESSAGE s")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Section("Received from other phones") {
                if (model.heard.isEmpty()) Text("Nothing heard yet.")
                model.heard.asReversed().forEach { HeardRunRow(it) }
            }
        }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.large)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { model.stopSending() }) }
                .semantics { onLongClick("Stop the run") { model.stopSending(); true } },
            contentAlignment = Alignment.Center,
        ) {
            Text("Press and hold to stop", color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

private fun describe(setup: RunSetup) = buildString {
    append(setup.condition.label)
    if (setup.condition != Condition.TRIAL) append(", ${setup.distanceMetres} m")
    if (setup.longRange) append(", long-range")
}

@Composable
private fun HeardRunRow(run: HeardRun) {
    val last = run.messages.getValue(run.latestMessage)
    Column(Modifier.padding(top = 8.dp)) {
        Text("${run.receivedCount} of $MESSAGES_PER_RUN received", style = MaterialTheme.typography.titleLarge)
        Text("From ${run.senderTag.hex4()}: ${describe(run.setup)}")
        Text(
            "Latest: message ${run.latestMessage}, first copy after ${last.firstCopySeconds} s, " +
                "${last.copies} copies, ${last.averageRssi ?: "?"} dBm",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SupportRow(label: String, supported: Boolean) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.weight(1f))
    Text(
        if (supported) "Yes" else "No",
        color = if (supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun BigButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp), enabled = enabled) {
        Text(label, textAlign = TextAlign.Center)
    }
