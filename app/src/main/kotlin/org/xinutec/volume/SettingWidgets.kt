package org.xinutec.volume

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Whether the device whose controls these are is busy with a change. */
internal val LocalBusy = compositionLocalOf { false }

/**
 * What a control shows: what the device reports, except that a tap shows at once and
 * stays until the device has answered. Its answer then wins, so a refused change
 * springs back.
 */
@Composable
internal fun <T> rememberShown(reported: T): MutableState<T> {
    val busy = LocalBusy.current
    val shown = remember { mutableStateOf(reported) }
    LaunchedEffect(reported, busy) { if (!busy) shown.value = reported }
    return shown
}

/** The card everything sits on, a shade that keeps sliders and choices visible in both themes. */
@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )

/** A titled card of rows. */
@Composable
internal fun Group(title: String, rows: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp),
        )
        Panel { Column(Modifier.padding(vertical = 4.dp), content = rows) }
    }
}

/** A row on a [Group]'s card: a title, a line under it, and something at the end. */
@Composable
internal fun Line(
    title: String,
    under: String? = null,
    modifier: Modifier = Modifier,
    end: (@Composable () -> Unit)? = null,
) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = under?.let { { Text(it) } },
    trailingContent = end,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = modifier,
)

/** On or off. The whole row is the switch. */
@Composable
internal fun Toggle(
    title: String,
    on: Boolean,
    note: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    var shown by rememberShown(on)
    Line(
        title,
        note,
        Modifier.toggleable(shown, enabled = enabled, role = Role.Switch) {
            shown = it
            onChange(it)
        },
    ) { Switch(checked = shown, onCheckedChange = null, enabled = enabled) }
}

/** One of several: the row shows the choice, a tap lists the rest. [note] is read while choosing. */
@Composable
internal fun <T> Choice(
    title: String,
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    note: String? = null,
    onPick: (T) -> Unit,
) {
    var shown by rememberShown(chosen)
    var open by remember { mutableStateOf(false) }
    Line(title, label(shown), Modifier.clickable { open = true })
    if (open) {
        Picker(title, options, shown, label, note, onDismiss = { open = false }) {
            open = false
            shown = it
            onPick(it)
        }
    }
}

/** The list behind a [Choice], the current one marked if there is one. */
@Composable
internal fun <T> Picker(
    title: String,
    options: List<T>,
    chosen: T?,
    label: (T) -> String,
    note: String? = null,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
            if (note != null) Text(note, Modifier.padding(bottom = 8.dp))
            for (o in options) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(o == chosen, role = Role.RadioButton) { onPick(o) },
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = o == chosen, onClick = null)
                    Text(label(o), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

private val FIT = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp)

/** One of a few short choices, all in sight: the noise modes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Segments(
    options: List<T>,
    chosen: T?,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onPick: (T) -> Unit,
) {
    var shown by rememberShown(chosen)
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(
                selected = o == shown,
                onClick = {
                    shown = o
                    onPick(o)
                },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                // Four do not leave room for the tick that marks the choice, so the colour has to.
                icon = {},
                colors =
                    SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                // Shrinks before it cuts a mode's name short.
                label = { Text(label(o), maxLines = 1, autoSize = FIT) },
            )
        }
    }
}

/**
 * A slider on one line with its name and value. [onChange] follows the thumb; [onRelease]
 * runs once, for a device that takes a while per write. A range through zero fills from
 * the middle. [nudge] adds a button at each end, for a value a thumb cannot hit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Level(
    name: String,
    value: Int,
    range: IntRange,
    modifier: Modifier = Modifier,
    text: (Int) -> String = { "$it" },
    nudge: Boolean = false,
    onRelease: (Int) -> Unit = {},
    onChange: (Int) -> Unit = {},
) {
    var shown by rememberShown(value)
    val move = { to: Int ->
        if (to != shown && to in range) {
            shown = to
            onChange(to)
        }
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(room(76.dp)),
        )
        if (nudge) IconButton(onClick = { move(shown - 1) }) { Text("−") }
        Slider(
            value = shown.toFloat(),
            onValueChange = { move(it.roundToInt()) },
            onValueChangeFinished = { onRelease(shown) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            track = { if (range.first < 0) CentredTrack(it) else SliderDefaults.Track(it) },
            modifier = Modifier.weight(1f).semantics { contentDescription = name },
        )
        if (nudge) IconButton(onClick = { move(shown + 1) }) { Text("+") }
        Text(
            text(shown),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(room(44.dp)),
        )
    }
}

/** A width for text, which grows with the phone's text size. */
@Composable
private fun room(width: Dp) = width * LocalDensity.current.fontScale

/** A track filled from its middle, as a gain or a balance reads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CentredTrack(state: SliderState) {
    val fill = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.secondaryContainer
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val span = state.valueRange.endInclusive - state.valueRange.start
        val at = (state.value - state.valueRange.start) / span * size.width
        val round = CornerRadius(size.height / 2)
        drawRoundRect(rest, cornerRadius = round)
        drawRoundRect(
            fill,
            Offset(min(at, center.x), 0f),
            Size(abs(at - center.x), size.height),
            round,
        )
    }
}

/** One band of an equaliser, its gain in dB. */
internal data class Band(
    val name: String,
    val gain: Float,
)

/** A curve at a glance: a bar per band, up or down from the middle. */
@Composable
private fun Curve(bands: List<Band>, modifier: Modifier) {
    val colour = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val wide = min(size.width / (bands.size * 2 - 1), 8.dp.toPx())
        val step = (size.width - wide) / max(1, bands.size - 1)
        bands.forEachIndexed { i, b ->
            // A flat band is a dot, so the row reads as a curve and not as nothing.
            val tall = max(wide, abs(b.gain) / EQ_RANGE.last * size.height / 2 + wide / 2)
            val top = if (b.gain > 0) center.y + wide / 2 - tall else center.y - wide / 2
            drawRoundRect(colour, Offset(i * step, top), Size(wide, tall), CornerRadius(wide / 2))
        }
    }
}

/** The dB every equaliser here spans, by its own declaration or its app's axis. */
private val EQ_RANGE = -10..10

/** A titled sheet from the bottom of the screen, where the thumb is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
        )
        content()
    }
}

/**
 * An equaliser, whatever the device calls it: presets to try, and a curve to drag where
 * the device takes one. On a sheet that stays open, so the next preset is one tap away.
 */
@Composable
internal fun Equaliser(
    presets: List<String>,
    chosen: Int,
    onPreset: (Int) -> Unit,
    bands: List<Band> = emptyList(),
    onBands: ((List<Int>) -> Unit)? = null,
    note: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    var preset by rememberShown(chosen)
    var gains by rememberShown(bands.map { it.gain.roundToInt() })
    val curve = bands.isNotEmpty()
    Line(
        "Equaliser",
        presets.getOrNull(preset) ?: "Custom",
        Modifier.clickable { open = true },
        end = if (curve) ({ Curve(bands, Modifier.size(72.dp, 32.dp)) }) else null,
    )
    if (!open) return
    Sheet("Equaliser", onDismiss = { open = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FlowRow(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEachIndexed { i, name ->
                    FilterChip(
                        selected = i == preset,
                        onClick = {
                            preset = i
                            onPreset(i)
                        },
                        label = { Text(name) },
                    )
                }
            }
            if (note != null) {
                Text(
                    note,
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (onBands != null) {
                Column {
                    bands.forEachIndexed { i, b ->
                        Level(
                            b.name,
                            gains[i],
                            EQ_RANGE,
                            text = ::signed,
                            onRelease = { onBands(gains) },
                        ) { v -> gains = gains.toMutableList().also { it[i] = v } }
                    }
                }
            } else if (curve) {
                Curve(bands, Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween) {
                    Text(bands.first().name, style = MaterialTheme.typography.labelMedium)
                    Text(bands.last().name, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Asks before something that costs: [text] says what. Dismissing it is a no. */
@Composable
internal fun ConfirmDialog(
    title: String,
    text: String,
    yes: String,
    no: String = "Cancel",
    onNo: () -> Unit,
    onYes: () -> Unit,
) = AlertDialog(
    onDismissRequest = onNo,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onYes) { Text(yes) } },
    dismissButton = { TextButton(onClick = onNo) { Text(no) } },
)

/** [onYes], behind a question: call what this returns to ask it. */
@Composable
internal fun askFirst(title: String, text: String, yes: String, onYes: () -> Unit): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    if (asking) {
        ConfirmDialog(title, text, yes, onNo = { asking = false }) {
            asking = false
            onYes()
        }
    }
    return { asking = true }
}

/** Types a new name, starting from the current one: renaming is usually editing. */
@Composable
internal fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = { OutlinedTextField(text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank() && text.trim() != current,
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun signed(v: Int) = if (v > 0) "+$v" else "$v"

/** A band centre: `400 Hz`, `1 kHz`, `2.5 kHz`. Integer arithmetic. */
internal fun hz(v: Int): String =
    when {
        v < 1000 -> "$v Hz"
        v % 1000 == 0 -> "${v / 1000} kHz"
        else -> "${v / 1000}.${v % 1000 / 100} kHz"
    }

/** `HEAR_BATTERY_LEVEL` as a person would write it. */
internal fun words(name: String) =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
