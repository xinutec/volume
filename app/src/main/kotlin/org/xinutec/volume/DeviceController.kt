package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.util.Log
import org.xinutec.volume.protocol.AdvancedAncRow
import org.xinutec.volume.protocol.AncDriver
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AuracastRow
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.AutoOffRow
import org.xinutec.volume.protocol.AutoPlayRow
import org.xinutec.volume.protocol.Balance
import org.xinutec.volume.protocol.BalanceRow
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BoseAddress
import org.xinutec.volume.protocol.BoseAll
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseBattery
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseButtonRow
import org.xinutec.volume.protocol.BosePromptName
import org.xinutec.volume.protocol.BoseSettingsDriver
import org.xinutec.volume.protocol.BoseStandby
import org.xinutec.volume.protocol.BoseVoicePromptLanguage
import org.xinutec.volume.protocol.BoseVoicePrompts
import org.xinutec.volume.protocol.Bud
import org.xinutec.volume.protocol.BudBatteryRow
import org.xinutec.volume.protocol.ButtonWrite
import org.xinutec.volume.protocol.ChatDetail
import org.xinutec.volume.protocol.ChatDetailRow
import org.xinutec.volume.protocol.CncModes
import org.xinutec.volume.protocol.CncPersistenceRow
import org.xinutec.volume.protocol.CncRow
import org.xinutec.volume.protocol.CodecRow
import org.xinutec.volume.protocol.Confirmation
import org.xinutec.volume.protocol.ConnectionsRow
import org.xinutec.volume.protocol.CurveEqRow
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Drivers
import org.xinutec.volume.protocol.DseeRow
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.EqCurve
import org.xinutec.volume.protocol.EqDriver
import org.xinutec.volume.protocol.EqSetting
import org.xinutec.volume.protocol.FindBudsRow
import org.xinutec.volume.protocol.FocusOnVoiceRow
import org.xinutec.volume.protocol.Forget
import org.xinutec.volume.protocol.Gesture
import org.xinutec.volume.protocol.GestureAction
import org.xinutec.volume.protocol.GesturesRow
import org.xinutec.volume.protocol.IdleTimerRow
import org.xinutec.volume.protocol.JLabCurve
import org.xinutec.volume.protocol.JLabEqRow
import org.xinutec.volume.protocol.JLabSafeHearing
import org.xinutec.volume.protocol.JLabTouchRow
import org.xinutec.volume.protocol.JblEqPreset
import org.xinutec.volume.protocol.JblFeature
import org.xinutec.volume.protocol.JblSharedSettings
import org.xinutec.volume.protocol.LeAudioRow
import org.xinutec.volume.protocol.LoudnessRow
import org.xinutec.volume.protocol.LowVolumeEqRow
import org.xinutec.volume.protocol.MultipointDriver
import org.xinutec.volume.protocol.MultipointRow
import org.xinutec.volume.protocol.NameRow
import org.xinutec.volume.protocol.NoMode
import org.xinutec.volume.protocol.Note
import org.xinutec.volume.protocol.NoteKind
import org.xinutec.volume.protocol.PauseOnRemovalRow
import org.xinutec.volume.protocol.PowerOffRow
import org.xinutec.volume.protocol.PresetEqRow
import org.xinutec.volume.protocol.PsapRow
import org.xinutec.volume.protocol.RefusalReason
import org.xinutec.volume.protocol.Registry
import org.xinutec.volume.protocol.SafeHearingRow
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.SelfVoiceRow
import org.xinutec.volume.protocol.Setting
import org.xinutec.volume.protocol.Settings
import org.xinutec.volume.protocol.SidetoneLevel
import org.xinutec.volume.protocol.SmartAv
import org.xinutec.volume.protocol.SmartAvDriver
import org.xinutec.volume.protocol.SmartAvRow
import org.xinutec.volume.protocol.SmartTalk
import org.xinutec.volume.protocol.SmartTalkRow
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SonyButtonRow
import org.xinutec.volume.protocol.SonyDsee
import org.xinutec.volume.protocol.SonyEqPresets
import org.xinutec.volume.protocol.SonyPauseOnRemoval
import org.xinutec.volume.protocol.SonySpeakToChat
import org.xinutec.volume.protocol.SonySwitch
import org.xinutec.volume.protocol.SonyTouchPanel
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.SoundQualityRow
import org.xinutec.volume.protocol.Spatial
import org.xinutec.volume.protocol.SpatialDriver
import org.xinutec.volume.protocol.SpatialMode
import org.xinutec.volume.protocol.SpatialRow
import org.xinutec.volume.protocol.SpeakToChatRow
import org.xinutec.volume.protocol.StandbyRow
import org.xinutec.volume.protocol.TimedOff
import org.xinutec.volume.protocol.ToneRow
import org.xinutec.volume.protocol.TouchPanelRow
import org.xinutec.volume.protocol.VoiceAware
import org.xinutec.volume.protocol.VoiceAwareRow
import org.xinutec.volume.protocol.VoiceGuidanceRow
import org.xinutec.volume.protocol.VoicePromptsRow
import org.xinutec.volume.protocol.VolumeLimitRow
import org.xinutec.volume.protocol.Writability
import org.xinutec.volume.protocol.noMode
import org.xinutec.volume.protocol.note
import org.xinutec.volume.protocol.resulting
import org.xinutec.volume.protocol.set
import org.xinutec.volume.protocol.setEq
import org.xinutec.volume.protocol.setMultipoint
import org.xinutec.volume.protocol.settingNote

/**
 * Log tag for whether the screen follows the radio and which broadcast drives it.
 * The ACL and profile events race, and the winner varies by pair. `adb logcat -s
 * VolumeLive` prints the chain; `scripts/watch-list.sh` reads it.
 */
internal const val LIVE = "VolumeLive"

/**
 * The screen's actions: everything that blocks, off the main thread.
 *
 * Connecting is slow and uneven: an RFCOMM open takes about a second, the JBL up to
 * 25 (an LE scan for its rotating address first). One background thread, not a
 * pool: two connects at once contend for the radio and fail in ways that look like
 * protocol faults.
 */
class DeviceController(
    private val context: Context,
    private val adapter: BluetoothAdapter?,
    private val onScreen: (Screen) -> Unit,
) : SettingActions {
    // The process's sessions, not this object's: the tile and widget drive the same
    // headphones, and a second control channel to a device fails.
    private val work = Sessions.work
    private var screen = Screen(emptyList(), Emptiness.LOOKING)

    /**
     * The tile changed a mode: re-read that card. Not copied from the tile, whose
     * result may have been `Unverifiable`. The session is already open.
     */
    private val watcher: (String) -> Unit = { address ->
        work.execute { Sessions.existing(address)?.let { describe(address, it) } }
    }

    init {
        Sessions.watch(watcher)
    }

    /**
     * The connected (not merely bonded) drivable headphones, opened as soon as they are
     * listed: the owner opened the app to change something, and most devices open in
     * about a second.
     */
    fun refresh() =
        work.execute {
            val adapter = adapter ?: return@execute emit(Screen(emptyList(), Emptiness.NO_ADAPTER))
            // Check first: `bondedDevices` returns an empty set, not an error, while the radio is
            // off.
            if (!adapter.isEnabled) {
                return@execute emit(Screen(emptyList(), Emptiness.BLUETOOTH_OFF))
            }
            val bonded =
                try {
                    adapter.bondedDevices.orEmpty()
                } catch (expected: SecurityException) {
                    emit(Screen(emptyList(), Emptiness.NOT_PERMITTED))
                    return@execute
                }
            val here = Connected.addresses(context, adapter)
            val listed =
                bonded
                    .filter { it.address in here && drivable(it) }
                    .sortedBy { it.name ?: it.address }
            // The narrowest true reason the list is empty.
            val whenEmpty =
                when {
                    bonded.isEmpty() -> Emptiness.NONE_BONDED
                    here.isEmpty() -> Emptiness.NONE_CONNECTED
                    else -> Emptiness.NONE_DRIVABLE
                }
            Log.i(
                LIVE,
                "refresh: bonded=${bonded.size} connected=${here.size} listed=${listed.size}",
            )
            // Reconcile, do not rebuild: this runs on every connect and disconnect, and a
            // rebuild would reset every card to "connecting".
            emit(
                screen.reconciled(
                    listed.map { it.address to (it.name ?: "(unnamed)") },
                    whenEmpty,
                    // Recomputed every time: the active output moves when anything connects.
                    Active.address(context),
                ),
            )
            // Close sockets for devices that went away.
            Sessions.held().filterNot { a -> listed.any { it.address == a } }.forEach(::drop)
            // One at a time: concurrent connects contend for the radio.
            listed.forEach { holding(it.address) { openIfNeeded(it.address) } }
        }

    /**
     * A device came or went: re-read the whole list. ACL events arrive for unrelated
     * devices, and a profile can connect after the ACL does.
     */
    fun onLinkChanged(address: String, dropSession: Boolean = true) {
        if (dropSession) drop(address)
        refresh()
    }

    /**
     * Whether to list a device. Generous: a bonded device with SPP might be a renamed
     * Bose, and only asking settles it.
     */
    private fun drivable(d: BluetoothDevice): Boolean {
        val uuids =
            d.uuids
                ?.map { it.uuid.toString() }
                ?.toSet()
                .orEmpty()
        return Registry.drivable(d.name.orEmpty(), uuids, d.bluetoothClass?.deviceClass ?: 0)
    }

    fun connect(address: String) = work.execute { holding(address) { openIfNeeded(address) } }

    /** Brackets the lease; see [Sessions]. */
    private fun <T> holding(address: String, body: () -> T): T = Sessions.holding(address, body)

    fun set(address: String, mode: AncMode) =
        work.execute {
            holding(address) { drive(address, mode) }
        }

    private fun drive(address: String, mode: AncMode) {
        val s = openIfNeeded(address) ?: return
        val anc = s.can<AncDriver>() ?: return
        val was = (card(address)?.state as? DeviceState.Ready)?.mode
        update(address, DeviceState.Busy("setting ${mode.name.lowercase()}…"))
        val result = runCatching { anc.set(s.transport, mode) }
        result.onFailure {
            if (it is IllegalArgumentException) {
                update(address, DeviceState.Ready(s.headphones.model, s.offered, was, refused(it)))
                return
            }
            drop(address)
            update(address, DeviceState.Unavailable("lost the connection: ${it.message}"))
        }
        val c = result.getOrNull() ?: return
        update(
            address,
            DeviceState.Ready(
                s.headphones.model,
                s.offered,
                c.resulting(mode),
                c.note(mode, ::label),
            ),
        )
    }

    /**
     * Reads everything a device has beyond ANC. On demand, not on connect: the XM4 takes
     * about three seconds. Reads only, so safe on a pair someone is wearing.
     */
    override fun loadSettings(address: String) =
        work.execute {
            holding(address) {
                val s = openIfNeeded(address) ?: return@holding
                // Kept, not re-read: `openIfNeeded` just read the mode and name, and on the QC45
                // the settings read below covers both.
                val ready = screen.cards.firstOrNull { it.address == address }?.state
                update(address, DeviceState.Busy("reading settings…"))
                val settings = runCatching { readSettings(s) }.getOrNull()
                if (settings == null) {
                    drop(address)
                    update(address, DeviceState.Unavailable("lost the connection while reading"))
                    return@holding
                }
                // Back to Ready before attaching, or `withSettings` drops the read on a Busy card.
                // Asks the device only when there was no Ready state to keep.
                if (ready is DeviceState.Ready) update(address, ready) else describe(address, s)
                emit(screen.withSettings(address, settings))
            }
        }

    /**
     * Every row this device answers for, in one pass. Each branch reads into locals in
     * a fixed order before building rows, so the device sees the same sequence each
     * time.
     */
    private fun readSettings(s: Session): Settings {
        val t = s.transport
        val rows: List<Setting?> =
            when (val d = s.headphones.driver) {
                is Drivers.SonyXm4 -> {
                    // One read for the value and whether it can be set
                    // ([Drivers.SonyXm4.readFocus]).
                    val focus = d.readFocus(t)
                    val eq = d.readEq(t)
                    val bands = d.bands(t)
                    val multipoint = d.readMultipoint(t)
                    val autoOff = d.readAutoOff(t)
                    val quality = d.readSoundQuality(t)
                    val button = d.readButton(t)
                    val buttonOptions = d.buttonPresets(t)
                    val battery = d.readBattery(t)
                    val dsee = d.readSwitch(t, SonyDsee)
                    val pause = d.readSwitch(t, SonyPauseOnRemoval)
                    val chat = d.readSwitch(t, SonySpeakToChat)
                    val touch = d.readSwitch(t, SonyTouchPanel)
                    val guidance = d.readVoiceGuidance(t)
                    val codec = d.readCodec(t)
                    val chatDetail = d.readChatDetail(t)
                    val presets = d.readEqPresets(t).ifEmpty { SonyEqPresets.SEEN }
                    val w = Writability.Writable
                    listOf(
                        eq?.let { PresetEqRow(it, bands, presets, SonyEqPresets.NAMES) },
                        multipoint?.let {
                            MultipointRow(it, Writability.Refused(RefusalReason.DEVICE))
                        },
                        autoOff?.let(::AutoOffRow),
                        quality?.let(::SoundQualityRow),
                        // Writable once the alert the write waits on is subscribed to.
                        button?.let { SonyButtonRow(it, buttonOptions) },
                        battery?.let { BatteryRow(it) },
                        dsee?.let { DseeRow(it, w) },
                        pause?.let { PauseOnRemovalRow(it, w) },
                        chat?.let { SpeakToChatRow(it, w) },
                        touch?.let { TouchPanelRow(it, w) },
                        guidance?.let { VoiceGuidanceRow(it, w) },
                        codec?.let(::CodecRow),
                        PowerOffRow,
                        chatDetail?.let(::ChatDetailRow),
                        focus.on?.let {
                            FocusOnVoiceRow(it, if (focus.settable) w else Writability.NotNow)
                        },
                    )
                }

                // The SoundLink Revolve, a speaker: no ANC row. Every read here was tested on this
                // unit (`01 04`, `01 02`, `02 02`, `02 05`, `05 05`); `readAll` is not used because
                // `01 01` was never tested on it.
                Drivers.BoseRevolve -> {
                    val battery = BoseBattery.state(t.exchange(BoseBattery.get()))
                    // `01 03` read directly; the Revolve answers it like the QC35.
                    val prompts = BoseVoicePrompts.read(t)
                    val standby = Drivers.BoseRevolve.readStandby(t)
                    val name = Drivers.BoseRevolve.name(t)
                    // Charging goes in [Battery.charging], which the QC35 leaves null (no `02 05`).
                    val charging = battery?.let { Drivers.BoseRevolve.readCharging(t) }
                    val volume = Drivers.BoseRevolve.readVolume(t)
                    listOf(
                        standby?.let(::StandbyRow),
                        prompts?.let { p ->
                            BoseVoicePrompts.enabled(p)?.let {
                                VoicePromptsRow(
                                    it,
                                    Writability.Writable,
                                    BoseVoicePromptLanguage.of(p),
                                    BoseVoicePrompts.supported(p),
                                )
                            }
                        },
                        NameRow(name),
                        battery?.let { BatteryRow(it.copy(charging = charging)) },
                        volume?.let(::LoudnessRow),
                    )
                }

                // Named again: matching an `object` does not smart-cast `d`.
                Drivers.BoseQc35 -> {
                    // One exchange: `01 01` GET_ALL, which also lists what the device has.
                    val all = Drivers.BoseQc35.readAll(t)
                    val devices = Drivers.BoseQc35.readDevices(t)
                    val pairing = Drivers.BoseQc35.readPairing(t)
                    // Battery is block 02; GET_ALL covers only block 01.
                    val battery = BoseBattery.state(t.exchange(BoseBattery.get()))
                    listOf(
                        all?.standby?.let(::StandbyRow),
                        all?.sidetone?.let(::SelfVoiceRow),
                        all?.let(::bosePrompts),
                        NameRow(all?.name),
                        if (devices.isNotEmpty() || pairing != null) {
                            ConnectionsRow(devices, pairing)
                        } else {
                            null
                        },
                        battery?.let { BatteryRow(it) },
                    )
                }

                Drivers.BoseQc45 -> {
                    // One exchange for block 01: the reply carries tone, button and multipoint
                    // (checked against their individual reads; `01 05` and `01 06` differ between
                    // models).
                    val all = Drivers.BoseQc45.readAll(t)
                    // The device's named modes ([CncModes]). Read every time: the headphones'
                    // button
                    // changes the selection.
                    val cnc = Drivers.BoseQc45.readModes(t)
                    listOf(
                        all?.tone?.let(::ToneRow),
                        all?.multipoint?.let { MultipointRow(it, Writability.Writable) },
                        all?.cncPersistence?.let(::CncPersistenceRow),
                        all?.button?.let(::BoseButtonRow),
                        cnc?.let(::CncRow),
                        all?.standby?.let(::StandbyRow),
                        all?.sidetone?.let(::SelfVoiceRow),
                        all?.let(::bosePrompts),
                        NameRow(all?.name),
                    )
                }

                Drivers.JblBes -> {
                    // One exchange for charge and whether the cups agree; two would pair values
                    // from
                    // different frames.
                    val charge = Drivers.JblBes.readCharge(t)
                    val curve = Drivers.JblBes.readCurve(t)
                    val timer = Drivers.JblBes.readAutoOff(t)
                    val limit = Drivers.JblBes.readVolumeLimit(t)
                    val spatial = Drivers.JblBes.readSpatial(t)
                    val voiceAware = Drivers.JblBes.readVoiceAware(t)
                    val smartTalk = Drivers.JblBes.readSmartTalk(t)
                    val lowVolumeEq = Drivers.JblBes.readLowVolumeEq(t)
                    val smartAv = Drivers.JblBes.readSmartAv(t)
                    val gestures = Drivers.JblBes.readGestures(t)
                    val autoPlay = Drivers.JblBes.readAutoPlay(t)
                    val balance = Drivers.JblBes.readBalance(t)
                    val psap = Drivers.JblBes.readPsap(t)
                    val advancedAnc = Drivers.JblBes.readAdvancedAnc(t)
                    val prompts = Drivers.JblBes.readVoicePrompts(t)
                    val leAudio = Drivers.JblBes.readFeature(t, JblFeature.Key.LE_AUDIO)
                    val auracast = Drivers.JblBes.readFeature(t, JblFeature.Key.AURACAST)
                    listOf(
                        curve?.let(::CurveEqRow),
                        timer?.let(::IdleTimerRow),
                        limit?.let(::VolumeLimitRow),
                        spatial?.let { SpatialRow(it, SpatialMode.entries) },
                        voiceAware?.let(::VoiceAwareRow),
                        smartTalk?.let(::SmartTalkRow),
                        lowVolumeEq?.let(::LowVolumeEqRow),
                        smartAv?.let { SmartAvRow(it, SmartAv.entries) },
                        gestures?.let(::GesturesRow),
                        charge?.let { BatteryRow(it.battery, it.cupsDiffer) },
                        autoPlay?.let(::AutoPlayRow),
                        balance?.let(::BalanceRow),
                        psap?.let(::PsapRow),
                        advancedAnc?.let(::AdvancedAncRow),
                        prompts?.let { VoicePromptsRow(it, Writability.NoWriter) },
                        leAudio?.let(::LeAudioRow),
                        auracast?.let(::AuracastRow),
                        PowerOffRow,
                    )
                }

                Drivers.JblLivePro2 -> {
                    // Only the reads this device answers: each silent one costs ~1.6 s of timeout.
                    // Decoders are [Drivers.JblBes]'s; only ANC differs. Some reads that answer are
                    // still left out, because the vendor app (`jbl.stc.com`) does not offer them on
                    // this model. No power-off row: `aa 97` has never been sent here. Details in
                    // `docs/protocols.md`.
                    val charge = Drivers.JblLivePro2.readCharge(t)
                    val timer = Drivers.JblLivePro2.readAutoOff(t)
                    val autoPlay = Drivers.JblLivePro2.readAutoPlay(t)
                    val balance = Drivers.JblLivePro2.readBalance(t)
                    val prompts = Drivers.JblLivePro2.readVoicePrompts(t)
                    val gestures = Drivers.JblLivePro2.readGestures(t)
                    val advancedAnc = Drivers.JblLivePro2.readAdvancedAnc(t)
                    val voiceAware = Drivers.JblLivePro2.readVoiceAware(t)
                    // Names from [JblEqPreset], not [JBL_EQ_PRESETS]: a different field.
                    val eq = Drivers.JblLivePro2.readEq(t)
                    // Read every time: it guards the locating tone.
                    val inEar = Drivers.JblLivePro2.readInEar(t)
                    // Its own payload table ([Drivers.JblLivePro2.SMART_AV]).
                    val smartAv = Drivers.JblLivePro2.readSmartAv(t)
                    listOf(
                        timer?.let(::IdleTimerRow),
                        autoPlay?.let(::AutoPlayRow),
                        balance?.let(::BalanceRow),
                        prompts?.let { VoicePromptsRow(it, Writability.NoWriter) },
                        gestures?.let(::GesturesRow),
                        advancedAnc?.let(::AdvancedAncRow),
                        voiceAware?.let(::VoiceAwareRow),
                        charge?.let { BatteryRow(it.battery, it.cupsDiffer) },
                        eq?.let {
                            PresetEqRow(
                                it,
                                bands = emptyList(),
                                presets = JblEqPreset.NAMES.keys.sorted(),
                                names = JblEqPreset.NAMES,
                            )
                        },
                        inEar?.let(::FindBudsRow),
                        smartAv?.let {
                            SmartAvRow(it, ArrayList(Drivers.JblLivePro2.SMART_AV.keys))
                        },
                    )
                }

                is Drivers.JLabQcy -> {
                    // Two reads for one row: the JLab keeps switch and mode in separate commands.
                    val on = Drivers.JLabQcy.readSpatial(t)
                    val mode = Drivers.JLabQcy.readSpatialMode(t)
                    val battery = Drivers.JLabQcy.readBattery(t)
                    val eq = Drivers.JLabQcy.readEq(t)
                    val presets = Drivers.JLabQcy.readEqPresets(t)
                    val touch = Drivers.JLabQcy.readTouch(t)
                    val safeHearing = Drivers.JLabQcy.readSafeHearing(t)
                    listOf(
                        battery?.let(::BudBatteryRow),
                        if (on != null && mode != null) {
                            SpatialRow(
                                Spatial(on, mode),
                                listOf(SpatialMode.MUSIC, SpatialMode.MOVIE),
                            )
                        } else {
                            null
                        },
                        eq?.let { JLabEqRow(it, presets) },
                        touch?.let(::JLabTouchRow),
                        safeHearing?.let(::SafeHearingRow),
                    )
                }

                else -> {
                    return Settings.NONE
                }
            }
        return Settings(rows.filterNotNull(), attempted = true)
    }

    /** Bose's voice prompts from GET_ALL. Only Bose has this writer. */
    private fun bosePrompts(all: BoseAll): VoicePromptsRow? =
        all.voicePrompts?.let {
            VoicePromptsRow(
                it,
                Writability.Writable,
                all.promptLanguage,
                all.supportedLanguages,
            )
        }

    /**
     * This session's driver as [C], or null. Every setter goes through this, so a write
     * meant for another model is refused, not sent.
     */
    private inline fun <reified C> Session.can(): C? = headphones.driver as? C

    /** The noise-cancelling chips to draw; none for a device without it. */
    private val Session.offered: List<AncMode>
        get() = can<AncDriver>()?.offeredModes().orEmpty()

    /** The block-`01` settings every Bose shares, or null if it is not a Bose. */
    private val Session.bose: BoseSettingsDriver?
        get() = can<BoseSettingsDriver>()

    /** The XM4's settings have one implementor, so the model is the capability. */
    private val Session.sony: Drivers.SonyXm4?
        get() = can<Drivers.SonyXm4>()

    /** Every settings write goes through here: drive it, then re-read. */
    private fun <T> applied(
        address: String,
        what: String,
        describe: (T) -> String,
        body: (Session) -> Confirmation<T>?,
    ) = driven(address, what, { it.settingNote(describe) }, body)

    /**
     * [applied] for a write whose outcome is not a [Confirmation] (the JBL gesture
     * write, whose refusal can leave a state its answer does not name). Shares the
     * mode kept across [DeviceState.Busy], the re-read, and the log line.
     */
    private fun <O : Any> driven(
        address: String,
        what: String,
        note: (O) -> Note?,
        body: (Session) -> O?,
    ) = work.execute {
        holding(address) {
            val s = openIfNeeded(address) ?: return@holding
            // Taken before Busy overwrites it, and kept: a settings write does not change the
            // ANC mode, and re-reading it on the JBL could return empty (a keepalive arriving
            // first) and blank the chip.
            val mode = (card(address)?.state as? DeviceState.Ready)?.mode
            update(address, DeviceState.Busy("$what…"))
            val c = runCatching { body(s) }
            c.onFailure {
                if (it is IllegalArgumentException) {
                    update(
                        address,
                        DeviceState.Ready(s.headphones.model, s.offered, mode, refused(it)),
                    )
                    return@holding
                }
                drop(address)
                update(address, DeviceState.Unavailable("lost the connection: ${it.message}"))
                return@holding
            }
            val outcome = c.getOrNull()
            if (outcome == null) {
                val absent =
                    Note("this pair does not have that — nothing was sent", NoteKind.PROBLEM)
                update(
                    address,
                    DeviceState.Ready(
                        s.headphones.model,
                        s.offered,
                        mode,
                        absent,
                    ),
                )
                return@holding
            }
            // Re-read: only `Confirmed` means a read agreed, and the row must show the device's
            // value.
            val settings = runCatching { readSettings(s) }.getOrNull() ?: return@holding
            // The write's outcome and the refresh's values side by side. `eq` is included
            // because `Confirmed` alone does not say which value landed (a tiny drag rounds back
            // and confirms the old value). The JLab's slots go beside its curve: `49` can report
            // a preset index whose stored curve does not match the live bytes ([JLabEq]).
            Log.i(
                LIVE,
                "$what: wrote=$outcome refresh: eq=${settings.get<PresetEqRow>()?.eq?.levels} " +
                    "jlab=${settings.get<JLabEqRow>()} " +
                    "dsee=${settings.get<DseeRow>()?.on} " +
                    "pause=${settings.get<PauseOnRemovalRow>()?.on} " +
                    "chat=${settings.get<SpeakToChatRow>()?.on} " +
                    "voice=${settings.get<FocusOnVoiceRow>()?.on}",
            )
            update(
                address,
                DeviceState.Ready(
                    s.headphones.model,
                    s.offered,
                    mode,
                    note(outcome),
                ),
            )
            emit(screen.withSettings(address, settings))
        }
    }

    private fun card(address: String) = screen.cards.firstOrNull { it.address == address }

    /** A builder refused the value before any frame was sent, so the link is fine. */
    private fun refused(e: IllegalArgumentException) =
        Note("not sent: ${e.message}", NoteKind.PROBLEM)

    override fun setEqPreset(address: String, preset: Int) =
        applied<EqSetting>(address, "setting the equaliser", { "preset ${it.preset}" }) {
            val d = it.can<EqDriver>() ?: return@applied null
            d.setEq(it.transport, preset)
        }

    /** Reports the levels, not the preset: this write leaves the preset unchanged. */
    override fun setEqLevels(address: String, levels: List<Int>) =
        applied<EqSetting>(
            address,
            "setting the equaliser bands",
            { it.levels.joinToString(", ") },
        ) {
            val d = it.sony ?: return@applied null
            d.setEqLevels(it.transport, levels)
        }

    override fun setTone(address: String, bands: BoseBands) =
        applied<BoseBands>(address, "setting the tone controls", { "$it" }) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.setTone(it.transport, bands)
        }

    override fun setMultipoint(address: String, on: Boolean) =
        applied<Boolean>(address, "setting multipoint", { if (it) "on" else "off" }) {
            val d = it.can<MultipointDriver>() ?: return@applied null
            d.setMultipoint(it.transport, on)
        }

    /**
     * The Status echoes the byte written, so it compares directly
     * ([org.xinutec.volume.protocol.BoseCncPersistence]).
     */
    override fun setCncPersistence(address: String, on: Boolean) =
        applied<Boolean>(address, "setting noise persistence", { if (it) "on" else "off" }) { s ->
            val d = s.bose ?: return@applied null
            d.setCncPersistence(s.transport, on)
        }

    override fun setAutoOff(address: String, mode: AutoOff) =
        applied<AutoOff>(address, "setting power off", { it.name }) {
            val d = it.sony ?: return@applied null
            d.setAutoOff(it.transport, mode)
        }

    /**
     * `was` comes from the card, which is what the owner saw when tapping; that is what
     * to restore if the device refuses.
     */
    override fun setGesture(address: String, g: Gesture, want: GestureAction) =
        driven(address, "setting ${g.label}", { it.note(GestureAction::label) }) {
            val was =
                card(address)
                    ?.settings
                    ?.get<GesturesRow>()
                    ?.bindings
                    ?.get(g) ?: GestureAction.NONE
            it.can<JblSharedSettings>()?.writeGesture(it.transport, g, want, was)
        }

    override fun setTimedOff(address: String, v: TimedOff) =
        // The label includes the minutes: a duration chip tapped while off changes only that.
        applied<TimedOff>(
            address,
            "setting power off",
            { "${if (it.on) "on" else "off"}, ${it.minutes} min" },
        ) {
            val d = it.can<JblSharedSettings>() ?: return@applied null
            d.setAutoOff(it.transport, v)
        }

    override fun setCncMode(address: String, slot: Int) =
        applied<CncModes>(
            address,
            "selecting an ANC mode",
            { it.current?.name ?: "slot ${it.active}" },
        ) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.selectMode(it.transport, slot)
        }

    override fun setWindBlock(address: String, slot: Int, on: Boolean) =
        applied<CncModes>(
            address,
            "setting wind block",
            { m ->
                m.modes.firstOrNull { it.slot == slot }?.let {
                    "${it.name}: wind block ${if (it.windBlock) "on" else "off"}, level ${it.level}"
                } ?: "unknown"
            },
        ) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.setWindBlock(it.transport, slot, on)
        }

    override fun createCncMode(address: String, slot: Int, name: BosePromptName, level: Int) =
        applied<CncModes>(
            address,
            "creating an ANC mode",
            { it.modes.firstOrNull { m -> m.slot == slot }?.name ?: "nothing" },
        ) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.createMode(it.transport, slot, name, level)
        }

    override fun deleteCncMode(address: String, slot: Int) =
        applied<CncModes>(
            address,
            "deleting an ANC mode",
            { "${it.modes.count { m -> m.editable }} of your own left" },
        ) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.deleteMode(it.transport, slot)
        }

    /** Sent on release, not per slider step. */
    override fun setCncLevel(address: String, slot: Int, level: Int) =
        applied<CncModes>(
            address,
            "setting an ANC level",
            { m -> m.current?.let { "${it.name} at ${it.level}" } ?: "unknown" },
        ) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.setModeLevel(it.transport, slot, level)
        }

    override fun setStandby(address: String, minutes: Int) =
        applied<BoseStandby>(
            address,
            "setting standby timer",
            // Named as on the card, so the log does not say "0 min".
            { if (it.minutes == 0) "never" else "${it.minutes} min" },
        ) {
            val d = it.bose ?: return@applied null
            d.setStandby(it.transport, minutes)
        }

    override fun setName(address: String, name: String) =
        applied<String>(address, "renaming", { it }) {
            // The device's answer, not the request: if it trimmed or refused the name, the
            // card shows what it reports.
            val d = it.bose ?: return@applied null
            d.setName(it.transport, name)
        }

    override fun forgetDevice(address: String, device: BoseAddress) =
        driven<Forget>(address, "forgetting a device", { outcome ->
            when (outcome) {
                is Forget.Connected -> {
                    Note(
                        "${outcome.name ?: "that device"} is connected — forgetting it " +
                            "would disconnect it, and this app refuses that",
                        NoteKind.PROBLEM,
                    )
                }

                Forget.StillThere -> {
                    Note("the headphones still list it", NoteKind.PROBLEM)
                }

                Forget.Unverifiable -> {
                    Note("the list did not come back; nothing confirmed", NoteKind.CAUTION)
                }

                Forget.Forgot -> {
                    null
                }
            }
        }) { it.can<Drivers.BoseQc35>()?.forget(it.transport, device) }

    override fun startPairing(address: String) =
        applied<Boolean>(
            address,
            "opening for a new device",
            { if (it) "ready" else "not ready" },
        ) {
            val d = it.can<Drivers.BoseQc35>() ?: return@applied null
            d.startPairing(it.transport)
        }

    override fun setVoicePrompts(address: String, on: Boolean) =
        applied<Boolean>(address, "setting voice prompts", { if (it) "on" else "off" }) {
            val d = it.bose ?: return@applied null
            d.setVoicePrompts(it.transport, on)
        }

    override fun setPromptLanguage(address: String, language: BoseVoicePromptLanguage) =
        applied<BoseVoicePromptLanguage>(
            address,
            "setting prompt language",
            { it.name.lowercase().replace('_', ' ') },
        ) {
            val d = it.bose ?: return@applied null
            d.setPromptLanguage(it.transport, language)
        }

    override fun setSelfVoice(address: String, level: SidetoneLevel) =
        applied<SidetoneLevel>(address, "setting self voice", { it.name.lowercase() }) {
            val d = it.bose ?: return@applied null
            d.setSelfVoice(it.transport, level)
        }

    override fun setSpatial(address: String, v: Spatial) =
        applied<Spatial>(
            address,
            "setting spatial sound",
            { "${if (it.on) "on" else "off"}, ${it.mode.name.lowercase()}" },
        ) {
            val d = it.can<SpatialDriver>() ?: return@applied null
            d.setSpatial(it.transport, v)
        }

    /**
     * Raising this raises how loud the headphones can get. Writable at the user's
     * explicit request. Re-reads: `69` answers `01` for every level.
     */
    override fun setSafeHearing(address: String, level: JLabSafeHearing.Level) =
        applied<JLabSafeHearing.Level>(
            address,
            "setting safe hearing",
            { it.name.lowercase() },
        ) {
            val d = it.can<Drivers.JLabQcy>() ?: return@applied null
            d.setSafeHearing(it.transport, level)
        }

    /**
     * Can raise band levels: the stored presets are flat while the live Custom curve is
     * cut in two bands. Writable at the user's explicit request.
     */
    override fun setJlabEq(address: String, curve: JLabCurve) =
        applied<JLabCurve>(
            address,
            "setting the equaliser",
            { "preset ${it.preset}" },
        ) {
            val d = it.can<Drivers.JLabQcy>() ?: return@applied null
            d.setEq(it.transport, curve)
        }

    override fun setVoiceAware(address: String, v: VoiceAware) =
        applied<VoiceAware>(
            address,
            "setting voiceaware",
            { "${if (it.on) "on" else "off"}, ${it.level.name.lowercase()}" },
        ) {
            val d = it.can<JblSharedSettings>() ?: return@applied null
            d.setVoiceAware(it.transport, v)
        }

    override fun setSmartTalk(address: String, v: SmartTalk) =
        applied<SmartTalk>(
            address,
            "setting smart talk",
            { "${if (it.on) "on" else "off"}, ${it.timeout.seconds} s" },
        ) {
            val d = it.can<Drivers.JblBes>() ?: return@applied null
            d.setSmartTalk(it.transport, v)
        }

    override fun setLowVolumeEq(address: String, on: Boolean) =
        applied<Boolean>(
            address,
            "setting low volume dynamic eq",
            { if (it) "on" else "off" },
        ) {
            val d = it.can<Drivers.JblBes>() ?: return@applied null
            d.setLowVolumeEq(it.transport, on)
        }

    /**
     * The XM4's on/off settings, through [SonyXm4.setSwitch], which writes and reads
     * back. [setTouchPanel] uses it too, further down. Other devices are told so and
     * sent nothing.
     */
    override fun setDsee(address: String, on: Boolean) = sonySwitch(address, "dsee", SonyDsee, on)

    override fun setPauseOnRemoval(address: String, on: Boolean) =
        sonySwitch(address, "pause on removal", SonyPauseOnRemoval, on)

    override fun setSpeakToChat(address: String, on: Boolean) =
        sonySwitch(address, "speak-to-chat", SonySpeakToChat, on)

    /** No read-back: the link drops as the device acts. The card follows the radio. */
    override fun powerOff(address: String) =
        work.execute {
            holding(address) {
                val s = openIfNeeded(address) ?: return@holding
                update(address, DeviceState.Busy("switching off…"))
                // A `when`, not a cast, so a device without power-off cannot crash the worker.
                val sent =
                    runCatching {
                        when (val d = s.headphones.driver) {
                            is Drivers.SonyXm4 -> d.powerOff(s.transport)
                            Drivers.JblBes -> Drivers.JblBes.powerOff(s.transport)
                            else -> Log.i(LIVE, "$address cannot be switched off from here")
                        }
                    }
                // The link may drop before the send returns, so a throw is not a refusal.
                Log.i(LIVE, "power off to $address: ${sent.fold({ "sent" }, { "$it" })}")
                drop(address)
            }
        }

    override fun setVoiceGuidance(address: String, on: Boolean) =
        applied<Boolean>(address, "setting voice guidance", { if (it) "on" else "off" }) {
            val d = it.sony ?: return@applied null
            d.setVoiceGuidance(it.transport, on)
        }

    override fun setTouchPanel(address: String, on: Boolean) =
        sonySwitch(address, "the touch panel", SonyTouchPanel, on)

    /**
     * Asks the XM4 to change its CUSTOM key. May end with a question on the card: the
     * device will not commit until its alert is answered, and yes drops the audio link.
     * [answerButton] continues.
     */
    override fun setSonyButton(address: String, action: SonyButton.Action) =
        work.execute {
            holding(address) {
                val s = openIfNeeded(address) ?: return@holding
                val d = s.headphones.driver as? Drivers.SonyXm4 ?: return@holding
                when (d.beginButtonWrite(s.transport, action)) {
                    ButtonWrite.Asks -> {
                        emit(
                            screen.asking(
                                address,
                                "Changing the button disconnects and reconnects the " +
                                    "headphones. Change it to ${pretty(action.name)}?",
                            ),
                        )
                    }

                    ButtonWrite.Unchanged -> {
                        // No alert means nothing changed (including choosing the current value).
                        // Re-read.
                        refresh(address, s)
                    }
                }
            }
        }

    /**
     * Passes the owner's answer to the device. A yes takes the link down, so the
     * session is dropped and reopened before the read-back
     * ([Drivers.SonyXm4.answerButtonAlert]).
     */
    override fun answerButton(address: String, yes: Boolean) =
        work.execute {
            emit(screen.asking(address, null))
            holding(address) {
                val s = openIfNeeded(address) ?: return@holding
                val d = s.headphones.driver as? Drivers.SonyXm4 ?: return@holding
                d.answerButtonAlert(s.transport, yes)
                if (!yes) {
                    refresh(address, s)
                    return@holding
                }
                // The link is already down after a yes. Reopening races the device's own
                // reconnect, so this retries; a single attempt after 6 s sometimes lost and left
                // the pre-change value on the card.
                update(address, DeviceState.Busy("reconnecting…"))
                drop(address)
                // Loop on the read, not the socket: the XM4's link is back within a second, but
                // its control channel answers nothing for a while longer.
                repeat(RECONNECT_TRIES) {
                    Thread.sleep(RECONNECT_STEP_MS)
                    val again = openIfNeeded(address)
                    if (again != null && refresh(address, again)) return@holding
                    // That session answers nothing; discard it.
                    drop(address)
                }
                // Say so rather than show the old value: the write almost certainly landed (it is
                // what dropped the link), but cannot be checked until the pair is back.
                update(
                    address,
                    DeviceState.Unavailable(
                        "changed it, but the headphones have not come back yet",
                    ),
                )
            }
        }

    /** Re-reads everything onto the card; false if the device answered nothing. */
    private fun refresh(address: String, s: Session): Boolean {
        describe(address, s)
        val read = runCatching { readSettings(s) }.getOrNull()
        // Logs the state before and after the read: a reconnected link can open and still
        // return nothing.
        val before = card(address)?.state
        read?.let { emit(screen.withSettings(address, it)) }
        Log.i(
            LIVE,
            "refresh $address: read button=${read?.get<SonyButtonRow>()?.action} " +
                "state=$before → card now ${card(address)?.settings?.get<SonyButtonRow>()?.action}",
        )
        return read != null
    }

    /** Takes the whole [ChatDetail]: the frame carries all three fields. */
    override fun setChatDetail(address: String, detail: ChatDetail) =
        applied<ChatDetail>(address, "setting speak-to-chat detail", { it.sensitivity.name }) {
            val d = it.sony ?: return@applied null
            d.setChatDetail(it.transport, detail)
        }

    private fun sonySwitch(address: String, what: String, switch: SonySwitch, on: Boolean) =
        applied<Boolean>(address, "setting $what", { if (it) "on" else "off" }) {
            val d = it.sony ?: return@applied null
            d.setSwitch(it.transport, switch, on)
        }

    /**
     * Ambient mode only. [Drivers.SonyXm4.setFocusOnVoice] checks, since the screen's
     * copy of the mode can be stale; the UI also hides it outside ambient.
     */
    override fun setFocusOnVoice(address: String, on: Boolean) =
        applied<Boolean>(address, "setting focus on voice", { if (it) "on" else "off" }) {
            val d = it.sony ?: return@applied null
            d.setFocusOnVoice(it.transport, on)
        }

    /** The in-ear guard is in the UI, so a device that cannot sound gets no button. */
    override fun findBud(address: String, bud: Bud, on: Boolean) {
        val what = if (on) "sounding the ${bud.label} bud" else "stopping the ${bud.label} bud"
        driven<Unit>(address, what, { null }) {
            it.can<Drivers.JblLivePro2>()?.findBud(it.transport, bud, on)
        }
    }

    /**
     * Dispatched on the driver: the payloads differ by model, and the wrong model's
     * bytes would write the wrong thing rather than fail.
     */
    override fun setSmartAv(address: String, v: SmartAv) =
        applied<SmartAv>(address, "setting smart audio & video", { it.name.lowercase() }) {
            val d = it.can<SmartAvDriver>() ?: return@applied null
            d.setSmartAv(it.transport, v)
        }

    override fun setAutoPlay(address: String, on: Boolean) =
        applied<Boolean>(address, "setting auto play and pause", { if (it) "on" else "off" }) {
            val d = it.can<JblSharedSettings>() ?: return@applied null
            d.setAutoPlay(it.transport, on)
        }

    override fun setBalance(address: String, v: Balance) =
        applied<Balance>(address, "setting the balance", { if (it.on) "on" else "off" }) {
            val d = it.can<JblSharedSettings>() ?: return@applied null
            d.setBalance(it.transport, v)
        }

    override fun setCurve(address: String, curve: EqCurve) =
        applied<EqCurve>(address, "setting the equaliser", { "table ${it.table.id}" }) {
            val d = it.can<Drivers.JblBes>() ?: return@applied null
            d.setCurve(it.transport, curve)
        }

    override fun setSoundQuality(address: String, mode: SoundQuality) =
        applied<SoundQuality>(address, "setting sound quality", { it.name }) {
            val d = it.sony ?: return@applied null
            d.setSoundQuality(it.transport, mode)
        }

    override fun setButton(address: String, action: BoseButton.Action) =
        applied<BoseButton.Action>(address, "setting the button", { it.name }) {
            val d = it.can<Drivers.BoseQc45>() ?: return@applied null
            d.setButton(it.transport, action)
        }

    private fun openIfNeeded(address: String): Session? {
        Sessions.existing(address)?.let { return describe(address, it) }
        val device =
            try {
                adapter?.bondedDevices?.firstOrNull { it.address == address }
            } catch (expected: SecurityException) {
                null
            }
        if (adapter == null || device == null) {
            update(address, DeviceState.Unavailable("no longer bonded"))
            return null
        }
        val uuids =
            device.uuids
                ?.map { it.uuid.toString() }
                ?.toSet()
                .orEmpty()
        // A device known to have no control channel is not probed again: the probe writes
        // two Bose frames, and this runs on every connect broadcast.
        (screen.cards.firstOrNull { it.address == address }?.state as? DeviceState.NoControl)
            ?.let { return null }
        update(address, DeviceState.Busy("connecting…"))
        var why = "would not connect"
        var durable = false
        val session =
            Control.connect(
                context,
                adapter,
                device,
                device.name.orEmpty(),
                uuids,
                resolveLe = { model, advertises ->
                    update(address, DeviceState.Busy("looking for $model over LE…"))
                    Scan.find(adapter, advertises, 25_000)?.device
                },
                onNote = { why = it },
                onNoControl = { durable = true },
            )
        if (session == null) {
            update(
                address,
                if (durable) DeviceState.NoControl(why) else DeviceState.Unavailable(why),
            )
            return null
        }
        Sessions.remember(address, session)
        return describe(address, session)
    }

    /**
     * Fills in a card from an open session: model, modes and current mode. Also called
     * when the session already exists: the tile may have opened it before the screen
     * asked, and skipping this left the card on [DeviceState.Idle].
     */
    private fun describe(address: String, session: Session): Session {
        update(address, DeviceState.Busy("reading…"))
        val mode =
            session.can<AncDriver>()?.let { d ->
                runCatching { d.read(session.transport) }.getOrNull()
            }
        // The device's name over the bonded record, which may be a truncated LE
        // advertisement name.
        runCatching { session.headphones.driver.name(session.transport) }
            .getOrNull()
            ?.let { rename(address, it) }
        // A read that did not answer is PROBLEM, not CAUTION: retrying can fix it.
        val note =
            when (
                noMode(session.headphones.driver, mode)
            ) {
                null -> {
                    null
                }

                // No note: a speaker has no ANC, so there is nothing to explain.
                NoMode.NO_MODES -> {
                    null
                }

                NoMode.UNANSWERED -> {
                    Note(
                        "could not read it — the link may have gone; reconnect to retry",
                        NoteKind.PROBLEM,
                    )
                }
            }
        update(
            address,
            DeviceState.Ready(
                session.headphones.model,
                session.offered,
                mode,
                note,
            ),
        )
        return session
    }

    private fun drop(address: String) = Sessions.drop(address)

    /**
     * Releases the radio links now that the app is off screen. The cards stay, so
     * coming back shows them immediately.
     *
     * In split screen both halves stay resumed and `onStop` never fires; the lease sweep
     * in [Sessions] is what releases then.
     */
    fun release() = Sessions.releaseAll()

    /**
     * The activity is going; the process and its channels are not. Unwatches, or
     * [Sessions] (process-level) would keep this controller and push updates to a dead
     * screen.
     */
    fun closeAll() {
        Sessions.unwatch(watcher)
        Sessions.releaseAll()
    }

    /**
     * Re-stamps which card owns the media volume, on the audio framework's own event
     * (`AudioDeviceCallback`), not on card state changes: a [DeviceState.NoControl] card
     * has no state changes, and missed becoming the output when another pair left.
     */
    fun outputsChanged() =
        work.execute { emit(screen.copy(activeAddress = Active.address(context))) }

    private fun update(address: String, state: DeviceState) = emit(screen.with(address, state))

    private fun rename(address: String, name: String) = emit(screen.renamed(address, name))

    private fun emit(next: Screen) {
        screen = next
        onScreen(next)
    }

    /** Same formatting as the card's chips, so the question names what was tapped. */
    private fun pretty(name: String) =
        name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    private companion object {
        /**
         * Wait between attempts to reopen after a commit dropped the link. The XM4
         * reconnects on its own schedule; reopening too early gets a refused socket.
         */
        const val RECONNECT_STEP_MS = 3_000L

        /** `3 s x 8` = 24 s, after which the card says it could not check. */
        const val RECONNECT_TRIES = 8

        /**
         * How long a control channel stays open after its last use. A backstop for a screen
         * left open; [release] on background is the main mechanism.
         *
         * Long because reopening costs a second on RFCOMM and up to 25 on the JBL, and
         * nothing else needs the channel once the vendor apps are gone.
         */
        const val IDLE_MS = 120_000L
    }
}
