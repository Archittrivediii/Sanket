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
import org.sanket.core.Direction
import org.sanket.core.Fix
import org.sanket.core.Positions
import org.sanket.core.protocol.Accuracy
import org.sanket.core.protocol.AckStatus
import org.sanket.core.protocol.Age
import org.sanket.core.protocol.Location
import java.util.Locale
import kotlin.math.roundToInt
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
    myPosition: Fix? = null,
    onMap: (Double, Double) -> Unit = { _, _ -> },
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
    shown.forEach { RequestCard(it, canReply, now, onReply, myPosition, onMap) }
    val hidden = requests.size - shown.size
    if (hidden > 0) {
        OtherButton(pluralStringResource(R.plurals.requests_hidden, hidden, hidden)) { onTeam(Team.ALL) }
    }
}

@Composable
private fun RequestCard(
    request: Request,
    canReply: Boolean,
    now: Long,
    onReply: (Incident, AckStatus) -> Unit,
    myPosition: Fix?,
    onMap: (Double, Double) -> Unit,
) = Panel {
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
    PositionOf(sos.location, myPosition, onMap)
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

/** Where the SOS says it is, how old and rough that position was when sent, and how far it is from here. */
@Composable
private fun PositionOf(location: Location?, myPosition: Fix?, onMap: (Double, Double) -> Unit) {
    if (location == null) {
        Quiet(stringResource(R.string.position_none_sent))
        return
    }
    Text(
        stringResource(
            R.string.position_sent,
            "%.5f, %.5f".format(Locale.ROOT, location.latitude, location.longitude),
            stringResource(location.age.label),
            stringResource(location.accuracy.label),
        ),
    )
    myPosition?.let { me ->
        val metres = Positions.distanceMetres(me.latitude, me.longitude, location.latitude, location.longitude)
        val direction = stringResource(Positions.direction(me.latitude, me.longitude, location.latitude, location.longitude).label)
        Quiet(
            if (metres < 1000) stringResource(R.string.position_distance_m, ((metres / 10).roundToInt() * 10), direction)
            else stringResource(R.string.position_distance_km, metres / 1000, direction),
        )
    }
    OtherButton(stringResource(R.string.open_map)) { onMap(location.latitude, location.longitude) }
}

private val Age.label
    get() = when (this) {
        Age.UNDER_5_MIN -> R.string.age_5_min
        Age.UNDER_30_MIN -> R.string.age_30_min
        Age.UNDER_2_H -> R.string.age_2_h
        Age.UNDER_6_H -> R.string.age_6_h
        Age.UNDER_24_H -> R.string.age_24_h
        Age.UNDER_3_DAYS -> R.string.age_3_days
        Age.THREE_DAYS_OR_MORE -> R.string.age_older
        Age.UNKNOWN -> R.string.age_unknown
    }

private val Accuracy.label
    get() = when (this) {
        Accuracy.UP_TO_10_M -> R.string.accuracy_10_m
        Accuracy.UP_TO_30_M -> R.string.accuracy_30_m
        Accuracy.UP_TO_100_M -> R.string.accuracy_100_m
        Accuracy.UP_TO_500_M -> R.string.accuracy_500_m
        Accuracy.UP_TO_2_KM -> R.string.accuracy_2_km
        Accuracy.OVER_2_KM -> R.string.accuracy_over_2_km
        Accuracy.UNKNOWN -> R.string.accuracy_unknown
    }

private val Direction.label
    get() = when (this) {
        Direction.N -> R.string.dir_n
        Direction.NE -> R.string.dir_ne
        Direction.E -> R.string.dir_e
        Direction.SE -> R.string.dir_se
        Direction.S -> R.string.dir_s
        Direction.SW -> R.string.dir_sw
        Direction.W -> R.string.dir_w
        Direction.NW -> R.string.dir_nw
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
