package org.xinutec.volume

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BudBatteryRow
import org.xinutec.volume.protocol.CncRow
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.SettingGroup

/** The Mac's page, among pages named by device address. */
private const val MAC = "mac"

/** The phone's media volume in the phone's own steps, and what sets it. */
class Media(
    val step: Int,
    val steps: Int,
    val onChange: (Int) -> Unit,
)

/**
 * The list, or one device's page. What is being listened to comes first: headphones,
 * then the Mac's speakers.
 */
@Composable
fun VolumeScreen(
    screen: Screen,
    actions: SettingActions,
    media: Media,
    mac: ThothUi,
    macActions: ThothActions,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // The last card seen for the open page: some changes drop the link on purpose, and the
    // page should still be there when the headphones come back. Its settings go: nobody is
    // there to change them.
    var last by remember { mutableStateOf<DeviceCard?>(null) }
    val here = screen.cards.firstOrNull { it.address == open }
    LaunchedEffect(here) { if (here != null) last = here }
    val card =
        here
            ?: last?.takeIf { it.address == open }?.let {
                DeviceCard(
                    it.name,
                    it.address,
                    DeviceState.Idle,
                )
            }
    val back = { open = null }
    BackHandler(card != null || open == MAC) { back() }
    // Restored to a page whose headphones are not here: the list, and not that page by itself
    // when they turn up hours later.
    LaunchedEffect(screen) {
        if (card == null && open != MAC && screen.emptiness != Emptiness.LOOKING) open = null
    }

    val said = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    for (c in screen.cards) {
        key(c.address) {
            // What came of a change, wherever the page is scrolled to. In a scope of its own: the
            // next change clears the note, and must not take the words off the screen.
            LaunchedEffect(c.note) {
                c.note?.let {
                    scope.launch {
                        said.showSnackbar(
                            it,
                            duration = SnackbarDuration.Long,
                        )
                    }
                }
            }
            c.asking?.let { question ->
                ConfirmDialog(
                    c.name,
                    question,
                    yes = "Change it",
                    no = "Leave it",
                    onNo = { actions.answerButton(c.address, false) },
                ) { actions.answerButton(c.address, true) }
            }
        }
    }
    when {
        open == MAC -> MacPage(mac, macActions, back)
        card != null -> DevicePage(card, actions, said, back)
        else -> Home(screen, actions, media, mac, macActions, said) { open = it }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(
    screen: Screen,
    actions: SettingActions,
    media: Media,
    mac: ThothUi,
    macActions: ThothActions,
    said: SnackbarHostState,
    onOpen: (String) -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Volume") }) },
        snackbarHost = { SnackbarHost(said) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = actions::refresh,
            Modifier.padding(top = pad.calculateTopPadding()),
        ) {
            Rows(pad) {
                items(screen.cards, key = { it.address }) { card ->
                    HeadphoneCard(card, media.takeIf { screen.ownsMediaVolume(card) }, actions) {
                        onOpen(card.address)
                    }
                }
                item(key = MAC) { MacCard(mac, macActions) { onOpen(MAC) } }
                screen.emptiness?.let { item(key = "none") { NoHeadphones(it, actions::refresh) } }
            }
        }
    }
}

/** What scrolls: under the gesture bar, with room to end above it. */
@Composable
private fun Rows(pad: PaddingValues, content: LazyListScope.() -> Unit) =
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp + pad.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )

/** One pair on the list: charge, noise mode, and its volume when it is the one playing. */
@Composable
private fun HeadphoneCard(
    card: DeviceCard,
    media: Media?,
    actions: SettingActions,
    onOpen: () -> Unit,
) {
    val ready = card.state is DeviceState.Ready
    Panel {
        Line(
            card.name,
            status(card),
            if (ready) Modifier.clickable(onClick = onOpen) else Modifier,
        ) {
            when {
                ready -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Charge(card)
                        Icon(
                            painterResource(R.drawable.ic_settings),
                            "Settings",
                            Modifier.size(20.dp),
                        )
                    }
                }

                card.busy != null -> {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }

                card.state !is DeviceState.NoControl -> {
                    TextButton(
                        onClick = { actions.connect(card.address) },
                    ) { Text("Try again") }
                }
            }
        }
        CompositionLocalProvider(LocalBusy provides (card.busy != null)) {
            NoiseModes(card, actions, Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp))
        }
        if (media != null) {
            Level(
                "Volume",
                media.step,
                0..media.steps,
                text = { "${it * 100 / media.steps}%" },
                onChange = media.onChange,
            )
        }
    }
}

/** The noise modes: the device's own where it names them (the QC45), else the common ones. */
@Composable
private fun NoiseModes(card: DeviceCard, actions: SettingActions, modifier: Modifier = Modifier) {
    val own = card.settings?.get<CncRow>()?.cnc
    val state = card.state as? DeviceState.Ready ?: return
    if (own != null) {
        Segments(own.modes, own.current, { it.name }, modifier) {
            actions.setCncMode(card.address, it.slot)
        }
    } else if (state.modes.isNotEmpty()) {
        Segments(state.modes, state.mode, ::label, modifier) { actions.setMode(card.address, it) }
    }
}

/**
 * The line under a name: what is going on, what went wrong, or which model it is when
 * the name does not say. Nothing about a change on a working device, which would move
 * every control below it; [Charge] and the bar show that.
 */
private fun status(card: DeviceCard): String? =
    when (val s = card.state) {
        is DeviceState.Ready -> {
            when {
                card.busy == null && s.mode == null && s.modes.isNotEmpty() -> "Mode not known"
                says(card.name, s.model) || says(s.model, card.name) -> null
                else -> s.model
            }
        }

        DeviceState.Idle -> {
            card.busy ?: "Not connected"
        }

        is DeviceState.Unavailable -> {
            card.busy ?: s.why
        }

        is DeviceState.NoControl -> {
            s.why
        }
    }

/** Whether every word of [part] is in [whole], in any case and order. */
private fun says(whole: String, part: String) =
    whole.lowercase().split(' ').containsAll(part.lowercase().split(' '))

/** "80%", or each bud's when they report their own; a spinner while the device is busy. */
@Composable
private fun Charge(card: DeviceCard) {
    if (card.busy != null) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        return
    }
    val one = card.settings?.get<BatteryRow>()
    val buds = card.settings?.get<BudBatteryRow>()?.battery
    val cells = listOfNotNull(one?.battery, buds?.left, buds?.right)
    val low = cells.any { it.percent <= 20 && it.charging != true }
    val text =
        when {
            buds != null -> "L ${buds.left.percent}%  R ${buds.right.percent}%"

            one == null -> return

            one.battery.charging == true -> "Charging, ${one.battery.percent}%"

            // Two cups that disagree, and no telling which this is.
            one.cupsDiffer == true -> "about ${one.battery.percent}%"

            else -> "${one.battery.percent}%"
        }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.run { if (low) error else onSurfaceVariant },
    )
}

/** Everything one device has, by section. */
@Composable
private fun DevicePage(
    card: DeviceCard,
    actions: SettingActions,
    said: SnackbarHostState,
    onBack: () -> Unit,
) = Page(card.name, status(card), card.busy != null, onBack, actions::refresh, said, {
    Charge(card)
}) {
    val settings = card.settings
    val groups = settings?.rows.orEmpty().groupBy { it.kind.group }
    val modes = (card.state as? DeviceState.Ready)?.modes.orEmpty()
    for (g in SettingGroup.entries) {
        val rows = groups[g].orEmpty()
        val noise = g == SettingGroup.NOISE && modes.isNotEmpty()
        if (rows.isEmpty() && !noise) continue
        item(key = g) {
            Group(title(g)) {
                if (g ==
                    SettingGroup.NOISE
                ) {
                    NoiseModes(card, actions, Modifier.padding(16.dp, 12.dp))
                }
                for (row in rows) key(row.kind) { SettingRow(row, card, actions) }
            }
        }
    }
    if (card.state is DeviceState.Idle && card.busy == null) {
        item(key = "gone") {
            Text("This page comes back when they do.", Modifier.padding(horizontal = 16.dp))
        }
    }
    if (settings != null && !settings.any && card.busy == null) {
        item(key = "nothing") {
            Text(
                if (settings.attempted) {
                    "The headphones did not answer. Pull down to try again."
                } else {
                    "Nothing beyond noise control is known for this pair."
                },
                Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

/** A page with a way back, and a bar at the top while something is under way. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(
    title: String,
    under: String?,
    busy: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    said: SnackbarHostState = remember { SnackbarHostState() },
    end: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (under !=
                                null
                            ) {
                                Text(under, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                        ) { Icon(painterResource(R.drawable.ic_back), "Back") }
                    },
                    actions = { Box(Modifier.padding(end = 16.dp)) { end() } },
                )
                // Its height is kept while idle, so nothing below moves.
                Box(
                    Modifier.height(4.dp),
                ) { if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
        },
        snackbarHost = { SnackbarHost(said) },
    ) { pad ->
        CompositionLocalProvider(LocalBusy provides busy) {
            PullToRefreshBox(
                isRefreshing = false,
                onRefresh,
                Modifier.padding(top = pad.calculateTopPadding()),
            ) { Rows(pad, content) }
        }
    }
}

/** Why there are no headphones, with what can be done about it. */
@Composable
private fun NoHeadphones(why: Emptiness, onAllowed: () -> Unit) {
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAllowed() }
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (why == Emptiness.LOOKING) CircularProgressIndicator()
        Text(
            reason(why),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (why == Emptiness.NOT_PERMITTED) {
            TextButton(
                onClick = {
                    ask.launch(
                        arrayOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_SCAN,
                        ),
                    )
                },
            ) { Text("Allow") }
        }
    }
}

/** What an empty list means, in terms of what its owner can act on. */
fun reason(e: Emptiness): String =
    when (e) {
        Emptiness.LOOKING -> "Looking for your headphones"
        Emptiness.NO_ADAPTER -> "This phone has no Bluetooth."
        Emptiness.BLUETOOTH_OFF -> "Bluetooth is off."
        Emptiness.NOT_PERMITTED -> "Volume needs Bluetooth permission to see your headphones."
        Emptiness.NONE_BONDED -> "No headphones are paired with this phone yet."
        Emptiness.NONE_CONNECTED -> "No headphones on. Switch a pair on and it appears here."
        Emptiness.NONE_DRIVABLE -> "What is connected is not something this app can control."
    }

/** The word for each mode, short enough for four side by side. */
fun label(m: AncMode): String =
    when (m) {
        AncMode.OFF -> "Off"
        AncMode.ANC -> "ANC"
        AncMode.ANC_LOW -> "ANC low"
        AncMode.AMBIENT -> "Ambient"
        AncMode.TALK_THRU -> "TalkThru"
    }
