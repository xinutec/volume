package org.xinutec.volume

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.xinutec.volume.protocol.AdvancedAncRow
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AuracastRow
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.AutoOffRow
import org.xinutec.volume.protocol.AutoPlayRow
import org.xinutec.volume.protocol.BalanceRow
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseButtonRow
import org.xinutec.volume.protocol.BoseCncModes
import org.xinutec.volume.protocol.BosePromptName
import org.xinutec.volume.protocol.BoseStandbyTimer
import org.xinutec.volume.protocol.BoseVoicePromptLanguage
import org.xinutec.volume.protocol.Bud
import org.xinutec.volume.protocol.BudBatteryRow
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
import org.xinutec.volume.protocol.FindBudsRow
import org.xinutec.volume.protocol.FocusOnVoiceRow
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
import org.xinutec.volume.protocol.SettingGroup
import org.xinutec.volume.protocol.SidetoneLevel
import org.xinutec.volume.protocol.SmartAvRow
import org.xinutec.volume.protocol.SmartTalk
import org.xinutec.volume.protocol.SmartTalkRow
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SonyButtonRow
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

/** Bose Music's buttons, with the values it sends. */
private val BOSE_TONE =
    listOf(
        "Flat" to BoseBands(0, 0, 0),
        "Bass boost" to BoseBands(bass = 8, mid = 0, treble = 0),
        "Treble boost" to BoseBands(bass = 0, mid = 0, treble = 6),
    )

/** Where Bose Music starts a new mode: the middle of the scale. */
private const val NEW_MODE_LEVEL = 5

internal fun title(g: SettingGroup) =
    when (g) {
        SettingGroup.NOISE -> "Noise control"
        SettingGroup.SOUND -> "Sound"
        SettingGroup.VOICE -> "When you talk"
        SettingGroup.CONTROLS -> "Controls"
        SettingGroup.POWER -> "Power"
        SettingGroup.CONNECTION -> "Connection"
        SettingGroup.DEVICE -> "Device"
    }

private fun onOff(on: Boolean) = if (on) "On" else "Off"

private fun minutes(m: Int) = if (m >= 60 && m % 60 == 0) "${m / 60} hr" else "$m min"

/** `UK_ENGLISH` is "UK English". */
private fun language(l: BoseVoicePromptLanguage) =
    l.name.split('_').joinToString(" ") { if (it.length == 2) it else words(it) }

private fun safeHearing(l: JLabSafeHearing.Level) =
    when (l) {
        JLabSafeHearing.Level.DB_85 -> "85 dB"
        JLabSafeHearing.Level.DB_95 -> "95 dB"
        JLabSafeHearing.Level.DEFAULT -> "No limit"
    }

/**
 * One setting of [card], drawn as what it is: a switch, a choice, a curve, a value. A
 * setting the device will not let anyone change is a value.
 */
@Composable
internal fun SettingRow(row: Setting, card: DeviceCard, actions: SettingActions) {
    val address = card.address
    when (row) {
        is CncRow -> {
            CncModeRows(row, address, actions)
        }

        is FocusOnVoiceRow -> {
            // Asked of the mode, not of the row: the mode can change after the settings were read.
            val ambient = (card.state as? DeviceState.Ready)?.mode == AncMode.AMBIENT
            Toggle("Focus on voice", row.on, if (ambient) null else "In Ambient only", ambient) {
                actions.setFocusOnVoice(address, it)
            }
        }

        is AdvancedAncRow -> {
            Line("ANC tuning", row.value.tuning?.let { words(it.name) } ?: "Unknown")
        }

        is CncPersistenceRow -> {
            Toggle("Keep noise setting", row.on, "No effect found so far") {
                actions.setCncPersistence(address, it)
            }
        }

        is PresetEqRow -> {
            Equaliser(
                presets = row.presets.map { row.names[it] ?: "Preset $it" },
                chosen = row.presets.indexOf(row.eq.preset),
                onPreset = { actions.setEqPreset(address, row.presets[it]) },
                // The first level is Sony's CLEAR BASS, which has no frequency.
                bands =
                    (listOf("Clear bass") + row.bands.map(::hz))
                        .zip(row.eq.levels) { name, gain -> Band(name, gain.toFloat()) },
                onBands = { actions.setEqLevels(address, it) },
            )
        }

        is ToneRow -> {
            val t = row.tone
            Equaliser(
                presets = BOSE_TONE.map { it.first },
                chosen = BOSE_TONE.indexOfFirst { it.second == t },
                onPreset = { actions.setTone(address, BOSE_TONE[it].second) },
                bands =
                    listOf("Bass" to t.bass, "Mid" to t.mid, "Treble" to t.treble)
                        .map { (name, gain) -> Band(name, gain.toFloat()) },
                onBands = { (bass, mid, treble) ->
                    actions.setTone(address, BoseBands(bass, mid, treble))
                },
            )
        }

        is CurveEqRow -> {
            // Named only when the table id and all ten gains match what the vendor app sends.
            val named = JBL_CURVES.indexOfFirst { it.second == row.curve }
            Equaliser(
                presets = JBL_CURVES.map { it.first },
                chosen = named,
                onPreset = { actions.setCurve(address, JBL_CURVES[it].second) },
                bands = row.curve.bands.map { Band(hz(it.hz), it.gain) },
                note =
                    JBL_EQ_PRESETS[row.curve.table]
                        ?.takeIf { named < 0 }
                        ?.let { "Set in JBL's app: $it" },
            )
        }

        is JLabEqRow -> {
            val slots = row.presets.orEmpty()
            Equaliser(
                presets = slots.indices.map { if (it == 3) "Custom" else "Preset ${it + 1}" },
                chosen = row.curve.preset,
                onPreset = { actions.setJlabEq(address, JLabCurve(it, slots[it])) },
                bands = row.curve.levels.map { Band("", it.toFloat()) },
            )
        }

        is LowVolumeEqRow -> {
            Toggle("Low-volume equaliser", row.on) { actions.setLowVolumeEq(address, it) }
        }

        is SpatialRow -> {
            val v = row.value
            Choice(
                "Spatial sound",
                listOf(null) + row.modes,
                v.mode.takeIf { v.on },
                { it?.let { m -> words(m.name) } ?: "Off" },
            ) { actions.setSpatial(address, Spatial(it != null, it ?: v.mode)) }
        }

        is SmartAvRow -> {
            Choice("Smart audio & video", row.options, row.value, { words(it.name) }) {
                actions.setSmartAv(address, it)
            }
        }

        is DseeRow -> {
            Toggle("DSEE Extreme", row.on) { actions.setDsee(address, it) }
        }

        is SoundQualityRow -> {
            Choice(
                "Bluetooth quality",
                SoundQuality.entries,
                row.mode,
                {
                    when (it) {
                        SoundQuality.QUALITY -> "Best sound (LDAC)"
                        SoundQuality.STABLE -> "Stable connection"
                    }
                },
                note = "Changing this reconnects the headphones.",
            ) { actions.setSoundQuality(address, it) }
        }

        is BalanceRow -> {
            Toggle("Left / right balance", row.value.on) {
                actions.setBalance(address, row.value.copy(on = it))
            }
        }

        is SafeHearingRow -> {
            Choice(
                "Loudness limit",
                listOf(
                    JLabSafeHearing.Level.DB_85,
                    JLabSafeHearing.Level.DB_95,
                    JLabSafeHearing.Level.DEFAULT,
                ),
                row.level,
                ::safeHearing,
            ) { actions.setSafeHearing(address, it) }
        }

        is VolumeLimitRow -> {
            Line("Volume limit", onOff(row.on))
        }

        is PsapRow -> {
            Line("Sound amplification", onOff(row.on))
        }

        is LoudnessRow -> {
            Line("Volume", "${row.loudness.level} of ${row.loudness.steps}")
        }

        is SpeakToChatRow -> {
            Toggle("Speak-to-Chat", row.on, "Pauses and lets sound in when you speak") {
                actions.setSpeakToChat(address, it)
            }
        }

        is ChatDetailRow -> {
            // Its details matter only while it is on.
            if (card.settings?.get<SpeakToChatRow>()?.on != true) return
            val d = row.detail
            Choice("Sensitivity", ChatSensitivity.entries, d.sensitivity, { words(it.name) }) {
                actions.setChatDetail(address, d.copy(sensitivity = it))
            }
            Choice(
                "Ends after",
                ModeOutTime.entries,
                d.modeOutTime,
                { if (it == ModeOutTime.NONE) "Until you tap" else "${it.seconds} s" },
            ) { actions.setChatDetail(address, d.copy(modeOutTime = it)) }
            Toggle("Voice passthrough", d.voiceFocus) {
                actions.setChatDetail(address, d.copy(voiceFocus = it))
            }
        }

        is SmartTalkRow -> {
            val v = row.value
            Choice(
                "Smart Talk",
                listOf(null) + TalkTimeout.entries,
                v.timeout.takeIf { v.on },
                { it?.let { t -> "For ${t.seconds} s after you speak" } ?: "Off" },
            ) { actions.setSmartTalk(address, SmartTalk(it != null, it ?: v.timeout)) }
        }

        is VoiceAwareRow -> {
            val v = row.value
            Choice(
                "VoiceAware",
                listOf(null) + VoiceLevel.entries,
                v.level.takeIf { v.on },
                { it?.let { l -> words(l.name) } ?: "Off" },
            ) { actions.setVoiceAware(address, VoiceAware(it != null, it ?: v.level)) }
        }

        is SelfVoiceRow -> {
            // Quietest first; the device numbers them otherwise.
            val order =
                listOf(
                    SidetoneLevel.OFF,
                    SidetoneLevel.LOW,
                    SidetoneLevel.MEDIUM,
                    SidetoneLevel.HIGH,
                )
            Choice("Hear your own voice", order, row.level, { words(it.name) }) {
                actions.setSelfVoice(address, it)
            }
        }

        is SonyButtonRow -> {
            // The device's list, never the enum's, which has actions this one lacks.
            Choice("Custom button", row.options, row.action, ::buttonLabel) {
                actions.setSonyButton(address, it)
            }
        }

        is BoseButtonRow -> {
            Choice("Action button", BoseButton.Action.entries, row.action, { words(it.name) }) {
                actions.setButton(address, it)
            }
        }

        is GesturesRow -> {
            var open by remember { mutableStateOf(false) }
            val set = row.bindings.values.count { it != GestureAction.NONE }
            Line(
                "Buttons and taps",
                "$set of ${row.bindings.size} set",
                Modifier.clickable {
                    open =
                        true
                },
            )
            if (open) {
                Sheet("Buttons and taps", onDismiss = { open = false }) {
                    for ((g, action) in row.bindings) {
                        Choice(
                            g.label.replaceFirstChar { it.uppercase() },
                            GestureAction.offerable,
                            action,
                            { a -> a.label.replaceFirstChar { it.uppercase() } },
                            note = "Not every control takes every action. A refused one is undone.",
                        ) { actions.setGesture(address, g, it) }
                    }
                }
            }
        }

        is JLabTouchRow -> {
            // Both sides carry the same map in every capture ([JLabTouch]).
            val taps =
                JLabTouch.Tap.entries.mapNotNull { tap ->
                    row.bindings[JLabTouch.Side.FIRST to tap]
                        ?.let { "${words(tap.name)}: ${words(it.name).lowercase()}" }
                }
            Line("Touch controls", taps.joinToString("\n"))
        }

        is TouchPanelRow -> {
            Toggle("Touch controls", row.on) { actions.setTouchPanel(address, it) }
        }

        is PauseOnRemovalRow -> {
            Toggle("Pause when taken off", row.on) { actions.setPauseOnRemoval(address, it) }
        }

        is AutoPlayRow -> {
            Toggle("Pause when taken off", row.on) { actions.setAutoPlay(address, it) }
        }

        is IdleTimerRow -> {
            val v = row.timer
            Choice(
                "Switch off when idle",
                listOf(null) + JBL_IDLE_MINUTES,
                v.minutes.takeIf { v.on },
                { it?.let { m -> "After ${minutes(m)}" } ?: "Never" },
            ) { actions.setTimedOff(address, TimedOff(it != null, it ?: v.minutes)) }
        }

        is StandbyRow -> {
            Choice(
                "Switch off when idle",
                BoseStandbyTimer.OFFERED,
                row.standby.minutes,
                { if (it == 0) "Never" else "After ${minutes(it)}" },
            ) { actions.setStandby(address, it) }
        }

        is AutoOffRow -> {
            Toggle("Switch off when taken off", row.mode == AutoOff.WHEN_REMOVED) {
                actions.setAutoOff(address, if (it) AutoOff.WHEN_REMOVED else AutoOff.NEVER)
            }
        }

        PowerOffRow -> {
            val ask =
                askFirst(
                    "Switch off ${card.name}?",
                    "Only their own button switches them on again.",
                    "Switch off",
                ) { actions.powerOff(address) }
            Line("Switch off now", null, Modifier.clickable(onClick = ask))
        }

        is MultipointRow -> {
            if (row.writable) {
                Toggle("Two devices at once", row.on) { actions.setMultipoint(address, it) }
            } else {
                Line(
                    "Two devices at once",
                    "${onOff(row.on)}. These headphones refuse to change it.",
                )
            }
        }

        is ConnectionsRow -> {
            for (d in row.devices) {
                val name = d.name ?: d.address.hex
                val ask =
                    askFirst(
                        "Forget $name?",
                        "It has to be paired again to use these headphones.",
                        "Forget",
                    ) { actions.forgetDevice(address, d.address) }
                // Forgetting a connected device would also disconnect it, and this phone is one.
                Line(name, if (d.connected) "Connected" else "Paired") {
                    if (!d.connected) TextButton(onClick = ask) { Text("Forget") }
                }
            }
            // No way back from here: pairing mode times out by itself.
            Line(
                if (row.pairing == true) "Ready to pair" else "Pair another device",
                modifier = Modifier.clickable { actions.startPairing(address) },
            )
        }

        is CodecRow -> {
            Line("Codec", row.codec)
        }

        is LeAudioRow -> {
            Line("LE Audio", onOff(row.on))
        }

        is AuracastRow -> {
            Line("Auracast", onOff(row.on))
        }

        is NameRow -> {
            // The device's own name; the phone keeps a record that a rename does not touch.
            val held = row.held ?: card.name
            var renaming by remember { mutableStateOf(false) }
            Line("Name", held, Modifier.clickable { renaming = true })
            if (renaming) {
                RenameDialog(held, onDismiss = { renaming = false }) {
                    renaming = false
                    actions.setName(address, it)
                }
            }
        }

        is VoicePromptsRow -> {
            if (row.writable) {
                Toggle("Voice prompts", row.on) { actions.setVoicePrompts(address, it) }
                val now = row.language
                if (row.on && now != null) {
                    Choice("Language", row.languages, now, ::language) {
                        actions.setPromptLanguage(address, it)
                    }
                }
            } else {
                Line("Voice prompts", onOff(row.on))
            }
        }

        is VoiceGuidanceRow -> {
            Toggle("Voice guidance", row.on) { actions.setVoiceGuidance(address, it) }
        }

        is FindBudsRow -> {
            FindBuds(row, address, actions)
        }

        // In the header, not in the list.
        is BatteryRow, is BudBatteryRow -> {}
    }
}

private fun buttonLabel(a: SonyButton.Action) =
    when (a) {
        SonyButton.Action.GOOGLE_ASSISTANT -> "Google Assistant"
        SonyButton.Action.AMAZON_ALEXA -> "Amazon Alexa"
        else -> words(a.name)
    }

/** The QC45's own modes: the selector is on the card; here is what can be done with them. */
@Composable
private fun CncModeRows(row: CncRow, address: String, actions: SettingActions) {
    val m = row.cnc.current
    if (m != null && m.editable) {
        Level(
            "Ambient",
            m.level,
            BoseCncModes.QUIETEST..BoseCncModes.MOST_AWARE,
            onRelease = { actions.setCncLevel(address, m.slot, it) },
        )
        if (m.windBlockMutable) {
            Toggle("Wind block", m.windBlock, "Sets the level by itself") {
                actions.setWindBlock(address, m.slot, it)
            }
        }
        val ask =
            askFirst("Delete ${m.name}?", "Its level, ${m.level}, is not kept.", "Delete") {
                actions.deleteCncMode(address, m.slot)
            }
        Line("Delete ${m.name}", null, Modifier.clickable(onClick = ask))
    }
    val free = row.cnc.free ?: return
    var adding by remember { mutableStateOf(false) }
    Line("Add a mode", modifier = Modifier.clickable { adding = true })
    if (adding) {
        // The vendor's names for this product, not all it knows ([BosePromptName.OFFERED]).
        Picker("Add a mode", BosePromptName.OFFERED, null, { it.label }, onDismiss = {
            adding =
                false
        }) {
            adding = false
            actions.createCncMode(address, free, it, NEW_MODE_LEVEL)
        }
    }
}

/**
 * An action, not a setting: nothing reports whether a bud is sounding, so a chip shows
 * what was last asked for. A bud that reports itself in an ear gets no chip: the tone
 * is piercing.
 */
@Composable
private fun FindBuds(row: FindBudsRow, address: String, actions: SettingActions) {
    val (worn, loose) = Bud.entries.partition { row.inEar.worn(it) }
    Line(
        "Find my buds",
        when (worn.size) {
            0 -> "Plays a loud tone"
            1 -> "The ${worn.single().label} one is in your ear"
            else -> "Both are in your ears"
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (bud in loose) {
                var asked by remember(address) { mutableStateOf(false) }
                FilterChip(
                    selected = asked,
                    onClick = {
                        asked = !asked
                        actions.findBud(address, bud, asked)
                    },
                    label = { Text(words(bud.label)) },
                )
            }
        }
    }
}
