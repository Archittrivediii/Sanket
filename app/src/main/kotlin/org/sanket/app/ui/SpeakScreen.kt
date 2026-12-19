package org.sanket.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import android.content.res.Configuration
import java.util.Locale
import androidx.compose.ui.platform.LocalConfiguration
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.sanket.app.R
import org.sanket.app.voice.Heard
import org.sanket.app.voice.PackState
import org.sanket.app.voice.ReadAloud
import org.sanket.app.voice.SpeechLanguage
import org.sanket.app.voice.Voice
import org.sanket.app.voice.VoiceProblem
import org.sanket.core.SosDraft

/** Listens once, on the phone only. If voice fails for any reason, typing is one tap away. */
@Composable
fun SpeakScreen(
    language: SpeechLanguage,
    onLanguage: (SpeechLanguage) -> Unit,
    onHeard: (String) -> Unit,
    onType: () -> Unit,
    onBack: () -> Unit,
) = Page(onBack = onBack, bottom = { OtherButton(stringResource(R.string.type_instead), onClick = onType) }) {
    val context = LocalContext.current
    val voice = remember { Voice(context) }
    val heard by rememberUpdatedState(onHeard)
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { allowed = it }
    var attempt by remember { mutableIntStateOf(0) }
    var words by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<VoiceProblem?>(null) }

    Title(stringResource(R.string.speak_title))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpeechLanguage.entries.forEach { option ->
            FilterChip(
                selected = option == language,
                onClick = { onLanguage(option) },
                label = { Text(stringResource(option.label)) },
            )
        }
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.RECORD_AUDIO) }
    if (!allowed) {
        Text(stringResource(R.string.microphone_why))
        OtherButton(stringResource(R.string.allow)) { ask.launch(Manifest.permission.RECORD_AUDIO) }
        return@Page
    }
    LaunchedEffect(language, attempt) {
        words = ""
        problem = null
        voice.listen(language).collect { result ->
            when (result) {
                is Heard.Partial -> words = result.text
                is Heard.Final -> heard(result.text)
                is Heard.Failed -> problem = result.reason
            }
        }
    }
    val failed = problem
    if (failed == null) {
        Text(stringResource(R.string.speak_listening), color = Good, style = MaterialTheme.typography.headlineSmall)
        Quiet(stringResource(R.string.speak_hint))
    } else {
        Text(stringResource(failed.message), color = Warning, style = MaterialTheme.typography.titleMedium)
        if (failed != VoiceProblem.NOT_ON_THIS_PHONE) {
            OtherButton(stringResource(R.string.try_again)) { attempt++ }
        }
    }
    if (words.isNotEmpty()) {
        Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(words, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Speech packs, for the setup screen. The only network use the app allows is fetching these. */
@Composable
fun SpeechPacksPanel() = Panel {
    val context = LocalContext.current
    val voice = remember { Voice(context) }
    var check by remember { mutableIntStateOf(0) }
    var states by remember { mutableStateOf(emptyMap<SpeechLanguage, PackState>()) }
    LaunchedEffect(check) {
        states = SpeechLanguage.entries.associateWith { voice.packState(it) }
        delay(10_000) // a download in progress changes state without telling us
        check++
    }
    Section(stringResource(R.string.packs_title))
    Quiet(stringResource(R.string.packs_explain))
    SpeechLanguage.entries.forEach { language ->
        val state = states[language]
        val label = stringResource(language.label)
        Text(
            when (state) {
                null -> stringResource(R.string.pack_checking, label)
                PackState.READY -> stringResource(R.string.pack_ready, label)
                PackState.DOWNLOADING -> stringResource(R.string.pack_downloading, label)
                PackState.CAN_DOWNLOAD -> stringResource(R.string.pack_missing, label)
                PackState.NOT_AVAILABLE -> stringResource(R.string.pack_not_available, label)
                PackState.UNKNOWN -> stringResource(R.string.pack_unknown, label)
            },
            color = if (state == PackState.READY) Good else MaterialTheme.colorScheme.onSurface,
        )
        if (state == PackState.CAN_DOWNLOAD) {
            OtherButton(stringResource(R.string.pack_download, label)) {
                voice.download(language)
                check++
            }
        }
    }
}

/** A "Read aloud" button for the confirm screen, so someone who cannot read well can check it. */
@Composable
fun ReadAloudButton(draft: SosDraft) {
    val context = LocalContext.current
    val reader = remember { ReadAloud(context) }
    DisposableEffect(Unit) { onDispose { reader.close() } }
    val text = spoken(draft)
    // Read in the app's language. The English text is kept ready for a phone with no Hindi voice.
    val configuration = LocalConfiguration.current
    val hindi = configuration.locales[0].language == "hi"
    val englishConfiguration = remember(configuration) { Configuration(configuration).apply { setLocale(Locale.ENGLISH) } }
    val englishContext = remember(englishConfiguration) { context.createConfigurationContext(englishConfiguration) }
    var english = text
    CompositionLocalProvider(LocalContext provides englishContext, LocalConfiguration provides englishConfiguration) {
        english = spoken(draft)
    }
    var fellBack by remember { mutableStateOf(false) }
    OtherButton(stringResource(R.string.read_aloud)) {
        reader.say(text, Locale.forLanguageTag(if (hindi) "hi-IN" else "en-IN"), english) { fellBack = true }
    }
    if (fellBack) Quiet(stringResource(R.string.read_aloud_no_hindi))
}

@Composable
private fun spoken(draft: SosDraft): String {
    val chosen = draft.needs.map { stringResource(it.label) } + draft.flags.map { stringResource(it.label) }
    val parts = buildList {
        add(if (chosen.isEmpty()) stringResource(R.string.no_needs) else chosen.joinToString(", "))
        add(stringResource(R.string.detail, stringResource(R.string.people), draft.affected?.let { count(it) } ?: stringResource(R.string.not_sure)))
        add(stringResource(R.string.detail, stringResource(R.string.injured), count(draft.injured)))
        add(stringResource(R.string.detail, stringResource(R.string.floor), floorName(draft.floor)))
        if (draft.place.isNotBlank()) add(stringResource(R.string.detail, stringResource(R.string.place), draft.place.trim()))
    }
    return parts.joinToString(". ") + "."
}

internal val SpeechLanguage.label
    get() = when (this) {
        SpeechLanguage.HINDI -> R.string.language_hindi
        SpeechLanguage.ENGLISH -> R.string.language_english
    }

private val VoiceProblem.message
    get() = when (this) {
        VoiceProblem.NOT_ON_THIS_PHONE -> R.string.voice_not_on_phone
        VoiceProblem.PACK_MISSING -> R.string.voice_pack_missing
        VoiceProblem.NOTHING_HEARD -> R.string.voice_nothing_heard
        VoiceProblem.NO_PERMISSION -> R.string.voice_no_permission
        VoiceProblem.BUSY -> R.string.voice_busy
        VoiceProblem.OTHER -> R.string.voice_other
    }
