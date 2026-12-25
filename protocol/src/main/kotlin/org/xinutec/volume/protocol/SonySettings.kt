package org.xinutec.volume.protocol

/**
 * When the headphones switch themselves off. Two values, as the XM4's menu offers;
 * timed options on other Sony models would be another encoding. Named from the
 * app's labels.
 */
enum class AutoOff {
    /** "Do not turn off": `11`. */
    NEVER,

    /** "Off when headphones are removed": `10`. */
    WHEN_REMOVED,
}

/**
 * Sony auto power off: block `f0` (SYSTEM), type `04`.
 *
 * ```
 * -> f6 04              GET_PARAM
 * <- f7 04 01 <v> 00    RET_PARAM
 * -> f8 04 01 <v> 00    SET_PARAM
 * <- f9 04 01 <v> 00    NTFY_PARAM, after the ack
 * ```
 */
object SonyAutoOff {
    const val TYPE: Byte = 0x04

    const val GET: Byte = 0xf6.toByte()
    const val RET: Byte = 0xf7.toByte()
    const val SET: Byte = 0xf8.toByte()
    const val NOTIFY: Byte = 0xf9.toByte()

    private const val NEVER: Byte = 0x11
    private const val WHEN_REMOVED: Byte = 0x10

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    fun set(mode: AutoOff): SonyPayload =
        SonyPayload.table1(
            SET,
            TYPE,
            0x01,
            if (mode ==
                AutoOff.NEVER
            ) {
                NEVER
            } else {
                WHEN_REMOVED
            },
            0x00,
        )

    /**
     * Accepts [RET] and [NOTIFY] only. An unknown value is null, so a timed setting
     * reads as not understood, not as "never".
     */
    fun state(payload: ByteArray): AutoOff? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE) return null
        return when (payload[3]) {
            NEVER -> AutoOff.NEVER
            WHEN_REMOVED -> AutoOff.WHEN_REMOVED
            else -> null
        }
    }
}

/**
 * Sony multipoint: block `d0`, type `d2`.
 *
 * ```
 * -> d6 d2              GET_PARAM
 * <- d7 d2 01 <on>      RET_PARAM
 * -> d8 d2 01 <on>      SET_PARAM
 * ```
 *
 * The XM4 refuses to enable it: `d8 d2 01 01` is acked and answered `d9 d2 01 00`,
 * and [get] agrees. Sony Headphones Connect fails the same way, in both Sound
 * Quality Modes.
 *
 * The reply to a SET can name a different parameter (once `99 01 06 01`), so
 * [setMultipoint] confirms with [get]. `d8 d2 01 00` has never been sent; `00` is
 * known to be off only from reads.
 */
object SonyMultipoint {
    const val TYPE: Byte = 0xd2.toByte()

    const val GET: Byte = 0xd6.toByte()
    const val RET: Byte = 0xd7.toByte()
    const val SET: Byte = 0xd8.toByte()
    const val NOTIFY: Byte = 0xd9.toByte()

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    fun set(on: Boolean): SonyPayload = SonyPayload.table1(SET, TYPE, 0x01, if (on) 0x01 else 0x00)

    fun state(payload: ByteArray): Boolean? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE) return null
        return when (payload[3]) {
            0x00.toByte() -> false
            0x01.toByte() -> true
            else -> null
        }
    }
}

/** Whether the link favours LDAC or a stable connection; named from Sony's labels. */
enum class SoundQuality {
    /** "Prioritize Sound Quality": `00`. LDAC. */
    QUALITY,

    /** "Priority on Stable Connection": `01`. */
    STABLE,
}

/**
 * Sony Sound Quality Mode: block `e0` (AUDIO), type `01`.
 *
 * ```
 * -> e6 01              GET_PARAM
 * <- e7 01 00 <v>       RET_PARAM
 * -> e8 01 00 <v>       SET_PARAM
 * <- e9 01 00 <v>       NTFY_PARAM, echoes the value
 * ```
 *
 * The third byte is the feature's settingType ([SonySwitch]):
 * `ConnectionModeSettingType.SOUND_CONNECTION` = `00` here, while auto-off's
 * `AutoPowerOffParameterType.ACTIVE_AND_SELECTIME_ID` is `01`.
 *
 * Changing it renegotiates the codec, so the link drops and returns (the vendor app
 * warns "Reconnects to the audio device").
 */
object SonySoundQuality {
    const val TYPE: Byte = 0x01

    const val GET: Byte = 0xe6.toByte()
    const val RET: Byte = 0xe7.toByte()
    const val SET: Byte = 0xe8.toByte()
    const val NOTIFY: Byte = 0xe9.toByte()

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    fun set(mode: SoundQuality): SonyPayload =
        SonyPayload.table1(SET, TYPE, 0x00, if (mode == SoundQuality.STABLE) 0x01 else 0x00)

    fun state(payload: ByteArray): SoundQuality? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE) return null
        return when (payload[3]) {
            0x00.toByte() -> SoundQuality.QUALITY
            0x01.toByte() -> SoundQuality.STABLE
            else -> null
        }
    }
}

/**
 * The CUSTOM button's assignment: block `f0` (SYSTEM), type `06`.
 *
 * ```
 * -> f0 06              GET_CAPABILITY, the assignable codes
 * <- f1 06 01 02 01 00 03 00 02 00 01 21 02 31 03 00 31 01 33 22 32 32 01 00 34
 * -> f6 06              GET_PARAM
 * <- f7 06 01 <v>       RET_PARAM
 * -> f8 06 01 <v>       SET_PARAM
 * <- f9 06 01 <v>       NTFY_PARAM
 * ```
 *
 * A write commits only after the device's alert is answered, and the alert is only
 * sent after [subscribeAlerts]. Without it, `f8 06` is acked and ignored.
 */
object SonyButton {
    const val TYPE: Byte = 0x06

    const val GET_CAPABILITY: Byte = 0xf0.toByte()
    const val RET_CAPABILITY: Byte = 0xf1.toByte()
    const val GET: Byte = 0xf6.toByte()
    const val RET: Byte = 0xf7.toByte()
    const val SET: Byte = 0xf8.toByte()
    const val NOTIFY: Byte = 0xf9.toByte()

    /**
     * `AssignableSettingsPreset`, in full. Offer only what [presets] reads from the
     * device's own `f0 06` reply (the XM4 allows three): an editor built from this enum
     * would offer `VOLUME_CONTROL` to a device that has none.
     */
    enum class Action(
        val code: Byte,
    ) {
        AMBIENT_SOUND_CONTROL(0x00),
        VOLUME_CONTROL(0x10),
        PLAYBACK_CONTROL(0x20),
        VOICE_RECOGNITION(0x30),
        GOOGLE_ASSISTANT(0x31),
        AMAZON_ALEXA(0x32),
        TENCENT_XIAOWEI(0x33),
        NO_FUNCTION(0xff.toByte()),
    }

    /**
     * What this device accepts for its key, from `f1 06`. Nested with every length
     * carried, so it is walked (layout from Sony's parser):
     *
     * ```
     * f1 06 <numKeys>
     *   per key:    <key> <keyType> <defaultPreset> <numPresets>
     *   per preset: <preset> <numActions>
     *   per action: <action> <function>
     * ```
     *
     * Empty when it cannot parse, never every [Action].
     */
    fun presets(capability: ByteArray): List<Action> {
        if (capability.size < 3) return emptyList()
        if (capability[0] != RET_CAPABILITY || capability[1] != TYPE) return emptyList()
        val out = mutableListOf<Action>()
        var i = 3
        repeat(capability[2].toInt() and 0xff) {
            // <key> <keyType> <defaultPreset> <numPresets>
            if (i + 3 >= capability.size) return out
            val presetCount = capability[i + 3].toInt() and 0xff
            i += 4
            repeat(presetCount) {
                if (i + 1 >= capability.size) return out
                val code = capability[i]
                Action.entries.firstOrNull { it.code == code }?.let(out::add)
                // skip this preset's <action> <function> pairs
                i += 2 + 2 * (capability[i + 1].toInt() and 0xff)
            }
        }
        return out
    }

    fun capabilities(): SonyPayload = SonyPayload.table1(GET_CAPABILITY, TYPE)

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    fun set(action: Action): SonyPayload = SonyPayload.table1(SET, TYPE, 0x01, action.code)

    /**
     * `94 01 00`: ALERT_SET_STATUS, FIXED_MESSAGE, ENABLE. The XM4 sends no alert to a
     * peer that has not asked, and [set] does not commit until its alert is answered.
     * No reply of its own.
     */
    fun subscribeAlerts(): SonyPayload = SonyPayload.table1(0x94.toByte(), 0x01, 0x00)

    /**
     * Answers the device's `99 01 02 01` with `AlertAction.POSITIVE` or `NEGATIVE`.
     * The last byte is a different enum in each direction (`AlertActionType` from the
     * device, `AlertAction` here), both `01`.
     *
     * A positive answer commits and drops the link at once, so the send reports a
     * broken pipe while its bytes land. A negative one draws an `f9` and no disconnect.
     */
    fun answer(yes: Boolean): SonyPayload =
        SonyPayload.table1(0x98.toByte(), 0x01, 0x02, if (yes) 0x01 else 0x00)

    /** Whether this is the device asking about a key-assign change, `99 01 02 ...`. */
    fun asksAboutKeyAssign(payload: ByteArray): Boolean =
        payload.size >= 3 &&
            payload[0] == 0x99.toByte() &&
            payload[1] == 0x01.toByte() &&
            payload[2] == 0x02.toByte()

    fun state(payload: ByteArray): Action? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE) return null
        return Action.entries.firstOrNull { it.code == payload[3] }
    }
}

/**
 * A Sony on/off setting: `<command> <inquiredType> <settingType> <value>`, the
 * vendor SDK's own argument list (`com.sony.songpal.mdr`, read with
 * [scripts/smali_enum.py]):
 *
 * | position | enum | example |
 * | --- | --- | --- |
 * | inquiredType | `SystemInquiredType` / `AudioInquiredType` | `03` CONTROL_BY_WEARING |
 * | settingType | one per feature, usually a single entry | `ControlByWearingSettingType.ON_OFF` = `00` |
 * | value | one per feature, `00`/`01` | `ControlByWearingSettingValue.ON` = `01` |
 *
 * settingType varies by feature ([SonySoundQuality] `00`, [SonyAutoOff] `01`). Both
 * of those, decoded earlier from captures, match the SDK. Each instance below says
 * whether its write has been tested on the XM4.
 */
class SonySwitch(
    /** `*_GET_PARAM` for this block: `f6` SYSTEM, `e6` AUDIO. */
    private val getCmd: Byte,
    /** `*_RET_PARAM`, the answer to [get]. */
    private val retCmd: Byte,
    /** `*_SET_PARAM`; always [getCmd] + 2 on this device. */
    private val setCmd: Byte,
    /** `*_NTFY_PARAM`: unsolicited, and the echo after a [set]. */
    private val notifyCmd: Byte,
    /** `SystemInquiredType` or `AudioInquiredType`. */
    val type: Byte,
    /** The type byte a [get] is answered with: the feature's SettingType table. */
    private val readType: Byte,
    /**
     * The type byte a [set] carries and its notify returns. Usually [readType]; not
     * for Speak-to-Chat ([SonySpeakToChat]).
     */
    private val writeType: Byte,
) {
    /**
     * The command bytes that answer a [get] or [set]; anything else in the reply is a
     * volunteered notification (see `Drivers.SonyXm4.ask`).
     */
    val answers: ByteArray get() = byteArrayOf(retCmd, notifyCmd)

    fun get(): SonyPayload = SonyPayload.table1(getCmd, type)

    fun set(on: Boolean): SonyPayload = SonyPayload.table1(setCmd, type, writeType, onOff(on))

    private fun onOff(on: Boolean): Byte = if (on) 0x01 else 0x00

    /**
     * A RET and a NOTIFY carry different type bytes, so the expected one is chosen by
     * command. The type byte is checked because an extended-parameter reply has a
     * different table there.
     */
    fun state(payload: ByteArray): Boolean? {
        if (payload.size < 4) return null
        val expected =
            when (payload[0]) {
                retCmd -> readType
                notifyCmd -> writeType
                else -> return null
            }
        if (payload[1] != type || payload[2] != expected) return null
        return when (payload[3]) {
            0x00.toByte() -> false
            0x01.toByte() -> true
            else -> null
        }
    }
}

/** `f6` SYSTEM_GET_PARAM, `f7` RET, `f8` SET, `f9` NTFY. */
private fun systemSwitch(type: Byte, readType: Byte, writeType: Byte) =
    SonySwitch(
        getCmd = 0xf6.toByte(),
        retCmd = 0xf7.toByte(),
        setCmd = 0xf8.toByte(),
        notifyCmd = 0xf9.toByte(),
        type = type,
        readType = readType,
        writeType = writeType,
    )

/** `e6` AUDIO_GET_PARAM, `e7` RET, `e8` SET, `e9` NTFY. */
private fun audioSwitch(type: Byte, readType: Byte, writeType: Byte) =
    SonySwitch(
        getCmd = 0xe6.toByte(),
        retCmd = 0xe7.toByte(),
        setCmd = 0xe8.toByte(),
        notifyCmd = 0xe9.toByte(),
        type = type,
        readType = readType,
        writeType = writeType,
    )

/** How hard the XM4 listens before deciding you are talking. */
enum class ChatSensitivity(
    val wire: Byte,
) {
    /** The device picks. */
    AUTO(0x00),
    HIGH(0x01),
    LOW(0x02),
}

/**
 * How long after you stop talking Speak-to-Chat waits before resuming the music.
 * The seconds are the device's: the end of its `f0 05` capability, indexed by this
 * enum's ordinal (the XM4 answered `0f 1e 3c 00`).
 */
enum class ModeOutTime(
    val wire: Byte,
    val seconds: Int,
) {
    FAST(0x00, 15),
    MID(0x01, 30),
    SLOW(0x02, 60),

    /** Stays in Speak-to-Chat until you tap out of it. */
    NONE(0x03, 0),
}

/**
 * The three Speak-to-Chat detail settings: one frame,
 * `<sensitivity> <voiceFocus> <modeOutTime>`, with no field selector. Writing one
 * means writing all three, so they are one value.
 */
data class ChatDetail(
    val sensitivity: ChatSensitivity,
    val voiceFocus: Boolean,
    val modeOutTime: ModeOutTime,
)

/**
 * Speak-to-Chat's detail settings: `fa`/`fc` SYSTEM_*_EXTENDED_PARAM, type `05`.
 *
 * ```
 * -> fa 05              <- fb 05 00 00 00 01   AUTO, focus off, MID
 * -> fc 05 00 01 00 01  <- fd 05 00 01 00 01   sensitivity HIGH
 * -> fc 05 00 02 01 02  <- fd 05 00 02 01 02   LOW, focus on, SLOW
 * ```
 *
 * The notify echoes the value. These take effect while Speak-to-Chat itself is off.
 * The leading `00` is `SmartTalkingModeDetailSettingType.TYPE_1`, the only value.
 */
object SonyChatDetail {
    const val TYPE: Byte = 0x05

    const val GET: Byte = 0xfa.toByte()
    const val RET: Byte = 0xfb.toByte()
    const val SET: Byte = 0xfc.toByte()
    const val NOTIFY: Byte = 0xfd.toByte()

    /** `SmartTalkingModeDetailSettingType.TYPE_1`. */
    private const val DETAIL: Byte = 0x00

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    fun set(detail: ChatDetail): SonyPayload =
        SonyPayload.table1(
            SET,
            TYPE,
            DETAIL,
            detail.sensitivity.wire,
            if (detail.voiceFocus) 0x01 else 0x00,
            detail.modeOutTime.wire,
        )

    /**
     * Unknown bytes make the whole frame null: it is written back whole, so a partly
     * understood value must not be.
     */
    fun state(payload: ByteArray): ChatDetail? {
        if (payload.size < 6) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE || payload[2] != DETAIL) return null
        val sensitivity =
            ChatSensitivity.entries.firstOrNull { it.wire == payload[3] } ?: return null
        val focus =
            when (payload[4]) {
                0x00.toByte() -> false
                0x01.toByte() -> true
                else -> return null
            }
        val out = ModeOutTime.entries.firstOrNull { it.wire == payload[5] } ?: return null
        return ChatDetail(sensitivity, focus, out)
    }
}

/** `d6` GENERAL_SETTING_GET_PARAM, `d7` RET, `d8` SET, `d9` NTFY. */
private fun generalSwitch(type: Byte) =
    SonySwitch(
        getCmd = 0xd6.toByte(),
        retCmd = 0xd7.toByte(),
        setCmd = 0xd8.toByte(),
        notifyCmd = 0xd9.toByte(),
        type = type,
        // `GsSettingType.BOOLEAN_TYPE`, the same both ways.
        readType = 0x01,
        writeType = 0x01,
    )

/**
 * Touch sensor control panel: `GsInquiredType.GENERAL_SETTING1`. Tested on the XM4,
 * `00` -> `01` -> `00`.
 *
 * The device names it: `d0 d1` answers
 * `d1 d1 02 13 "TOUCH_PANEL_SETTING" 00 01 00`. On means enabled.
 *
 * Not the CUSTOM button (`f8 06`), and not multipoint, which shares the
 * `d8 <type> 01 <v>` frame (`d2` there, `d1` here) but is refused.
 */
val SonyTouchPanel = generalSwitch(type = 0xd1.toByte())

/**
 * DSEE Extreme: `AudioInquiredType.UPSCALING` (`e2` in the device's function
 * list), settings type `02`.
 *
 * ```
 * -> e6 02              read
 * <- e7 02 00 00        UpscalingSettingValue.OFF
 * -> e8 02 00 01        write AUTO
 * ```
 *
 * `true` is `UpscalingSettingValue.AUTO` (the table is `00` OFF, `01` AUTO). The
 * `14`/`15` UPSCALING_INDICATOR says whether upscaling acts on the current stream,
 * not whether the setting is on.
 */
val SonyDsee = audioSwitch(type = 0x02, readType = 0x00, writeType = 0x00)

/**
 * Pause when headphones are removed: `SystemInquiredType.CONTROL_BY_WEARING`
 * (`f3`), settings type `03`.
 *
 * ```
 * -> f6 03              read
 * <- f7 03 00 01        ControlByWearingSettingValue.ON
 * -> f8 03 00 00        write OFF
 * ```
 *
 * Not [SonyAutoOff] (`f4`), which switches the headphones off.
 */
val SonyPauseOnRemoval = systemSwitch(type = 0x03, readType = 0x00, writeType = 0x00)

/**
 * Speak-to-Chat: `SystemInquiredType.SMART_TALKING_MODE` (`f5`), settings type `05`.
 *
 * ```
 * -> f6 05              read
 * <- f7 05 00 00        SettingType.ON_OFF,       SmartTalkingModeSettingValue.OFF
 * -> f8 05 01 01        write ON
 * <- f9 05 01 01        ParameterType.MODE_ON_OFF, a different table in the same slot
 * ```
 *
 * The only setting whose read and write use different type tables:
 * `SmartTalkingModeSettingType.ON_OFF` = `00` in the RET,
 * `SmartTalkingModeParameterType.MODE_ON_OFF` = `01` in the SET (Sony's `ve0.c`
 * and `ve0.d`). `f8 05 00 01` is acked and does nothing.
 *
 * Sensitivity and mode-out time are on `fa`/`fc` ([SonyChatDetail]). Turning this
 * on changes what the wearer hears when they talk; restore it after tests. Test it
 * worn: with auto-off WHEN_REMOVED, the XM4 powers off soon after removal.
 */
val SonySpeakToChat = systemSwitch(type = 0x05, readType = 0x00, writeType = 0x01)

/**
 * Sony battery: `10` COMMON_GET_BATTERY_LEVEL, `11` RET, `13` NTFY.
 *
 * ```
 * -> 10 00              BatteryInquiredType.BATTERY
 * <- 11 00 50 00        80%, BatteryChargingStatus.NOT_CHARGING
 * ```
 *
 * Checked against Sound Connect (80%). `00` BATTERY is the only type the XM4
 * answers; `01` LEFT_RIGHT and `02` CRADLE are for earbuds and cases. Unlike
 * [JblBattery], it must be asked: no `13` notify has been seen.
 */
object SonyBattery {
    /** `BatteryInquiredType.BATTERY`: the whole headphone. */
    const val TYPE: Byte = 0x00

    const val GET: Byte = 0x10
    const val RET: Byte = 0x11
    const val NOTIFY: Byte = 0x13

    private const val NOT_CHARGING: Byte = 0x00
    private const val CHARGING: Byte = 0x01

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    /** `f0` UNKNOWN is not "not charging": unrecognised statuses are null. */
    fun state(payload: ByteArray): Battery? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE) return null
        val percent = payload[2].toInt() and 0xff
        if (percent > 100) return null
        return when (payload[3]) {
            NOT_CHARGING -> Battery(percent = percent, charging = false)
            CHARGING -> Battery(percent = percent, charging = true)
            else -> null
        }
    }
}

/** A multipoint switch; decoded on two devices. */
interface MultipointDriver {
    fun readMultipoint(t: Transport): Boolean?

    fun writeMultipoint(t: Transport, on: Boolean)
}

/**
 * Writes, reads back, and reports which happened. Always a real read: the Sony's
 * reply may describe a different parameter, and the Bose answers with a flags byte
 * that never equals the value written.
 */
fun MultipointDriver.setMultipoint(t: Transport, on: Boolean): Confirmation<Boolean> {
    writeMultipoint(t, on)
    return confirm(on, readMultipoint(t))
}

/**
 * Voice guidance, the spoken prompts, on frame type `0e` (the second command table).
 *
 * ```
 * -> 46 01 01        <- 47 01 01 01   on
 * -> 48 01 01 00     <- 49 01 01 00   off
 * -> 48 01 01 01     <- 49 01 01 01   restored
 * ```
 *
 * On table 1 the same `48` is `VPT_SET_PARAM`, a sound-field parameter; only the
 * frame type tells them apart. The enums are in `v1/table2`; `v2/table2` has the
 * same names with different values.
 *
 * `42` GET_STATUS disagrees with `46` GET_PARAM about on/off; `46`/`48` is the
 * control and `42`/`43` is undecoded. Language (`02`) is not offered: changing it
 * would make the headphones speak another language.
 */
object SonyVoiceGuidance {
    /** `VoiceGuidanceInquiredType.VOICE_GUIDANCE_SETTING`, the only value. */
    const val TYPE: Byte = 0x01

    /** `DetailedDataType.ON_OFF`. `02` is LANGUAGE, not offered. */
    const val ON_OFF: Byte = 0x01

    const val GET: Byte = 0x46
    const val RET: Byte = 0x47
    const val SET: Byte = 0x48
    const val NOTIFY: Byte = 0x49

    fun get(): SonyPayload = SonyPayload.table2(GET, TYPE, ON_OFF)

    fun set(on: Boolean): SonyPayload =
        SonyPayload.table2(SET, TYPE, ON_OFF, if (on) 0x01 else 0x00)

    /**
     * Decodes `47 01 01 <v>` or `49 01 01 <v>`: RET when asked, NOTIFY when
     * volunteered, as [SonyEq.state].
     */
    fun state(payload: ByteArray): Boolean? {
        if (payload.size < 4) return null
        if (payload[0] != RET && payload[0] != NOTIFY) return null
        if (payload[1] != TYPE || payload[2] != ON_OFF) return null
        // `ff` is OUT_OF_RANGE in Sony's enum: null, not false.
        return when (payload[3]) {
            0x00.toByte() -> false
            0x01.toByte() -> true
            else -> null
        }
    }
}

/**
 * The negotiated codec: `18`/`19` COMMON_*_AUDIO_CODEC (`13` CODEC_INDICATOR).
 * Not Sound Quality Mode, which is the owner's preference ([SonySoundQuality]).
 * Read only: a codec is negotiated, not set.
 */
object SonyCodec {
    const val TYPE: Byte = 0x00

    const val GET: Byte = 0x18
    const val RET: Byte = 0x19

    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    /** `19 00 <AudioCodec>`, named as in Sony's enum. `00` UNSETTLED is null. */
    fun state(payload: ByteArray): String? {
        if (payload.size < 3) return null
        if (payload[0] != RET || payload[1] != TYPE) return null
        // `ff` is OTHER in Sony's enum.
        return when (payload[2]) {
            0x01.toByte() -> "SBC"
            0x02.toByte() -> "AAC"
            0x10.toByte() -> "LDAC"
            0x20.toByte() -> "aptX"
            0x21.toByte() -> "aptX HD"
            0xff.toByte() -> "another codec"
            else -> null
        }
    }
}

/**
 * Switches the headphones off: `22` COMMON_SET_POWER_OFF. The only action here
 * the app cannot undo (the headphones come back only by hand), so it is not on the
 * settings list and the screen confirms first. There is no reply: the link drops.
 * `PowerOffSettingValue.NO_USE` (`00`) is the enum's absent value, not "on".
 */
object SonyPowerOff {
    const val SET: Byte = 0x22

    /** `PowerOffInquiredType.FIXED_VALUE`, the only value. */
    const val TYPE: Byte = 0x00

    /** `PowerOffSettingValue.USER_POWER_OFF`. */
    private const val USER_POWER_OFF: Byte = 0x01

    fun off(): SonyPayload = SonyPayload.table1(SET, TYPE, USER_POWER_OFF)
}
