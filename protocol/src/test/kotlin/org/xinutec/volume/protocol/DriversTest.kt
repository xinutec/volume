package org.xinutec.volume.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drivers, against bytes the real headphones sent (sources in `docs/protocols.md`).
 * Needs no phone.
 */
class DriversTest {
    /** Fresh per test: the Sony driver carries a sequence bit across calls. */
    private val sony = Drivers.SonyXm4()

    // ---- Sony ------------------------------------------------------------------
    // The whole session that drove it, framing included: read Off, set Ambient, read
    // back. Named once and used by both the driver tests and the checksum guard below.

    private val sonyReadRequest = "3e 0c 00 00 00 00 02 66 02 76 3c"
    private val sonyOff = "3e 0c 01 00 00 00 08 67 02 00 02 00 01 00 14 95 3c"
    private val sonyAmbient = "3e 0c 01 00 00 00 08 67 02 01 02 00 01 00 14 96 3c"
    private val sonyAnc = "3e 0c 01 00 00 00 08 67 02 01 02 02 01 00 00 84 3c"
    private val sonyWriteAnc = "3e 0c 00 00 00 00 08 68 02 01 02 02 01 00 00 84 3c"
    private val sonyAck = "3e 01 00 00 00 00 00 01 3c"

    // The three on/off settings. The `Reply` fixtures are what the XM4 returned (each
    // checked against Sound Connect's screen); request and SET frames are this repo's.
    // All framing was computed outside Kotlin, so the guard below is not the encoder
    // checking itself.
    private val dseeGet = "3e 0c 00 00 00 00 02 e6 02 f6 3c"
    private val dseeOffReply = "3e 0c 00 00 00 00 04 e7 02 00 00 f9 3c"
    private val dseeSetAuto = "3e 0c 00 00 00 00 04 e8 02 00 01 fb 3c"
    private val dseeAutoReply1 = "3e 0c 01 00 00 00 04 e7 02 00 01 fb 3c"
    private val dseeGet1 = "3e 0c 01 00 00 00 02 e6 02 f7 3c"
    private val wearGet = "3e 0c 00 00 00 00 02 f6 03 07 3c"
    private val wearOnReply = "3e 0c 00 00 00 00 04 f7 03 00 01 0b 3c"
    private val chatGet = "3e 0c 00 00 00 00 02 f6 05 09 3c"
    private val chatOffReply = "3e 0c 00 00 00 00 04 f7 05 00 00 0c 3c"

    // `f8 05 01 01`, not `f8 05 00 01`: Speak-to-Chat writes with a different type table
    // than it reads with; the `00` form is acked and does nothing.
    private val chatSetOn = "3e 0c 00 00 00 00 04 f8 05 01 01 0f 3c"

    @Test
    fun `sony reads the mode the device reported`() {
        val t =
            Replay(sonyReadRequest to sonyOff)
        assertEquals(AncMode.OFF, sony.read(t))
        t.assertDrained()
    }

    @Test
    fun `sony distinguishes ambient from anc by the byte that moved`() {
        // A fresh driver each time, as for a fresh connection: the sequence bit is
        // per-session state.
        assertEquals(
            AncMode.AMBIENT,
            Drivers.SonyXm4().read(Replay(sonyReadRequest to sonyAmbient)),
        )
        assertEquals(AncMode.ANC, Drivers.SonyXm4().read(Replay(sonyReadRequest to sonyAnc)))
    }

    /** The write is the frame that was sent, byte for byte. */
    @Test
    fun `sony writes the frame that was measured`() {
        val t = Replay(sonyWriteAnc to "")
        sony.write(t, AncMode.ANC)
        assertEquals(sonyWriteAnc, t.sent.first())
    }

    /** Without the ack the device stops answering. */
    @Test
    fun `sony acknowledges the data frame it received`() {
        val t =
            Replay(sonyReadRequest to sonyOff)
        sony.read(t)
        assertEquals(2, t.sent.size)
        // Type 01, sequence inverted from the device's 01.
        assertEquals(sonyAck, t.sent[1])
    }

    /**
     * Keeps the fixtures honest: the driver ignores `checksumOk`, so a fixture with an
     * invented checksum would pass every other test.
     */
    @Test
    fun `every sony fixture is a frame the device could actually have sent`() {
        val fixtures =
            listOf(
                sonyReadRequest,
                sonyOff,
                sonyAmbient,
                sonyAnc,
                sonyWriteAnc,
                sonyAck,
                dseeGet,
                dseeOffReply,
                dseeSetAuto,
                dseeAutoReply1,
                dseeGet1,
                wearGet,
                wearOnReply,
                chatGet,
                chatOffReply,
                chatSetOn,
            )
        for (f in fixtures) {
            val frames = SonyFrame.decodeAll(Hex.parse(f.replace(" ", "")))
            assertEquals("$f should hold exactly one frame", 1, frames.size)
            assertTrue("$f has a bad checksum or length", frames.first().checksumOk)
        }
    }

    /** The three reads confirmed against the XM4 and the vendor app's screens. */
    @Test
    fun `sony reads each on-off setting as the device answered it`() {
        assertEquals(
            false,
            Drivers.SonyXm4().readSwitch(Replay(dseeGet to dseeOffReply), SonyDsee),
        )
        assertEquals(
            true,
            Drivers.SonyXm4().readSwitch(Replay(wearGet to wearOnReply), SonyPauseOnRemoval),
        )
        assertEquals(
            false,
            Drivers.SonyXm4().readSwitch(Replay(chatGet to chatOffReply), SonySpeakToChat),
        )
    }

    /**
     * Pause-on-removal and Speak-to-Chat share all four SYSTEM command bytes and differ
     * only in the type byte; a decoder skipping the type would report one as the other.
     */
    @Test
    fun `no sony switch decodes another switch's reply`() {
        val replies =
            mapOf(
                "dsee" to Hex.parse("e7020000"),
                "wear" to Hex.parse("f7030001"),
                "chat" to Hex.parse("f7050000"),
            )
        val switches =
            mapOf("dsee" to SonyDsee, "wear" to SonyPauseOnRemoval, "chat" to SonySpeakToChat)
        for ((theirs, reply) in replies) {
            for ((mine, switch) in switches) {
                val got = switch.state(reply)
                if (mine == theirs) {
                    assertNotNull("$mine should decode its own reply", got)
                } else {
                    assertNull("$mine decoded $theirs's reply as $got", got)
                }
            }
        }
    }

    /**
     * An extended-parameter reply (`fb`, where `01` means HIGH or MID) must not decode as
     * on/off.
     */
    @Test
    fun `sony ignores a reply whose setting type is not the one asked for`() {
        assertNull(SonySpeakToChat.state(Hex.parse("fb050001")))
        assertNull(SonySpeakToChat.state(Hex.parse("f7050101")))
    }

    /**
     * Speak-to-Chat reads with `SmartTalkingModeSettingType.ON_OFF` (`00`) and writes with
     * `SmartTalkingModeParameterType.MODE_ON_OFF` (`01`); a write with the read's byte is
     * acked and ignored. Both frames were sent to the XM4.
     */
    @Test
    fun `sony speak-to-chat writes a different type byte than it reads`() {
        assertArrayEquals(Hex.parse("f8050101"), SonySpeakToChat.set(true).bytes)
        assertArrayEquals(Hex.parse("f8050100"), SonySpeakToChat.set(false).bytes)
        // The RET, with the read table.
        assertEquals(false, SonySpeakToChat.state(Hex.parse("f7050000")))
        // The NOTIFY, with the write table.
        assertEquals(true, SonySpeakToChat.state(Hex.parse("f9050101")))
    }

    /**
     * The touch panel, as exchanged with the XM4. Only the type byte separates it from
     * multipoint (`d1` vs `d2`), which the device refuses, so both are pinned.
     */
    @Test
    fun `sony touch panel is general setting d1, not multipoint d2`() {
        assertArrayEquals(Hex.parse("d6d1"), SonyTouchPanel.get().bytes)
        assertArrayEquals(Hex.parse("d8d10101"), SonyTouchPanel.set(true).bytes)
        assertArrayEquals(Hex.parse("d8d10100"), SonyTouchPanel.set(false).bytes)
        // The RET and the NOTIFY, as measured.
        assertEquals(false, SonyTouchPanel.state(Hex.parse("d7d10100")))
        assertEquals(true, SonyTouchPanel.state(Hex.parse("d9d10101")))
        // Multipoint's frame must not decode here.
        assertNull(SonyTouchPanel.state(Hex.parse("d7d20101")))
    }

    /**
     * Speak-to-Chat's detail frame, as exchanged with the XM4. The whole value goes out on
     * every write, so a set built from a state must reproduce that state's frame.
     */
    @Test
    fun `sony speak-to-chat detail is one frame carrying three settings`() {
        assertArrayEquals(Hex.parse("fa05"), SonyChatDetail.get().bytes)
        // The real frame: TYPE_1, AUTO, focus off, MID.
        val measured = SonyChatDetail.state(Hex.parse("fb 05 00 00 00 01"))!!
        assertEquals(ChatSensitivity.AUTO, measured.sensitivity)
        assertEquals(false, measured.voiceFocus)
        assertEquals(ModeOutTime.MID, measured.modeOutTime)
        assertEquals(30, measured.modeOutTime.seconds)
        // Round trip: what was read rebuilds what was sent.
        assertArrayEquals(Hex.parse("fc 05 00 00 00 01"), SonyChatDetail.set(measured).bytes)
        // The notify too, with the LOW/on/SLOW frame that was sent.
        val other = SonyChatDetail.state(Hex.parse("fd 05 00 02 01 02"))!!
        assertEquals(ChatSensitivity.LOW, other.sensitivity)
        assertEquals(true, other.voiceFocus)
        assertEquals(60, other.modeOutTime.seconds)
        // An unknown byte refuses the whole frame.
        assertNull(SonyChatDetail.state(Hex.parse("fb0500ff0001")))
        assertNull(SonyChatDetail.state(Hex.parse("fb050000ff01")))
        // So does a frame one byte short.
        assertNull(SonyChatDetail.state(Hex.parse("fb05000000")))
    }

    /** The other two agree in both directions. */
    @Test
    fun `sony dsee and pause use one type byte both ways`() {
        assertArrayEquals(Hex.parse("e8020001"), SonyDsee.set(true).bytes)
        assertArrayEquals(Hex.parse("f8030000"), SonyPauseOnRemoval.set(false).bytes)
        assertEquals(true, SonyDsee.state(Hex.parse("e9020001")))
        assertEquals(false, SonyPauseOnRemoval.state(Hex.parse("f9030000")))
    }

    /**
     * Confirmation comes from the read-back, never the echo ([SonyButton]'s write is acked
     * and does not take). The [Replay] drains only if both exchanges happen.
     */
    @Test
    fun `sony confirms a switch write by reading it back`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                dseeSetAuto to dseeAutoReply1,
                dseeGet1 to "3e 0c 00 00 00 00 04 e7 02 00 01 fa 3c",
            )
        assertEquals(Confirmation.Confirmed, d.setSwitch(t, SonyDsee, true))
        t.assertDrained()
    }

    /** The device echoed the change and then did not keep it. */
    @Test
    fun `sony contradicts a switch write the device did not keep`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                chatSetOn to "3e 0c 01 00 00 00 04 f9 05 01 01 11 3c",
                "3e 0c 01 00 00 00 02 f6 05 0a 3c" to
                    "3e 0c 00 00 00 00 04 f7 05 00 00 0c 3c",
            )
        assertEquals(Confirmation.Contradicted(false), d.setSwitch(t, SonySpeakToChat, true))
        t.assertDrained()
    }

    /**
     * The XM4 volunteers notifications: `e8 02 00 01` drew the `e9` answer and a `17`
     * COMMON_NTFY_UPSCALING_EFFECT that landed in the next read's window. Taking the last
     * DATA frame reported a working write as unverifiable. The window is the real one.
     */
    @Test
    fun `sony does not mistake a volunteered notification for its answer`() {
        val shadowed = "3e 0c 00 00 00 00 04 17 00 02 00 29 3c 3e 01 00 00 00 00 00 01 3c"
        assertNull(Drivers.SonyXm4().readSwitch(Replay(dseeGet to shadowed), SonyDsee))
    }

    /**
     * With the stray notification after the answer, taking the last DATA frame returns
     * the `17`; selecting by command returns the `e7`. (With the order reversed the test
     * would pass without the fix.)
     */
    @Test
    fun `sony picks the frame that answers it, not merely the last one`() {
        val answerThenStray =
            "3e 0c 00 00 00 00 04 e7 02 00 00 f9 3c 3e 0c 00 00 00 00 04 17 00 02 00 29 3c"
        assertEquals(
            false,
            Drivers.SonyXm4().readSwitch(Replay(dseeGet to answerThenStray), SonyDsee),
        )
    }

    /** Focus on Voice, with the frames sent to the XM4. */
    @Test
    fun `sony sets focus on voice by moving one byte of the anc frame`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 00 01 00 14 95 3c",
                "3e 0c 01 00 00 00 08 68 02 01 02 00 01 01 14 98 3c" to
                    "3e 0c 01 00 00 00 08 69 02 01 02 00 01 01 14 99 3c",
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 00 01 01 14 96 3c",
            )
        assertEquals(Confirmation.Confirmed, d.setFocusOnVoice(t, true))
        t.assertDrained()
    }

    /**
     * `AsmId.NORMAL` sent in ANC is accepted and ignored, so the driver refuses in ANC and
     * reports the actual value.
     */
    @Test
    fun `sony will not set focus on voice while noise cancelling is engaged`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 02 01 00 00 83 3c",
            )
        assertEquals(Confirmation.Contradicted(false), d.setFocusOnVoice(t, true))
        t.assertDrained()
    }

    /** It reads in either mode; only the write needs ambient. */
    @Test
    fun `sony reads focus on voice out of the frame it already fetches`() {
        assertEquals(
            true,
            Drivers.SonyXm4().readFocusOnVoice(
                Replay(
                    "3e 0c 00 00 00 00 02 66 02 76 3c" to
                        "3e 0c 00 00 00 00 08 67 02 01 02 00 01 01 14 96 3c",
                ),
            ),
        )
    }

    /** One read gives both the value and whether it can be set. */
    @Test
    fun `sony reads focus on voice and its settability from one frame`() {
        val ambient =
            Replay(
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 00 01 01 14 96 3c",
            )
        assertEquals(Focus(on = true, settable = true), Drivers.SonyXm4().readFocus(ambient))
        ambient.assertDrained()

        // In ANC the value is readable; only the control goes.
        val anc =
            Replay(
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 02 01 00 00 83 3c",
            )
        assertEquals(Focus(on = false, settable = false), Drivers.SonyXm4().readFocus(anc))

        // OFF is not ambient either: `on` is false, so the check cannot use the nc byte alone.
        val off =
            Replay(
                "3e 0c 00 00 00 00 02 66 02 76 3c" to
                    "3e 0c 00 00 00 00 08 67 02 00 02 00 01 00 14 94 3c",
            )
        assertEquals(false, Drivers.SonyXm4().readFocus(off).settable)
    }

    /**
     * A volunteered frame before the reply: the exchange window holds only the `17`, and
     * the `e7` arrives on the next read.
     */
    @Test
    fun `sony reads again when a volunteered frame arrives before the answer`() {
        val t =
            Replay(
                dseeGet to "3e 0c 00 00 00 00 04 17 00 02 00 29 3c 3e 01 00 00 00 00 00 01 3c",
            )
        t.volunteered = listOf("3e 0c 00 00 00 00 04 e7 02 00 00 f9 3c")
        assertEquals(false, Drivers.SonyXm4().readSwitch(t, SonyDsee))
    }

    /**
     * And it gives up after [Drivers.SonyXm4] EXTRA_READS: a silent device must yield
     * null, not a stall.
     */
    @Test
    fun `sony stops reading again once its budget is spent`() {
        val stray = "3e 0c 00 00 00 00 04 17 00 02 00 29 3c"
        val t = Replay(dseeGet to stray)
        t.volunteered = List(9) { stray }
        assertNull(Drivers.SonyXm4().readSwitch(t, SonyDsee))
        // One exchange plus at most EXTRA_READS receives.
        assertTrue("spent ${t.sent.size} sends", t.sent.size <= 5)
    }

    /** Every DATA frame is acked, not just the one returned. */
    @Test
    fun `sony acks every data frame in the window`() {
        // Different sequence bits, as consecutive device frames have, so the two acks differ.
        val two =
            "3e 0c 00 00 00 00 04 17 00 02 00 29 3c 3e 0c 01 00 00 00 04 e7 02 00 00 fa 3c"
        val t = Replay(dseeGet to two)
        assertEquals(false, Drivers.SonyXm4().readSwitch(t, SonyDsee))
        // The request, then one ack per DATA frame, each inverting that frame's bit.
        assertEquals(3, t.sent.size)
        assertEquals("3e 01 01 00 00 00 00 02 3c", t.sent[1])
        assertEquals(sonyAck, t.sent[2])
    }

    /**
     * A write retires what it left behind: after `e8 02 ...` and its `e9`, the XM4 sends
     * a `17`, which must be consumed and acked, not left for the next exchange.
     */
    @Test
    fun `sony settles the frames its write leaves in flight`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                dseeSetAuto to dseeAutoReply1,
                dseeGet1 to "3e 0c 00 00 00 00 04 e7 02 00 01 fa 3c",
            )
        t.volunteered = listOf("3e 0c 01 00 00 00 04 17 00 02 00 2a 3c")
        assertEquals(Confirmation.Confirmed, d.setSwitch(t, SonyDsee, true))
        t.assertDrained()
        // The stray is acked, not just consumed.
        assertEquals(sonyAck, t.sent.last())
    }

    /** The frame the XM4 sent while Sound Connect showed 80%. */
    @Test
    fun `sony reads the battery it reported`() {
        val t =
            Replay(
                "3e 0c 00 00 00 00 02 10 00 1e 3c" to
                    "3e 0c 00 00 00 00 04 11 00 50 00 71 3c",
            )
        assertEquals(Battery(percent = 80, charging = false), Drivers.SonyXm4().readBattery(t))
        t.assertDrained()
    }

    /** `f0` is `BatteryChargingStatus.UNKNOWN`: null, not "on battery". */
    @Test
    fun `sony refuses a battery whose charging status it does not know`() {
        assertNull(SonyBattery.state(Hex.parse("110050f0")))
        // A level over 100 has no cell.
        assertNull(SonyBattery.state(Hex.parse("1100ff00")))
    }

    // ---- JBL -------------------------------------------------------------------

    @Test
    fun `jbl reads both modes`() {
        val anc = Replay("aa 91 01 11" to "aa 91 07 12 01 01 02 00 03 00")
        assertEquals(AncMode.ANC, Drivers.JblBes.read(anc))

        val ambient = Replay("aa 91 01 11" to "aa 91 07 12 01 00 02 01 03 00")
        assertEquals(AncMode.AMBIENT, Drivers.JblBes.read(ambient))
    }

    @Test
    fun `jbl writes the frame that changed the device`() {
        val t = Replay("aa 91 07 10 01 00 02 01 03 00" to "aa 91 07 12 01 00 02 01 03 00")
        Drivers.JblBes.write(t, AncMode.AMBIENT)
        t.assertDrained()
    }

    /** Write, then read back. */
    @Test
    fun `jbl set confirms from a read, not from the reply`() {
        val t =
            Replay(
                "aa 91 07 10 01 01 02 00 03 00" to "aa 91 07 12 01 01 02 00 03 00",
                "aa 91 01 11" to "aa 91 07 12 01 01 02 00 03 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JblBes.set(t, AncMode.ANC))
        t.assertDrained()
    }

    /** The device answers the write and the read-back says otherwise. */
    @Test
    fun `a write that did not take is contradicted, however friendly the reply`() {
        val t =
            Replay(
                "aa 91 07 10 01 00 02 01 03 00" to "aa 91 07 12 01 00 02 01 03 00",
                "aa 91 01 11" to "aa 91 07 12 01 01 02 00 03 00",
            )
        assertEquals(
            Confirmation.Contradicted(AncMode.ANC),
            Drivers.JblBes.set(t, AncMode.AMBIENT),
        )
    }

    // ---- JBL LIVE PRO 2 ----------------------------------------------------------

    /**
     * Every mode this pair reports, from its bytes. In TalkThru (confirmed by ear) it
     * answers `31 01` and `32 01` together; the M2's read would call that ANC.
     */
    @Test
    fun `live pro 2 reads the status fields, not the aa 91 aggregate`() {
        val anc = Replay("aa 21 01 31" to "aa 22 02 31 01")
        assertEquals(AncMode.ANC, Drivers.JblLivePro2.read(anc))

        val talk = Replay("aa 21 01 31" to "aa 22 02 31 01 aa 22 02 32 01")
        assertEquals(AncMode.TALK_THRU, Drivers.JblLivePro2.read(talk))

        val ambient = Replay("aa 21 01 31" to "aa 22 02 31 00 aa 22 02 32 02")
        assertEquals(AncMode.AMBIENT, Drivers.JblLivePro2.read(ambient))

        val off = Replay("aa 21 01 31" to "aa 22 02 31 00 aa 22 02 32 00")
        assertEquals(AncMode.OFF, Drivers.JblLivePro2.read(off))
    }

    /**
     * The buffer can start with an unsolicited battery frame; [Bes.frame] skips it. A
     * reply with no `31` is not an answer.
     */
    @Test
    fun `live pro 2 finds its field behind an unsolicited frame, and refuses without it`() {
        val behind =
            Replay(
                "aa 21 01 31" to
                    "aa 25 0d 01 00 00 64 64 00 64 dc 10 c2 10 a4 01 aa 22 02 31 01",
            )
        assertEquals(AncMode.ANC, Drivers.JblLivePro2.read(behind))

        val unrelated = Replay("aa 21 01 31" to "aa 25 0d 01 00 00 64 64 00 64 dc 10 c2 10 a4 01")
        assertNull(Drivers.JblLivePro2.read(unrelated))
    }

    /**
     * Two setters, chosen per mode: `aa 91` cannot select ANC here and `aa 31` cannot
     * select the ambient modes.
     */
    @Test
    fun `live pro 2 writes each mode with the route that moved it`() {
        val off = Replay("aa 31 01 00" to "aa 00 02 31 00")
        Drivers.JblLivePro2.write(off, AncMode.OFF)
        off.assertDrained()

        val anc = Replay("aa 31 01 01" to "aa 00 02 31 00")
        Drivers.JblLivePro2.write(anc, AncMode.ANC)
        anc.assertDrained()

        val ambient =
            Replay("aa 91 07 10 01 00 02 01 03 00" to "aa 91 07 12 01 00 02 01 03 00")
        Drivers.JblLivePro2.write(ambient, AncMode.AMBIENT)
        ambient.assertDrained()

        val talk =
            Replay("aa 91 07 10 01 00 02 00 03 01" to "aa 91 07 12 01 00 02 00 03 01")
        Drivers.JblLivePro2.write(talk, AncMode.TALK_THRU)
        talk.assertDrained()
    }

    /**
     * The echo is not the confirmation: a TalkThru write is echoed verbatim, but
     * `aa 91 01 11` then read "Ambient". [set] confirms with the status-field read.
     */
    @Test
    fun `live pro 2 confirms talk thru from the status fields`() {
        val t =
            Replay(
                "aa 91 07 10 01 00 02 00 03 01" to "aa 91 07 12 01 00 02 00 03 01",
                "aa 21 01 31" to "aa 22 02 31 01 aa 22 02 32 01",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JblLivePro2.set(t, AncMode.TALK_THRU))
        t.assertDrained()
    }

    /** The name frame is the same on both JBLs. */
    @Test
    fun `live pro 2 reports its own name`() {
        val t =
            Replay(
                "aa 11 00" to
                    "aa 12 25 4a 42 4c 20 4c 49 56 45 20 50 52 4f 20 32 20 00 58 20 00 ff " +
                    "aa bb cc dd ee ff 05 08 00 ff ff ff ff ff ff 01 00",
            )
        assertEquals("JBL LIVE PRO 2", Drivers.JblLivePro2.name(t))
    }

    // ---- Bose ------------------------------------------------------------------

    @Test
    fun `qc45 reads its active level and writes a slot`() {
        val quiet = Replay("01 05 01 00" to "01 05 03 03 0b 00 03")
        assertEquals(AncMode.ANC, Drivers.BoseQc45.read(quiet))

        val aware = Replay("01 05 01 00" to "01 05 03 03 0b 0a 03")
        assertEquals(AncMode.AMBIENT, Drivers.BoseQc45.read(aware))

        val w = Replay("1f 03 05 02 01 01" to "")
        Drivers.BoseQc45.write(w, AncMode.AMBIENT)
        assertEquals("1f 03 05 02 01 01", w.sent.first())
    }

    /** The payload is <slot> 01. */
    @Test
    fun `qc45 puts the slot before the trailing 01`() {
        val w = Replay("1f 03 05 02 00 01" to "")
        Drivers.BoseQc45.write(w, AncMode.ANC)
        assertEquals("1f 03 05 02 00 01", w.sent.first())
    }

    @Test
    fun `qc35 has three states on its own function`() {
        // The byte meanings come from Bose Connect's labels (each mode selected in the app,
        // `01 06` read here), not from this repo; an earlier self-consistent table here was
        // inverted.
        assertEquals(
            AncMode.OFF,
            Drivers.BoseQc35.read(Replay("01 06 01 00" to "01 06 03 02 00 0b")),
        )
        assertEquals(
            AncMode.ANC,
            Drivers.BoseQc35.read(Replay("01 06 01 00" to "01 06 03 02 01 0b")),
        )
        assertEquals(
            AncMode.ANC_LOW,
            Drivers.BoseQc35.read(Replay("01 06 01 00" to "01 06 03 02 03 0b")),
        )
    }

    @Test
    fun `qc35 writes the byte the vendor app writes for each mode`() {
        // The write half of the same table: a read test alone cannot catch an inverted map
        // that write shares.
        val table = listOf(AncMode.OFF to "00", AncMode.ANC to "01", AncMode.ANC_LOW to "03")
        for ((mode, byte) in table) {
            val w = Replay("01 06 02 01 $byte" to "01 06 03 02 $byte 0b")
            Drivers.BoseQc35.write(w, mode)
            assertEquals("01 06 02 01 $byte", w.sent.first())
        }
    }

    @Test
    fun `qc35 offers no pass-through mode`() {
        // The QC35 has no ambient: Bose Connect's three rows are High, Low and Off.
        assertFalse(AncMode.AMBIENT in Drivers.BoseQc35.modes)
        assertFalse(AncMode.TALK_THRU in Drivers.BoseQc35.modes)
    }

    // ---- JLab ------------------------------------------------------------------

    @Test
    fun `jlab writes the captured frame including its checksum`() {
        val nc = Replay("c0 ff 00 46 03 00 01 04 04 01 00 12" to "00 ff 01 47 01 00 01 00 47 00")
        Drivers.JLabQcy.write(nc, AncMode.ANC)
        nc.assertDrained()

        val aware = Replay("c0 ff 00 46 03 00 02 04 04 01 00 13" to "00 ff 01 47 01 00 01 00 47 00")
        Drivers.JLabQcy.write(aware, AncMode.AMBIENT)
        aware.assertDrained()
    }

    /** The checksum rule, against both captured frames. */
    @Test
    fun `jlab checksum is the sum of the preceding bytes`() {
        assertEquals(
            "c0 ff 00 46 03 00 01 04 04 01 00 12",
            Hex.format(
                Drivers.JLabQcy
                    .checksummed(
                        Hex.parse("c0ff004603000104040100"),
                    ).bytes,
            ),
        )
    }

    /**
     * The read, from frames captured from `com.jlab.app` cold-started in each state, then
     * sent from this code. The mode is the seventh byte; the two after it vary.
     */
    @Test
    fun `jlab reads back each of its three modes`() {
        val request = "c0 ff 00 44 00 00 01 00 04"
        assertEquals(
            AncMode.ANC,
            Drivers.JLabQcy.read(Replay(request to "00 ff 01 45 03 00 01 04 04 00 4f 00")),
        )
        assertEquals(
            AncMode.AMBIENT,
            Drivers.JLabQcy.read(Replay(request to "00 ff 01 45 03 00 02 04 04 00 50 00")),
        )
        assertEquals(
            AncMode.OFF,
            Drivers.JLabQcy.read(Replay(request to "00 ff 01 45 03 00 00 00 00 00 46 00")),
        )
    }

    /**
     * The `47` reply is the same for a nonexistent mode, so a write is confirmed by
     * reading back.
     */
    @Test
    fun `a jlab write is confirmed by the read, not by its own reply`() {
        val t =
            Replay(
                "c0 ff 00 46 03 00 02 04 04 01 00 13" to "00 ff 01 47 01 00 01 00 47 00",
                "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 02 04 04 00 50 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JLabQcy.set(t, AncMode.AMBIENT))
        t.assertDrained()
    }

    /** A write the device ignored is caught. */
    @Test
    fun `a jlab write that did not take is contradicted`() {
        val t =
            Replay(
                "c0 ff 00 46 03 00 02 04 04 01 00 13" to "00 ff 01 47 01 00 01 00 47 00",
                "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 01 04 04 00 4f 00",
            )
        assertEquals(
            Confirmation.Contradicted(AncMode.ANC),
            Drivers.JLabQcy.set(t, AncMode.AMBIENT),
        )
    }

    /** Off is `00`, checked with a read. */
    @Test
    fun `jlab off is a real mode now that it can be read back`() {
        assertTrue(AncMode.OFF in Drivers.JLabQcy.modes)
        val t =
            Replay(
                "c0 ff 00 46 03 00 00 04 04 01 00 11" to "00 ff 01 47 01 00 01 00 47 00",
                "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 00 00 00 00 46 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JLabQcy.set(t, AncMode.OFF))
    }

    /** An unknown mode byte reads as not understood, not the nearest match. */
    @Test
    fun `an unexercised jlab mode byte decodes to null`() {
        val t = Replay("c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 07 04 04 00 55 00")
        assertNull(Drivers.JLabQcy.read(t))
    }

    /**
     * The sequence bit alternates; a repeated bit makes the device discard the frame as
     * a retransmission, and the read returns nothing.
     */
    @Test
    fun `sony alternates its sequence bit across a session`() {
        val d = Drivers.SonyXm4()
        val t =
            Replay(
                "3e 0c 00 00 00 00 02 00 00 0e 3c" to "3e 0c 01 00 00 00 04 01 00 70 00 82 3c",
                "3e 0c 01 00 00 00 02 66 02 77 3c" to
                    "3e 0c 00 00 00 00 08 67 02 01 02 02 01 00 00 83 3c",
            )
        d.prepare(t)
        assertEquals(AncMode.ANC, d.read(t))
        t.assertDrained()
    }

    /** Without the opener the Sony answers a bare ACK, read as "no mode". */
    @Test
    fun `sony opens a session before it asks anything`() {
        val t =
            Replay("3e 0c 00 00 00 00 02 00 00 0e 3c" to "3e 0c 01 00 00 00 04 01 00 70 00 82 3c")
        sony.prepare(t)
        t.assertDrained()
    }

    /**
     * Both Bose models send an opener too: a QC35 sometimes answers no `01 xx` read until
     * a block-`00` read is sent. Kept because it is cheap ([Registry.wakeBose]).
     */
    @Test
    fun `both bose models open a session before they ask anything`() {
        for (d in listOf(Drivers.BoseQc45, Drivers.BoseQc35)) {
            val t = Replay("00 01 01 00" to "00 01 03 05 31 2e 30 2e 34")
            d.prepare(t)
            t.assertDrained()
        }
    }

    /** The two that need no opener. */
    @Test
    fun `the other drivers need no opener`() {
        for (d in listOf(Drivers.JblBes, Drivers.JLabQcy)) {
            val t = Replay()
            d.prepare(t)
            assertEquals("${d.javaClass.simpleName} sent something", 0, t.sent.size)
        }
    }

    // ---- the name the device holds ---------------------------------------------

    /** The name the headphones hold, not Android's bonded record. */
    @Test
    fun `bose reports the name its owner gave it`() {
        // The real QC35 reply: length 0x12 covers a leading 00 and seventeen characters.
        val t =
            Replay(
                "01 02 01 00" to
                    "01 02 03 12 00 45 78 61 6d 70 6c 65 20 42 6f 73 65 20 51 43 33 35",
            )
        assertEquals("Example Bose QC35", Drivers.BoseQc35.name(t))
    }

    @Test
    fun `a bose that answers with an error frame reports no name`() {
        assertNull(Drivers.BoseQc45.name(Replay("01 02 01 00" to "01 02 04 01 04")))
        assertNull(Drivers.BoseQc45.name(Replay("01 02 01 00" to "")))
    }

    /** The JBL's name comes first in the device-info reply, NUL-terminated. */
    @Test
    fun `jbl reports its name from the device info reply`() {
        val t =
            Replay(
                "aa 11 00" to
                    "aa 12 24 4a 42 4c 20 54 4f 55 52 20 4f 4e 45 20 4d 32 00 85 20 00 3c",
            )
        assertEquals("JBL TOUR ONE M2", Drivers.JblBes.name(t))
    }

    /** Devices that will not say return null. */
    @Test
    fun `a driver with no name command returns null`() {
        assertNull(Drivers.JLabQcy.name(Replay()))
        assertNull(sony.name(Replay()))
    }

    // ---- shared --------------------------------------------------------------

    @Test
    fun `asking for a mode a device lacks is refused, not silently mapped`() {
        val e =
            runCatching { Drivers.BoseQc45.set(Replay(), AncMode.TALK_THRU) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }

    /**
     * TALK_THRU is claimed by only the driver it was tested on (the JBL, confirmed
     * against its app's selector).
     */
    @Test
    fun `only the driver it was proved on claims talk thru`() {
        val all =
            listOf(
                Drivers.BoseQc45,
                Drivers.BoseQc35,
                Drivers.JblBes,
                sony,
                Drivers.JLabQcy,
            )
        assertEquals(
            listOf(Drivers.JblBes),
            all.filter { AncMode.TALK_THRU in it.modes },
        )
        assertTrue(all.all { it.modes.isNotEmpty() })
    }

    /**
     * A driver must not report a mode it cannot be asked for. Not "every driver offers
     * OFF": the QC45 has none. The invariant is that every state a device is known to
     * report is in its offered modes, over the captured fixtures. The JBL once read OFF
     * without offering it.
     */
    @Test
    fun `no driver reports a mode it does not offer`() {
        val states =
            listOf(
                Triple(Drivers.BoseQc45, "01 05 01 00" to "01 05 03 03 0b 00 03", AncMode.ANC),
                Triple(Drivers.BoseQc45, "01 05 01 00" to "01 05 03 03 0b 0a 03", AncMode.AMBIENT),
                Triple(Drivers.BoseQc35, "01 06 01 00" to "01 06 03 02 00 0b", AncMode.OFF),
                Triple(Drivers.BoseQc35, "01 06 01 00" to "01 06 03 02 01 0b", AncMode.ANC),
                Triple(
                    Drivers.BoseQc35,
                    "01 06 01 00" to "01 06 03 02 03 0b",
                    AncMode.ANC_LOW,
                ),
                Triple(
                    Drivers.JblBes,
                    "aa 91 01 11" to "aa 91 07 12 01 01 02 00 03 00",
                    AncMode.ANC,
                ),
                Triple(
                    Drivers.JblBes,
                    "aa 91 01 11" to "aa 91 07 12 01 00 02 01 03 00",
                    AncMode.AMBIENT,
                ),
                Triple(
                    Drivers.JblBes,
                    "aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 01",
                    AncMode.TALK_THRU,
                ),
                // The state that once had no chip.
                Triple(
                    Drivers.JblBes,
                    "aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 00",
                    AncMode.OFF,
                ),
                Triple(
                    Drivers.JLabQcy,
                    "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 01 04 04 00 4f 00",
                    AncMode.ANC,
                ),
                Triple(
                    Drivers.JLabQcy,
                    "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 02 04 04 00 50 00",
                    AncMode.AMBIENT,
                ),
                Triple(
                    Drivers.JLabQcy,
                    "c0 ff 00 44 00 00 01 00 04" to "00 ff 01 45 03 00 00 00 00 00 46 00",
                    AncMode.OFF,
                ),
            )
        for ((driver, exchange, mode) in states) {
            val what = "${driver.javaClass.simpleName} on ${exchange.second}"
            // The fixture must still decode, or the second assertion proves nothing.
            assertEquals(what, mode, driver.read(Replay(exchange)))
            assertTrue("$what reports $mode and does not offer it", mode in driver.modes)
        }
        // Sony needs its own driver: per-session sequence state.
        for (fixture in listOf(sonyOff to AncMode.OFF, sonyAnc to AncMode.ANC)) {
            val driver = Drivers.SonyXm4()
            assertEquals(fixture.second, driver.read(Replay(sonyReadRequest to fixture.first)))
            assertTrue("sony reports ${fixture.second}", fixture.second in driver.modes)
        }
    }

    /**
     * The OFF frame, before it is sent. The vendor app sends `aa 91 01 13`
     * (`genSetANCModeOFF`); this sets all three TLV slots to zero via sub-op `10`, like
     * every other mode. A refusal would look like an ack and the old state, which is why
     * [Drivers.JblBes.write] is confirmed with `aa 91 01 11`.
     */
    @Test
    fun `jbl writes off as three zero slots`() {
        val t =
            Replay(
                "aa 91 07 10 01 00 02 00 03 00" to "aa 91 07 12 01 00 02 00 03 00",
                "aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JblBes.set(t, AncMode.OFF))
        t.assertDrained()
    }

    /** TalkThru reads as TalkThru, not OFF (the read once checked only the first two slots). */
    @Test
    fun `jbl reads talk thru rather than falling through to off`() {
        val talk = Replay("aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 01")
        assertEquals(AncMode.TALK_THRU, Drivers.JblBes.read(talk))

        val off = Replay("aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 00")
        assertEquals(AncMode.OFF, Drivers.JblBes.read(off))
    }

    /** The frame that was sent, byte for byte. */
    @Test
    fun `jbl writes talk thru into the third slot`() {
        val t =
            Replay(
                "aa 91 07 10 01 00 02 00 03 01" to "aa 91 07 12 01 00 02 00 03 01",
                "aa 91 01 11" to "aa 91 07 12 01 00 02 00 03 01",
            )
        assertEquals(Confirmation.Confirmed, Drivers.JblBes.set(t, AncMode.TALK_THRU))
        t.assertDrained()
    }

    /**
     * The two named `aa b1` keys, as read twice a week apart. The key is checked in the
     * reply: replies arrive concatenated with other frames.
     */
    @Test
    fun `jbl reads le audio and auracast by key`() {
        val t =
            Replay(
                "aa b1 03 00 01 00" to "aa b1 04 02 01 01 00",
                "aa b1 03 00 02 00" to "aa b1 04 02 02 01 01",
            )
        assertEquals(false, Drivers.JblBes.readFeature(t, JblFeature.Key.LE_AUDIO))
        assertEquals(true, Drivers.JblBes.readFeature(t, JblFeature.Key.AURACAST))
        t.assertDrained()
    }

    /**
     * A reply about another key is no answer, not `false` (`aa b1` answers only the first
     * key asked).
     */
    @Test
    fun `jbl feature read returns null when the reply names a different key`() {
        val t = Replay("aa b1 03 00 02 00" to "aa b1 04 02 01 01 01")
        assertNull(Drivers.JblBes.readFeature(t, JblFeature.Key.AURACAST))
        t.assertDrained()
    }

    /**
     * A reply preceded by an unsolicited battery frame (`aa 25` every ten seconds; in 8 of
     * 64 reads it came after the reply). The decoder still returns null for the whole
     * buffer; the driver now finds the right offset.
     */
    @Test
    fun `a reply behind an unsolicited battery frame is still found`() {
        val battery = "aa 25 0d 01 00 00 32 32 ff ff ff ff ff ff ff ff"
        val t = Replay("aa a0 01 01" to "$battery aa a0 07 02 01 00 02 00 03 00")
        assertNull(
            "the decoder must still reject the raw buffer",
            JblPsap.state(Hex.parse(battery.replace(" ", ""))),
        )
        assertEquals(false, Drivers.JblBes.readPsap(t))
        t.assertDrained()
    }

    /** The battery frame after the answer, the measured case: offset 0 is already right. */
    @Test
    fun `a reply followed by a battery frame decodes from offset zero`() {
        val t =
            Replay(
                "aa 21 01 33" to
                    "aa 22 04 33 00 1e 00 aa 25 0d 01 00 00 32 32 ff ff ff ff ff ff ff ff",
            )
        assertEquals(TimedOff(on = false, minutes = 30), Drivers.JblBes.readAutoOff(t))
        t.assertDrained()
    }

    /**
     * A buffer with nothing for us stays null: the skip must not find a false match in a payload.
     */
    @Test
    fun `a buffer holding only another frame is still nothing`() {
        val t = Replay("aa a0 01 01" to "aa 25 0d 01 00 00 32 32 ff ff ff ff ff ff ff ff")
        assertNull(Drivers.JblBes.readPsap(t))
        t.assertDrained()
    }

    /** The device takes the action and reports it. */
    @Test
    fun `a gesture write the device accepts needs one frame`() {
        val t = Replay("aa 77 03 00 0a 06" to "aa 77 03 02 0a 06")
        assertEquals(
            GestureWrite.Took(GestureAction.PREVIOUS_TRACK),
            Drivers.JblBes.writeGesture(
                t,
                Gesture.RIGHT_DOUBLE_TAP,
                GestureAction.PREVIOUS_TRACK,
                GestureAction.NONE,
            ),
        )
        t.assertDrained()
    }

    /**
     * A refused action comes back as `<gesture> 00`, clearing the binding, so the driver
     * writes the old one back. The left button refuses `07` ANC and takes `0c` ANC-off.
     */
    @Test
    fun `a refused action is put back and reported`() {
        val t =
            Replay(
                "aa 77 03 00 06 07" to "aa 77 03 02 06 00",
                "aa 77 03 00 06 0b" to "aa 77 03 02 06 0b",
            )
        assertEquals(
            GestureWrite.RefusedAndRestored(GestureAction.ANC, GestureAction.ANC_AMBIENT),
            Drivers.JblBes.writeGesture(
                t,
                Gesture.LEFT_TAP,
                GestureAction.ANC,
                GestureAction.ANC_AMBIENT,
            ),
        )
        t.assertDrained()
    }

    /**
     * The restore is judged from its own frame. Here it is refused too and the binding is
     * lost, which must be reported as a problem. Never observed.
     */
    @Test
    fun `a restore that is also refused is reported as lost`() {
        val t =
            Replay(
                "aa 77 03 00 06 07" to "aa 77 03 02 06 00",
                "aa 77 03 00 06 0b" to "aa 77 03 02 06 00",
            )
        assertEquals(
            GestureWrite.RefusedAndLost(GestureAction.ANC, GestureAction.ANC_AMBIENT),
            Drivers.JblBes.writeGesture(
                t,
                Gesture.LEFT_TAP,
                GestureAction.ANC,
                GestureAction.ANC_AMBIENT,
            ),
        )
        t.assertDrained()
    }

    /** An empty slot costs one frame: writing NONE over NONE would be pointless. */
    @Test
    fun `a refusal on an unassigned control writes nothing back`() {
        val t = Replay("aa 77 03 00 08 07" to "aa 77 03 02 08 00")
        assertEquals(
            GestureWrite.RefusedAndRestored(GestureAction.ANC, GestureAction.NONE),
            Drivers.JblBes.writeGesture(
                t,
                Gesture.LEFT_TRIPLE_TAP,
                GestureAction.ANC,
                GestureAction.NONE,
            ),
        )
        t.assertDrained()
    }

    /** Asking for NONE is a real request, not a refusal, though the wire event is identical. */
    @Test
    fun `clearing a control on purpose is not a refusal`() {
        val t = Replay("aa 77 03 00 06 00" to "aa 77 03 02 06 00")
        assertEquals(
            GestureWrite.Took(GestureAction.NONE),
            Drivers.JblBes.writeGesture(
                t,
                Gesture.LEFT_TAP,
                GestureAction.NONE,
                GestureAction.ANC_AMBIENT,
            ),
        )
        t.assertDrained()
    }

    /**
     * Pins what leaves the transport: the frame is three bytes, two values from `aa 95`
     * factory reset, and cannot be checked by reading back.
     */
    @Test
    fun `jbl power off sends aa 97 00 and nothing else`() {
        val t = Replay("aa 97 00" to "aa 00 02 97 00")
        Drivers.JblBes.powerOff(t)
        t.assertDrained()
    }

    /** Right after the write that turned it on. */
    @Test
    fun `jbl reads its auto power off`() {
        val t = Replay("aa 21 01 33" to "aa 22 04 33 01 1e 00")
        assertEquals(TimedOff(on = true, minutes = 30), Drivers.JblBes.readAutoOff(t))
        t.assertDrained()
    }

    /**
     * The ack `aa 00 02 33 00` is not consulted: here the device acks and reports the
     * setting unchanged, and the driver must return the re-read.
     */
    @Test
    fun `jbl auto power off is believed from the re-read, not the ack`() {
        val t =
            Replay(
                "aa 33 03 01 1e 00" to "aa 00 02 33 00",
                "aa 21 01 33" to "aa 22 04 33 00 1e 00",
            )
        Drivers.JblBes.writeAutoOff(t, TimedOff(on = true, minutes = 30))
        assertEquals(TimedOff(on = false, minutes = 30), Drivers.JblBes.readAutoOff(t))
        t.assertDrained()
    }

    /**
     * The curve write reads first, sends the app's frame, and re-reads. The read supplies
     * the thirteen undecoded bytes [JblEq.set] copies, which is why the frame sent matches
     * the app's.
     */
    @Test
    fun `jbl writes a curve built from the frame it just read`() {
        val jazz = JBL_CURVES.first { it.first == "Jazz" }.second
        val t =
            Replay(
                "aa a2 02 01 ff" to JblFrames.FLAT,
                JblFrames.spaced(JblFrames.JAZZ_SENT) to "aa 00 02 a2 00",
                "aa a2 02 01 ff" to JblFrames.JAZZ_ECHO,
            )
        assertEquals(jazz, Drivers.JblBes.writeCurve(t, jazz.table, jazz.bands.map { it.gain }))
        t.assertDrained()
    }

    // ---- Bose QC45, block 01 -----------------------------------------------------

    /**
     * `01 01 05 00` on the QC45: the whole reply. The device lists ten functions: `02` name,
     * `03` voice prompts, `04` standby, `05` ANC level, `07` EQ, `09` action button, `0a`
     * multipoint, `0b` self voice, `0c` and `0e` undecoded.
     */
    private val qc45All =
        "01 01 07 00 " +
            "01 02 03 12 00 45 78 61 6d 70 6c 65 20 42 6f 73 65 20 51 43 34 35 " +
            "01 03 03 07 a1 00 01 81 5e 00 00 " +
            "01 04 03 01 00 " +
            "01 05 03 03 0b 07 03 " +
            "01 07 03 0c f6 0a 00 00 f6 0a 00 01 f6 0a 00 02 " +
            "01 09 03 0b 80 09 03 00 01 40 08 00 00 00 80 " +
            "01 0a 03 01 06 " +
            "01 0b 03 03 01 02 0f " +
            "01 0c 03 01 01 " +
            "01 0e 03 01 01 " +
            "01 01 06 00"

    @Test
    fun `the QC45 answers GET_ALL with the four settings only the QC35 used to offer`() {
        val t = Replay("01 01 05 00" to qc45All)
        val all = Drivers.BoseQc45.readAll(t)!!
        t.assertDrained()
        assertEquals(BoseStandby(0), all.standby)
        assertEquals(SidetoneLevel.MEDIUM, all.sidetone)
        assertEquals(true, all.voicePrompts)
        assertEquals(BoseVoicePromptLanguage.US_ENGLISH, all.promptLanguage)
        // The name is in the same reply, and it is the device's own.
        assertEquals("Example Bose QC45", all.name)
    }

    /**
     * Tone, button and multipoint from GET_ALL. Each matched its individual read
     * (`01 07 03 0c f6 0a 00 00 ...`, `01 09 03 0b 80 09 03 00 01 ...`, `01 0a 03 01 06`)
     * from the same device minutes earlier.
     */
    @Test
    fun `GET_ALL also carries the tone, the button and multipoint`() {
        val all = Drivers.BoseQc45.readAll(Replay("01 01 05 00" to qc45All))!!
        assertEquals(BoseBands(0, 0, 0), all.tone)
        assertEquals(BoseButton.Action.HEAR_BATTERY_LEVEL, all.button)
        assertEquals(false, all.multipoint)
    }

    /** The languages as a list, not a count: the mask's bit order is what can be wrong. */
    @Test
    fun `the QC45 names the eight languages it will speak`() {
        val all = Drivers.BoseQc45.readAll(Replay("01 01 05 00" to qc45All))!!
        assertEquals(
            listOf(
                BoseVoicePromptLanguage.US_ENGLISH,
                BoseVoicePromptLanguage.FRENCH,
                BoseVoicePromptLanguage.ITALIAN,
                BoseVoicePromptLanguage.GERMAN,
                BoseVoicePromptLanguage.MEXICAN_SPANISH,
                BoseVoicePromptLanguage.MANDARIN_CHINESE,
                BoseVoicePromptLanguage.JAPANESE,
                BoseVoicePromptLanguage.CANTONESE,
            ),
            all.supportedLanguages,
        )
    }

    /**
     * A real `01 03` change draws no reply, so the write is sent, not exchanged: on the
     * QC45 the current byte answers at once, a different byte answers nothing.
     */
    @Test
    fun `a voice-prompt change is sent rather than exchanged, and confirmed by a Get`() {
        val t =
            Replay(
                "01 03 01 00" to "01 03 03 07 a1 00 01 81 5e 00 00",
                "01 03 01 00" to "01 03 03 07 81 00 01 81 5e 00 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.BoseQc45.setVoicePrompts(t, false))
        t.assertDrained()
        assertEquals(
            listOf("01 03 01 00", "01 03 02 01 81", "01 03 01 00"),
            t.sent,
        )
    }

    /** A no-op is not written, so no unexpected reply is left in the socket. */
    @Test
    fun `asking for the state the device already holds writes nothing at all`() {
        val t = Replay("01 03 01 00" to "01 03 03 07 a1 00 01 81 5e 00 00")
        assertEquals(Confirmation.Confirmed, Drivers.BoseQc45.setVoicePrompts(t, true))
        t.assertDrained()
        assertEquals(listOf("01 03 01 00"), t.sent)
    }

    /** The language changes; the switch and the undecoded bits do not. */
    @Test
    fun `a language change carries the switch and the bits nobody has decoded`() {
        val t =
            Replay(
                "01 03 01 00" to "01 03 03 07 a1 00 01 81 5e 00 00",
                "01 03 01 00" to "01 03 03 07 a2 00 01 81 5e 00 00",
            )
        assertEquals(
            Confirmation.Confirmed,
            Drivers.BoseQc45.setPromptLanguage(t, BoseVoicePromptLanguage.FRENCH),
        )
        assertEquals("01 03 02 01 a2", t.sent[1])
    }

    /**
     * The confirming Get waits: asked at once on a QC45, it returns the byte from before
     * the write.
     */
    @Test
    fun `a Get that still shows the old byte is asked again rather than believed`() {
        val on = "01 03 03 07 a1 00 01 81 5e 00 00"
        val t =
            Replay(
                "01 03 01 00" to on,
                "01 03 01 00" to on,
                "01 03 01 00" to "01 03 03 07 81 00 01 81 5e 00 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.BoseQc45.setVoicePrompts(t, false))
        t.assertDrained()
    }

    /** Bounded: a refusal and a slow change look the same. */
    @Test
    fun `a change that never appears is reported as it stands rather than waited on`() {
        val on = "01 03 03 07 a1 00 01 81 5e 00 00"
        val t = Replay("01 03 01 00" to on, "01 03 01 00" to on, "01 03 01 00" to on)
        // Still on after both attempts.
        assertEquals(Confirmation.Contradicted(true), Drivers.BoseQc45.setVoicePrompts(t, false))
        t.assertDrained()
    }

    /** The confirming Get walks the frames: a write may or may not have left a reply. */
    @Test
    fun `the confirming read steps over a frame that is not its own`() {
        val t =
            Replay(
                "01 03 01 00" to "01 04 03 01 00 01 03 03 07 a1 00 01 81 5e 00 00",
            )
        assertEquals(Confirmation.Confirmed, Drivers.BoseQc45.setVoicePrompts(t, true))
        t.assertDrained()
    }
}
