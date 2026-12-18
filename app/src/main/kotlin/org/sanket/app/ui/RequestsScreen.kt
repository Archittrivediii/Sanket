package org.sanket.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.sanket.app.R
import org.sanket.app.relay.Request
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Urgency
import org.sanket.core.responder.Incident
import org.sanket.core.responder.Team

/** The responder list (R8). Open it only on responder and coordinator phones (R13). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RequestsScreen(
    requests: List<Request>,
    team: Team,
    canReply: Boolean,
    now: Long,
    onTeam: (Team) -> Unit,
    onReply: (Incident, AckStatus) -> Unit,
    onBack: () -> Unit,
) = Page(onBack = onBack) {
    val shown = requests.filter { team.wants(it.incident.sos) }
    Title(stringResource(team.label))
    Quiet(pluralStringResource(R.plurals.open_count, shown.count { !it.isResolved }, shown.count { !it.isResolved }))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Team.entries.forEach { choice ->
            FilterChip(
                selected = choice == team,
                onClick = { onTeam(choice) },
                label = { Text(stringResource(choice.label)) },
            )
        }
    }
    if (!canReply) Text(stringResource(R.string.requests_cannot_reply), color = Warning)
    if (requests.isEmpty()) Quiet(stringResource(R.string.requests_none))
    shown.forEach { RequestCard(it, canReply, now, onReply) }
    val hidden = requests.size - shown.size
    if (hidden > 0) {
        OtherButton(pluralStringResource(R.plurals.requests_hidden, hidden, hidden)) { onTeam(Team.ALL) }
    }
}

@Composable
private fun RequestCard(request: Request, canReply: Boolean, now: Long, onReply: (Incident, AckStatus) -> Unit) = Panel {
    val incident = request.incident
    val sos = incident.sos
    val chosen = sos.needs.map { stringResource(it.label) } + sos.flags.map { stringResource(it.label) }
    Text(
        "${stringResource(incident.urgency.label).uppercase()}  ${chosen.ifEmpty { listOf(stringResource(R.string.no_needs)) }.joinToString(" + ")}",
        color = if (incident.urgency >= Urgency.HIGH) Warning else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium,
    )
    if (sos.needs != setOf(org.sanket.core.protocol.Need.REPORTS_SAFE)) {
        Text(
            stringResource(
                R.string.request_people,
                sos.affected?.let { count(it) } ?: stringResource(R.string.not_sure),
                count(sos.injured),
                floorName(sos.floor),
            ),
        )
    }
    if (incident.place.isNotEmpty()) Text(incident.place)
    Quiet(
        "${ago(incident.firstHeard, now)}, " +
            pluralStringResource(R.plurals.hops, sos.hops.taken, sos.hops.taken),
    )
    if (incident.conflicting) Text(stringResource(R.string.request_conflicting), color = Warning)
    request.replies.forEach { reply ->
        val isMine = request.mine != null && reply.ack.keyId == request.mine.keyId
        Quiet(if (isMine) stringResource(reply.ack.status.saidByMe) else stringResource(reply.ack.status.saidBy, reply.responder))
    }
    val mine = request.mine
    if (mine != null && mine.revision < sos.revision) Text(stringResource(R.string.request_updated), color = Warning)
    if (!canReply) return@Panel
    val next = when (mine?.status) {
        null, AckStatus.SEEN, AckStatus.CANNOT_TAKE -> listOf(AckStatus.ACCEPTED to R.string.accept, AckStatus.CANNOT_TAKE to R.string.reject)
        AckStatus.ACCEPTED -> listOf(AckStatus.ON_THE_WAY to R.string.on_the_way, AckStatus.CANNOT_TAKE to R.string.reject)
        AckStatus.ON_THE_WAY -> listOf(AckStatus.RESOLVED to R.string.resolved, AckStatus.CANNOT_TAKE to R.string.reject)
        AckStatus.RESOLVED -> emptyList()
    }.let { buttons -> if (mine?.status == AckStatus.CANNOT_TAKE) buttons.take(1) else buttons }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        next.forEach { (status, label) ->
            OtherButton(stringResource(label), Modifier.weight(1f)) { onReply(incident, status) }
        }
    }
}

private val Team.label
    get() = when (this) {
        Team.ALL -> R.string.team_all
        Team.RESCUE -> R.string.team_rescue
        Team.MEDICAL -> R.string.team_medical
        Team.WATER -> R.string.team_water
        Team.FOOD -> R.string.team_food
        Team.SHELTER -> R.string.team_shelter
    }

private val Urgency.label
    get() = when (this) {
        Urgency.CRITICAL -> R.string.urgency_critical
        Urgency.HIGH -> R.string.urgency_high
        Urgency.MODERATE -> R.string.urgency_moderate
        Urgency.LOW -> R.string.urgency_low
    }

private val AckStatus.saidByMe
    get() = when (this) {
        AckStatus.SEEN -> R.string.me_seen
        AckStatus.ACCEPTED -> R.string.me_accepted
        AckStatus.ON_THE_WAY -> R.string.me_on_the_way
        AckStatus.RESOLVED -> R.string.me_resolved
        AckStatus.CANNOT_TAKE -> R.string.me_cannot_take
    }

private val AckStatus.saidBy
    get() = when (this) {
        AckStatus.SEEN -> R.string.reply_seen
        AckStatus.ACCEPTED -> R.string.reply_accepted
        AckStatus.ON_THE_WAY -> R.string.reply_on_the_way
        AckStatus.RESOLVED -> R.string.reply_resolved
        AckStatus.CANNOT_TAKE -> R.string.said_cannot_take
    }
