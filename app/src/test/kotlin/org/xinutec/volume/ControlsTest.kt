package org.xinutec.volume

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.Settings
import org.xinutec.volume.protocol.SpeakToChatRow
import org.xinutec.volume.protocol.ThothScreen

/** Every control on every device's page, tapped once: what it asks for, with what value. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = TALL)
class ControlsTest : OnScreen() {
    /** Taps [taps] one after the other and checks that the last of them asked for [asks]. */
    private fun check(vararg taps: String, asks: String) {
        taps.dropLast(1).forEach(::tap)
        assertEquals("before the last tap", emptyList<String>(), asked)
        tap(taps.last())
        assertEquals(listOf(asks), asked)
        asked.clear()
    }

    private fun slide(name: String, to: Int, asks: String) {
        rule
            .onNodeWithContentDescription(name)
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(to.toFloat()) }
        rule.waitForIdle()
        assertEquals(listOf(asks), asked)
        asked.clear()
    }

    @Test
    fun `Sony XM4`() {
        page(Fixtures.xm4)
        check("Ambient", asks = "setMode(aa, AMBIENT)")
        rule.onNodeWithText("Focus on voice").assertIsNotEnabled()
        check("DSEE Extreme", asks = "setDsee(aa, true)")
        check("Bluetooth quality", "Stable connection", asks = "setSoundQuality(aa, STABLE)")
        check("Speak-to-Chat", asks = "setSpeakToChat(aa, true)")
        check("Custom button", "Google Assistant", asks = "setSonyButton(aa, GOOGLE_ASSISTANT)")
        check("Touch controls", asks = "setTouchPanel(aa, true)")
        check("Pause when taken off", asks = "setPauseOnRemoval(aa, false)")
        check("Switch off when taken off", asks = "setAutoOff(aa, NEVER)")
        check("Voice guidance", asks = "setVoiceGuidance(aa, false)")
        check("Switch off now", "Switch off", asks = "powerOff(aa)")
        check("Equaliser", "Bright", asks = "setEqPreset(aa, 16)")
        slide("400 Hz", -4, asks = "setEqLevels(aa, [3, -4, 0, 2, 4, 6])")
        // The second band goes with the first, though the device has not answered yet.
        slide("16 kHz", 1, asks = "setEqLevels(aa, [3, -4, 0, 2, 4, 1])")
    }

    @Test
    fun `Sony XM4, in Ambient and with Speak-to-Chat on`() {
        val ready = Fixtures.xm4.state as DeviceState.Ready
        val rows = Fixtures.xm4.settings!!.rows
        page(
            Fixtures.xm4.copy(
                state = ready.copy(mode = AncMode.AMBIENT),
                settings =
                    Settings(rows.filter { it !is SpeakToChatRow } + SpeakToChatRow(true), true),
            ),
        )
        check("Focus on voice", asks = "setFocusOnVoice(aa, true)")
        val detail = "setChatDetail(aa, ChatDetail(sensitivity="
        check("Sensitivity", "High", asks = "${detail}HIGH, voiceFocus=false, modeOutTime=MID))")
        check("Ends after", "15 s", asks = "${detail}AUTO, voiceFocus=false, modeOutTime=FAST))")
        check("Voice passthrough", asks = "${detail}AUTO, voiceFocus=true, modeOutTime=MID))")
    }

    @Test
    fun `Bose QC45`() {
        page(Fixtures.qc45)
        check("Quiet", asks = "setCncMode(bb, 0)")
        slide("Ambient", 7, asks = "setCncLevel(bb, 2, 7)")
        check("Wind block", asks = "setWindBlock(bb, 2, true)")
        check("Delete Home", "Delete", asks = "deleteCncMode(bb, 2)")
        check("Add a mode", "Focus", asks = "createCncMode(bb, 3, FOCUS, 5)")
        check("Keep noise setting", asks = "setCncPersistence(bb, false)")
        check("Hear your own voice", "High", asks = "setSelfVoice(bb, HIGH)")
        check("Action button", "Spotify", asks = "setButton(bb, SPOTIFY)")
        check("Switch off when idle", "After 1 hr", asks = "setStandby(bb, 60)")
        check("Two devices at once", asks = "setMultipoint(bb, false)")
        check("Language", "French", asks = "setPromptLanguage(bb, FRENCH)")
        check("Voice prompts", asks = "setVoicePrompts(bb, false)")
        // Not "Name": a text field in a dialog, even the library's own, never settles here.
        check(
            "Equaliser",
            "Treble boost",
            asks = "setTone(bb, BoseBands(bass=0, mid=0, treble=6))",
        )
        slide("Mid", -2, asks = "setTone(bb, BoseBands(bass=8, mid=-2, treble=0))")
    }

    @Test
    fun `Bose QC35`() {
        page(Fixtures.qc35)
        check("ANC low", asks = "setMode(cc, ANC_LOW)")
        check("Hear your own voice", "Off", asks = "setSelfVoice(cc, OFF)")
        check("Switch off when idle", "After 3 hr", asks = "setStandby(cc, 180)")
        // Two paired devices that are not connected; the last is the tablet.
        rule.onAllNodesWithText("Forget").assertCountEquals(2)
        tap("Forget")
        rule.onNodeWithText("Forget Tablet?").assertExists()
        check("Forget", asks = "forgetDevice(cc, aabbccddee01)")
        check("Pair another device", asks = "startPairing(cc)")
    }

    @Test
    fun `JBL Tour One M2`() {
        page(Fixtures.jblM2)
        check("TalkThru", asks = "setMode(dd, TALK_THRU)")
        check("Low-volume equaliser", asks = "setLowVolumeEq(dd, true)")
        check("Spatial sound", "Movie", asks = "setSpatial(dd, Spatial(on=true, mode=MOVIE))")
        check("Smart audio & video", "Video", asks = "setSmartAv(dd, VIDEO)")
        check("Left / right balance", asks = "setBalance(dd, Balance(on=true, level=100))")
        check(
            "Smart Talk",
            "For 5 s after you speak",
            asks = "setSmartTalk(dd, SmartTalk(on=true, timeout=SEC_5))",
        )
        check("VoiceAware", "Off", asks = "setVoiceAware(dd, VoiceAware(on=false, level=MID))")
        check("Pause when taken off", asks = "setAutoPlay(dd, false)")
        check(
            "Switch off when idle",
            "Never",
            asks = "setTimedOff(dd, TimedOff(on=false, minutes=30))",
        )
        check(
            "Buttons and taps",
            "Left button, three times",
            "Next track",
            asks = "setGesture(dd, LEFT_TRIPLE_TAP, NEXT_TRACK)",
        )
    }

    @Test
    fun `JBL Tour One M2, its equaliser`() {
        page(Fixtures.jblM2)
        tap("Equaliser")
        tap("Flat")
        assertEquals(1, asked.size)
        assertEquals(
            "setCurve(dd, EqCurve(table=JblCurveTable(id=0)",
            asked[0].substringBefore(", bands"),
        )
    }

    @Test
    fun `JBL LIVE PRO 2`() {
        page(Fixtures.jblLive)
        check("Left", asks = "findBud(ee, LEFT, true)")
        check("Left", asks = "findBud(ee, LEFT, false)")
        check(
            "Switch off when idle",
            "After 2 hr",
            asks = "setTimedOff(ee, TimedOff(on=true, minutes=120))",
        )
        check("Equaliser", "Rock", asks = "setEqPreset(ee, 5)")
    }

    @Test
    fun `JLab JBuds`() {
        page(Fixtures.jlab)
        check("Loudness limit", "85 dB", asks = "setSafeHearing(ff, DB_85)")
        check("Spatial sound", "Music", asks = "setSpatial(ff, Spatial(on=true, mode=MUSIC))")
        check(
            "Equaliser",
            "Preset 1",
            asks = "setJlabEq(ff, JLabCurve(preset=0, levels=[0, 0, 0, 0, 0, 0, 0, 0, 0, 0]))",
        )
    }

    @Test
    fun `the Mac`() {
        show(Screen(emptyList(), Emptiness.NONE_CONNECTED))
        tap("Audio Home")
        slide("Volume", 40, asks = "setVolume(40)")
        check("+", asks = "setBalance(8)")
        check("Stereo", asks = "setStereo(false)")
        check("Left", "Mac mini Speakers", asks = "setLeft(m)")
        check("Keep it", asks = "pinInput(false)")
        check("Re-sync the speakers", asks = "recalibrate()")
        slide("picade1", 20, asks = "setCabinet(picade1, 20)")
    }

    @Test
    fun `where the Mac is, when it is not there`() {
        show(Screen(emptyList(), Emptiness.NONE_CONNECTED), ThothScreen.away("mac:8089"))
        tap("Audio Home")
        rule.onNode(hasSetTextAction()).performTextReplacement("other:8089")
        check("Look", asks = "setHost(other:8089)")
    }

    @Test
    fun `the volume of the pair that is playing is the phone's`() {
        show(Screen(listOf(Fixtures.xm4, Fixtures.qc35), activeAddress = "cc"))
        // One for the QC35, one for the Mac, none for the pair that is only connected.
        rule.onAllNodesWithText("Volume").assertCountEquals(3)
        rule
            .onAllNodesWithContentDescription("Volume")[0]
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(9f) }
        assertEquals(listOf(9), media)
        assertEquals(emptyList<String>(), asked)
    }

    /** Nothing moves while a device works on a change, and then it has the last word. */
    @Test
    fun `a tap shows at once, moves nothing, and springs back when refused`() {
        page(Fixtures.xm4)

        fun top() = rule.onAllNodesWithText("Codec")[0].getBoundsInRoot().top
        val before = top()
        tap("DSEE Extreme")
        rule.onNodeWithText("DSEE Extreme").assertIsOn()
        state.value = state.value.busy("aa", "Setting DSEE")
        rule.waitForIdle()
        rule.onNodeWithText("DSEE Extreme").assertIsOn()
        assertEquals(before, top())
        state.value = state.value.idle("aa")
        rule.waitForIdle()
        rule.onNodeWithText("DSEE Extreme").assertIsOff()
        assertEquals(before, top())
    }

    @Test
    fun `the same refusal twice is shown twice`() {
        val note = "Refused. It still reports off."
        page(Fixtures.jblLive)
        rule.mainClock.autoAdvance = false

        fun shownAfter(ms: Long): Int {
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(ms)
            return rule.onAllNodesWithText(note).fetchSemanticsNodes().size
        }
        repeat(2) {
            state.value = state.value.busy("ee", "Setting VoiceAware")
            assertEquals(0, shownAfter(500))
            state.value = state.value.noting("ee", note).idle("ee")
            assertEquals(1, shownAfter(1_000))
            assertEquals(0, shownAfter(15_000))
        }
    }

    /** Some changes drop the link on purpose; nobody is there to take a tap meanwhile. */
    @Test
    fun `a page waits for headphones that went away, without its controls`() {
        page(Fixtures.xm4)
        state.value = Screen(emptyList(), Emptiness.NONE_CONNECTED)
        rule.onNodeWithText("This page comes back when they do.").assertExists()
        rule.onNodeWithText("DSEE Extreme").assertDoesNotExist()
        state.value = Screen(listOf(Fixtures.xm4))
        rule.onNodeWithText("DSEE Extreme").assertExists()
    }

    /** Turned, the app comes back to the page; started again without the pair, it does not. */
    @Test
    fun `a page is restored only for headphones that are here`() {
        val restarted = StateRestorationTester(rule)
        val mac = ThothUi("mac:8089")
        // dev-lint: allow-compose-insets a test window has no bars; the app's Scaffold applies them
        restarted.setContent { Content(mac) }
        tap("WH-1000XM4")

        fun restart(finds: Screen) {
            state.value = Screen(emptyList(), Emptiness.LOOKING)
            restarted.emulateSavedInstanceStateRestore()
            state.value = finds
            rule.waitForIdle()
        }
        restart(finds = Screen(listOf(Fixtures.xm4)))
        rule.onNodeWithText("DSEE Extreme").assertExists()
        restart(finds = Screen(emptyList(), Emptiness.NONE_CONNECTED))
        state.value = Screen(listOf(Fixtures.xm4))
        rule.onNodeWithText("DSEE Extreme").assertDoesNotExist()
    }
}
