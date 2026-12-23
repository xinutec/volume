package org.xinutec.volume

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.EqSetting
import org.xinutec.volume.protocol.Gesture
import org.xinutec.volume.protocol.GestureAction
import org.xinutec.volume.protocol.JLabSafeHearing
import org.xinutec.volume.protocol.RefusalReason
import org.xinutec.volume.protocol.SonyEq
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.Writability
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One chip for each of [options], the [chosen] one marked. Wraps rather than scrolls: a
 * row that scrolls sideways hides choices. [rowGap] is what is added between wrapped
 * lines, over the space a chip's touch target already keeps.
 */
@Composable
internal fun <T> Chips(
    options: Iterable<T>,
    chosen: T?,
    label: (T) -> String,
    rowGap: Dp = 0.dp,
    onPick: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        for (o in options) {
            FilterChip(selected = o == chosen, onClick = { onPick(o) }, label = { Text(label(o)) })
        }
    }
}

/** Asks before something that costs: [text] says what. Dismissing it is a no. */
@Composable
internal fun ConfirmDialog(
    title: String,
    text: String,
    yes: String,
    no: String,
    destructive: Boolean = false,
    onNo: () -> Unit,
    onYes: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onYes) {
                Text(
                    yes,
                    color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(onClick = onNo) { Text(no) } },
    )
}

/**
 * One slider per equaliser level, labelled with its frequency.
 *
 * Six levels for five bands: the first is CLEAR BASS, which Sony's app draws as a
 * separate control. The labels are built with it prepended.
 *
 * A drag sends nothing until release: each write carries the whole curve and takes
 * about a second. [SonyEq.RANGE] is the vendor app's axis; no frame declares a
 * range.
 */
@Composable
internal fun EqBands(address: String, eq: EqSetting, bands: List<Int>, actions: SettingActions) {
    val names = listOf("clear bass") + bands.map(::hz)
    // Keyed on the setting: when a write lands or is contradicted, the device's value
    // replaces the dragged one.
    var dragged by remember(eq) { mutableStateOf<List<Int>?>(null) }
    val shown = dragged ?: eq.levels
    shown.forEachIndexed { i, level ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                names.getOrElse(i) { "band ${i + 1}" },
                modifier = Modifier.width(76.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Slider(
                value = level.toFloat(),
                onValueChange = { v ->
                    dragged = shown.toMutableList().also { it[i] = v.roundToInt() }
                },
                onValueChangeFinished = { dragged?.let { actions.setEqLevels(address, it) } },
                valueRange = SonyEq.RANGE.first.toFloat()..SonyEq.RANGE.last.toFloat(),
                // One stop per whole dB minus the two endpoints, which Slider counts separately.
                steps = SonyEq.RANGE.count() - 2,
                modifier = Modifier.weight(1f),
            )
            Text(
                signed(level),
                modifier = Modifier.width(36.dp),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.End,
            )
        }
    }
}

/** Names the direction, which the device's word "Default" hides. */
internal fun safeHearingLabel(l: JLabSafeHearing.Level): String =
    when (l) {
        JLabSafeHearing.Level.DEFAULT -> "default — no limit"
        JLabSafeHearing.Level.DB_95 -> "95 dB limit"
        JLabSafeHearing.Level.DB_85 -> "85 dB limit"
    }

@Composable
internal fun SettingLabel(title: String, value: String) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A switch, or the value with the reason there is no switch. */
@Composable
internal fun SettingRow(
    title: String,
    value: String,
    writable: Boolean,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    refusal: RefusalReason? = null,
    note: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // `weight(1f)`, or the label takes its full width and pushes the switch off screen.
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefusedNote(refusal)
            // Inside the row's Column: as a sibling it sat as close to the next setting's
            // title as to its own.
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (writable) {
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/**
 * A sentence under a reading saying what it does not cover. Styled like
 * [RefusedNote]: a limit, not an error.
 */
@Composable
internal fun Caveat(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Whether the row gets a control. */
internal val Writability.open get() = this == Writability.Writable

/** Why the row has no control, when the device refuses it. */
internal val Writability.refusal get() = (this as? Writability.Refused)?.reason

/** The one sentence that keeps a missing control from reading as a missing feature. */
@Composable
private fun RefusedNote(reason: RefusalReason?) {
    // Two sentences for two facts; see [RefusalReason].
    val text =
        when (reason) {
            RefusalReason.DEVICE -> {
                "this pair will not let anything change it — not even its own app"
            }

            RefusalReason.THIS_APP -> {
                "the headphones ignore this from us; their own app can still change it"
            }

            null -> {
                return
            }
        }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Bose Music's four buttons, with the values it sends. */
internal val BOSE_TONE =
    listOf(
        "Flat" to BoseBands(0, 0, 0),
        "Bass boost" to BoseBands(bass = 8, mid = 0, treble = 0),
        "Treble boost" to BoseBands(bass = 0, mid = 0, treble = 6),
    )

internal fun signed(v: Int) = if (v > 0) "+$v" else "$v"

/**
 * A gain as an equaliser draws it: `+4`, `-1.5`, `0`. No locale decimal comma, to
 * match the band labels (`2.5k`).
 */
internal fun db(v: Float): String {
    val whole = v.toInt()
    val text = if (v == whole.toFloat()) "$whole" else String.format(Locale.ROOT, "%.1f", v)
    return if (v > 0) "+$text" else text
}

/** A band centre as the vendor app labels it: `400`, `1k`, `2.5k`, `16k`. Integer arithmetic. */
internal fun hz(v: Int): String =
    when {
        v < 1000 -> "$v"
        v % 1000 == 0 -> "${v / 1000}k"
        else -> "${v / 1000}.${v % 1000 / 100}k"
    }

/** Bose's standby timer in the vendor's words; zero is "never". */
internal fun standbyLabel(minutes: Int) =
    when {
        minutes == 0 -> "never"
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} hr"
        else -> "$minutes min"
    }

/**
 * An idle timeout as the vendor app words it: "30 min", "1 hr", "2 hr". Other
 * values fall back to minutes, unrounded.
 */
internal fun idleLabel(minutes: Int) =
    if (minutes >= 60 && minutes % 60 == 0) "${minutes / 60} hr" else "$minutes min"

/**
 * Picks what a control does, from [GestureAction.offerable], never
 * [GestureAction.entries] (which includes the volume actions). "nothing" is
 * offered: clearing is safe, since a refusal clears anyway.
 */
@Composable
internal fun GesturePicker(
    gesture: Gesture,
    current: GestureAction?,
    onPick: (GestureAction) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(gesture.label) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // Says the cost; the vendor app never offers an action the device declines.
                Text(
                    "These headphones accept a different set for each control, and there " +
                        "is no way to ask which. A refused one is put back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                for (a in GestureAction.offerable) {
                    Text(
                        if (a == current) "${a.label}  ·  now" else a.label,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(a) }
                                // Roomier than the list: a mis-tap here writes to the headphones.
                                .padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun autoOffLabel(m: AutoOff) =
    when (m) {
        AutoOff.NEVER -> "Never"
        AutoOff.WHEN_REMOVED -> "When taken off"
    }

internal fun qualityLabel(m: SoundQuality) =
    when (m) {
        SoundQuality.QUALITY -> "Quality (LDAC)"
        SoundQuality.STABLE -> "Stable connection"
    }

/** `HEAR_BATTERY_LEVEL` is not a thing to show anyone. */
internal fun prettyAction(name: String) =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/**
 * Types a new name for the headphones. Starts with the current name (renaming is
 * usually editing); confirm is disabled for an empty name, which `BoseName.set`
 * would refuse.
 */
@Composable
internal fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("name") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank() && text.trim() != current,
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
