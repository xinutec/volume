package org.xinutec.volume

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.ThothCabinet
import org.xinutec.volume.protocol.ThothReach
import org.xinutec.volume.protocol.ThothScreen
import org.xinutec.volume.protocol.balancePercent
import org.xinutec.volume.protocol.note
import org.xinutec.volume.protocol.percent
import org.xinutec.volume.protocol.reachable
import org.xinutec.volume.protocol.volumePercent
import kotlin.math.roundToInt

/** What the Mac card can ask for; [VolumeActivity] implements it over the controller. */
interface ThothActions {
    fun setLeft(uid: String)

    fun setRight(uid: String)

    fun setStereo(on: Boolean)

    fun setVolume(percent: Int)

    fun setBalance(coarse: Int, fine: Int)

    fun recalibrate()

    fun chooseInput(uid: String)

    fun pinInput(on: Boolean)

    fun setCabinet(cabinet: String, percent: Int)

    fun setHost(host: String)
}

/**
 * What the Mac card shows, which can differ from what the Mac last said. The server's
 * readings come from the hardware a round trip later, so a slider bound to them would
 * spring back during a drag. The shown value is held here and replaced only when a poll
 * brings a different value, which happens after the drag settles (the controller does
 * not poll while an edit is pending, in flight, or under 2.5 s old).
 *
 * The hardware volume keys move this same value, so keys and slider never disagree.
 */
class ThothUi(
    host: String,
) {
    var screen by mutableStateOf(ThothScreen.looking(host))
        private set

    private var volume by mutableStateOf<Int?>(null)
    private var coarse by mutableStateOf<Int?>(null)
    private var fine by mutableStateOf(0)
    private val levels = mutableStateMapOf<String, Int>()

    /**
     * Takes a snapshot from the controller. Local values are replaced only when the
     * server's have changed, so an equal poll leaves an adjustment alone.
     */
    fun adopt(next: ThothScreen) {
        if (next.pair != screen.pair) {
            volume = null
            coarse = null
            fine = 0
        }
        if (next.cabinets != screen.cabinets) levels.clear()
        screen = next
    }

    val shownVolume: Int
        get() = volume ?: screen.pair?.volumePercent ?: 0

    val shownCoarse: Int
        get() = coarse ?: screen.pair?.balancePercent ?: 0

    val shownFine: Int
        get() = fine

    fun shown(cabinet: ThothCabinet): Int = levels[cabinet.host] ?: cabinet.percent

    fun onVolume(percent: Int, actions: ThothActions) {
        volume = percent
        actions.setVolume(percent)
    }

    fun onBalance(coarse: Int, fine: Int, actions: ThothActions) {
        this.coarse = coarse
        this.fine = fine
        actions.setBalance(coarse, fine)
    }

    fun onCabinet(cabinet: ThothCabinet, percent: Int, actions: ThothActions) {
        levels[cabinet.host] = percent
        actions.setCabinet(cabinet.host, percent)
    }

    /**
     * A pair is answering, so the volume keys drive it. Used by [step] and the key-up
     * handler alike: consuming a press but not its release shows the system volume panel.
     */
    val drivesVolumeKeys: Boolean
        get() = screen.reach == ThothReach.LIVE && screen.pair != null

    /**
     * A volume key: +/-2%. False when there is nothing to drive, so the key goes to the
     * system (off the home network). Key repeat plus the controller's 80 ms coalescing give
     * hold-to-ramp with one request per 80 ms.
     */
    fun step(direction: Int, actions: ThothActions): Boolean {
        if (!drivesVolumeKeys) return false
        val next = (shownVolume + 2 * direction).coerceIn(0, 100)
        if (next != shownVolume) onVolume(next, actions)
        // Consumed at the bound too, or the press would move the phone's media volume.
        return true
    }
}

/**
 * This card's entry in the screen's open-section list. A literal, since there is no
 * device address; sharing the list makes it behave like the headphone cards.
 */
private const val THOTH_SECTION = "thoth"

/**
 * The Mac's audio: the stereo pair, the microphone pin, and the arcade cabinets.
 *
 * First in the list: it is used while in the room with the speakers. Off the home
 * network it collapses to one line. Collapsed by default to the title and
 * [VolumeLevel]; the rest is behind the same `Settings` button the headphone cards use.
 * Decisions are in `:protocol` ([ThothScreen]).
 */
@Composable
fun ThothCard(ui: ThothUi, actions: ThothActions, openSections: MutableList<String>) {
    val screen = ui.screen
    val expanded = THOTH_SECTION in openSections
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Audio Home", style = MaterialTheme.typography.titleMedium)
                val pair = screen.pair
                if (pair != null) {
                    Text(
                        if (pair.active) "pair active" else "pair not set",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val trouble = screen.trouble
            if (trouble != null) {
                Trouble(screen, trouble, actions)
                return@Column
            }
            VolumeLevel(ui, actions)
            // The same button and words as a headphone card's section.
            TextButton(
                onClick = {
                    if (expanded) {
                        openSections -= THOTH_SECTION
                    } else {
                        openSections += THOTH_SECTION
                    }
                },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(if (expanded) "Hide settings" else "Settings")
            }
            if (expanded) {
                PairControls(ui, actions)
                MicControls(ui, actions)
                Cabinets(ui, actions)
            }
            screen.refusal?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/**
 * The card with nothing in it, plus the host field: shown only here, where the address
 * is the question.
 */
@Composable
private fun Trouble(screen: ThothScreen, trouble: String, actions: ThothActions) {
    Text(trouble, style = MaterialTheme.typography.bodyMedium)
    if (screen.reach != ThothReach.AWAY) return
    var typed by remember(screen.host) { mutableStateOf(screen.host) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Address") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { actions.setHost(typed) }) { Text("Look") }
    }
}

/** The Mac's volume: the control this card exists for, so it stays when collapsed. */
@Composable
private fun VolumeLevel(ui: ThothUi, actions: ThothActions) {
    ui.screen.pair ?: return
    Level(
        label = "Volume",
        percent = ui.shownVolume,
        max = 100,
        unit = "%",
    ) { ui.onVolume(it, actions) }
}

@Composable
private fun PairControls(ui: ThothUi, actions: ThothActions) {
    val screen = ui.screen
    val pair = screen.pair ?: return
    var picking by remember { mutableStateOf<Side?>(null) }
    val name = { uid: String? -> screen.outputs.firstOrNull { it.uid == uid }?.name ?: "—" }

    Picked("Left", name(pair.left)) { picking = Side.LEFT }
    Picked("Right", name(pair.right)) { picking = Side.RIGHT }
    Toggle(
        title = if (pair.stereo) "Stereo" else "Mono",
        value = if (pair.stereo) "split left / right" else "both play everything",
        checked = pair.stereo,
        onChange = actions::setStereo,
    )

    Text(
        "Balance",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 4.dp),
    )
    // Two controls: the useful range is a few percent around centre, too fine for one
    // ±100 slider.
    Level("Coarse", ui.shownCoarse, max = 100, min = -100) {
        ui.onBalance(it, ui.shownFine, actions)
    }
    Level("Fine", ui.shownFine, max = 20, min = -20) {
        ui.onBalance(ui.shownCoarse, it, actions)
    }
    TextButton(onClick = actions::recalibrate) { Text("Re-sync the two clocks") }

    picking?.let { side ->
        ThothPicker(
            title = if (side == Side.LEFT) "Left speaker" else "Right speaker",
            options = screen.outputs.map { it.uid to it.name },
            current = if (side == Side.LEFT) pair.left else pair.right,
            onPick = {
                if (side == Side.LEFT) actions.setLeft(it) else actions.setRight(it)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

private enum class Side { LEFT, RIGHT }

@Composable
private fun MicControls(ui: ThothUi, actions: ThothActions) {
    val input = ui.screen.input ?: return
    var picking by remember { mutableStateOf(false) }
    val name = input.devices.firstOrNull { it.uid == input.current }?.name ?: "—"
    Picked("Mic", name) { picking = true }
    Toggle(
        title = "Pinned",
        // Says what the pin does: macOS points the default input at whatever connects (a
        // Bluetooth speaker's hands-free mic), which sounds like a broken microphone.
        value =
            if (input.pinned == null) {
                "macOS picks the default input"
            } else {
                "put back whenever macOS switches it"
            },
        checked = input.pinned != null,
        onChange = actions::pinInput,
    )
    if (picking) {
        ThothPicker(
            title = "Default input",
            options = input.devices.map { it.uid to it.name },
            current = input.current,
            onPick = {
                actions.chooseInput(it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun Cabinets(ui: ThothUi, actions: ThothActions) {
    val cabinets = ui.screen.cabinets
    if (cabinets.isEmpty()) return
    Text(
        "Arcade cabinets",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 4.dp),
    )
    for (cabinet in cabinets) {
        if (cabinet.reachable) {
            Level(
                label = cabinet.host,
                percent = ui.shown(cabinet),
                max = 100,
                unit = "%",
                note = cabinet.note,
                emphasis = cabinet.note != null,
            ) { ui.onCabinet(cabinet, it, actions) }
        } else {
            // Listed, not omitted: an offline cabinet is a fact about it.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(cabinet.host, style = MaterialTheme.typography.bodyMedium)
                Text(
                    cabinet.note.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A label, its current choice, and a tap that opens the list. */
@Composable
private fun Picked(title: String, value: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun Toggle(title: String, value: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // `weight(1f)`, or the label takes its full width and pushes the switch off screen.
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * One slider with its number. [note] is a fact about the thing (a cabinet that is off,
 * or silent since boot), not about the slider.
 */
@Composable
private fun Level(
    label: String,
    percent: Int,
    max: Int,
    min: Int = 0,
    /** Empty for balance: a position between speakers, where "0%" would read as silence. */
    unit: String = "",
    note: String? = null,
    emphasis: Boolean = false,
    onChange: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(0.3f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // An empty range is not a slider: when the bound collapses to `min`, show the
            // number without a track (a `0f..0f` range would divide by zero).
            if (max > min) {
                Slider(
                    value = percent.toFloat(),
                    onValueChange = { onChange(it.roundToInt()) },
                    valueRange = min.toFloat()..max.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                "$percent$unit",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(0.22f),
            )
        }
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (emphasis) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        }
    }
}

/** The app's picker: a list of choices with the current one marked. */
@Composable
private fun ThothPicker(
    title: String,
    options: List<Pair<String, String>>,
    current: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (options.isEmpty()) {
                    Text("The Mac listed none.")
                }
                for ((uid, name) in options) {
                    Text(
                        if (uid == current) "$name  ·  now" else name,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(uid) }
                                .padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
