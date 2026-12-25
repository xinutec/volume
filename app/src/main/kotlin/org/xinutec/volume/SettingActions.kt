package org.xinutec.volume

import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.Balance
import org.xinutec.volume.protocol.BoseAddress
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BosePromptName
import org.xinutec.volume.protocol.BoseVoicePromptLanguage
import org.xinutec.volume.protocol.Bud
import org.xinutec.volume.protocol.ChatDetail
import org.xinutec.volume.protocol.EqCurve
import org.xinutec.volume.protocol.Gesture
import org.xinutec.volume.protocol.GestureAction
import org.xinutec.volume.protocol.JLabCurve
import org.xinutec.volume.protocol.JLabSafeHearing
import org.xinutec.volume.protocol.SidetoneLevel
import org.xinutec.volume.protocol.SmartAv
import org.xinutec.volume.protocol.SmartTalk
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.Spatial
import org.xinutec.volume.protocol.TimedOff
import org.xinutec.volume.protocol.VoiceAware

/** What the screen can ask for. [DeviceController] implements it; a preview passes an empty one. */
interface SettingActions {
    /** Re-reads the list and every device on it. */
    fun refresh()

    /** Tries one device again. */
    fun connect(address: String)

    fun setMode(address: String, mode: AncMode)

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
