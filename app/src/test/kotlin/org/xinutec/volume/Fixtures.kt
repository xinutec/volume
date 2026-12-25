package org.xinutec.volume

import org.xinutec.volume.protocol.AdvancedAnc
import org.xinutec.volume.protocol.AdvancedAncRow
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AncTuning
import org.xinutec.volume.protocol.AuracastRow
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.AutoOffRow
import org.xinutec.volume.protocol.AutoPlayRow
import org.xinutec.volume.protocol.Balance
import org.xinutec.volume.protocol.BalanceRow
import org.xinutec.volume.protocol.Battery
import org.xinutec.volume.protocol.BatteryRow
import org.xinutec.volume.protocol.BoseAddress
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseButtonRow
import org.xinutec.volume.protocol.BoseCncModes
import org.xinutec.volume.protocol.BoseDevice
import org.xinutec.volume.protocol.BoseLoudness
import org.xinutec.volume.protocol.BoseStandby
import org.xinutec.volume.protocol.BoseVoicePromptLanguage
import org.xinutec.volume.protocol.BudBattery
import org.xinutec.volume.protocol.BudBatteryRow
import org.xinutec.volume.protocol.CabinetStatus
import org.xinutec.volume.protocol.ChatDetail
import org.xinutec.volume.protocol.ChatDetailRow
import org.xinutec.volume.protocol.ChatSensitivity
import org.xinutec.volume.protocol.CncModes
import org.xinutec.volume.protocol.CncPersistenceRow
import org.xinutec.volume.protocol.CncRow
import org.xinutec.volume.protocol.CodecRow
import org.xinutec.volume.protocol.ConnectionsRow
import org.xinutec.volume.protocol.CurveEqRow
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.DseeRow
import org.xinutec.volume.protocol.EqSetting
import org.xinutec.volume.protocol.FindBudsRow
import org.xinutec.volume.protocol.FocusOnVoiceRow
import org.xinutec.volume.protocol.Gesture
import org.xinutec.volume.protocol.GestureAction
import org.xinutec.volume.protocol.GesturesRow
import org.xinutec.volume.protocol.IdleTimerRow
import org.xinutec.volume.protocol.InEar
import org.xinutec.volume.protocol.JBL_CURVES
import org.xinutec.volume.protocol.JLabCurve
import org.xinutec.volume.protocol.JLabEqRow
import org.xinutec.volume.protocol.JLabSafeHearing
import org.xinutec.volume.protocol.JLabTouch
import org.xinutec.volume.protocol.JLabTouchRow
import org.xinutec.volume.protocol.JblEqPreset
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
import org.xinutec.volume.protocol.SmartAv
import org.xinutec.volume.protocol.SmartAvRow
import org.xinutec.volume.protocol.SmartTalk
import org.xinutec.volume.protocol.SmartTalkRow
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SonyButtonRow
import org.xinutec.volume.protocol.SonyEqPresets
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.SoundQualityRow
import org.xinutec.volume.protocol.Spatial
import org.xinutec.volume.protocol.SpatialMode
import org.xinutec.volume.protocol.SpatialRow
import org.xinutec.volume.protocol.SpeakToChatRow
import org.xinutec.volume.protocol.StandbyRow
import org.xinutec.volume.protocol.TalkTimeout
import org.xinutec.volume.protocol.ThothCabinet
import org.xinutec.volume.protocol.ThothDevice
import org.xinutec.volume.protocol.ThothInput
import org.xinutec.volume.protocol.ThothInputDevice
import org.xinutec.volume.protocol.ThothPair
import org.xinutec.volume.protocol.ThothReach
import org.xinutec.volume.protocol.ThothScreen
import org.xinutec.volume.protocol.TimedOff
import org.xinutec.volume.protocol.ToneRow
import org.xinutec.volume.protocol.TouchPanelRow
import org.xinutec.volume.protocol.VoiceAware
import org.xinutec.volume.protocol.VoiceAwareRow
import org.xinutec.volume.protocol.VoiceGuidanceRow
import org.xinutec.volume.protocol.VoiceLevel
import org.xinutec.volume.protocol.VoicePromptsRow
import org.xinutec.volume.protocol.VolumeLimitRow
import java.lang.reflect.Proxy

/** An [T] that does nothing but add what is called to [calls], as `setDsee(aa, true)`. */
internal inline fun <reified T> recording(calls: MutableList<String>): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, m, args ->
        when (m.name) {
            "equals" -> {
                self === args?.get(0)
            }

            "hashCode" -> {
                System.identityHashCode(self)
            }

            "toString" -> {
                T::class.java.simpleName
            }

            // A value class in the signature adds a suffix to the name.
            else -> {
                calls
                    .add(
                        "${m.name.substringBefore('-')}(${args.orEmpty().joinToString()})",
                    ).let { }
            }
        }
    } as T

/** Every device this app drives, each with a full, realistic set of rows. */
object Fixtures {
    private fun sets(vararg r: Setting) = Settings(r.toList(), attempted = true)

    val xm4 =
        DeviceCard(
            "WH-1000XM4",
            "aa",
            DeviceState.Ready(
                "Sony WH-1000XM4",
                listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT),
                AncMode.ANC,
            ),
            settings =
                sets(
                    PresetEqRow(
                        EqSetting(0xa2, listOf(3, 0, 0, 2, 4, 6)),
                        listOf(400, 1000, 2500, 6300, 16000),
                        listOf(0, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0xa0, 0xa1, 0xa2),
                        SonyEqPresets.NAMES,
                    ),
                    MultipointRow(false, writable = false),
                    AutoOffRow(AutoOff.WHEN_REMOVED),
                    SoundQualityRow(SoundQuality.QUALITY),
                    SonyButtonRow(
                        SonyButton.Action.AMBIENT_SOUND_CONTROL,
                        listOf(
                            SonyButton.Action.AMBIENT_SOUND_CONTROL,
                            SonyButton.Action.GOOGLE_ASSISTANT,
                            SonyButton.Action.AMAZON_ALEXA,
                        ),
                    ),
                    BatteryRow(Battery(20, null)),
                    DseeRow(false),
                    PauseOnRemovalRow(true),
                    SpeakToChatRow(false),
                    TouchPanelRow(false),
                    VoiceGuidanceRow(true),
                    CodecRow("LDAC"),
                    PowerOffRow,
                    ChatDetailRow(ChatDetail(ChatSensitivity.AUTO, false, ModeOutTime.MID)),
                    FocusOnVoiceRow(false),
                ),
        )

    private val boseLanguages =
        listOf(
            BoseVoicePromptLanguage.UK_ENGLISH,
            BoseVoicePromptLanguage.US_ENGLISH,
            BoseVoicePromptLanguage.FRENCH,
            BoseVoicePromptLanguage.ITALIAN,
            BoseVoicePromptLanguage.GERMAN,
            BoseVoicePromptLanguage.EUROPEAN_SPANISH,
            BoseVoicePromptLanguage.MEXICAN_SPANISH,
            BoseVoicePromptLanguage.BRAZILIAN_PORTUGUESE,
            BoseVoicePromptLanguage.MANDARIN_CHINESE,
            BoseVoicePromptLanguage.KOREAN,
            BoseVoicePromptLanguage.JAPANESE,
            BoseVoicePromptLanguage.DUTCH,
            BoseVoicePromptLanguage.POLISH,
        )

    val qc45 =
        DeviceCard(
            "Bose QC45",
            "bb",
            DeviceState.Ready("Bose QC45", emptyList(), AncMode.AMBIENT),
            settings =
                sets(
                    ToneRow(BoseBands(8, 0, 0)),
                    MultipointRow(true, writable = true),
                    CncPersistenceRow(true),
                    BoseButtonRow(BoseButton.Action.HEAR_BATTERY_LEVEL),
                    CncRow(
                        CncModes(
                            listOf(
                                BoseCncModes.Mode(0, 1, "Quiet", 0, false),
                                BoseCncModes.Mode(1, 2, "Aware", 10, false),
                                BoseCncModes.Mode(
                                    2,
                                    10,
                                    "Home",
                                    4,
                                    true,
                                    windBlock = false,
                                    windBlockMutable = true,
                                ),
                            ),
                            active = 2,
                            slots = BoseCncModes.Slots(4, 0b0111),
                        ),
                    ),
                    StandbyRow(BoseStandby(20)),
                    SelfVoiceRow(SidetoneLevel.MEDIUM),
                    VoicePromptsRow(
                        true,
                        true,
                        BoseVoicePromptLanguage.US_ENGLISH,
                        boseLanguages.take(8),
                    ),
                    NameRow("Bose QC45"),
                    BatteryRow(Battery(60, null)),
                ),
        )

    val qc35 =
        DeviceCard(
            "Bose QC35",
            "cc",
            DeviceState.Ready(
                "Bose QC35",
                listOf(AncMode.OFF, AncMode.ANC, AncMode.ANC_LOW),
                AncMode.ANC,
            ),
            settings =
                sets(
                    StandbyRow(BoseStandby(0)),
                    SelfVoiceRow(SidetoneLevel.LOW),
                    VoicePromptsRow(true, true, BoseVoicePromptLanguage.UK_ENGLISH, boseLanguages),
                    NameRow("Bose QC35"),
                    ConnectionsRow(
                        listOf(
                            BoseDevice(BoseAddress("aabbccddeeff"), "Pixel", true),
                            BoseDevice(BoseAddress("aabbccddee00"), "MacBook", false),
                            BoseDevice(BoseAddress("aabbccddee01"), "Tablet", false),
                        ),
                        false,
                    ),
                    BatteryRow(Battery(70, null)),
                ),
        )

    private val gestures =
        mapOf(
            Gesture.LEFT_TAP to GestureAction.ANC_AMBIENT,
            Gesture.LEFT_DOUBLE_TAP to GestureAction.TALK_THRU,
            Gesture.LEFT_TRIPLE_TAP to GestureAction.NONE,
            Gesture.LEFT_HOLD to GestureAction.NONE,
            Gesture.RIGHT_TAP to GestureAction.PLAY_PAUSE,
            Gesture.RIGHT_DOUBLE_TAP to GestureAction.NEXT_TRACK,
            Gesture.RIGHT_TRIPLE_TAP to GestureAction.PREVIOUS_TRACK,
            Gesture.RIGHT_HOLD to GestureAction.TALK_TO_ASSISTANT,
        )

    val jblM2 =
        DeviceCard(
            "JBL TOUR ONE M2",
            "dd",
            DeviceState.Ready(
                "JBL Tour One M2",
                listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT, AncMode.TALK_THRU),
                AncMode.AMBIENT,
            ),
            settings =
                sets(
                    CurveEqRow(JBL_CURVES[1].second),
                    IdleTimerRow(TimedOff(true, 30)),
                    VolumeLimitRow(true),
                    SpatialRow(Spatial(false, SpatialMode.MUSIC), SpatialMode.entries),
                    VoiceAwareRow(VoiceAware(true, VoiceLevel.MID)),
                    SmartTalkRow(SmartTalk(false, TalkTimeout.SEC_15)),
                    LowVolumeEqRow(false),
                    SmartAvRow(SmartAv.AUDIO, SmartAv.entries),
                    GesturesRow(gestures),
                    BatteryRow(Battery(90, false), cupsDiffer = true),
                    AutoPlayRow(true),
                    BalanceRow(Balance(false, 100)),
                    PsapRow(false),
                    AdvancedAncRow(AdvancedAnc(AncTuning.ADAPTIVE, 7, 5, 0, 1, 1)),
                    VoicePromptsRow(true, writable = false),
                    LeAudioRow(false),
                    AuracastRow(false),
                    PowerOffRow,
                ),
        )

    val jblLive =
        DeviceCard(
            "JBL LIVE PRO 2 TWS",
            "ee",
            DeviceState.Ready(
                "JBL LIVE PRO 2",
                listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT, AncMode.TALK_THRU),
                AncMode.ANC,
            ),
            settings =
                sets(
                    IdleTimerRow(TimedOff(true, 60)),
                    AutoPlayRow(true),
                    BalanceRow(Balance(false, 100)),
                    VoicePromptsRow(true, writable = false),
                    GesturesRow(gestures),
                    AdvancedAncRow(AdvancedAnc(AncTuning.ADAPTIVE, 7, 5, 0, 1, 1)),
                    VoiceAwareRow(VoiceAware(false, VoiceLevel.LOW)),
                    BatteryRow(Battery(80, false), cupsDiffer = false),
                    PresetEqRow(
                        EqSetting(3, emptyList()),
                        emptyList(),
                        JblEqPreset.NAMES.keys.sorted(),
                        JblEqPreset.NAMES,
                    ),
                    FindBudsRow(InEar(left = false, right = true)),
                    SmartAvRow(SmartAv.AUDIO, listOf(SmartAv.AUDIO, SmartAv.VIDEO)),
                ),
        )

    val jlab =
        DeviceCard(
            "JLab JBuds Sport ANC 4",
            "ff",
            DeviceState.Ready(
                "JLab JBuds Sport ANC 4",
                listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT),
                AncMode.OFF,
            ),
            settings =
                sets(
                    BudBatteryRow(BudBattery(Battery(70, false), Battery(60, false))),
                    SpatialRow(
                        Spatial(false, SpatialMode.MUSIC),
                        listOf(SpatialMode.MUSIC, SpatialMode.MOVIE),
                    ),
                    JLabEqRow(
                        JLabCurve(3, listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
                        List(4) { List(10) { 0 } },
                    ),
                    JLabTouchRow(
                        JLabTouch.Side.entries
                            .flatMap { s ->
                                listOf(
                                    (s to JLabTouch.Tap.ONE_TAP) to JLabTouch.Action.PLAY_PAUSE,
                                    (s to JLabTouch.Tap.TWO_TAPS) to JLabTouch.Action.NEXT_TRACK,
                                    (s to JLabTouch.Tap.THREE_TAPS) to JLabTouch.Action.LAST_TRACK,
                                    (s to JLabTouch.Tap.LONG_PRESS) to
                                        JLabTouch.Action.NOISE_CONTROL,
                                    (s to JLabTouch.Tap.SWIPE_DOWN) to JLabTouch.Action.VOLUME_DOWN,
                                    (s to JLabTouch.Tap.SWIPE_UP) to JLabTouch.Action.VOLUME_UP,
                                )
                            }.toMap(),
                    ),
                    SafeHearingRow(JLabSafeHearing.Level.DB_95),
                ),
        )

    val revolve =
        DeviceCard(
            "Bose Revolve SoundLink",
            "11",
            DeviceState.Ready("Bose SoundLink Revolve", emptyList(), null),
            settings =
                sets(
                    StandbyRow(BoseStandby(20)),
                    VoicePromptsRow(
                        true,
                        true,
                        BoseVoicePromptLanguage.UK_ENGLISH,
                        boseLanguages.take(6),
                    ),
                    NameRow("Bose Revolve SoundLink"),
                    BatteryRow(Battery(60, true)),
                    LoudnessRow(BoseLoudness(100, 34)),
                ),
        )

    val speaker = DeviceCard("NewPie 32", "22", DeviceState.NoControl(NoLink.SILENT.say))

    val all = listOf(xm4, qc45, qc35, jblM2, jblLive, jlab, revolve)

    private val left = ThothDevice("Khonsu L", "l", false)
    private val right = ThothDevice("Khonsu R", "r", false)
    val mac =
        ThothScreen(
            "192.168.1.81:8089",
            ThothReach.LIVE,
            ThothPair("l", "r", true, 0.07, 0.56, true),
            listOf(right, left, ThothDevice("Mac mini Speakers", "m", false)),
            ThothInput(listOf(ThothInputDevice("USB Condenser Microphone", "u")), "u", "u"),
            listOf(
                ThothCabinet("picade0", CabinetStatus.OFFLINE, null, null, null),
                ThothCabinet("picade1", CabinetStatus.ONLINE, 0.298, 76, 255),
                ThothCabinet("picade2", CabinetStatus.OFFLINE, null, null, null),
                ThothCabinet("picade3", CabinetStatus.OFFLINE, null, null, null),
                ThothCabinet("picade4", CabinetStatus.OFFLINE, null, null, null),
            ),
        )
}
