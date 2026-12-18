package org.sanket.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import org.sanket.app.R
import org.sanket.app.relay.OwnReport
import org.sanket.app.relay.VerifiedReply
import org.sanket.core.protocol.AckStatus

/** What is known about an SOS. Nothing here may claim more than this phone has evidence for. */
enum class SosStatus(@param:StringRes val title: Int, @param:StringRes val meaning: Int) {
    HELP_ON_THE_WAY(R.string.status_on_the_way, R.string.status_on_the_way_means),
    ACKNOWLEDGED(R.string.status_acknowledged, R.string.status_acknowledged_means),
    SENDING(R.string.status_sending, R.string.status_sending_means),
    RELAYED(R.string.status_relayed, R.string.status_relayed_means),
    NOT_SENDING(R.string.status_not_sending, R.string.status_not_sending_means),
    OVER(R.string.status_over, R.string.status_over_means),
}

/**
 * [report] is null for the moment between sending an SOS and saving it. Only verified replies count:
 * [OwnReport.replies] never holds any other kind.
 */
fun statusOf(report: OwnReport?, radio: Radio, now: Long) = when {
    report != null && report.replies.any { it.ack.status == AckStatus.ON_THE_WAY } -> SosStatus.HELP_ON_THE_WAY
    report != null && report.replies.isNotEmpty() -> SosStatus.ACKNOWLEDGED
    report != null && report.isOver(now) -> SosStatus.OVER
    report?.relayedAt != null -> SosStatus.RELAYED
    !radio.canSend -> SosStatus.NOT_SENDING
    else -> SosStatus.SENDING
}

@Composable
fun StatusScreen(
    report: OwnReport?,
    radio: Radio,
    notice: @Composable () -> Unit,
    now: Long,
    onUpdate: (OwnReport) -> Unit,
    onSafe: () -> Unit,
    onBack: () -> Unit,
) {
    var askingSafe by rememberSaveable { mutableStateOf(false) }
    Page(
        onBack = onBack,
        bottom = {
            if (report != null && !report.isSafe && !report.isOver(now)) {
                OtherButton(stringResource(R.string.update)) { onUpdate(report) }
                OtherButton(stringResource(R.string.i_am_safe)) { askingSafe = true }
            }
        },
    ) {
        val status = statusOf(report, radio, now)
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(
                stringResource(status.title),
                color = when (status) {
                    SosStatus.RELAYED, SosStatus.ACKNOWLEDGED, SosStatus.HELP_ON_THE_WAY -> Good
                    SosStatus.SENDING -> Color.Unspecified
                    SosStatus.NOT_SENDING, SosStatus.OVER -> Warning
                },
                style = MaterialTheme.typography.displaySmall,
            )
            Text(stringResource(status.meaning), style = MaterialTheme.typography.bodyLarge)
        }
        notice()
        if (report?.earlierRelayed == true) Text(stringResource(R.string.status_earlier_relayed))
        if (report != null && report.replies.isNotEmpty()) {
            Panel {
                Section(stringResource(R.string.replies))
                report.replies.forEach { Reply(it, report, now) }
            }
        }
        if (report?.hasUnverifiedReply == true) {
            Panel {
                Text(
                    stringResource(R.string.status_unverified_reply),
                    color = Warning, style = MaterialTheme.typography.titleMedium,
                )
                Text(stringResource(R.string.status_unverified_reply_means))
            }
        }
        Text(stringResource(R.string.status_advice), style = MaterialTheme.typography.titleMedium)
        if (report != null) Contents(report, now)
    }
    if (askingSafe) {
        AlertDialog(
            onDismissRequest = { askingSafe = false },
            title = { Text(stringResource(R.string.safe_question)) },
            text = { Text(stringResource(R.string.safe_explained)) },
            confirmButton = {
                TextButton({ askingSafe = false; onSafe() }) {
                    Text(stringResource(R.string.safe_send), color = MaterialTheme.colorScheme.onSurface)
                }
            },
            dismissButton = {
                TextButton({ askingSafe = false }) {
                    Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.onSurface)
                }
            },
        )
    }
}

@Composable
private fun Reply(reply: VerifiedReply, report: OwnReport, now: Long) {
    val said = when (reply.ack.status) {
        AckStatus.SEEN -> R.string.reply_seen
        AckStatus.ACCEPTED -> R.string.reply_accepted
        AckStatus.ON_THE_WAY -> R.string.reply_on_the_way
        AckStatus.RESOLVED -> R.string.reply_resolved
        AckStatus.CANNOT_TAKE -> R.string.reply_cannot_take
    }
    Text(stringResource(said, reply.responder), style = MaterialTheme.typography.titleMedium)
    if (reply.ack.revision < report.sos.revision) Quiet(stringResource(R.string.reply_earlier_version))
    Quiet(ago(reply.receivedAt, now))
}

@Composable
internal fun asksFor(report: OwnReport): String {
    val chosen = report.sos.needs.map { it.label } + report.sos.flags.map { it.label }
    return if (chosen.isEmpty()) stringResource(R.string.no_needs) else chosen.map { stringResource(it) }.joinToString(", ")
}

@Composable
private fun Contents(report: OwnReport, now: Long) = Panel {
    val sos = report.sos
    Section(stringResource(R.string.status_contents))
    Text(asksFor(report))
    if (!report.isSafe) {
        Detail(R.string.people, sos.affected?.let { count(it) } ?: stringResource(R.string.not_sure))
        Detail(R.string.injured, count(sos.injured))
        Detail(R.string.floor, floorName(sos.floor))
        if (report.place.isNotEmpty()) Detail(R.string.place, report.place)
    }
    Quiet(ago(report.sentAt, now))
}

@Composable
private fun Detail(@StringRes name: Int, value: String) = Text(stringResource(R.string.detail, stringResource(name), value))
