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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.sanket.app.relay.FrameRow
import org.sanket.app.relay.OwnReport
import org.sanket.app.relay.compose
import org.sanket.app.relay.hold
import org.sanket.app.relay.ownReports
import org.sanket.core.SosDraft

sealed interface Screen {
    data object Home : Screen
    data object Type : Screen

    /** [updating] is the incident being edited, or null for a new SOS. */
    data class Confirm(val updating: Int?) : Screen
    data class Status(val incidentId: Int) : Screen
}

/** Everything this phone holds, as the survivor screens need it. Never the contents of other people's SOS. */
class Saved(val own: List<OwnReport> = emptyList(), val others: List<FrameRow> = emptyList())

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SanketApp
    val node = app.node

    val saved: StateFlow<Saved> = node.frames
        .map { rows -> Saved(ownReports(rows), rows.filter { !it.own }) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Saved())

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var typed by mutableStateOf("")
    var draft by mutableStateOf(SosDraft())
    private var understood: String? = null

    fun startTyping() {
        typed = ""
        draft = SosDraft()
        understood = null
        screen = Screen.Type
    }

    /** Reads the text again only if it changed, so going back and forth keeps the person's edits. */
    fun confirmTyped() {
        if (typed != understood) draft = SosDraft.from(typed).copy(place = draft.place)
        understood = typed
        screen = Screen.Confirm(updating = null)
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
    }

    /** Works with Bluetooth off or not allowed: the SOS is saved and goes out once the radio can send. */
    private fun send(draft: SosDraft, updating: Int?) {
        val outgoing = compose(draft, saved.value.own, updating, System.currentTimeMillis())
        app.scope.launch { node.send(outgoing.messages) }
        openStatus(outgoing.incidentId)
    }

    fun back() {
        screen = when (val from = screen) {
            is Screen.Confirm -> if (from.updating == null) Screen.Type else Screen.Status(from.updating)
            else -> Screen.Home
        }
    }
}
