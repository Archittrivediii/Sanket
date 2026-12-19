package org.sanket.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.sanket.app.relay.FrameRow
import org.sanket.app.relay.OwnReport
import org.sanket.app.relay.compose
import org.sanket.app.relay.hold
import org.sanket.app.relay.ownReports
import org.sanket.app.trust.nowMinutes
import org.sanket.app.relay.nextSequence
import org.sanket.app.voice.SpeechLanguage
import org.sanket.core.SosDraft
import org.sanket.core.ai.Suggestions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import android.util.Log
import org.sanket.core.protocol.Ack
import org.sanket.core.protocol.AckStatus
import org.sanket.core.responder.Incident
import org.sanket.core.responder.Team
import org.sanket.core.trust.AddResult
import org.sanket.core.trust.ListChoice
import org.sanket.core.trust.QrText
import org.sanket.core.trust.ResponderCard

sealed interface Screen {
    data object Home : Screen
    data object Type : Screen
    data object Speak : Screen

    /** [updating] is the incident being edited, or null for a new SOS. */
    data class Confirm(val updating: Int?) : Screen
    data class Status(val incidentId: Int) : Screen
    data object Setup : Screen
    data object Ready : Screen
    data object Requests : Screen
    data class Scan(val purpose: ScanPurpose) : Screen

    /** [text] is the QR code's contents. */
    data class ShowCode(val text: String, val kind: CodeKind) : Screen
}

enum class ScanPurpose { LIST, RESPONDER, COORDINATOR }

enum class CodeKind { MY_CARD, LIST }

/** The result of the last scan, shown on the setup screen. [text] is a plurals resource when [count] is set. */
class SetupMessage(val text: Int, val count: Int? = null, val good: Boolean = true)

/** Everything this phone holds, as the survivor screens need it. Never the contents of other people's SOS. */
class Saved(
    val own: List<OwnReport> = emptyList(),
    val others: List<FrameRow> = emptyList(),
    val all: List<FrameRow> = emptyList(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SanketApp
    val node = app.node
    private val preferences = application.getSharedPreferences("choices", 0)
    val trust = app.trust

    val saved: StateFlow<Saved> = combine(node.frames, trust.state) { rows, trusted ->
        Saved(ownReports(rows, trusted.list, nowMinutes()), rows.filter { !it.own }, rows)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Saved())

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var typed by mutableStateOf("")
    var draft by mutableStateOf(SosDraft())
    private var understood: String? = null

    var speechLanguage by mutableStateOf(
        SpeechLanguage.entries.getOrElse(preferences.getInt("speech", 0)) { SpeechLanguage.HINDI },
    )
        private set

    fun chooseSpeech(language: SpeechLanguage) {
        speechLanguage = language
        preferences.edit().putInt("speech", language.ordinal).apply()
    }

    fun startSpeaking() {
        assistant.warmUp()
        position.refresh()
        draft = SosDraft()
        understood = null
        screen = Screen.Speak
    }

    /** Spoken words go through the same rules as typed ones, then to the confirm screen. */
    fun heard(text: String) {
        typed = text
        confirmTyped()
    }

    fun startTyping() {
        assistant.warmUp()
        position.refresh()
        typed = ""
        draft = SosDraft()
        understood = null
        screen = Screen.Type
    }

    /** Reads the text again only if it changed, so going back and forth keeps the person's edits. */
    fun confirmTyped() {
        if (typed != understood) {
            draft = SosDraft.from(typed).copy(place = draft.place)
            askAssistant(typed, draft)
        }
        understood = typed
        screen = Screen.Confirm(updating = null)
    }

    val assistant = app.assistant
    val position = app.position

    /** Additions the model suggests. The person must tap each one; nothing is added on its own. */
    var suggestions by mutableStateOf(Suggestions())
        private set
    var thinking by mutableStateOf(false)
        private set
    private var asking: Job? = null

    private fun askAssistant(text: String, rules: SosDraft) {
        asking?.cancel()
        suggestions = Suggestions()
        asking = viewModelScope.launch {
            thinking = true
            try {
                // The rules have already filled the form, so a slow, missing or broken model changes nothing.
                assistant.suggest(text)?.let { suggestions = Suggestions.from(rules, it, text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Sanket", "AI suggestion failed", e)
            } finally {
                thinking = false
            }
        }
    }

    fun acceptSuggestion(accept: (Suggestions, SosDraft) -> SosDraft) {
        draft = accept(suggestions, draft)
    }

    private fun leaveSosScreens() {
        asking?.cancel()
        suggestions = Suggestions()
        assistant.release()
    }

    fun openStatus(incidentId: Int) {
        screen = Screen.Status(incidentId)
    }

    fun edit(report: OwnReport) {
        draft = report.draft
        screen = Screen.Confirm(report.sos.incidentId)
    }

    fun sendDraft(updating: Int?) = send(draft, updating)

    fun sendSafe(incidentId: Int) = send(SosDraft.SAFE, incidentId)

    fun sendHeld() {
        val held = hold(saved.value.own, System.currentTimeMillis())
        if (held.draft != null) send(held.draft, held.updating) else held.updating?.let(::openStatus)
        position.refresh() // for any later update; this SOS has already gone with what was saved
    }

    /** Works with Bluetooth off or not allowed: the SOS is saved and goes out once the radio can send. */
    private fun send(draft: SosDraft, updating: Int?) {
        val now = System.currentTimeMillis()
        // Whatever position is saved now. The SOS never waits for GPS. If the person has since refused
        // location, the saved position is not sent either: the screen promises that (found 19 December).
        val location = if (position.isAllowed) position.fix.value?.location(now) else null
        val outgoing = compose(draft, saved.value.own, updating, now, location = location)
        app.scope.launch { node.send(outgoing.messages) }
        leaveSosScreens()
        openStatus(outgoing.incidentId)
    }

    /** Which requests this responder looks at. A view filter only. */
    var team by mutableStateOf(Team.entries.getOrElse(preferences.getInt("team", 0)) { Team.ALL })
        private set

    fun chooseTeam(chosen: Team) {
        team = chosen
        preferences.edit().putInt("team", chosen.ordinal).apply()
    }

    /** R13: only enrolled responders and coordinators may see other people's SOS details. */
    fun maySeeRequests(): Boolean {
        val now = nowMinutes()
        return trust.state.value.let { it.isResponder(now) || it.isCoordinator(now) }
    }

    fun openRequests() {
        if (maySeeRequests()) screen = Screen.Requests
    }

    /** Signs a reply to the version this phone has. Only enrolled responders can. */
    fun reply(incident: Incident, status: AckStatus) {
        val trusted = trust.state.value
        val card = trusted.myCard ?: return
        if (!trusted.isResponder(nowMinutes())) return
        val seed = trust.mySeed() ?: return
        val sequence = nextSequence(saved.value.all, card.keyId)
        if (sequence > 0xFFFF) return
        val ack = Ack.sign(seed, incident.sos.incidentId, incident.sos.revision, status, sequence, nowMinutes())
        app.scope.launch {
            node.send(ack.toPieces())
            if (status == AckStatus.RESOLVED) node.resolved(ack)
        }
    }

    var setupMessage by mutableStateOf<SetupMessage?>(null)
        private set

    fun openReady() {
        screen = Screen.Ready
    }

    fun openSetup() {
        setupMessage = null
        screen = Screen.Setup
    }

    fun scan(purpose: ScanPurpose) {
        screen = Screen.Scan(purpose)
    }

    /** The camera reports the same code many times, so only the first one counts. */
    fun scanned(purpose: ScanPurpose, text: String) {
        if (screen != Screen.Scan(purpose)) return
        val bytes = QrText.decode(text)
        setupMessage = when (purpose) {
            ScanPurpose.LIST -> listMessage(bytes?.let(trust::loadList) ?: ListChoice.INVALID)
            ScanPurpose.RESPONDER -> {
                val card = bytes?.let(ResponderCard::decode)
                if (card == null) SetupMessage(R.string.scan_not_responder, good = false) else enrolMessage(trust.enrol(card))
            }
            ScanPurpose.COORDINATOR ->
                if (bytes != null && trust.becomeCoordinator(bytes)) SetupMessage(R.string.scan_coordinator_ok)
                else SetupMessage(R.string.scan_not_coordinator, good = false)
        }
        screen = Screen.Setup
    }

    private fun listMessage(choice: ListChoice) = when (choice) {
        ListChoice.LOADED -> SetupMessage(R.plurals.scan_list_loaded, trust.state.value.list?.responders?.size ?: 0)
        ListChoice.SAME -> SetupMessage(R.string.scan_list_same)
        ListChoice.OLDER -> SetupMessage(R.string.scan_list_older, good = false)
        ListChoice.EXPIRED -> SetupMessage(R.string.scan_list_expired, good = false)
        ListChoice.INVALID -> SetupMessage(R.string.scan_not_list, good = false)
    }

    private fun enrolMessage(result: AddResult) = when (result) {
        AddResult.ADDED -> SetupMessage(R.string.enrol_added)
        AddResult.ALREADY_ADDED -> SetupMessage(R.string.enrol_already)
        AddResult.SAME_KEY_ID -> SetupMessage(R.string.enrol_clash, good = false)
        AddResult.FULL -> SetupMessage(R.string.enrol_full, good = false)
    }

    /** Makes this phone's responder key the first time, then shows its card. */
    fun showMyCard(name: String) {
        val card = trust.setMyName(name) ?: return
        screen = Screen.ShowCode(QrText.encode(card.encode()), CodeKind.MY_CARD)
    }

    fun enrolThisPhone() {
        trust.state.value.myCard?.let { setupMessage = enrolMessage(trust.enrol(it)) }
    }

    fun remove(card: ResponderCard) {
        trust.remove(card)
        setupMessage = null
    }

    /** Signs the list now, so it always holds the latest responders. */
    fun showList() {
        val list = trust.signList() ?: return
        screen = Screen.ShowCode(QrText.encode(list.encode()), CodeKind.LIST)
    }

    fun back() {
        screen = when (val from = screen) {
            is Screen.Confirm -> if (from.updating == null) Screen.Type else Screen.Status(from.updating)
            is Screen.Scan, is Screen.ShowCode -> Screen.Setup
            else -> Screen.Home
        }
        if (screen == Screen.Home) leaveSosScreens()
    }
}
