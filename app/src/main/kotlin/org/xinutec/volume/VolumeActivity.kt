package org.xinutec.volume

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.core.content.IntentCompat
import org.xinutec.volume.protocol.AdvancedAncRow
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AuracastRow
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.AutoOffRow
import org.xinutec.volume.protocol.AutoPlayRow
import org.xinutec.volume.protocol.Balance
import org.xinutec.volume.protocol.BalanceRow
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BoseAddress
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseButtonRow
import org.xinutec.volume.protocol.BoseCncModes
import org.xinutec.volume.protocol.BosePromptName
import org.xinutec.volume.protocol.BoseStandbyTimer
import org.xinutec.volume.protocol.BoseVoicePromptLanguage
import org.xinutec.volume.protocol.Bud
import org.xinutec.volume.protocol.BudBatteryRow
import org.xinutec.volume.protocol.ChatDetail
import org.xinutec.volume.protocol.ChatDetailRow
import org.xinutec.volume.protocol.ChatSensitivity
import org.xinutec.volume.protocol.CncPersistenceRow
import org.xinutec.volume.protocol.CncRow
import org.xinutec.volume.protocol.CodecRow
import org.xinutec.volume.protocol.ConnectionsRow
import org.xinutec.volume.protocol.CurveEqRow
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.DseeRow
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.EqCurve
import org.xinutec.volume.protocol.EqSetting
import org.xinutec.volume.protocol.FindBudsRow
import org.xinutec.volume.protocol.FocusOnVoiceRow
import org.xinutec.volume.protocol.Gesture
import org.xinutec.volume.protocol.GestureAction
import org.xinutec.volume.protocol.GesturesRow
import org.xinutec.volume.protocol.IdleTimerRow
import org.xinutec.volume.protocol.JBL_CURVES
import org.xinutec.volume.protocol.JBL_EQ_PRESETS
import org.xinutec.volume.protocol.JBL_IDLE_MINUTES
import org.xinutec.volume.protocol.JLabCurve
import org.xinutec.volume.protocol.JLabEqRow
import org.xinutec.volume.protocol.JLabSafeHearing
import org.xinutec.volume.protocol.JLabTouch
import org.xinutec.volume.protocol.JLabTouchRow
import org.xinutec.volume.protocol.LeAudioRow
import org.xinutec.volume.protocol.LoudnessRow
import org.xinutec.volume.protocol.LowVolumeEqRow
import org.xinutec.volume.protocol.ModeOutTime
import org.xinutec.volume.protocol.MultipointRow
import org.xinutec.volume.protocol.NameRow
import org.xinutec.volume.protocol.NoteKind
import org.xinutec.volume.protocol.PairPatch
import org.xinutec.volume.protocol.PauseOnRemovalRow
import org.xinutec.volume.protocol.PowerOffRow
import org.xinutec.volume.protocol.PresetEqRow
import org.xinutec.volume.protocol.PsapRow
import org.xinutec.volume.protocol.RefusalReason
import org.xinutec.volume.protocol.SafeHearingRow
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.SelfVoiceRow
import org.xinutec.volume.protocol.Setting
import org.xinutec.volume.protocol.Settings
import org.xinutec.volume.protocol.SidetoneLevel
import org.xinutec.volume.protocol.SmartAv
import org.xinutec.volume.protocol.SmartAvRow
import org.xinutec.volume.protocol.SmartTalk
import org.xinutec.volume.protocol.SmartTalkRow
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SonyButtonRow
import org.xinutec.volume.protocol.SonyEq
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.SoundQualityRow
import org.xinutec.volume.protocol.Spatial
import org.xinutec.volume.protocol.SpatialRow
import org.xinutec.volume.protocol.SpeakToChatRow
import org.xinutec.volume.protocol.StandbyRow
import org.xinutec.volume.protocol.TalkTimeout
import org.xinutec.volume.protocol.TimedOff
import org.xinutec.volume.protocol.ToneRow
import org.xinutec.volume.protocol.TouchPanelRow
import org.xinutec.volume.protocol.VoiceAware
import org.xinutec.volume.protocol.VoiceAwareRow
import org.xinutec.volume.protocol.VoiceGuidanceRow
import org.xinutec.volume.protocol.VoiceLevel
import org.xinutec.volume.protocol.VoicePromptsRow
import org.xinutec.volume.protocol.VolumeLimitRow
import org.xinutec.volume.protocol.Writability
import org.xinutec.volume.protocol.balanceOf
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The app: every bonded, drivable headphone and its ANC. Separate from
 * [MainActivity], the probe, which shares `:protocol` and the transports and can
 * investigate devices this screen cannot drive.
 *
 * This renders [Screen] and decides nothing: which sentence a device gets is
 * worked out and tested in `:protocol`.
 */
class VolumeActivity : ComponentActivity() {
    private var screen by mutableStateOf(Screen(emptyList(), Emptiness.LOOKING))
    private lateinit var control: DeviceController

    // The Mac's audio, over the LAN, on its own controller and thread: one LE scan can
    // hold the headphones' executor for 25 seconds.
    private lateinit var thoth: ThothController
    private lateinit var thothUi: ThothUi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        control =
            DeviceController(this, adapter) { next ->
                runOnUiThread { screen = next }
            }
        thoth = ThothController(this) { next -> runOnUiThread { thothUi.adopt(next) } }
        thothUi = ThothUi(thoth.host)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                VolumeScreen(
                    screen = screen,
                    onConnect = control::connect,
                    onSet = control::set,
                    actions = control,
                    thoth = thothUi,
                    thothActions = thothActions,
                )
            }
        }
        control.refresh()
    }

    /**
     * Follows the radio while on screen, so cards come and go with connections.
     * Registered here, not in [onCreate], so a backgrounded app opens no sockets.
     */
    override fun onStart() {
        super.onStart()
        val filter =
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                // The profile events matter; ACL alone is not enough. Presence is read from the
                // A2DP and headset proxies, which update after the link comes up
                // (`docs/liveness.md`):
                //
                //   53.768  ACL_CONNECTED           -> proxies say connected=0
                //   54.992  profile state changed   -> proxies say connected=1
                //
                // An ACL-only listener asks 1.24 s too early and no later event corrects it. On
                // disconnect the profile events lead ACL by 414 ms. A pair already connected at
                // launch broadcasts nothing; `onStart`'s refresh covers that.
                // `adb logcat -s VolumeLive` shows the sequence.
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            }
        registerReceiver(links, filter)
        // The audio framework's event, not a Bluetooth one: A2DP connects before the output
        // list changes, so the new output card learns it here (`DeviceController.outputsChanged`).
        getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(outputs, null)
        control.refresh()
        thoth.start()
    }

    /**
     * Off screen: stops following the radio and closes the channels. Otherwise a
     * backgrounded app holds a control link to every pair until Android destroys the
     * activity. The cards stay; coming back reopens the links.
     */
    override fun onStop() {
        super.onStop()
        runCatching { unregisterReceiver(links) }
        runCatching {
            getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(outputs)
        }
        control.release()
        thoth.stop()
    }

    /**
     * The volume keys drive the Mac's speakers, not the phone's media volume, but only
     * while the Mac answers: off the home network they go to the system.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val direction =
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> 1
                KeyEvent.KEYCODE_VOLUME_DOWN -> -1
                else -> return super.onKeyDown(keyCode, event)
            }
        return thothUi.step(direction, thothActions) || super.onKeyDown(keyCode, event)
    }

    /** The release must be consumed too, or the system shows its volume panel after every step. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val ours = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (ours && thothUi.drivesVolumeKeys) return true
        return super.onKeyUp(keyCode, event)
    }

    /** The Mac card's actions; everything that blocks is [ThothController]'s. */
    private val thothActions =
        object : ThothActions {
            override fun setLeft(uid: String) = thoth.push(PairPatch(left = uid))

            override fun setRight(uid: String) = thoth.push(PairPatch(right = uid))

            override fun setStereo(on: Boolean) = thoth.push(PairPatch(stereo = on))

            override fun setVolume(percent: Int) = thoth.push(PairPatch(volume = percent / 100.0))

            override fun setBalance(coarse: Int, fine: Int) =
                thoth.push(PairPatch(balance = balanceOf(coarse, fine)))

            override fun recalibrate() = thoth.recalibrate()

            override fun chooseInput(uid: String) = thoth.chooseInput(uid)

            override fun pinInput(on: Boolean) = thoth.pinInput(on)

            override fun setCabinet(cabinet: String, percent: Int) =
                thoth.pushCabinet(cabinet, percent / 100.0)

            override fun setHost(host: String) = thoth.setHost(host)
        }

    /**
     * The audio outputs changed, so which card owns the media volume may have too. A
     * pair disconnecting promotes another output, which gets no Bluetooth broadcast of
     * its own.
     */
    private val outputs =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) =
                control.outputsChanged()

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) =
                control.outputsChanged()
        }

    private val links =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val device =
                    IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                // Logged with what the proxies then said, to show whether ACL alone would have
                // found it.
                Log.i(LIVE, "broadcast: ${intent.action?.substringAfterLast('.')}")
                // A profile change does not invalidate an open session; only ACL drops one.
                val acl = intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED
                control.onLinkChanged(device?.address ?: return, dropSession = acl)
            }
        }

    override fun onDestroy() {
        super.onDestroy()
        control.closeAll()
    }
}

/**
 * What the settings section can ask for. [DeviceController] implements it; a
 * preview can pass an empty one.
 */
interface SettingActions {
    fun loadSettings(address: String)

    fun setEqPreset(address: String, preset: Int)

    /**
     * Sets the bands of the selected preset. All six go every time: the frame has no field
     * selector.
     */
    fun setEqLevels(address: String, levels: List<Int>)

    fun setTone(address: String, bands: BoseBands)

    fun setMultipoint(address: String, on: Boolean)

    fun setAutoOff(address: String, mode: AutoOff)

    /** Only the switch changes; the timeout is sent back as read. */
    fun setTimedOff(address: String, v: TimedOff)

    /** Bose's standby timer in minutes; `0` is "never". */
    fun setStandby(address: String, minutes: Int)

    /** Selects one of the QC45's named ANC modes by slot. */
    fun setCncMode(address: String, slot: Int)

    /** Sets a QC45 mode's level (0 quietest, of eleven). Called on release, not while dragging. */
    fun setCncLevel(address: String, slot: Int, level: Int)

    /** Bose `01 0e`; the name is the vendor's, its effect unknown. */
    fun setCncPersistence(address: String, on: Boolean)

    /** Bose per-mode wind block. Turning it on sets the level to 0; the card re-reads. */
    fun setWindBlock(address: String, slot: Int, on: Boolean)

    /** Fills a free QC45 mode slot with one of the vendor's names. */
    fun createCncMode(address: String, slot: Int, name: BosePromptName, level: Int)

    /**
     * Empties a QC45 mode slot. Destructive; there are four, two built in. The driver
     * refuses slots the device does not call editable.
     */
    fun deleteCncMode(address: String, slot: Int)

    /** Bose's "Connect new": pairing mode. No "stop": the mode times out by itself. */
    fun startPairing(address: String)

    /** Refused for a connected device; see [Forget.Connected]. */
    fun forgetDevice(address: String, device: BoseAddress)

    /** Renames the headphones (Bose Connect's "Nickname It"). */
    fun setName(address: String, name: String)

    /** Keeps the prompt language, which shares the byte. */
    fun setVoicePrompts(address: String, on: Boolean)

    /** Keeps the on/off state, which shares the byte. */
    fun setPromptLanguage(address: String, language: BoseVoicePromptLanguage)

    fun setSelfVoice(address: String, level: SidetoneLevel)

    /** A refused action clears the binding; see `Drivers.JblBes.writeGesture`. */
    fun setGesture(address: String, g: Gesture, want: GestureAction)

    fun setCurve(address: String, curve: EqCurve)

    /** Switch and mode together; see [Spatial]. */
    fun setSpatial(address: String, v: Spatial)

    /**
     * Can raise an exposure ceiling: `DEFAULT` is the least protective of the three.
     * Writable at the user's explicit request. The JBL's Max Volume Limiter and PSAP
     * stay read-only.
     */
    fun setSafeHearing(address: String, level: JLabSafeHearing.Level)

    /**
     * Can raise band levels: the stored presets are flat while the live Custom curve
     * is cut in two bands. Writable at the user's explicit request.
     */
    fun setJlabEq(address: String, curve: JLabCurve)

    /** Switch and level together; see [VoiceAware]. */
    fun setVoiceAware(address: String, v: VoiceAware)

    /** Switch and hold together; see [SmartTalk]. */
    fun setSmartTalk(address: String, v: SmartTalk)

    /** A plain switch. */
    fun setLowVolumeEq(address: String, on: Boolean)

    /** DSEE Extreme; `true` is `AUTO`. */
    fun setDsee(address: String, on: Boolean)

    fun setPauseOnRemoval(address: String, on: Boolean)

    fun setSpeakToChat(address: String, on: Boolean)

    fun setTouchPanel(address: String, on: Boolean)

    /** Switching this on can make the headphones speak. */
    fun setVoiceGuidance(address: String, on: Boolean)

    /**
     * Switches the headphones off; only their own button turns them back on. The
     * screen confirms first.
     */
    fun powerOff(address: String)

    fun setChatDetail(address: String, detail: ChatDetail)

    fun setSonyButton(address: String, action: SonyButton.Action)

    fun answerButton(address: String, yes: Boolean)

    /** Ambient mode only; the UI offers it only then. */
    fun setFocusOnVoice(address: String, on: Boolean)

    /** Three states, no switch; see [SmartAv]. */
    fun setSmartAv(address: String, v: SmartAv)

    /**
     * Starts or stops the locating tone on one bud. Nothing confirms it: the device's
     * beeping status reads `00` while a bud sounds ([org.xinutec.volume.protocol.JblBeeping]).
     */
    fun findBud(address: String, bud: Bud, on: Boolean)

    fun setAutoPlay(address: String, on: Boolean)

    /** Only the switch changes; the level is sent back as read. */
    fun setBalance(address: String, v: Balance)

    fun setSoundQuality(address: String, mode: SoundQuality)

    fun setButton(address: String, action: BoseButton.Action)
}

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
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Switch off ${card.name}?") },
            // Says the cost: the app cannot turn them back on.
            text = { Text("They can only be switched back on by hand, on the headphones.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmOff = false
                    actions.powerOff(card.address)
                }) { Text("Switch off") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOff = false }) { Text("Cancel") }
            },
        )
    }
    card.asking?.let { question ->
        AlertDialog(
            onDismissRequest = { actions.answerButton(card.address, false) },
            title = { Text(card.name) },
            text = { Text(question) },
            confirmButton = {
                TextButton(onClick = { actions.answerButton(card.address, true) }) {
                    Text("Change it")
                }
            },
            dismissButton = {
                TextButton(onClick = { actions.answerButton(card.address, false) }) {
                    Text("Leave it")
                }
            },
        )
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
            when (val s = card.state) {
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

            val modes = card.offer
            if (modes.isNotEmpty()) {
                // Wraps rather than scrolls: four chips (with TalkThru) do not fit a narrow phone,
                // and a sideways-scrolling row hides modes.
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val current = (card.state as? DeviceState.Ready)?.mode
                    for (m in modes) {
                        FilterChip(
                            selected = m == current,
                            onClick = { onSet(card.address, m) },
                            label = { Text(label(m)) },
                        )
                    }
                }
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

/**
 * The level Bose Music starts a new mode at (its slider's midpoint; also what it
 * writes into a slot it blanks).
 */
private const val NEW_MODE_LEVEL = 5

/**
 * Everything a device has beyond ANC, one [Setting] at a time. A setting that will
 * not move is drawn as a value, not a control ([Writability]).
 */
@Composable
private fun SettingsSection(
    address: String,
    /** The name as the card has it; the rename dialog starts from it. */
    name: String,
    settings: Settings?,
    actions: SettingActions,
    onPowerOff: () -> Unit,
) {
    if (settings == null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(Modifier.padding(2.dp))
            Text("reading…", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    if (!settings.any) {
        // Two sentences: `attempted` separates "nobody asked" from "nothing answered".
        if (settings.attempted) {
            Text(
                "Could not read this pair's settings — the link may have gone. " +
                    "Reconnect to try again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                "Nothing beyond noise cancelling is decoded for this pair yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in settings.rows) {
            // Keyed, so a row appearing or going does not pass its state to a neighbour.
            key(row.kind) { SettingRowFor(row, name, address, actions, onPowerOff) }
        }
    }
}

/** One row of a device's settings card. */
@Composable
private fun SettingRowFor(
    row: Setting,
    name: String,
    address: String,
    actions: SettingActions,
    onPowerOff: () -> Unit,
) {
    when (row) {
        is PresetEqRow -> {
            val eq = row.eq
            // The device's own name for a preset, or its number.
            val naming = { p: Int -> row.names[p] }
            SettingLabel("Equaliser", naming(eq.preset) ?: "preset ${eq.preset}")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // What the device says it has, or its branch's fallback when it would not say.
                for (p in row.presets) {
                    FilterChip(
                        selected = p == eq.preset,
                        onClick = { actions.setEqPreset(address, p) },
                        label = { Text(naming(p) ?: "preset $p") },
                    )
                }
            }
            EqBands(address, eq, row.bands, actions)
        }

        is ToneRow -> {
            val t = row.tone
            SettingLabel(
                "Tone",
                "bass ${signed(t.bass)} · mid ${signed(t.mid)} · treble ${signed(t.treble)} dB",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Bose Music's buttons with its numbers: app presets, sent as three band writes.
                for ((name, bands) in BOSE_TONE) {
                    FilterChip(
                        selected = bands == t,
                        onClick = { actions.setTone(address, bands) },
                        label = { Text(name) },
                    )
                }
            }
        }

        is CurveEqRow -> {
            val c = row.curve
            // The name is looked up from both the table id and the ten gains, so "Jazz" shows
            // only if both match what the app sent; otherwise "custom" with the table id.
            SettingLabel(
                "Equaliser",
                JBL_CURVES.firstOrNull { it.second == c }?.first
                    ?: "custom · ${JBL_EQ_PRESETS[c.table] ?: "table ${c.table.id}"}",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((name, preset) in JBL_CURVES) {
                    FilterChip(
                        selected = preset == c,
                        onClick = { actions.setCurve(address, preset) },
                        label = { Text(name) },
                    )
                }
            }
            Text(
                // Non-breaking space, so a line never breaks between a band and its gain.
                c.bands.joinToString(" · ") { "${hz(it.hz)}\u00A0${db(it.gain)}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is IdleTimerRow -> {
            val v = row.timer
            SettingRow(
                "Power off when idle",
                if (v.on) "after ${idleLabel(v.minutes)}" else "off",
                writable = true,
                checked = v.on,
                onChange = { actions.setTimedOff(address, v.copy(on = it)) },
            )
            // Offered while off: the device keeps the timeout across a switch-off, and setting
            // one while off is inaudible.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in JBL_IDLE_MINUTES) {
                    FilterChip(
                        selected = m == v.minutes,
                        onClick = { actions.setTimedOff(address, v.copy(minutes = m)) },
                        label = { Text(idleLabel(m)) },
                    )
                }
            }
        }

        is SpatialRow -> {
            val v = row.value
            SettingRow(
                "Spatial sound",
                if (v.on) v.mode.name.lowercase() else "off",
                writable = true,
                checked = v.on,
                onChange = { actions.setSpatial(address, v.copy(on = it)) },
            )
            // Unlike the vendor app's, these chips do not switch Spatial on: its frame carries
            // mode and enable together, and this sends `v.on` as the enable byte. Offered while
            // off because the device remembers the mode. [SpatialRow.modes], not
            // [SpatialMode.entries]: the JLab has no Game.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in row.modes) {
                    FilterChip(
                        selected = m == v.mode,
                        onClick = { actions.setSpatial(address, v.copy(mode = m)) },
                        label = { Text(m.name.lowercase()) },
                    )
                }
            }
        }

        is VoiceAwareRow -> {
            val v = row.value
            SettingRow(
                "VoiceAware",
                if (v.on) v.level.name.lowercase() else "off",
                writable = true,
                checked = v.on,
                onChange = { actions.setVoiceAware(address, v.copy(on = it)) },
            )
            // Chips where the vendor app has a slider: the device takes three values.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in VoiceLevel.entries) {
                    FilterChip(
                        selected = l == v.level,
                        onClick = { actions.setVoiceAware(address, v.copy(level = l)) },
                        label = { Text(l.name.lowercase()) },
                    )
                }
            }
        }

        is SmartTalkRow -> {
            val v = row.value
            SettingRow(
                "Smart Talk",
                if (v.on) "hold ${v.timeout.seconds} s" else "off",
                writable = true,
                checked = v.on,
                onChange = { actions.setSmartTalk(address, v.copy(on = it)) },
            )
            // The seconds are the wire value ([TalkTimeout]). Choosing a hold does not switch
            // the feature on.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in TalkTimeout.entries) {
                    FilterChip(
                        selected = t == v.timeout,
                        onClick = { actions.setSmartTalk(address, v.copy(timeout = t)) },
                        label = { Text("${t.seconds} s") },
                    )
                }
            }
        }

        is LowVolumeEqRow -> {
            val on = row.on
            SettingRow(
                "Low volume dynamic EQ",
                if (on) "on" else "off",
                writable = true,
                checked = on,
                onChange = { actions.setLowVolumeEq(address, it) },
            )
        }

        is SmartAvRow -> {
            val v = row.value
            // No switch: the device has no enable byte; `off` is one of the three choices.
            SettingLabel("Smart audio & video", v.name.lowercase())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // What this model has ([SmartAvRow.options]); a mode without a known payload
                // cannot be written.
                for (m in row.options) {
                    FilterChip(
                        selected = m == v,
                        onClick = { actions.setSmartAv(address, m) },
                        label = { Text(m.name.lowercase()) },
                    )
                }
            }
        }

        is FindBudsRow -> {
            val worn = row.inEar
            // An action, not a setting: nothing reports beeping state ([JblBeeping.status]
            // reads `00` while a bud sounds). A bud that reports itself in an ear gets no chip,
            // and the subtitle names it, so the missing chip does not look like a bug.
            val skipped =
                listOfNotNull(
                    if (worn.left) "left" else null,
                    if (worn.right) "right" else null,
                )
            SettingLabel(
                "Find my buds",
                when (skipped.size) {
                    2 -> "both are in your ears"
                    1 -> "sounds a loud tone · ${skipped.first()} is in your ear"
                    else -> "sounds a loud tone"
                },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (bud in Bud.entries) {
                    val side = bud.label
                    // Keyed: a bud going into an ear removes a chip mid-composition.
                    key(side) {
                        if (!worn.worn(bud)) {
                            // What was last asked for, never what the device says (it will not
                            // say). One
                            // alternating chip, like the vendor's. Can go stale if the tone stops
                            // by itself.
                            var asked by remember(address) { mutableStateOf(false) }
                            FilterChip(
                                selected = asked,
                                onClick = {
                                    actions.findBud(address, bud, !asked)
                                    asked = !asked
                                },
                                label = { Text(if (asked) "stop $side" else "sound $side") },
                            )
                        }
                    }
                }
            }
        }

        is AutoPlayRow -> {
            val on = row.on
            SettingRow(
                "Auto play & pause",
                if (on) "on" else "off",
                writable = true,
                checked = on,
                onChange = { actions.setAutoPlay(address, it) },
            )
        }

        is BalanceRow -> {
            val v = row.value
            // The level is carried, never offered: its range is unknown.
            SettingRow(
                "Left / right balance",
                if (v.on) "on, level ${v.level}" else "off",
                writable = true,
                checked = v.on,
                onChange = { actions.setBalance(address, v.copy(on = it)) },
            )
        }

        is PsapRow -> {
            val on = row.on
            SettingLabel("Sound amplification", if (on) "on" else "off")
            Text(
                "amplifies the world — this app will read it, never change it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        is VoicePromptsRow -> {
            val on = row.on
            SettingRow(
                "Voice prompts",
                row.language
                    ?.name
                    ?.lowercase()
                    ?.replace('_', ' ') ?: "",
                // Only the Bose driver has a writer.
                writable = row.writability.open,
                checked = on,
                onChange = { actions.setVoicePrompts(address, it) },
            )
            // The device's own language list, not the enum (this unit has 13 of 22). Offered
            // while off: the language survives the switch.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in row.languages) {
                    FilterChip(
                        selected = l == row.language,
                        onClick = { actions.setPromptLanguage(address, l) },
                        label = { Text(l.name.lowercase().replace('_', ' ')) },
                    )
                }
            }
        }

        is NameRow -> {
            var renaming by remember(address) { mutableStateOf(false) }
            // The device's name, falling back to the bonded one only when it will not say:
            // Android keeps its own record, and showing it made a rename look like a no-op.
            val held = row.held ?: name
            SettingLabel("Name", held)
            TextButton(onClick = { renaming = true }) { Text("Rename") }
            if (renaming) {
                RenameDialog(
                    current = held,
                    onDismiss = { renaming = false },
                    onConfirm = {
                        renaming = false
                        actions.setName(address, it)
                    },
                )
            }
        }

        is ConnectionsRow -> {
            SettingLabel("Connections", "")
            for (d in row.devices) {
                // The name, with the address only as a fallback.
                SettingLabel(
                    "  ${d.name ?: d.address.hex}",
                    if (d.connected) "connected" else "paired",
                )
                // Only when not connected: forgetting a live device also disconnects it, and the
                // phone drawing this card is always connected.
                if (!d.connected) {
                    TextButton(onClick = { actions.forgetDevice(address, d.address) }) {
                        Text("Forget")
                    }
                }
            }
            // One button, no toggle: leaving pairing mode has never been sent and the mode
            // times out by itself.
            TextButton(onClick = { actions.startPairing(address) }) {
                Text(if (row.pairing == true) "Ready to connect" else "Connect new")
            }
        }

        is CncRow -> {
            val cnc = row.cnc
            var confirmDelete by remember { mutableStateOf<BoseCncModes.Mode?>(null) }
            var addingAt by remember { mutableStateOf<Int?>(null) }

            confirmDelete?.let { m ->
                AlertDialog(
                    onDismissRequest = { confirmDelete = null },
                    title = { Text("Delete ${m.name}?") },
                    // Says what cannot be undone: the level and the name go, and this app cannot
                    // restore them.
                    text = {
                        Text(
                            "The headphones keep four mode slots and two are built in. " +
                                "Deleting ${m.name} frees its slot; its level of ${m.level} is not kept.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            actions.deleteCncMode(address, m.slot)
                            confirmDelete = null
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDelete = null }) { Text("Keep it") }
                    },
                )
            }

            addingAt?.let { slot ->
                AlertDialog(
                    onDismissRequest = { addingAt = null },
                    title = { Text("Add a mode") },
                    // The vendor's ten names for this product, not all 37 it knows (see OFFERED).
                    text = {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (n in BosePromptName.OFFERED) {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        // Created at the vendor app's starting level; the slider
                                        // then moves it.
                                        actions.createCncMode(address, slot, n, NEW_MODE_LEVEL)
                                        addingAt = null
                                    },
                                    label = { Text(n.label) },
                                )
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { addingAt = null }) { Text("Cancel") }
                    },
                )
            }
            // The device's own mode names; nothing here supplies a label.
            SettingLabel("Noise control", cnc.current?.name ?: "unknown mode")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in cnc.modes) {
                    FilterChip(
                        selected = m.slot == cnc.active,
                        onClick = { actions.setCncMode(address, m.slot) },
                        label = { Text(m.name) },
                    )
                }
            }
            cnc.current?.let { m ->
                if (m.editable) {
                    // Only the owner's modes get a slider: Quiet and Aware are not editable.
                    var level by
                        remember(m.slot, m.level) {
                            mutableFloatStateOf(m.level.toFloat())
                        }
                    SettingLabel("Level", "${level.toInt()} of ${BoseCncModes.MOST_AWARE}")
                    Slider(
                        value = level,
                        onValueChange = { level = it },
                        // On release: the vendor app sends a frame per slider position.
                        onValueChangeFinished = {
                            actions.setCncLevel(address, m.slot, level.toInt())
                        },
                        valueRange =
                            BoseCncModes.QUIETEST.toFloat()..BoseCncModes.MOST_AWARE.toFloat(),
                        steps = BoseCncModes.MOST_AWARE - 1,
                    )
                    // Only where the device marks the toggle mutable (`[41]` bit 3; clear on Quiet
                    // and Aware).
                    if (m.windBlockMutable) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                SettingLabel(
                                    "Wind block",
                                    // Says the cost: switching it on drops the level to 0.
                                    if (m.windBlock) {
                                        "on — the headphones set the level"
                                    } else {
                                        "off"
                                    },
                                )
                            }
                            Switch(
                                checked = m.windBlock,
                                onCheckedChange = {
                                    actions.setWindBlock(address, m.slot, it)
                                },
                            )
                        }
                    }
                    // Only for modes the device calls editable; the driver checks again against a
                    // fresh list, because the list order moves.
                    TextButton(onClick = { confirmDelete = m }) {
                        Text("Delete ${m.name}", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            // A free slot cannot be found from the mode list (an emptied slot still has a
            // full record); `cnc.free` reads `1f 08`.
            cnc.free?.let { slot ->
                TextButton(onClick = { addingAt = slot }) { Text("Add a mode") }
            }
        }

        is StandbyRow -> {
            val st = row.standby
            SettingLabel("Standby timer", standbyLabel(st.minutes))
            // The vendor app's six values and its word for zero (BoseStandbyTimer.OFFERED).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in BoseStandbyTimer.OFFERED) {
                    FilterChip(
                        selected = m == st.minutes,
                        onClick = { actions.setStandby(address, m) },
                        label = { Text(standbyLabel(m)) },
                    )
                }
            }
        }

        is SelfVoiceRow -> {
            val level = row.level
            SettingLabel("Self voice", level.name.lowercase())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in SidetoneLevel.entries) {
                    FilterChip(
                        selected = l == level,
                        onClick = { actions.setSelfVoice(address, l) },
                        label = { Text(l.name.lowercase()) },
                    )
                }
            }
        }

        is AdvancedAncRow -> {
            val a = row.value
            SettingLabel("Customize ANC", a.tuning?.name?.lowercase() ?: "unknown tuning")
            // Raw numbers with their key names, not sliders: their range is unknown.
            val detail =
                listOfNotNull(
                    a.manualLevel?.let { "manual level $it" },
                    a.ambientLevel?.let { "ambient level $it" },
                    a.leakageCompensation?.let { "leakage $it" },
                    a.autoCompensation?.let { "auto comp $it" },
                    a.earCanalCompensation?.let { "ear canal $it" },
                )
            if (detail.isNotEmpty()) {
                Text(
                    detail.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is LeAudioRow -> {
            val on = row.on
            SettingLabel("LE Audio", if (on) "on" else "off")
            // Not the error colour, which is reserved for the two hearing rows.
            Text(
                "changing it renegotiates the audio link — read only for now",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is AuracastRow -> {
            val on = row.on
            SettingLabel("Auracast", if (on) "on" else "off")
        }

        is CodecRow -> {
            val c = row.codec
            // A label: nothing can set a codec.
            SettingLabel("Codec", c)
        }

        PowerOffRow -> {
            // Last and separate, because it ends the session rather than setting something.
            // Zero content padding so it lines up with the rows above.
            TextButton(
                onClick = { onPowerOff() },
                contentPadding = PaddingValues(0.dp),
            ) { Text("Switch off") }
        }

        is BatteryRow -> {
            val b = row.battery
            SettingLabel(
                "Battery",
                // `== true`: null means the device did not say
                // ([org.xinutec.volume.protocol.Battery.charging]).
                if (b.charging == true) "${b.percent}%, charging" else "${b.percent}%",
            )
            // Only when true: the number above then describes one cup, not the pair.
            if (row.cupsDiffer == true) {
                Caveat("the two cup slots disagree — this is one of them, and which is unknown")
            }
        }

        // Its own scale, never a percentage ([BoseVolume]). A label, not a control: a
        // volume is never raised above where it was found.
        is LoudnessRow -> {
            val v = row.loudness
            SettingLabel("Volume", "${v.level} of ${v.steps}")
        }

        // Two cells that really differ (seen drifting 90/90 -> 70/60). Left and right
        // checked against the vendor app's icons ([JLabBattery]).
        is BudBatteryRow -> {
            val b = row.battery
            SettingLabel("Battery", "L ${b.left.percent}%  ·  R ${b.right.percent}%")
        }

        is JLabEqRow -> {
            val c = row.curve
            SettingLabel("Equalizer", "preset ${c.preset}")
            Text(
                c.levels.joinToString(" ") { it.toString() },
                style = MaterialTheme.typography.bodySmall,
            )
            // The warning stays with the control: every stored preset is flat while the live
            // curve has two bands cut, so choosing one raises them.
            Text(
                "the stored presets are flat — choosing one raises this curve's two cut bands",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            // The curves come from the device (`71`), so a chip sends what the slot holds.
            row.presets?.let { presets ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEachIndexed { i, levels ->
                        FilterChip(
                            selected = i == c.preset,
                            onClick = { actions.setJlabEq(address, JLabCurve(i, levels)) },
                            label = { Text(if (i == 3) "custom" else "eq ${i + 1}") },
                        )
                    }
                }
            }
        }

        is SafeHearingRow -> {
            val level = row.level
            // The label names the direction ("Default" is the least protective). Chips are
            // ordered most protective first, the reverse of the device's numbering.
            SettingLabel("Safe hearing", safeHearingLabel(level))
            Text(
                "hearing protection — raising this raises how loud they can get",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (
                l in
                listOf(
                    JLabSafeHearing.Level.DB_85,
                    JLabSafeHearing.Level.DB_95,
                    JLabSafeHearing.Level.DEFAULT,
                )
                ) {
                    FilterChip(
                        selected = l == level,
                        onClick = { actions.setSafeHearing(address, l) },
                        label = { Text(safeHearingLabel(l)) },
                    )
                }
            }
        }

        is JLabTouchRow -> {
            val m = row.bindings
            SettingLabel("Touch controls", "${m.size} bindings")
            // Grouped by gesture: both sides carry identical maps in every capture ([JLabTouch]).
            for (tap in JLabTouch.Tap.entries) {
                val action = m[JLabTouch.Side.FIRST to tap] ?: continue
                Text(
                    "${tap.name.lowercase().replace('_', ' ')} — " +
                        action.name.lowercase().replace('_', ' '),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        is GesturesRow -> {
            val map = row.bindings
            SettingLabel(
                "Controls",
                "${map.count { it.value != GestureAction.NONE }} of ${map.size} assigned",
            )
            // The device accepts actions one at a time and cannot be asked in advance (`aa 13`
            // is analytics, and the vendor's gesture config has no entry for this model), so
            // the app tries, as the vendor app does. The restore in
            // `Drivers.JblBes.writeGesture` makes that safe.
            var editing by remember(address) { mutableStateOf<Gesture?>(null) }
            editing?.let { g ->
                GesturePicker(
                    gesture = g,
                    current = map[g],
                    onPick = {
                        editing = null
                        actions.setGesture(address, g, it)
                    },
                    onDismiss = { editing = null },
                )
            }
            for (g in Gesture.entries) {
                val action = map[g] ?: continue
                // `clickable`, not a TextButton: its 48 dp minimum height made the list sprawl.
                // The row spans the card's width, so the target is still large.
                Text(
                    "${g.label} — ${action.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { editing = g }
                            .padding(vertical = 6.dp),
                )
            }
        }

        is VolumeLimitRow -> {
            val on = row.on
            // A value with no switch, and a sentence saying why. The device would accept the
            // write; this app does not offer it.
            SettingLabel("Volume limit", if (on) "on" else "off")
            Text(
                "hearing protection — this app will read it, never change it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        is CncPersistenceRow -> {
            val on = row.on
            // Not what the name suggests: with this on and off, the mode and level both
            // survived a power cycle (BoseCncPersistence).
            SettingRow(
                "Keep noise setting",
                if (on) "on — mode and level return either way" else "off",
                writable = true,
                checked = on,
                onChange = { actions.setCncPersistence(address, it) },
                refusal = null,
            )
        }

        is MultipointRow -> {
            val on = row.on
            SettingRow(
                "Two devices at once",
                if (on) "on" else "off",
                writable = row.writability.open,
                checked = on,
                onChange = { actions.setMultipoint(address, it) },
                refusal = row.writability.refusal,
            )
        }

        is DseeRow -> {
            val on = row.on
            SettingRow(
                "DSEE Extreme",
                if (on) "on" else "off",
                writable = row.writability.open,
                refusal = row.writability.refusal,
                checked = on,
                onChange = { actions.setDsee(address, it) },
            )
        }

        is PauseOnRemovalRow -> {
            val on = row.on
            SettingRow(
                "Pause when removed",
                if (on) "on" else "off",
                writable = row.writability.open,
                refusal = row.writability.refusal,
                checked = on,
                onChange = { actions.setPauseOnRemoval(address, it) },
            )
        }

        is SpeakToChatRow -> {
            val on = row.on
            SettingRow(
                "Speak-to-Chat",
                if (on) "on" else "off",
                writable = row.writability.open,
                refusal = row.writability.refusal,
                checked = on,
                onChange = { actions.setSpeakToChat(address, it) },
            )
        }

        is ChatDetailRow -> {
            val d = row.detail
            // Three controls, one frame: each chip sends the whole [ChatDetail] with one field
            // changed ([SonyChatDetail]).
            //
            // Titles are Sony's. Exception: Sony also titles the ambient-mode `AsmId` setting
            // "Voice passthrough", so that row below keeps "Focus on Voice" to keep the two
            // apart. Chip labels are this app's ("auto", "high", "low"), not Sony's
            // "H Sensitivity".
            SettingLabel("Voice Detect Sensitivity", d.sensitivity.name.lowercase())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (v in ChatSensitivity.entries) {
                    FilterChip(
                        selected = v == d.sensitivity,
                        onClick = { actions.setChatDetail(address, d.copy(sensitivity = v)) },
                        label = { Text(v.name.lowercase()) },
                    )
                }
            }
            SettingRow(
                "Voice passthrough",
                if (d.voiceFocus) "on" else "off",
                writable = true,
                checked = d.voiceFocus,
                onChange = { actions.setChatDetail(address, d.copy(voiceFocus = it)) },
                note = "filters in voices while suppressing noise",
            )
            // Seconds from the device's capability reply.
            SettingLabel(
                "Time until the mode closes",
                if (d.modeOutTime == ModeOutTime.NONE) {
                    "not until you tap"
                } else {
                    "${d.modeOutTime.seconds} s"
                },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (v in ModeOutTime.entries) {
                    FilterChip(
                        selected = v == d.modeOutTime,
                        onClick = { actions.setChatDetail(address, d.copy(modeOutTime = v)) },
                        label = { Text(if (v.seconds == 0) "never" else "${v.seconds} s") },
                    )
                }
            }
        }

        is TouchPanelRow -> {
            val on = row.on
            // Sony's words, shortened. The note says that taps are being ignored on purpose.
            SettingRow(
                "Touch sensor control panel",
                if (on) "on" else "off",
                writable = row.writability.open,
                refusal = row.writability.refusal,
                checked = on,
                onChange = { actions.setTouchPanel(address, it) },
                note = "when off, the earcup ignores taps and swipes",
            )
        }

        is VoiceGuidanceRow -> {
            val on = row.on
            SettingRow(
                "Voice guidance",
                if (on) "on" else "off",
                writable = row.writability.open,
                refusal = row.writability.refusal,
                checked = on,
                onChange = { actions.setVoiceGuidance(address, it) },
                note = "spoken prompts; switching it on may say so out loud",
            )
        }

        is FocusOnVoiceRow -> {
            val on = row.on
            // Always shown, switchable only in ambient; the sentence says so.
            SettingRow(
                "Focus on Voice",
                if (on) "on" else "off",
                writable = row.writability.open,
                checked = on,
                onChange = { actions.setFocusOnVoice(address, it) },
                note =
                    if (row.writability == Writability.NotNow) {
                        "switch to Ambient to change this"
                    } else {
                        null
                    },
            )
        }

        is AutoOffRow -> {
            val mode = row.mode
            SettingLabel("Power off", autoOffLabel(mode))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in AutoOff.entries) {
                    FilterChip(
                        selected = m == mode,
                        onClick = { actions.setAutoOff(address, m) },
                        label = { Text(autoOffLabel(m)) },
                    )
                }
            }
        }

        is SoundQualityRow -> {
            val mode = row.mode
            SettingLabel("Sound quality", qualityLabel(mode))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in SoundQuality.entries) {
                    FilterChip(
                        selected = m == mode,
                        onClick = { actions.setSoundQuality(address, m) },
                        label = { Text(qualityLabel(m)) },
                    )
                }
            }
            // Warned before the tap: it drops the link and brings it back.
            Text(
                "changing this reconnects the headphones",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is SonyButtonRow -> {
            SettingLabel("Button", prettyAction(row.action.name))
            // The device's list, never `SonyButton.Action.entries`, which includes
            // `VOLUME_CONTROL` ([SonyButtonRow.options]).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in row.options) {
                    FilterChip(
                        selected = a == row.action,
                        onClick = { actions.setSonyButton(address, a) },
                        label = { Text(prettyAction(a.name)) },
                    )
                }
            }
        }

        is BoseButtonRow -> {
            SettingLabel("Button", prettyAction(row.action.name))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in BoseButton.Action.entries) {
                    FilterChip(
                        selected = a == row.action,
                        onClick = { actions.setButton(address, a) },
                        label = { Text(prettyAction(a.name)) },
                    )
                }
            }
        }
    }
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
private fun EqBands(address: String, eq: EqSetting, bands: List<Int>, actions: SettingActions) {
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
private fun safeHearingLabel(l: JLabSafeHearing.Level): String =
    when (l) {
        JLabSafeHearing.Level.DEFAULT -> "default — no limit"
        JLabSafeHearing.Level.DB_95 -> "95 dB limit"
        JLabSafeHearing.Level.DB_85 -> "85 dB limit"
    }

@Composable
private fun SettingLabel(title: String, value: String) {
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
private fun SettingRow(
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
 * A sentence under a reading saying what it does not cover. Styled like
 * [RefusedNote]: a limit, not an error.
 */
@Composable
private fun Caveat(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Whether the row gets a control. */
private val Writability.open get() = this == Writability.Writable

/** Why the row has no control, when the device refuses it. */
private val Writability.refusal get() = (this as? Writability.Refused)?.reason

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
private val BOSE_TONE =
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
private fun standbyLabel(minutes: Int) =
    when {
        minutes == 0 -> "never"
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} hr"
        else -> "$minutes min"
    }

/**
 * An idle timeout as the vendor app words it: "30 min", "1 hr", "2 hr". Other
 * values fall back to minutes, unrounded.
 */
private fun idleLabel(minutes: Int) =
    if (minutes >= 60 && minutes % 60 == 0) "${minutes / 60} hr" else "$minutes min"

/**
 * Picks what a control does, from [GestureAction.offerable], never
 * [GestureAction.entries] (which includes the volume actions). "nothing" is
 * offered: clearing is safe, since a refusal clears anyway.
 */
@Composable
private fun GesturePicker(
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

private fun autoOffLabel(m: AutoOff) =
    when (m) {
        AutoOff.NEVER -> "Never"
        AutoOff.WHEN_REMOVED -> "When taken off"
    }

private fun qualityLabel(m: SoundQuality) =
    when (m) {
        SoundQuality.QUALITY -> "Quality (LDAC)"
        SoundQuality.STABLE -> "Stable connection"
    }

/** `HEAR_BATTERY_LEVEL` is not a thing to show anyone. */
private fun prettyAction(name: String) =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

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

/**
 * Types a new name for the headphones. Starts with the current name (renaming is
 * usually editing); confirm is disabled for an empty name, which `BoseName.set`
 * would refuse.
 */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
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
