package org.sanket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.sanket.app.R
import org.sanket.mesh.RadioStatus

internal val Good = Color(0xFF6FD695)
internal val Warning = Color(0xFFFFC857)

private val Colors = darkColorScheme(
    primary = Color(0xFFD32F2F), // only for sending an SOS
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFE9EDF0), // a chosen chip
    onSecondaryContainer = Color(0xFF14181B),
    background = Color(0xFF0E1113),
    onBackground = Color(0xFFF1F4F5),
    surface = Color(0xFF0E1113),
    onSurface = Color(0xFFF1F4F5),
    surfaceVariant = Color(0xFF1D2327),
    onSurfaceVariant = Color(0xFFB9C3C9),
    outline = Color(0xFF75828A),
    outlineVariant = Color(0xFF3A444A),
    surfaceContainerHigh = Color(0xFF1D2327),
)

@Composable
fun SanketTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors) {
    Surface(Modifier.fillMaxSize(), content = content)
}

/** @property allowed false if the Nearby devices permission is missing */
data class Radio(val status: RadioStatus, val allowed: Boolean) {
    val canSend get() = status == RadioStatus.LISTENING || status == RadioStatus.SCAN_FAILED
}

/** A scrolling page, with [bottom] always in view, even above the keyboard. */
@Composable
internal fun Page(
    onBack: (() -> Unit)? = null,
    bottom: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onBack != null) TextButton(onBack, Modifier.heightIn(min = 48.dp)) { Plain(stringResource(R.string.back)) }
        content()
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), content = bottom)
}

@Composable
internal fun Title(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

@Composable
internal fun Section(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** Red is kept for sending an SOS, so other buttons use the ordinary text colour. */
@Composable
private fun Plain(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurface)

@Composable
internal fun SendButton(label: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Text(label, style = MaterialTheme.typography.titleLarge)
    }

@Composable
internal fun NextButton(label: String, onClick: () -> Unit) = Button(
    onClick,
    Modifier.fillMaxWidth().heightIn(min = 64.dp),
    colors = ButtonDefaults.buttonColors(
        MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
    ),
) { Text(label, style = MaterialTheme.typography.titleLarge) }

@Composable
internal fun OtherButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp)) { Plain(label) }

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface),
) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp), content = content) }

@Composable
internal fun RadioLine(radio: Radio, extra: String?) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Box(Modifier.size(10.dp).background(if (radio.status == RadioStatus.LISTENING) Good else Warning, CircleShape))
    val text = stringResource(
        when {
            !radio.allowed -> R.string.radio_not_allowed
            radio.status == RadioStatus.LISTENING -> R.string.radio_on
            radio.status == RadioStatus.BLUETOOTH_OFF -> R.string.radio_off
            radio.status == RadioStatus.SCAN_FAILED -> R.string.radio_failed
            radio.status == RadioStatus.UNSUPPORTED -> R.string.radio_unsupported
            else -> R.string.radio_starting
        },
    )
    Text(text, Modifier.weight(1f))
    if (extra != null) Quiet(extra)
}

/** Says what stops the radio and offers the one button that fixes it. Empty when nothing is wrong. */
@Composable
fun RadioNotice(radio: Radio, mustUseSettings: Boolean, onAllow: () -> Unit, onBluetooth: () -> Unit) {
    if (!radio.allowed) {
        Panel {
            Text(stringResource(R.string.allow_why))
            OtherButton(stringResource(if (mustUseSettings) R.string.allow_in_settings else R.string.allow), onClick = onAllow)
        }
    } else if (radio.status == RadioStatus.BLUETOOTH_OFF) {
        Panel {
            Text(stringResource(R.string.bluetooth_why))
            OtherButton(stringResource(R.string.bluetooth_turn_on), onClick = onBluetooth)
        }
    }
}

@Composable
internal fun ago(then: Long, now: Long): String {
    val minutes = ((now - then) / 60_000).coerceAtLeast(0).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.just_now)
        minutes < 60 -> stringResource(R.string.minutes_ago, minutes)
        minutes < 48 * 60 -> stringResource(R.string.hours_ago, minutes / 60)
        else -> stringResource(R.string.days_ago, minutes / (24 * 60))
    }
}
