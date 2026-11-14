package org.xinutec.volume.protocol

/**
 * What one device reported when asked for its settings: one [Setting] per row on its
 * card. A row is present when the device has the setting and answered; each row
 * carries everything it draws.
 */
class Settings(
    rows: List<Setting>,
    /**
     * Whether the device was asked at all: "nobody asked" and "nothing answered" get
     * different sentences.
     */
    val attempted: Boolean,
) {
    /** In card order, whatever order the reads produced them in. */
    val rows: List<Setting> = rows.sortedBy { it.kind }

    init {
        require(rows.map { it.kind }.toSet().size == rows.size) { "a row appears twice: $rows" }
    }

    /** Whether there is anything to draw. Actions (power off, rename) are not readings. */
    val any: Boolean
        get() = rows.any { it.reading }

    /** The row of type [R], if the device has it. */
    inline fun <reified R : Setting> get(): R? = rows.firstNotNullOfOrNull { it as? R }

    override fun equals(other: Any?): Boolean =
        other is Settings && rows == other.rows && attempted == other.attempted

    override fun hashCode(): Int = 31 * rows.hashCode() + attempted.hashCode()

    override fun toString(): String = "Settings(rows=$rows, attempted=$attempted)"

    companion object {
        /** A device this app has no settings reads for. */
        val NONE = Settings(emptyList(), attempted = false)
    }
}

/** Which row a [Setting] is. Declaration order is the card's order. */
enum class SettingKind {
    PRESET_EQ,
    TONE,
    CURVE_EQ,
    IDLE_TIMER,
    SPATIAL,
    VOICE_AWARE,
    SMART_TALK,
    LOW_VOLUME_EQ,
    SMART_AV,
    FIND_BUDS,
    AUTO_PLAY,
    BALANCE,
    PSAP,
    VOICE_PROMPTS,
    NAME,
    CONNECTIONS,
    CNC,
    STANDBY,
    SELF_VOICE,
    ADVANCED_ANC,
    LE_AUDIO,
    AURACAST,
    CODEC,
    POWER_OFF,
    BATTERY,
    LOUDNESS,
    BUD_BATTERY,
    JLAB_EQ,
    SAFE_HEARING,
    JLAB_TOUCH,
    GESTURES,
    VOLUME_LIMIT,
    CNC_PERSISTENCE,
    MULTIPOINT,
    DSEE,
    PAUSE_ON_REMOVAL,
    SPEAK_TO_CHAT,
    CHAT_DETAIL,
    TOUCH_PANEL,
    VOICE_GUIDANCE,
    FOCUS_ON_VOICE,
    AUTO_OFF,
    SOUND_QUALITY,
    BUTTON,
}

/** Why a setting is shown without a control. The two reasons get different sentences. */
enum class RefusalReason {
    /** The device refuses everyone, its own app included (multipoint). */
    DEVICE,

    /**
     * Only this app is refused; the vendor app succeeds with the same bytes. No row uses
     * it now that the CUSTOM button write works.
     */
    THIS_APP,
}

/**
 * Whether a row's value can be changed from here, where that varies by device or
 * state. A row's presence means the device has the setting, not that it can be
 * changed: the XM4 answers `d6 d2` and ignores the matching write.
 */
sealed interface Writability {
    data object Writable : Writability

    /** The device reports it; nothing in this repo writes it. */
    data object NoWriter : Writability

    /** Rendered as a value, never a control: a switch would flip and spring back. */
    data class Refused(
        val reason: RefusalReason,
    ) : Writability

    /** Writable, but not in the device's current state; the row says which state. */
    data object NotNow : Writability
}

/** One row on a device's settings card. */
sealed interface Setting {
    val kind: SettingKind

    /** False for an action, which the device did not report. */
    val reading: Boolean get() = true
}

/**
 * Sony's equaliser, and the LIVE PRO 2's preset index: an id and the levels. EQ comes
 * in three shapes, kept apart ([ToneRow], [CurveEqRow]).
 */
data class PresetEqRow(
    val eq: EqSetting,
    /** Band centres for the sliders; empty on a device with no levels. */
    val bands: List<Int>,
    /** The preset ids to offer, in the device's order. */
    val presets: List<Int>,
    /**
     * A name for each id, per device: ids collide across tables (`04` is Rock in the
     * JBL's `aa a2` space and User in its `aa 40` space). Unnamed ids show as numbers.
     */
    val names: Map<Int, String>,
) : Setting {
    override val kind get() = SettingKind.PRESET_EQ
}

/**
 * The QC45's three signed bands. No preset on the wire: Bose Music's presets are three band writes.
 */
data class ToneRow(
    val tone: BoseBands,
) : Setting {
    override val kind get() = SettingKind.TONE
}

/** The JBL's curve; see [EqCurve]. */
data class CurveEqRow(
    val curve: EqCurve,
) : Setting {
    override val kind get() = SettingKind.CURVE_EQ
}

/** The JBL's power-off timer; not [AutoOffRow]'s rule ([TimedOff]). */
data class IdleTimerRow(
    val timer: TimedOff,
) : Setting {
    override val kind get() = SettingKind.IDLE_TIMER
}

/**
 * Spatial sound: the switch and the mode. One frame on the JBL; two separate writes
 * on the JLab (`74`, `52`), which `DeviceController.setSpatial` issues.
 */
data class SpatialRow(
    val value: Spatial,
    /** The JLab has no Game. */
    val modes: List<SpatialMode>,
) : Setting {
    override val kind get() = SettingKind.SPATIAL
}

/** VoiceAware: switch and level, one value as [SpatialRow]. */
data class VoiceAwareRow(
    val value: VoiceAware,
) : Setting {
    override val kind get() = SettingKind.VOICE_AWARE
}

/** Smart Talk: the switch and how long it holds TalkThru after you stop. */
data class SmartTalkRow(
    val value: SmartTalk,
) : Setting {
    override val kind get() = SettingKind.SMART_TALK
}

/** Low Volume Dynamic EQ, a plain switch. */
data class LowVolumeEqRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.LOW_VOLUME_EQ
}

/** Smart Audio & Video: three states, not a switch plus a mode ([SmartAv]). */
data class SmartAvRow(
    val value: SmartAv,
    /** The modes this model has (a LIVE PRO 2 has two). */
    val options: List<SmartAv>,
) : Setting {
    override val kind get() = SettingKind.SMART_AV
}

/**
 * Find My Buds, with which buds report themselves in an ear: a worn bud gets no
 * button (the tone is piercing).
 */
data class FindBudsRow(
    val inEar: InEar,
) : Setting {
    override val kind get() = SettingKind.FIND_BUDS
}

/** Auto Play & Pause: pauses when you take them off. */
data class AutoPlayRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.AUTO_PLAY
}

/** Left/right balance; the switch is offered, the level only carried. */
data class BalanceRow(
    val value: Balance,
) : Setting {
    override val kind get() = SettingKind.BALANCE
}

/** Personal Sound Amplification: shown, never written, since it makes things louder ([JblPsap]). */
data class PsapRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.PSAP
}

/**
 * Voice prompts: switch and language. Writable on Bose; [Writability.NoWriter] on the
 * JBL, whose languages are pushed as files over DFU, which this repo does not do.
 */
data class VoicePromptsRow(
    val on: Boolean,
    val writability: Writability,
    val language: BoseVoicePromptLanguage? = null,
    /** The languages this unit offers; each unit's list differs. */
    val languages: List<BoseVoicePromptLanguage> = emptyList(),
) : Setting {
    override val kind get() = SettingKind.VOICE_PROMPTS
}

/**
 * Rename. [held] is the name the headphones hold, not [DeviceCard.name] (Android's
 * bonded record, which a rename does not touch). Null when the device would not say;
 * the card then shows the bonded name.
 */
data class NameRow(
    val held: String?,
) : Setting {
    override val kind get() = SettingKind.NAME
    override val reading get() = false
}

/**
 * What the headphones are paired with, and whether they are in pairing mode. The
 * list is read only, except forgetting and starting pairing, whose frames were
 * captured.
 */
data class ConnectionsRow(
    val devices: List<BoseDevice>,
    val pairing: Boolean?,
) : Setting {
    override val kind get() = SettingKind.CONNECTIONS
}

/** The QC45's ANC mode table ([CncModes]). The headphones' button changes the selection. */
data class CncRow(
    val cnc: CncModes,
) : Setting {
    override val kind get() = SettingKind.CNC
}

/** Bose's standby timer. Not [IdleTimerRow]: "Never" is the value `0`, not a switch. */
data class StandbyRow(
    val standby: BoseStandby,
) : Setting {
    override val kind get() = SettingKind.STANDBY
}

/** Bose's Self Voice. Its write is `<persist> <level>`. */
data class SelfVoiceRow(
    val level: SidetoneLevel,
) : Setting {
    override val kind get() = SettingKind.SELF_VOICE
}

/** Customize ANC: read, never written; the levels have no known scale. */
data class AdvancedAncRow(
    val value: AdvancedAnc,
) : Setting {
    override val kind get() = SettingKind.ADVANCED_ANC
}

/**
 * LE Audio: read, never written, because writing renegotiates the link this app
 * uses. [JblFeature.set] exists and is tested but unused.
 */
data class LeAudioRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.LE_AUDIO
}

/** Auracast: read, never written; what flipping it does is unknown. */
data class AuracastRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.AURACAST
}

/** The negotiated codec. Not a setting; the owner's choice is [SoundQualityRow]. */
data class CodecRow(
    val codec: String,
) : Setting {
    override val kind get() = SettingKind.CODEC
}

/** Switch the pair off, where this repo can. An action, not a [reading]. */
data object PowerOffRow : Setting {
    override val kind get() = SettingKind.POWER_OFF
    override val reading get() = false
}

/** Charge left; read only. */
data class BatteryRow(
    val battery: Battery,
    /**
     * True when the JBL's two cup slots disagreed in [battery]'s frame; [battery] is then
     * one cup, unknown which ([JblBattery]). Null on other devices.
     */
    val cupsDiffer: Boolean? = null,
) : Setting {
    override val kind get() = SettingKind.BATTERY
}

/** Volume on the device's own scale ([BoseVolume]). Shown, never written. */
data class LoudnessRow(
    val loudness: BoseLoudness,
) : Setting {
    override val kind get() = SettingKind.LOUDNESS
}

/** Two cells, for earbuds that report them separately (the JLab's drift apart). */
data class BudBatteryRow(
    val battery: BudBattery,
) : Setting {
    override val kind get() = SettingKind.BUD_BATTERY
}

/**
 * The JLab's equaliser and its four stored curves, which are what a chip sends.
 * `49`'s levels are the Custom slot's, not the selected preset's ([JLabEq]). The
 * stored presets are flat and the live curve has two cuts, so selecting one may
 * raise those bands.
 */
data class JLabEqRow(
    val curve: JLabCurve,
    val presets: List<List<Int>>?,
) : Setting {
    override val kind get() = SettingKind.JLAB_EQ
}

/**
 * The JLab's Safe Hearing ceiling, writable at the owner's explicit request.
 * [JLabSafeHearing.Level.DEFAULT] is the least protective.
 */
data class SafeHearingRow(
    val level: JLabSafeHearing.Level,
) : Setting {
    override val kind get() = SettingKind.SAFE_HEARING
}

/** What each tap on the JLab does. Read only: its own app shows this screen without controls. */
data class JLabTouchRow(
    val bindings: Map<Pair<JLabTouch.Side, JLabTouch.Tap>, JLabTouch.Action>,
) : Setting {
    override val kind get() = SettingKind.JLAB_TOUCH
}

/**
 * What each control on the headphones does; editable because the writer restores
 * an action the device refuses (`Drivers.JblBes.writeGesture`, [GestureWrite]).
 */
data class GesturesRow(
    val bindings: Map<Gesture, GestureAction>,
) : Setting {
    override val kind get() = SettingKind.GESTURES
}

/**
 * The JBL's Max Volume Limiter: shown, never written, because it is hearing
 * protection (the device would accept a write).
 */
data class VolumeLimitRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.VOLUME_LIMIT
}

/**
 * Bose `01 0e`. The vendor names it for keeping the noise setting, but mode and level
 * survived a power cycle either way; the card says so.
 */
data class CncPersistenceRow(
    val on: Boolean,
) : Setting {
    override val kind get() = SettingKind.CNC_PERSISTENCE
}

/** Two devices at once. The XM4 refuses it to everyone; the QC45 accepts it. */
data class MultipointRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.MULTIPOINT
}

/** DSEE Extreme; `true` is `UpscalingSettingValue.AUTO`. */
data class DseeRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.DSEE
}

/** Pause when the headphones come off. Not [AutoOffRow], which powers them down. */
data class PauseOnRemovalRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.PAUSE_ON_REMOVAL
}

data class SpeakToChatRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.SPEAK_TO_CHAT
}

/** Speak-to-Chat's sensitivity, voice focus and mode-out time: one frame ([ChatDetail]). */
data class ChatDetailRow(
    val detail: ChatDetail,
) : Setting {
    override val kind get() = SettingKind.CHAT_DETAIL
}

/** The XM4's touch sensor panel. Not the CUSTOM button ([SonyButtonRow]). */
data class TouchPanelRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.TOUCH_PANEL
}

/** Voice guidance. Switching it on can make the headphones speak. */
data class VoiceGuidanceRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.VOICE_GUIDANCE
}

/**
 * Focus on Voice: always readable, settable only in ambient mode
 * ([Writability.NotNow] otherwise); the XM4 ignores it in ANC.
 */
data class FocusOnVoiceRow(
    val on: Boolean,
    val writability: Writability,
) : Setting {
    override val kind get() = SettingKind.FOCUS_ON_VOICE
}

/** Sony's rule for powering off once removed. */
data class AutoOffRow(
    val mode: AutoOff,
) : Setting {
    override val kind get() = SettingKind.AUTO_OFF
}

data class SoundQualityRow(
    val mode: SoundQuality,
) : Setting {
    override val kind get() = SettingKind.SOUND_QUALITY
}

/**
 * The XM4's CUSTOM key. [options] is the device's list, not the enum (which includes
 * `VOLUME_CONTROL`).
 */
data class SonyButtonRow(
    val action: SonyButton.Action,
    val options: List<SonyButton.Action>,
) : Setting {
    override val kind get() = SettingKind.BUTTON
}

/** The QC45's action button. */
data class BoseButtonRow(
    val action: BoseButton.Action,
) : Setting {
    override val kind get() = SettingKind.BUTTON
}
