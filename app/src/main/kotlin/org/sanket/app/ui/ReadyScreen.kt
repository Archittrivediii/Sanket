package org.sanket.app.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.sanket.app.R
import org.sanket.app.ai.AiState
import org.sanket.app.voice.PackState
import org.sanket.app.voice.SpeechLanguage
import org.sanket.app.voice.Voice
import org.sanket.core.Fix
import org.sanket.mesh.RadioStatus

/** What the readiness screen needs to know about the phone. Worked out in the activity. */
data class Readiness(
    val radio: Radio,
    val notificationsAllowed: Boolean,
    val batteryExempt: Boolean,
    val locationAllowed: Boolean,
    val position: Fix?,
    val microphoneAllowed: Boolean,
    val responderList: String?,
    val ai: AiState,
) {
    /** Things that stop this phone sending or relaying reliably. The rest are optional. */
    val toFix
        get() = listOf(
            radio.allowed,
            !radio.allowed || radio.status != RadioStatus.BLUETOOTH_OFF,
            notificationsAllowed,
            batteryExempt,
        ).count { !it }
}

class ReadyActions(
    val allowNearby: () -> Unit,
    val turnOnBluetooth: () -> Unit,
    val allowNotifications: () -> Unit,
    val exemptBattery: () -> Unit,
    val allowLocation: () -> Unit,
    val allowMicrophone: () -> Unit,
    val openSetup: () -> Unit,
)

/** The readiness check (requirement 6): each item says Ready, or what to do about it. */
@Composable
fun ReadyScreen(ready: Readiness, now: Long, actions: ReadyActions, onBack: () -> Unit) = Page(onBack = onBack) {
    Title(stringResource(R.string.ready_title))
    Quiet(stringResource(R.string.ready_explain))
    LanguageChoice()

    Section(stringResource(R.string.ready_needed))
    Item(
        stringResource(R.string.ready_nearby),
        stringResource(if (ready.radio.allowed) R.string.ready_ok else R.string.ready_nearby_why),
        ready.radio.allowed,
        stringResource(R.string.allow), actions.allowNearby,
    )
    if (ready.radio.allowed) {
        val on = ready.radio.status != RadioStatus.BLUETOOTH_OFF && ready.radio.status != RadioStatus.UNSUPPORTED
        Item(
            stringResource(R.string.ready_bluetooth),
            stringResource(
                when (ready.radio.status) {
                    RadioStatus.UNSUPPORTED -> R.string.radio_unsupported
                    RadioStatus.BLUETOOTH_OFF -> R.string.bluetooth_why
                    else -> R.string.ready_ok
                },
            ),
            on,
            stringResource(R.string.bluetooth_turn_on), actions.turnOnBluetooth.takeIf { ready.radio.status == RadioStatus.BLUETOOTH_OFF },
        )
    }
    Item(
        stringResource(R.string.ready_notifications),
        stringResource(if (ready.notificationsAllowed) R.string.ready_ok else R.string.ready_notifications_why),
        ready.notificationsAllowed,
        stringResource(R.string.allow), actions.allowNotifications,
    )
    Item(
        stringResource(R.string.ready_battery),
        stringResource(if (ready.batteryExempt) R.string.ready_ok else R.string.ready_battery_why),
        ready.batteryExempt,
        stringResource(R.string.allow), actions.exemptBattery,
    )

    Section(stringResource(R.string.ready_optional))
    Quiet(stringResource(R.string.ready_optional_explain))
    val sent = ready.position?.takeIf { ready.locationAllowed }
    Item(
        stringResource(R.string.ready_position),
        when {
            !ready.locationAllowed -> stringResource(R.string.ready_position_not_allowed)
            sent == null -> stringResource(R.string.ready_position_none)
            else -> stringResource(R.string.ready_position_saved, ago(sent.timeMillis.coerceAtMost(now), now))
        },
        sent != null && now - sent.timeMillis < 24 * 60 * 60_000L,
        stringResource(R.string.allow_location), actions.allowLocation.takeIf { !ready.locationAllowed },
    )
    Item(
        stringResource(R.string.ready_microphone),
        stringResource(if (ready.microphoneAllowed) R.string.ready_ok else R.string.ready_microphone_why),
        ready.microphoneAllowed,
        stringResource(R.string.allow), actions.allowMicrophone,
    )
    SpeechItem(actions.openSetup)
    Item(
        stringResource(R.string.list_title),
        ready.responderList ?: stringResource(R.string.ready_list_none),
        ready.responderList != null,
        stringResource(R.string.setup), actions.openSetup,
    )
    Item(
        stringResource(R.string.ai_title),
        stringResource(
            when (ready.ai) {
                AiState.NOT_IN_APP -> R.string.ai_not_in_app
                AiState.OFF -> R.string.ai_off
                AiState.FAILED -> R.string.ai_failed
                else -> R.string.ready_ok
            },
        ),
        ready.ai != AiState.NOT_IN_APP && ready.ai != AiState.OFF && ready.ai != AiState.FAILED,
        stringResource(R.string.setup), actions.openSetup.takeIf { ready.ai == AiState.OFF },
    )
}

@Composable
private fun SpeechItem(openSetup: () -> Unit) {
    val context = LocalContext.current
    val voice = remember { Voice(context) }
    var states by remember { mutableStateOf<Map<SpeechLanguage, PackState>?>(null) }
    LaunchedEffect(Unit) { states = SpeechLanguage.entries.associateWith { voice.packState(it) } }
    val ready = states?.filterValues { it == PackState.READY }?.keys.orEmpty()
    val names = ready.map { stringResource(it.label) }.joinToString()
    Item(
        stringResource(R.string.packs_title),
        when {
            states == null -> stringResource(R.string.ready_checking)
            ready.isEmpty() -> stringResource(R.string.ready_speech_none)
            else -> stringResource(R.string.ready_speech_some, names)
        },
        ready.isNotEmpty(),
        stringResource(R.string.setup), openSetup.takeIf { states != null && ready.size < SpeechLanguage.entries.size },
    )
}

/** One line: what it is, its state, and a button to fix it. */
@Composable
private fun Item(title: String, state: String, ok: Boolean, fixLabel: String, onFix: (() -> Unit)?) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(if (ok) R.string.ready_mark else R.string.fix_mark),
            color = if (ok) Good else Warning,
            style = MaterialTheme.typography.titleMedium,
        )
    }
    Text(state)
    if (!ok && onFix != null) OtherButton(fixLabel, onClick = onFix)
}

/** English or Hindi for this app only. Android 13 and later can switch it here; older phones follow the phone's language. */
@Composable
private fun LanguageChoice() {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 33) {
        Quiet(stringResource(R.string.language_follows_phone))
        return
    }
    val locales = context.getSystemService(LocaleManager::class.java)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.language_app))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("en" to "English", "hi" to "हिन्दी").forEach { (tag, name) ->
                OutlinedButton(
                    onClick = { locales.applicationLocales = LocaleList.forLanguageTags(tag) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(name, style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}
