package org.xinutec.volume

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.NoteKind
import org.xinutec.volume.protocol.Screen
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeScreen(
    screen: Screen,
    onConnect: (String) -> Unit,
    onSet: (String, AncMode) -> Unit,
    actions: SettingActions,
    thoth: ThothUi,
    thothActions: ThothActions,
) {
    // Which sections are open lives here, above the Scaffold and outside the
    // LazyColumn item: a card's item leaves the list when its device disconnects (a
    // committed CUSTOM-button change drops the link on purpose), taking any `remember`
    // with it. Only state out here survives the device going and coming back.
    val openSections = rememberSaveable { mutableStateListOf<String>() }
    Scaffold(topBar = { TopAppBar(title = { Text("Volume") }) }) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "thoth") { ThothCard(thoth, thothActions, openSections) }
            val why = screen.emptiness
            if (why != null) {
                item(key = "no-headphones") { NoHeadphones(why) }
            } else {
                items(screen.cards, key = { it.address }) { card ->
                    // The screen decides whether a slider belongs here: it depends on the card and
                    // on
                    // where audio is going ([Screen.ownsMediaVolume]).
                    DeviceRow(
                        card,
                        screen.ownsMediaVolume(card),
                        onConnect,
                        onSet,
                        actions,
                        openSections,
                    )
                }
            }
        }
    }
}

/**
 * Why there are no headphone cards. A row, not the whole screen: the Mac card
 * above it is most useful in exactly this state.
 */
@Composable
private fun NoHeadphones(why: Emptiness) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (why == Emptiness.LOOKING) {
            CircularProgressIndicator(Modifier.padding(bottom = 16.dp))
        }
        // `textAlign` too: the Text fills the width, so the Column's alignment alone
        // leaves it left-aligned.
        Text(
            reason(why),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DeviceRow(
    card: DeviceCard,
    ownsMediaVolume: Boolean,
    onConnect: (String) -> Unit,
    onSet: (String, AncMode) -> Unit,
    actions: SettingActions,
    openSections: MutableList<String>,
) {
    // Held by the caller: this card leaves the list when its device disconnects.
    val expanded = card.address in openSections
    // The device is asking: the XM4 will not commit a key-assign change until
    // answered, and yes drops the audio link, so the owner decides ([DeviceCard.asking]).
    var confirmOff by remember(card.address) { mutableStateOf(false) }
    if (confirmOff) {
        // Says the cost: the app cannot turn them back on.
        ConfirmDialog(
            "Switch off ${card.name}?",
            "They can only be switched back on by hand, on the headphones.",
            yes = "Switch off",
            no = "Cancel",
            onNo = { confirmOff = false },
        ) {
            confirmOff = false
            actions.powerOff(card.address)
        }
    }
    card.asking?.let { question ->
        ConfirmDialog(
            card.name,
            question,
            yes = "Change it",
            no = "Leave it",
            onNo = { actions.answerButton(card.address, false) },
        ) { actions.answerButton(card.address, true) }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The bonded name, which may be anything; the identified model goes underneath
            // so the owner can still tell which pair this is.
            Text(
                card.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StateLine(card.state, ownsMediaVolume)

            val modes = card.offer
            if (modes.isNotEmpty()) {
                // Wraps rather than scrolls: four chips (with TalkThru) do not fit a narrow phone,
                // and a sideways-scrolling row hides modes.
                val current = (card.state as? DeviceState.Ready)?.mode
                Chips(modes, current, ::label, rowGap = 8.dp) { onSet(card.address, it) }
                // No Connect for [DeviceState.NoControl]: the probe cannot succeed and would
                // write two Bose frames trying.
            } else if (card.state is DeviceState.Idle || card.state is DeviceState.Unavailable) {
                FilterChip(
                    selected = false,
                    onClick = { onConnect(card.address) },
                    label = { Text("Connect") },
                )
            }

            // Settings need an open link; [DeviceState.linkOpen] defines it (including Busy).
            // The section renders from [DeviceCard.settings], which survives Busy, so mid-write
            // it shows the pre-write values (the new ones are unknown until the refresh) and
            // the card keeps its height.
            val open = card.state.linkOpen
            if (open) {
                TextButton(
                    onClick = {
                        // Opening the section is all this does; the effect below starts the read.
                        // Starting
                        // it here too ran every read twice.
                        if (expanded) {
                            openSections -= card.address
                        } else {
                            openSections += card.address
                        }
                    },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(if (expanded) "Hide settings" else "Settings")
                }
                if (expanded) {
                    // The only trigger for the settings read. Keyed on `settings == null`, so a
                    // completed read stops it and a failed one does not loop.
                    LaunchedEffect(card.address, card.settings == null) {
                        if (card.settings == null) actions.loadSettings(card.address)
                    }
                    // Dimmed while busy: the spinner is at the top of the card and the tapped row
                    // may
                    // be far below it. Without this a two-second write looks like nothing happened.
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier =
                            Modifier.alpha(if (card.state is DeviceState.Busy) 0.4f else 1f),
                    ) {
                        SettingsSection(card.address, card.name, card.settings, actions) {
                            confirmOff = true
                        }
                    }
                }
            }
        }
    }
}

/** What the device is doing, or why nothing can be done with it. */
@Composable
private fun StateLine(state: DeviceState, ownsMediaVolume: Boolean) {
    when (val s = state) {
        is DeviceState.Idle -> {
            Text(
                "Not connected",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is DeviceState.Busy -> {
            // The spinner is sized to the text line. A default CircularProgressIndicator
            // (40.dp) made this row ~24.dp taller when busy, pushing every control down
            // (73 px on a Pixel 9), so a second tap landed where a chip had been. Whatever
            // this branch draws must match the Ready branch's first line in height.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                )
                Text(s.what, style = MaterialTheme.typography.bodySmall)
            }
        }

        is DeviceState.Unavailable -> {
            Text(
                s.why,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        is DeviceState.NoControl -> {
            // Not the error colour: a fact about the device, not a failed attempt.
            Text(
                s.why,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // A device with no control channel that is not the audio output has no volume
            // to
            // move; see `Screen.ownsMediaVolume`.
            if (ownsMediaVolume) {
                MediaVolumeRow()
            }
        }

        is DeviceState.Ready -> {
            Text(
                s.model,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Only shown when something is off; the selected chip already shows success.
            s.note?.let {
                Text(
                    it.text,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        when (it.kind) {
                            NoteKind.PROBLEM -> MaterialTheme.colorScheme.error
                            NoteKind.CAUTION -> MaterialTheme.colorScheme.tertiary
                        },
                )
            }
        }
    }
}

/**
 * A volume slider for a device the app cannot talk to. Moves the phone's media
 * volume, which for an absolute-volume sink is the device's own; re-read on every
 * recomposition because the headset's buttons move it too.
 */
@Composable
private fun MediaVolumeRow() {
    val context = LocalContext.current
    val steps = remember { MediaVolume.steps(context) }
    var percent by remember { mutableIntStateOf(MediaVolume.percent(context) ?: 0) }
    if (steps <= 0) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Volume",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(0.3f),
        )
        Slider(
            value = percent.toFloat(),
            onValueChange = {
                MediaVolume.set(context, it.roundToInt())
                percent = MediaVolume.percent(context) ?: it.roundToInt()
            },
            // Continuous, though the stream is stepped: `steps` would draw 25 ticks. The value
            // is re-read after each write, so it settles on a real step.
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text("$percent%", style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * What an empty list means. Each case names what the owner can act on: the radio,
 * the permission, or the switch on the headphones.
 */
fun reason(e: Emptiness): String =
    when (e) {
        Emptiness.LOOKING -> "Looking for your headphones…"
        Emptiness.NO_ADAPTER -> "This phone has no Bluetooth."
        Emptiness.BLUETOOTH_OFF -> "Bluetooth is off."
        Emptiness.NOT_PERMITTED -> "Volume needs Bluetooth permission to see your headphones."
        Emptiness.NONE_BONDED -> "No headphones paired with this phone yet."
        Emptiness.NONE_CONNECTED -> "No headphones switched on. Turn a pair on and it appears here."
        Emptiness.NONE_DRIVABLE -> "What is connected is not something this app can drive."
    }

/** The vendors' words for each mode. Public because `:protocol` decides when to say them. */
fun label(m: AncMode): String =
    when (m) {
        AncMode.OFF -> "Off"

        AncMode.ANC -> "Noise cancelling"

        // Bose Connect's word for the QC35's weaker cancelling; nothing is passed through
        // (AncMode.ANC_LOW).
        AncMode.ANC_LOW -> "Low"

        AncMode.AMBIENT -> "Ambient"

        AncMode.TALK_THRU -> "TalkThru"
    }
