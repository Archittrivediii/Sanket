package org.sanket.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.core.content.ContextCompat
import org.sanket.app.CodeKind
import org.sanket.app.BuildConfig
import org.sanket.app.R
import org.sanket.app.SanketApp
import org.sanket.app.ai.AiState
import org.sanket.app.ScanPurpose
import org.sanket.app.SetupMessage
import org.sanket.app.trust.QrCode
import org.sanket.app.trust.QrScanner
import org.sanket.app.trust.TrustState
import org.sanket.core.protocol.instantOfMinutes
import org.sanket.core.trust.ResponderCard
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Loading the responder list, enrolling as a responder, and the coordinator's enrolment. */
@Composable
fun SetupScreen(
    trust: TrustState,
    now: Int,
    message: SetupMessage?,
    onScan: (ScanPurpose) -> Unit,
    onShowMyCard: (String) -> Unit,
    onEnrolThisPhone: () -> Unit,
    onRemove: (ResponderCard) -> Unit,
    onShowList: () -> Unit,
    onBack: () -> Unit,
) = Page(onBack = onBack) {
    Title(stringResource(R.string.setup))
    if (message != null) {
        Panel {
            Text(
                if (message.count != null) pluralStringResource(message.text, message.count, message.count)
                else stringResource(message.text),
                color = if (message.good) Good else Warning,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    ListPanel(trust, now, onScan)
    SpeechPacksPanel()
    AiPanel()
    ResponderPanel(trust, now, onShowMyCard)
    CoordinatorPanel(trust, now, onScan, onEnrolThisPhone, onRemove, onShowList)
}

@Composable
private fun ListPanel(trust: TrustState, now: Int, onScan: (ScanPurpose) -> Unit) = Panel {
    Section(stringResource(R.string.list_title))
    val list = trust.list
    when {
        list == null -> Text(stringResource(R.string.list_none))
        !list.isValidAt(now) -> Text(stringResource(R.string.list_expired), color = Warning)
        else -> {
            Text(pluralStringResource(R.plurals.list_loaded, list.responders.size, list.responders.size))
            Quiet(list.responders.joinToString(", ") { it.name })
            Quiet(stringResource(R.string.valid_until, dateOf(minOf(list.validUntil, list.pass.validUntil))))
        }
    }
    OtherButton(stringResource(R.string.list_scan)) { onScan(ScanPurpose.LIST) }
}

@Composable
private fun ResponderPanel(trust: TrustState, now: Int, onShowMyCard: (String) -> Unit) = Panel {
    Section(stringResource(R.string.responder_title))
    val card = trust.myCard
    var name by rememberSaveable { mutableStateOf(card?.name.orEmpty()) }
    when {
        trust.isResponder(now) -> Text(stringResource(R.string.responder_yes, card!!.name), color = Good)
        card != null -> Text(stringResource(R.string.responder_not_yet))
        else -> Text(stringResource(R.string.responder_explain))
    }
    if (card == null) {
        OutlinedTextField(
            name,
            { name = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.responder_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        Quiet(stringResource(R.string.responder_name_hint))
    }
    val canShow = card != null || ResponderCard.fitName(name).isNotEmpty()
    if (canShow) OtherButton(stringResource(R.string.responder_show)) { onShowMyCard(card?.name ?: name) }
}

@Composable
private fun CoordinatorPanel(
    trust: TrustState,
    now: Int,
    onScan: (ScanPurpose) -> Unit,
    onEnrolThisPhone: () -> Unit,
    onRemove: (ResponderCard) -> Unit,
    onShowList: () -> Unit,
) = Panel {
    Section(stringResource(R.string.coordinator_title))
    val setup = trust.coordinator
    if (setup == null || !setup.isValidAt(now)) {
        Text(stringResource(if (setup == null) R.string.coordinator_explain else R.string.coordinator_expired))
        OtherButton(stringResource(R.string.coordinator_scan_setup)) { onScan(ScanPurpose.COORDINATOR) }
        return@Panel
    }
    Text(stringResource(R.string.coordinator_yes, dateOf(setup.pass.validUntil)), color = Good)
    if (trust.enrolled.isEmpty()) Quiet(stringResource(R.string.coordinator_none_enrolled))
    trust.enrolled.forEach { card ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(card.name, Modifier.weight(1f))
            TextButton({ onRemove(card) }) {
                Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    OtherButton(stringResource(R.string.coordinator_scan_responder)) { onScan(ScanPurpose.RESPONDER) }
    val me = trust.myCard
    if (me != null && trust.enrolled.none { it.publicKey.contentEquals(me.publicKey) }) {
        OtherButton(stringResource(R.string.coordinator_add_me, me.name), onClick = onEnrolThisPhone)
    }
    if (trust.enrolled.isNotEmpty()) {
        OtherButton(stringResource(R.string.coordinator_show_list), onClick = onShowList)
        Quiet(stringResource(R.string.coordinator_list_explain))
    }
}

/** The on-device model: whether it is in this app, the on/off switch, and how the last run went. */
@Composable
private fun AiPanel() = Panel {
    val assistant = (LocalContext.current.applicationContext as SanketApp).assistant
    val state by assistant.state.collectAsState()
    val last by assistant.lastRun.collectAsState()
    Section(stringResource(R.string.ai_title))
    Quiet(stringResource(R.string.ai_explain))
    Text(
        stringResource(
            when (state) {
                AiState.NOT_IN_APP -> R.string.ai_not_in_app
                AiState.OFF -> R.string.ai_off
                AiState.NOT_LOADED -> R.string.ai_not_loaded
                AiState.PREPARING -> R.string.ai_preparing
                AiState.READY -> R.string.ai_ready
                AiState.FAILED -> R.string.ai_failed
            },
        ),
        color = if (state == AiState.FAILED) Warning else MaterialTheme.colorScheme.onSurface,
    )
    if (state != AiState.NOT_IN_APP) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ai_use), Modifier.weight(1f))
            Switch(checked = state != AiState.OFF, onCheckedChange = assistant::setEnabled)
        }
    }
    last?.let {
        Quiet(stringResource(if (it.valid) R.string.ai_last_run else R.string.ai_last_run_dropped, it.millis / 1000.0, it.memoryMb, it.chip))
        // Test builds only: what the model actually said, so the team can report it.
        if (BuildConfig.DEBUG && it.answer != null) Quiet(stringResource(R.string.ai_last_answer, it.answer))
    }
    Quiet(stringResource(R.string.ai_terms))
}

@Composable
fun ScanScreen(purpose: ScanPurpose, onText: (String) -> Unit, onBack: () -> Unit) = Page(onBack = onBack) {
    Title(
        stringResource(
            when (purpose) {
                ScanPurpose.LIST -> R.string.scan_list_title
                ScanPurpose.RESPONDER -> R.string.scan_responder_title
                ScanPurpose.COORDINATOR -> R.string.scan_coordinator_title
            },
        ),
    )
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    if (allowed) {
        QrScanner(onText)
        Quiet(stringResource(R.string.scan_hint))
    } else {
        Text(stringResource(R.string.camera_why))
        OtherButton(stringResource(R.string.allow)) { ask.launch(Manifest.permission.CAMERA) }
    }
}

@Composable
fun CodeScreen(text: String, kind: CodeKind, onBack: () -> Unit) = Page(onBack = onBack) {
    Title(stringResource(if (kind == CodeKind.MY_CARD) R.string.code_my_card else R.string.code_list))
    QrCode(text)
    Text(stringResource(if (kind == CodeKind.MY_CARD) R.string.code_my_card_explain else R.string.code_list_explain))
}

private val dateFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun dateOf(minutes: Int): String =
    dateFormat.format(instantOfMinutes(minutes).atZone(ZoneId.systemDefault()))
