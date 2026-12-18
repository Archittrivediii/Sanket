package org.sanket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.sanket.app.R
import org.sanket.app.relay.OwnReport

private const val HOLD_MS = 2_000L

@Composable
fun HomeScreen(
    radio: Radio,
    notice: @Composable () -> Unit,
    phonesHeard: Int,
    own: List<OwnReport>,
    carrying: Int,
    now: Long,
    onHeld: () -> Unit,
    onType: () -> Unit,
    onSpeak: () -> Unit,
    onOpen: (OwnReport) -> Unit,
    onCall: () -> Unit,
    onSetup: () -> Unit,
    openRequests: Int?,
    onRequests: () -> Unit,
    toFix: Int = 0,
    onReady: () -> Unit = {},
) = Page(
    bottom = {
        if (openRequests != null) {
            NextButton(pluralStringResource(R.plurals.open_requests, openRequests, openRequests), onRequests)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OtherButton(stringResource(R.string.speak), Modifier.weight(1f), onSpeak)
            OtherButton(stringResource(R.string.type), Modifier.weight(1f), onType)
        }
        OtherButton(stringResource(R.string.call_112), onClick = onCall)
    },
) {
    RadioLine(
        radio,
        if (phonesHeard > 0) pluralStringResource(R.plurals.phones_heard, phonesHeard, phonesHeard) else null,
    )
    notice()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterHorizontally,
    ) {
        HoldToSend(onHeld)
        Quiet(stringResource(R.string.who_can_read))
    }
    own.forEach { report ->
        Panel {
            Text(
                stringResource(R.string.detail, stringResource(R.string.your_sos), asksFor(report)),
                style = MaterialTheme.typography.titleMedium,
            )
            Quiet("${stringResource(statusOf(report, radio, now).title)}, ${ago(report.sentAt, now)}")
            OtherButton(stringResource(R.string.open)) { onOpen(report) }
        }
    }
    if (carrying > 0) Quiet(pluralStringResource(R.plurals.carrying, carrying, carrying))
    TextButton(onReady, Modifier.heightIn(min = 48.dp)) {
        Text(
            if (toFix == 0) stringResource(R.string.ready_home_ok) else pluralStringResource(R.plurals.ready_home_fix, toFix, toFix),
            color = if (toFix == 0) MaterialTheme.colorScheme.onSurfaceVariant else Warning,
        )
    }
    TextButton(onSetup, Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.open_setup), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A finger that slides or shakes still counts as holding: only lifting it cancels. The wait uses a
 * timer, not an animation, because a phone with animations turned off would finish it at once.
 */
@Composable
private fun HoldToSend(onHeld: () -> Unit) {
    val send by rememberUpdatedState(onHeld)
    val haptics = LocalHapticFeedback.current
    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(holding) {
        progress = 0f
        if (!holding) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (progress < 1f) withFrameMillis { progress = ((it - start).toFloat() / HOLD_MS).coerceAtMost(1f) }
    }
    val label = stringResource(R.string.sos_button_label)
    val action = stringResource(R.string.sos_hold_action)

    Box(
        Modifier.size(216.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    holding = true
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    val released = withTimeoutOrNull(HOLD_MS) {
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                    holding = false
                    if (released == null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        send()
                    }
                }
            }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = label
                onLongClick(action) { send(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxSize(),
            color = Color.White,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            strokeWidth = 8.dp,
        )
        Box(
            Modifier.fillMaxSize().padding(16.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.sos), color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Black) }
    }
    Text(
        stringResource(if (holding) R.string.sos_keep_holding else R.string.sos_hold),
        style = MaterialTheme.typography.titleMedium,
    )
}
