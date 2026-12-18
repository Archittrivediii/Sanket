package org.sanket.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.sanket.app.R
import androidx.compose.material3.TextButton
import org.sanket.core.Fix
import org.sanket.core.SosDraft
import org.sanket.core.ai.Suggestions
import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need
import org.sanket.core.protocol.PlaceText
import org.sanket.core.protocol.Sos
import kotlin.math.roundToInt

@Composable
fun TypeScreen(text: String, onText: (String) -> Unit, onNext: () -> Unit, onBack: () -> Unit) = Page(
    onBack = onBack,
    bottom = { NextButton(stringResource(R.string.next), onNext) },
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Title(stringResource(R.string.type_title))
    OutlinedTextField(
        value = text,
        onValueChange = onText,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Quiet(stringResource(R.string.type_hint)) },
        minLines = 3,
        colors = fieldColors(),
    )
    Quiet(stringResource(R.string.type_help))
}

@Composable
fun ConfirmScreen(
    draft: SosDraft,
    isUpdate: Boolean,
    onChange: (SosDraft) -> Unit,
    onSend: () -> Unit,
    onBack: () -> Unit,
    position: Fix? = null,
    locationAllowed: Boolean = true,
    onAllowLocation: () -> Unit = {},
    suggestions: Suggestions = Suggestions(),
    thinking: Boolean = false,
    onAccept: ((Suggestions, SosDraft) -> SosDraft) -> Unit = {},
) = Page(
    onBack = onBack,
    bottom = {
        ReadAloudButton(draft)
        SendButton(stringResource(if (isUpdate) R.string.send_update else R.string.send_sos), onSend)
    },
) {
    Title(stringResource(if (isUpdate) R.string.confirm_update_title else R.string.confirm_title))
    if (!isUpdate) Quiet(stringResource(R.string.confirm_help))
    SuggestionPanel(draft, suggestions, thinking, onAccept)

    Section(stringResource(R.string.needs_title))
    // "I am safe" has its own button on the status screen. It is shown here only if the text said so.
    val needs = Need.entries.filter { it != Need.REPORTS_SAFE || it in draft.needs }
    Chips(needs, draft.needs, Need::label) { onChange(draft.copy(needs = it)) }

    Stepper(
        name = stringResource(R.string.people),
        value = draft.affected?.let { count(it) } ?: stringResource(R.string.not_sure),
        onLess = { onChange(draft.withAffected(draft.affected?.minus(1)?.takeIf { it >= maxOf(1, draft.injured) })) },
        onMore = { onChange(draft.withAffected((draft.affected ?: 0) + 1)) },
    )
    Stepper(
        name = stringResource(R.string.injured),
        value = count(draft.injured),
        onLess = { onChange(draft.withInjured(draft.injured - 1)) },
        onMore = { onChange(draft.withInjured(draft.injured + 1)) },
    )
    val floor = draft.floor?.takeIf { it != Sos.ROOF }
    Stepper(
        name = stringResource(R.string.floor),
        value = floorName(draft.floor),
        onLess = { onChange(draft.copy(floor = ((floor ?: 0) - 1).coerceAtLeast(-9))) },
        onMore = { onChange(draft.copy(floor = ((floor ?: -1) + 1).coerceAtMost(126))) },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(stringResource(R.string.roof), draft.floor == Sos.ROOF) {
            onChange(draft.copy(floor = if (draft.floor == Sos.ROOF) null else Sos.ROOF))
        }
        if (draft.floor != null) {
            Choice(stringResource(R.string.not_sure), false) { onChange(draft.copy(floor = null)) }
        }
    }

    OutlinedTextField(
        value = draft.place,
        onValueChange = { onChange(draft.copy(place = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.place)) },
        placeholder = { Quiet(stringResource(R.string.place_hint)) },
        supportingText = {
            val sent = PlaceText.limited(0, draft.place)?.text.orEmpty()
            if (sent != draft.place.trim()) Text(stringResource(R.string.place_shortened, sent), color = Warning)
        },
        maxLines = 3,
        colors = fieldColors(),
    )
    PositionLine(position, locationAllowed, onAllowLocation)

    Section(stringResource(R.string.flags_title))
    Chips(Flag.entries, draft.flags, Flag::label) { onChange(draft.copy(flags = it)) }
    Quiet(stringResource(R.string.who_can_read))
}

@Composable
private fun <T> Chips(all: List<T>, chosen: Set<T>, label: (T) -> Int, onChange: (Set<T>) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { item ->
            Choice(stringResource(label(item)), item in chosen) {
                onChange(if (item in chosen) chosen - item else chosen + item)
            }
        }
    }

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    modifier = Modifier.heightIn(min = 48.dp),
    label = { Text(if (selected) "✓ $label" else label, style = MaterialTheme.typography.bodyLarge) },
)

@Composable
private fun Stepper(name: String, value: String, onLess: () -> Unit, onMore: () -> Unit) = Row(
    Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    StepButton("−", stringResource(R.string.less, name), onLess)
    Text(value, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    StepButton("+", stringResource(R.string.more, name), onMore)
}

@Composable
private fun StepButton(sign: String, description: String, onClick: () -> Unit) =
    OutlinedIconButton(onClick, Modifier.size(56.dp).semantics { contentDescription = description }) {
        Text(sign, style = MaterialTheme.typography.headlineSmall)
    }

@Composable
private fun fieldColors() = MaterialTheme.colorScheme.let {
    OutlinedTextFieldDefaults.colors(
        focusedBorderColor = it.onSurface, focusedLabelColor = it.onSurface, cursorColor = it.onSurface,
    )
}

@Composable
internal fun count(people: Int) = if (people >= 15) stringResource(R.string.fifteen_or_more) else people.toString()

/** What position goes with the SOS. It is never needed to send. */
@Composable
private fun PositionLine(position: Fix?, allowed: Boolean, onAllow: () -> Unit) {
    val now = System.currentTimeMillis()
    val sent = position?.location(now)
    when {
        sent != null -> Text(
            stringResource(
                R.string.position_line,
                ago(position.timeMillis.coerceAtMost(now), now),
                position.accuracyMetres?.let { stringResource(R.string.about_metres, it.roundToInt()) }
                    ?: stringResource(R.string.accuracy_unknown),
            ),
        )
        allowed -> Quiet(stringResource(R.string.position_none))
        else -> {
            Quiet(stringResource(R.string.position_not_allowed))
            TextButton(onClick = onAllow) { Text(stringResource(R.string.allow_location)) }
        }
    }
}

/** AI suggestions, marked as such. Each is added only when tapped, and none can remove anything. */
@Composable
private fun SuggestionPanel(
    draft: SosDraft,
    suggestions: Suggestions,
    thinking: Boolean,
    onAccept: ((Suggestions, SosDraft) -> SosDraft) -> Unit,
) {
    val needs = suggestions.needs - draft.needs
    val flags = suggestions.flags - draft.flags
    val affected = suggestions.affected?.takeIf { draft.affected == null }
    val injured = suggestions.injured?.takeIf { draft.injured == 0 }
    val floor = suggestions.floor?.takeIf { draft.floor == null }
    val place = suggestions.place?.takeIf { draft.place.isBlank() }
    val any = needs.isNotEmpty() || flags.isNotEmpty() || affected != null || injured != null || floor != null || place != null
    if (thinking && !any) Quiet(stringResource(R.string.ai_thinking))
    if (!any) return
    Panel {
        Section(stringResource(R.string.ai_suggested))
        Quiet(stringResource(R.string.ai_suggested_help))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            needs.forEach { need -> Suggested(stringResource(need.label)) { onAccept { s, d -> s.acceptNeed(d, need) } } }
            flags.forEach { flag -> Suggested(stringResource(flag.label)) { onAccept { s, d -> s.acceptFlag(d, flag) } } }
            affected?.let { Suggested(stringResource(R.string.detail, stringResource(R.string.people), count(it))) { onAccept { s, d -> s.acceptAffected(d) } } }
            injured?.let { Suggested(stringResource(R.string.detail, stringResource(R.string.injured), count(it))) { onAccept { s, d -> s.acceptInjured(d) } } }
            floor?.let { Suggested(stringResource(R.string.detail, stringResource(R.string.floor), floorName(it))) { onAccept { s, d -> s.acceptFloor(d) } } }
            place?.let { Suggested(stringResource(R.string.detail, stringResource(R.string.place), it)) { onAccept { s, d -> s.acceptPlace(d) } } }
        }
    }
}

@Composable
private fun Suggested(label: String, onClick: () -> Unit) = FilterChip(
    selected = false,
    onClick = onClick,
    label = { Text("+ $label  (${stringResource(R.string.ai_mark)})", style = MaterialTheme.typography.bodyLarge) },
    modifier = Modifier.heightIn(min = 48.dp),
)

@Composable
internal fun floorName(floor: Int?) = when {
    floor == null -> stringResource(R.string.not_sure)
    floor == Sos.ROOF -> stringResource(R.string.roof)
    floor == 0 -> stringResource(R.string.ground)
    floor < 0 -> stringResource(R.string.basement, -floor)
    else -> floor.toString()
}

internal val Need.label
    get() = when (this) {
        Need.RESCUE -> R.string.need_rescue
        Need.MEDICAL -> R.string.need_medical
        Need.FOOD -> R.string.need_food
        Need.WATER -> R.string.need_water
        Need.SHELTER -> R.string.need_shelter
        Need.OTHER -> R.string.need_other
        Need.REPORTS_SAFE -> R.string.need_safe
    }

internal val Flag.label
    get() = when (this) {
        Flag.INSULIN -> R.string.flag_insulin
        Flag.OXYGEN -> R.string.flag_oxygen
        Flag.SEVERE_BLEEDING -> R.string.flag_bleeding
        Flag.PREGNANT -> R.string.flag_pregnant
        Flag.INFANT -> R.string.flag_infant
        Flag.ELDERLY -> R.string.flag_elderly
        Flag.MOBILITY -> R.string.flag_mobility
        Flag.BREATHING_OR_UNCONSCIOUS -> R.string.flag_breathing
    }
