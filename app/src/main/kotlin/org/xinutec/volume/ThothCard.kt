package org.xinutec.volume

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.ThothCabinet
import org.xinutec.volume.protocol.ThothPair
import org.xinutec.volume.protocol.ThothReach
import org.xinutec.volume.protocol.ThothScreen
import org.xinutec.volume.protocol.balancePercent
import org.xinutec.volume.protocol.note
import org.xinutec.volume.protocol.percent
import org.xinutec.volume.protocol.reachable
import org.xinutec.volume.protocol.volumePercent

/** What the Mac card can ask for; [VolumeActivity] implements it over the controller. */
interface ThothActions {
    fun setLeft(uid: String)

    fun setRight(uid: String)

    fun setStereo(on: Boolean)

    fun setVolume(percent: Int)

    fun setBalance(percent: Int)

    /** Asks the Mac again now. */
    fun refresh()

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
    private var balance by mutableStateOf<Int?>(null)
    private val levels = mutableStateMapOf<String, Int>()

    /**
     * Takes a snapshot from the controller. Local values are replaced only when the
     * server's have changed, so an equal poll leaves an adjustment alone.
     */
    fun adopt(next: ThothScreen) {
        if (next.pair != screen.pair) {
            volume = null
            balance = null
        }
        if (next.cabinets != screen.cabinets) levels.clear()
        screen = next
    }

    val shownVolume: Int
        get() = volume ?: screen.pair?.volumePercent ?: 0

    val shownBalance: Int
        get() = balance ?: screen.pair?.balancePercent ?: 0

    fun shown(cabinet: ThothCabinet): Int = levels[cabinet.host] ?: cabinet.percent

    fun onVolume(percent: Int, actions: ThothActions) {
        volume = percent
        actions.setVolume(percent)
    }

    fun onBalance(percent: Int, actions: ThothActions) {
        balance = percent
        actions.setBalance(percent)
    }

    fun onCabinet(cabinet: ThothCabinet, percent: Int, actions: ThothActions) {
        levels[cabinet.host] = percent
        actions.setCabinet(cabinet.host, percent)
    }

    /** A pair is answering, so there is something for the volume keys to move. */
    val drivesVolumeKeys: Boolean
        get() = screen.reach == ThothReach.LIVE && screen.pair != null

    /**
     * A volume key: +/-2%. Key repeat plus the controller's 80 ms coalescing give
     * hold-to-ramp with one request per 80 ms.
     */
    fun step(direction: Int, actions: ThothActions) {
        val next = (shownVolume + 2 * direction).coerceIn(0, 100)
        if (next != shownVolume) onVolume(next, actions)
    }
}

private const val NAME = "Audio Home"

/** The Mac's speakers: their volume, and one line when the Mac is not there. */
@Composable
internal fun MacCard(ui: ThothUi, actions: ThothActions, onOpen: () -> Unit) {
    val screen = ui.screen
    Panel {
        Line(NAME, screen.refusal ?: screen.trouble, Modifier.clickable(onClick = onOpen)) {
            Icon(painterResource(R.drawable.ic_settings), "Settings", Modifier.size(20.dp))
        }
        if (screen.trouble == null) Volume(ui, actions)
    }
}

@Composable
private fun Volume(ui: ThothUi, actions: ThothActions) =
    Level(
        "Volume",
        ui.shownVolume,
        0..100,
        text = { "$it%" },
    ) { ui.onVolume(it, actions) }

/** The stereo pair, the microphone and the arcade cabinets; or where to look for the Mac. */
@Composable
internal fun MacPage(ui: ThothUi, actions: ThothActions, onBack: () -> Unit) {
    val screen = ui.screen
    Page(
        NAME,
        screen.refusal ?: screen.trouble,
        screen.reach == ThothReach.LOOKING,
        onBack,
        actions::refresh,
    ) {
        val pair = screen.pair
        if (screen.trouble != null || pair == null) {
            item { Group("Where the Mac is") { Address(screen.host, actions::setHost) } }
            return@Page
        }
        item { Group("Speakers") { Speakers(ui, pair, actions) } }
        val input = screen.input
        if (input != null) {
            item {
                Group("Microphone") {
                    val name = { uid: String? ->
                        input.devices.firstOrNull { it.uid == uid }?.name
                            ?: "None"
                    }
                    Choice("Input", input.devices.map { it.uid }, input.current, name) {
                        if (it != null) actions.chooseInput(it)
                    }
                    // macOS moves the input to whatever connects, a speaker's hands-free mic included.
                    Toggle("Keep it", input.pinned != null, "Put back when macOS switches it") {
                        actions.pinInput(it)
                    }
                }
            }
        }
        if (screen.cabinets.isNotEmpty()) {
            item {
                Group("Arcade cabinets") {
                    val (there, gone) = screen.cabinets.partition { it.reachable }
                    for (c in there) {
                        Level(c.host, ui.shown(c), 0..100, text = { "$it%" }) {
                            ui.onCabinet(c, it, actions)
                        }
                        c.note?.let { Line(it) }
                    }
                    // Named, not left out: a missing one would read as unknown to the app.
                    for ((why, cabinets) in gone.groupBy { it.note.orEmpty() }) {
                        Line(cabinets.joinToString { it.host }, why)
                    }
                }
            }
        }
    }
}

@Composable
private fun Speakers(ui: ThothUi, pair: ThothPair, actions: ThothActions) {
    val outputs = ui.screen.outputs
    val name = { uid: String? -> outputs.firstOrNull { it.uid == uid }?.name ?: "None" }
    Volume(ui, actions)
    Level(
        "Balance",
        ui.shownBalance,
        -100..100,
        text = { if (it == 0) "0" else "${kotlin.math.abs(it)} ${if (it < 0) "L" else "R"}" },
        // The useful range is a few percent around the middle, too fine for a thumb.
        nudge = true,
    ) { ui.onBalance(it, actions) }
    Toggle("Stereo", pair.stereo, if (pair.stereo) null else "Both speakers play everything") {
        actions.setStereo(it)
    }
    Choice("Left", outputs.map { it.uid }, pair.left, name) { if (it != null) actions.setLeft(it) }
    Choice("Right", outputs.map { it.uid }, pair.right, name) {
        if (it !=
            null
        ) {
            actions.setRight(it)
        }
    }
    Line(
        "Re-sync the speakers",
        "If one lags behind the other",
        Modifier.clickable(onClick = actions::recalibrate),
    )
}

@Composable
private fun Address(host: String, onLook: (String) -> Unit) {
    var typed by remember(host) { mutableStateOf(host) }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true)
        TextButton(onClick = { onLook(typed) }) { Text("Look") }
    }
}
