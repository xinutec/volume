package org.xinutec.volume

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.AdvancedAncRow
import org.xinutec.volume.protocol.AuracastRow
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.AutoOffRow
import org.xinutec.volume.protocol.AutoPlayRow
import org.xinutec.volume.protocol.BalanceRow
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseButtonRow
import org.xinutec.volume.protocol.BoseCncModes
import org.xinutec.volume.protocol.BosePromptName
import org.xinutec.volume.protocol.BoseStandbyTimer
import org.xinutec.volume.protocol.Bud
import org.xinutec.volume.protocol.BudBatteryRow
import org.xinutec.volume.protocol.ChatDetailRow
import org.xinutec.volume.protocol.ChatSensitivity
import org.xinutec.volume.protocol.CncPersistenceRow
import org.xinutec.volume.protocol.CncRow
import org.xinutec.volume.protocol.CodecRow
import org.xinutec.volume.protocol.ConnectionsRow
import org.xinutec.volume.protocol.CurveEqRow
import org.xinutec.volume.protocol.DseeRow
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
import org.xinutec.volume.protocol.PauseOnRemovalRow
import org.xinutec.volume.protocol.PowerOffRow
import org.xinutec.volume.protocol.PresetEqRow
import org.xinutec.volume.protocol.PsapRow
import org.xinutec.volume.protocol.SafeHearingRow
import org.xinutec.volume.protocol.SelfVoiceRow
import org.xinutec.volume.protocol.Setting
import org.xinutec.volume.protocol.Settings
import org.xinutec.volume.protocol.SidetoneLevel
import org.xinutec.volume.protocol.SmartAvRow
import org.xinutec.volume.protocol.SmartTalkRow
import org.xinutec.volume.protocol.SonyButtonRow
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.SoundQualityRow
import org.xinutec.volume.protocol.SpatialRow
import org.xinutec.volume.protocol.SpeakToChatRow
import org.xinutec.volume.protocol.StandbyRow
import org.xinutec.volume.protocol.TalkTimeout
import org.xinutec.volume.protocol.ToneRow
import org.xinutec.volume.protocol.TouchPanelRow
import org.xinutec.volume.protocol.VoiceAwareRow
import org.xinutec.volume.protocol.VoiceGuidanceRow
import org.xinutec.volume.protocol.VoiceLevel
import org.xinutec.volume.protocol.VoicePromptsRow
import org.xinutec.volume.protocol.VolumeLimitRow
import org.xinutec.volume.protocol.Writability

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
internal fun SettingsSection(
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
            // What the device says it has, or its branch's fallback when it would not say.
            Chips(row.presets, eq.preset, {
                naming(it) ?: "preset $it"
            }, rowGap = 8.dp) { actions.setEqPreset(address, it) }
            EqBands(address, eq, row.bands, actions)
        }

        is ToneRow -> {
            val t = row.tone
            SettingLabel(
                "Tone",
                "bass ${signed(t.bass)} · mid ${signed(t.mid)} · treble ${signed(t.treble)} dB",
            )
            // Bose Music's buttons with its numbers: app presets, sent as three band writes.
            Chips(
                BOSE_TONE,
                BOSE_TONE.firstOrNull { it.second == t },
                { it.first },
                rowGap = 8.dp,
            ) {
                actions.setTone(address, it.second)
            }
        }

        is CurveEqRow -> {
            CurveEqControls(row, address, actions)
        }

        is IdleTimerRow -> {
            IdleTimerControls(row, address, actions)
        }

        is SpatialRow -> {
            SpatialControls(row, address, actions)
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
            Chips(VoiceLevel.entries, v.level, {
                it.name.lowercase()
            }) { actions.setVoiceAware(address, v.copy(level = it)) }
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
            Chips(TalkTimeout.entries, v.timeout, {
                "${it.seconds} s"
            }) { actions.setSmartTalk(address, v.copy(timeout = it)) }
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
            // What this model has ([SmartAvRow.options]); a mode without a known payload
            // cannot be written.
            Chips(row.options, v, { it.name.lowercase() }) { actions.setSmartAv(address, it) }
        }

        is FindBudsRow -> {
            FindBudsControls(row, address, actions)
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
            VoicePromptControls(row, address, actions)
        }

        is NameRow -> {
            NameControls(row, name, address, actions)
        }

        is ConnectionsRow -> {
            ConnectionControls(row, address, actions)
        }

        is CncRow -> {
            CncControls(row, address, actions)
        }

        is StandbyRow -> {
            val st = row.standby
            SettingLabel("Standby timer", standbyLabel(st.minutes))
            // The vendor app's six values and its word for zero (BoseStandbyTimer.OFFERED).
            Chips(BoseStandbyTimer.OFFERED, st.minutes, {
                standbyLabel(it)
            }) { actions.setStandby(address, it) }
        }

        is SelfVoiceRow -> {
            val level = row.level
            SettingLabel("Self voice", level.name.lowercase())
            Chips(
                SidetoneLevel.entries,
                level,
                { it.name.lowercase() },
            ) { actions.setSelfVoice(address, it) }
        }

        is AdvancedAncRow -> {
            AdvancedAncValues(row)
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
            JLabEqControls(row, address, actions)
        }

        is SafeHearingRow -> {
            SafeHearingControls(row, address, actions)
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
            GestureControls(row, address, actions)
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
            ChatDetailControls(row, address, actions)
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
            Chips(AutoOff.entries, mode, { autoOffLabel(it) }) { actions.setAutoOff(address, it) }
        }

        is SoundQualityRow -> {
            val mode = row.mode
            SettingLabel("Sound quality", qualityLabel(mode))
            Chips(
                SoundQuality.entries,
                mode,
                { qualityLabel(it) },
            ) { actions.setSoundQuality(address, it) }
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
            Chips(
                row.options,
                row.action,
                { prettyAction(it.name) },
            ) { actions.setSonyButton(address, it) }
        }

        is BoseButtonRow -> {
            SettingLabel("Button", prettyAction(row.action.name))
            Chips(BoseButton.Action.entries, row.action, {
                prettyAction(it.name)
            }) { actions.setButton(address, it) }
        }
    }
}

@Composable
private fun CncControls(row: CncRow, address: String, actions: SettingActions) {
    val cnc = row.cnc
    var confirmDelete by remember { mutableStateOf<BoseCncModes.Mode?>(null) }
    var addingAt by remember { mutableStateOf<Int?>(null) }

    confirmDelete?.let { m ->
        // Says what cannot be undone: the level and the name go, and this app cannot
        // restore them.
        ConfirmDialog(
            "Delete ${m.name}?",
            "The headphones keep four mode slots and two are built in. " +
                "Deleting ${m.name} frees its slot; its level of ${m.level} is not kept.",
            yes = "Delete",
            no = "Keep it",
            destructive = true,
            onNo = { confirmDelete = null },
        ) {
            actions.deleteCncMode(address, m.slot)
            confirmDelete = null
        }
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
    Chips(cnc.modes, cnc.modes.firstOrNull { it.slot == cnc.active }, { it.name }) {
        actions.setCncMode(address, it.slot)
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

@Composable
private fun FindBudsControls(row: FindBudsRow, address: String, actions: SettingActions) {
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

@Composable
private fun ChatDetailControls(row: ChatDetailRow, address: String, actions: SettingActions) {
    val d = row.detail
    // Three controls, one frame: each chip sends the whole [ChatDetail] with one field
    // changed ([SonyChatDetail]).
    //
    // Titles are Sony's. Exception: Sony also titles the ambient-mode `AsmId` setting
    // "Voice passthrough", so that row below keeps "Focus on Voice" to keep the two
    // apart. Chip labels are this app's ("auto", "high", "low"), not Sony's
    // "H Sensitivity".
    SettingLabel("Voice Detect Sensitivity", d.sensitivity.name.lowercase())
    Chips(ChatSensitivity.entries, d.sensitivity, {
        it.name.lowercase()
    }) { actions.setChatDetail(address, d.copy(sensitivity = it)) }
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
    Chips(ModeOutTime.entries, d.modeOutTime, {
        if (it.seconds ==
            0
        ) {
            "never"
        } else {
            "${it.seconds} s"
        }
    }) { actions.setChatDetail(address, d.copy(modeOutTime = it)) }
}

@Composable
private fun JLabEqControls(row: JLabEqRow, address: String, actions: SettingActions) {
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

@Composable
private fun GestureControls(row: GesturesRow, address: String, actions: SettingActions) {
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

@Composable
private fun NameControls(row: NameRow, name: String, address: String, actions: SettingActions) {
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

@Composable
private fun ConnectionControls(row: ConnectionsRow, address: String, actions: SettingActions) {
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

@Composable
private fun AdvancedAncValues(row: AdvancedAncRow) {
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

@Composable
private fun SafeHearingControls(row: SafeHearingRow, address: String, actions: SettingActions) {
    val level = row.level
    // The label names the direction ("Default" is the least protective). Chips are
    // ordered most protective first, the reverse of the device's numbering.
    SettingLabel("Safe hearing", safeHearingLabel(level))
    Text(
        "hearing protection — raising this raises how loud they can get",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
    Chips(
        listOf(
            JLabSafeHearing.Level.DB_85,
            JLabSafeHearing.Level.DB_95,
            JLabSafeHearing.Level.DEFAULT,
        ),
        level,
        ::safeHearingLabel,
    ) { actions.setSafeHearing(address, it) }
}

@Composable
private fun SpatialControls(row: SpatialRow, address: String, actions: SettingActions) {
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
    Chips(
        row.modes,
        v.mode,
        { it.name.lowercase() },
    ) { actions.setSpatial(address, v.copy(mode = it)) }
}

@Composable
private fun IdleTimerControls(row: IdleTimerRow, address: String, actions: SettingActions) {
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
    Chips(JBL_IDLE_MINUTES, v.minutes, {
        idleLabel(it)
    }) { actions.setTimedOff(address, v.copy(minutes = it)) }
}

@Composable
private fun VoicePromptControls(row: VoicePromptsRow, address: String, actions: SettingActions) {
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
    Chips(row.languages, row.language, {
        it.name.lowercase().replace('_', ' ')
    }) { actions.setPromptLanguage(address, it) }
}

@Composable
private fun CurveEqControls(row: CurveEqRow, address: String, actions: SettingActions) {
    val c = row.curve
    // The name is looked up from both the table id and the ten gains, so "Jazz" shows
    // only if both match what the app sent; otherwise "custom" with the table id.
    SettingLabel(
        "Equaliser",
        JBL_CURVES.firstOrNull { it.second == c }?.first
            ?: "custom · ${JBL_EQ_PRESETS[c.table] ?: "table ${c.table.id}"}",
    )
    Chips(JBL_CURVES, JBL_CURVES.firstOrNull { it.second == c }, { it.first }, rowGap = 8.dp) {
        actions.setCurve(address, it.second)
    }
    Text(
        // Non-breaking space, so a line never breaks between a band and its gain.
        c.bands.joinToString(" · ") { "${hz(it.hz)}\u00A0${db(it.gain)}" },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
