package org.xinutec.volume.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BD_ADDRs in these fixtures are redacted to `aa bb cc dd ee ff` (the repo is public and
 * the address was the phone's). Only those six bytes are changed, and no decode under
 * test reads them.
 *
 * Fixtures are whole frames from the Bose Music capture (`docs/captures.md`, via
 * `tshark`). The decode pairs each Set with the Status it drew, so these tests are that
 * argument.
 */
class BoseSettingsTest {
    private fun bytes(hex: String) = Hex.parse(hex.replace(" ", ""))

    private fun hex(b: ByteArray) = Hex.format(b).replace(" ", "")

    // ---- volume, 05 05 ------------------------------------------------------

    /**
     * Both bytes match Android on the QC35 (`dumpsys audio`: `Max: 25`, `bt_a2dp: 18` for
     * `STREAM_MUSIC`), which settles their order.
     */
    @Test
    fun `volume reads the scale and the level, in that order`() {
        val v = BoseVolume.state(bytes("0505 03 02 19 12"))
        assertNotNull(v)
        assertEquals(25, v!!.steps)
        assertEquals(18, v.level)
    }

    /** The Revolve counts to 100: [BoseLoudness.level] is not a percentage. */
    @Test
    fun `the revolve is on a different scale entirely`() {
        val v = BoseVolume.state(bytes("0505 03 02 64 24"))
        assertNotNull(v)
        assertEquals(100, v!!.steps)
        assertEquals(36, v.level)
    }

    /** A level above its own maximum is a misread frame. */
    @Test
    fun `a level above the scale is refused`() {
        assertNull(BoseVolume.state(bytes("0505 03 02 12 19")))
        assertNull(BoseVolume.state(bytes("0505 03 02 00 00")))
    }

    /**
     * Records that there is no volume writer, by decision: a volume is never raised above
     * where it was found. If this test is removed, say in the commit who asked for a writer
     * and when.
     */
    @Test
    fun `there is no volume writer`() {
        val writers =
            BoseVolume::class.java.methods
                .map { it.name }
                .filter { it.startsWith("set") || it == "write" }
        assertTrue("BoseVolume grew a writer: $writers", writers.isEmpty())
    }

    // ---- EQ ----------------------------------------------------------------

    /** 11:25:33: the three frames Bose Music sent for "Bass Boost". */
    @Test
    fun `bass boost is the three writes the vendor app sent`() {
        assertEquals(
            listOf("010702020002", "010702020001", "010702020800"),
            BoseEq.setAll(BoseEq.BASS_BOOST).map { hex(it.bytes) },
        )
    }

    /** 11:25:41: Treble Boost is +6 where Bass Boost is +8, as sent. */
    @Test
    fun `treble boost is plus six, and it is not symmetric with bass boost`() {
        assertEquals(
            listOf("010702020602", "010702020001", "010702020000"),
            BoseEq.setAll(BoseEq.TREBLE_BOOST).map { hex(it.bytes) },
        )
    }

    /** 11:25:49: "Reset" is three zeroes, not a command. */
    @Test
    fun `reset is flat`() {
        assertEquals(
            listOf("010702020002", "010702020001", "010702020000"),
            BoseEq.setAll(BoseEq.FLAT).map { hex(it.bytes) },
        )
    }

    /**
     * The Status after the Bass Boost writes differs from the flat one in exactly the band
     * those writes named.
     */
    @Test
    fun `the status echoes every band, and only the written one moved`() {
        assertEquals(BoseEq.FLAT, BoseEq.state(bytes("0107030cf60a0000f60a0001f60a0002")))
        assertEquals(BoseEq.BASS_BOOST, BoseEq.state(bytes("0107030cf60a0800f60a0001f60a0002")))
        assertEquals(BoseEq.TREBLE_BOOST, BoseEq.state(bytes("0107030cf60a0000f60a0001f60a0602")))
    }

    /** 11:25:41, mid-run: both boosts at once, before the app zeroed the bass. */
    @Test
    fun `two bands can be raised at once`() {
        assertEquals(
            BoseBands(bass = 8, mid = 0, treble = 6),
            BoseEq.state(bytes("0107030cf60a0800f60a0001f60a0602")),
        )
    }

    /**
     * The band is the fourth byte of each group, the level the third. With the groups
     * shuffled, a positional reading returns the wrong band's level.
     */
    @Test
    fun `bands are indexed by their own byte, not by position`() {
        assertEquals(
            BoseEq.state(bytes("0107030cf60a0800f60a0001f60a0602")),
            BoseEq.state(bytes("0107030cf60a0602f60a0001f60a0800")),
        )
    }

    /** `f6` is -10, not 246: signed here, unlike Sony's offset bytes. */
    @Test
    fun `levels are signed`() {
        assertEquals(
            BoseBands(bass = -10, mid = 0, treble = 10),
            BoseEq.state(bytes("0107030cf60af600f60a0001f60a0a02")),
        )
    }

    @Test
    fun `a level outside the range is refused rather than truncated`() {
        val e = runCatching { BoseEq.set(BoseEq.BASS, 11) }.exceptionOrNull()
        assertTrue("expected a refusal, got $e", e is IllegalArgumentException)
    }

    @Test
    fun `frames that are not an EQ status decode to null`() {
        assertNull(BoseEq.state(bytes("010a030106"))) // multipoint
        assertNull(BoseEq.state(bytes("01070300"))) // empty status
        assertNull(BoseEq.state(bytes("0107030cf60a0000f60a0001"))) // short of its length
        assertNull(BoseEq.state(bytes("0107030800000000f60a0001"))) // only two bands
    }

    // ---- Multipoint --------------------------------------------------------

    @Test
    fun `multipoint get and set are the captured frames`() {
        assertEquals("010a0100", hex(BoseMultipoint.get().bytes))
        assertEquals("010a020101", hex(BoseMultipoint.set(on = true).bytes))
        assertEquals("010a020100", hex(BoseMultipoint.set(on = false).bytes))
    }

    /**
     * 11:27:36 and 11:27:46: the status is `07` on and `06` off, never the byte written.
     */
    @Test
    fun `multipoint state is bit zero of a flags byte, not the value written`() {
        assertEquals(true, BoseMultipoint.state(bytes("010a030107")))
        assertEquals(false, BoseMultipoint.state(bytes("010a030106")))
    }

    /**
     * 11:28:43, verbatim: two frames in one reply. The trailing `04 04 ...` is a
     * paired-device record that must not be read as multipoint payload.
     */
    @Test
    fun `a second frame in the same window is not read as payload`() {
        assertEquals(false, BoseMultipoint.state(bytes("010a0301060404030701aabbccddeeff")))
    }

    // ---- Action button -----------------------------------------------------

    /** 11:26:38 and 11:26:47. */
    @Test
    fun `the action button shortcut is set by its code`() {
        assertEquals("01090203800910", hex(BoseButton.set(BoseButton.Action.SPOTIFY).bytes))
        assertEquals(
            "01090203800903",
            hex(BoseButton.set(BoseButton.Action.HEAR_BATTERY_LEVEL).bytes),
        )
    }

    @Test
    fun `the shortcut status names the action`() {
        assertEquals(
            BoseButton.Action.SPOTIFY,
            BoseButton.state(bytes("0109030b8009100001400800000080")),
        )
        assertEquals(
            BoseButton.Action.HEAR_BATTERY_LEVEL,
            BoseButton.state(bytes("0109030b8009030001400800000080")),
        )
    }

    /** Untested shortcut codes read as unknown, not the nearest enum entry. */
    @Test
    fun `an unexercised action code decodes to null`() {
        assertNull(BoseButton.state(bytes("0109030b8009070001400800000080")))
    }

    // ---- through the driver ------------------------------------------------

    /**
     * 11:25:33 end to end: three writes, three statuses. Only the last status shows the
     * change, so the driver takes the last.
     */
    @Test
    fun `the driver walks the three bands and reads the state off the last reply`() {
        val t =
            Replay(
                "01 07 02 02 00 02" to "01 07 03 0c f6 0a 00 00 f6 0a 00 01 f6 0a 00 02",
                "01 07 02 02 00 01" to "01 07 03 0c f6 0a 00 00 f6 0a 00 01 f6 0a 00 02",
                "01 07 02 02 08 00" to "01 07 03 0c f6 0a 08 00 f6 0a 00 01 f6 0a 00 02",
            )
        assertEquals(BoseEq.BASS_BOOST, Drivers.BoseQc45.writeEq(t, BoseEq.BASS_BOOST))
        t.assertDrained()
    }

    /** The read sweep's reply to `01 07`, with the EQ flat. */
    @Test
    fun `the driver reads the EQ`() {
        val t = Replay("01 07 01 00" to "01 07 03 0c f6 0a 00 00 f6 0a 00 01 f6 0a 00 02")
        assertEquals(BoseEq.FLAT, Drivers.BoseQc45.readEq(t))
    }

    /** 11:26:47's status; the sweep saw the same at rest (Hear Battery Level both days). */
    @Test
    fun `the driver reads the action button`() {
        val t = Replay("01 09 01 00" to "01 09 03 0b 80 09 03 00 01 40 08 00 00 00 80")
        assertEquals(BoseButton.Action.HEAR_BATTERY_LEVEL, Drivers.BoseQc45.readButton(t))
    }

    /** 11:26:38, and the status it drew. */
    @Test
    fun `the driver sets the action button and reads the action back`() {
        val t =
            Replay(
                "01 09 02 03 80 09 10" to "01 09 03 0b 80 09 10 00 01 40 08 00 00 00 80",
            )
        assertEquals(
            BoseButton.Action.SPOTIFY,
            Drivers.BoseQc45.writeButton(t, BoseButton.Action.SPOTIFY),
        )
    }

    // ---- Framing -----------------------------------------------------------

    @Test
    fun `encode writes the length from the payload`() {
        assertArrayEquals(
            bytes("010702020800"),
            BoseFrame.encode(0x01, 0x07, BoseOperator.SET_GET, bytes("0800")).bytes,
        )
        assertArrayEquals(bytes("010a0100"), BoseFrame.encode(0x01, 0x0a, BoseOperator.GET).bytes)
    }

    /** An Error frame is not a Status; `04 01 05` means the function exists. */
    @Test
    fun `an error frame is not decoded as a status`() {
        assertNull(BoseEq.state(bytes("01070401" + "05")))
        assertArrayEquals(
            bytes("05"),
            BoseFrame.payload(bytes("0107040105"), 0x01, 0x07, BoseOperator.ERROR),
        )
    }
}

/**
 * The QC35's settings block from one `01 01` GET_ALL: the bytes the device sent, with
 * values labelled from the vendor app's screens.
 */
class BoseAllSettingsTest {
    /** What `01 01 05 00` drew from the headphones. */
    private val getAll =
        Hex.parse(
            "01 01 07 00 " +
                "01 02 03 12 00 45 78 61 6d 70 6c 65 20 42 6f 73 65 20 51 43 33 35 " +
                "01 03 03 05 a1 00 04 cf de " +
                "01 04 03 01 3c " +
                "01 06 03 02 01 0b " +
                "01 09 03 04 10 04 02 07 " +
                "01 0b 03 03 01 02 0f " +
                "01 01 06 00",
        )

    @Test
    fun `the reply is seven frames, not one`() {
        // A single-frame decoder would see only the Processing header.
        val frames = BoseFrame.frames(getAll)
        assertEquals(8, frames.size)
        assertEquals(BoseOperator.PROCESSING.code, frames.first()[2])
        assertEquals(BoseOperator.RESULT.code, frames.last()[2])
    }

    @Test
    fun `every setting comes out of the one exchange`() {
        val all = BoseAllSettings.state(getAll)
        assertEquals(BoseStandby(60), all?.standby)
        assertEquals(SidetoneLevel.MEDIUM, all?.sidetone)
        assertEquals(true, all?.voicePrompts)
    }

    @Test
    fun `a truncated buffer yields the frames it really holds, not a guess`() {
        // The walk stops at a frame that runs past the buffer rather than searching for the
        // next plausible header.
        val cut = getAll.copyOfRange(0, 20)
        val frames = BoseFrame.frames(cut)
        assertTrue(frames.size < 8)
        for (f in frames) assertTrue(f.size >= 4)
    }

    @Test
    fun `standby is unsigned, because three hours does not fit a signed byte`() {
        // b4 is 180; as a Kotlin Byte it is -76.
        assertEquals(BoseStandby(180), BoseStandbyTimer.state(Hex.parse("b4")))
        assertEquals(BoseStandby(0), BoseStandbyTimer.state(Hex.parse("00")))
        assertEquals(true, BoseStandbyTimer.state(Hex.parse("00"))?.never)
    }

    @Test
    fun `standby refuses the auto-power-down shape rather than misreading it`() {
        // A payload of 2+ bytes with bit 0 of [1] set is a boolean in Bose Connect's parser,
        // not a duration.
        assertNull(BoseStandbyTimer.state(Hex.parse("01 01")))
        // The ordinary two-byte case without that bit is still a duration.
        assertEquals(BoseStandby(1), BoseStandbyTimer.state(Hex.parse("01 00")))
    }

    @Test
    fun `self voice reads the level byte, not the persist flag`() {
        // Both from the vendor app: Medium then Low, byte 0 unchanged.
        assertEquals(SidetoneLevel.MEDIUM, BoseSidetone.level(Hex.parse("01 02 0f")))
        assertEquals(SidetoneLevel.LOW, BoseSidetone.level(Hex.parse("01 03 0f")))
        // Reading byte 0 would call the first one HIGH.
        assertNotEquals(SidetoneLevel.HIGH, BoseSidetone.level(Hex.parse("01 02 0f")))
    }

    @Test
    fun `voice prompts is bit 5, and the language shares the byte`() {
        // a1 = on, US English. The language is the low five bits, so testing the whole byte
        // for zero would call every language "on".
        assertEquals(true, BoseVoicePrompts.enabled(Hex.parse("a1")))
        assertEquals(false, BoseVoicePrompts.enabled(Hex.parse("81")))
    }

    @Test
    fun `the standby write names the value in a payload, not in the length`() {
        // `01 04 02 14` would be operator 02 with length 0x14 and no payload; the device
        // answers 04 01 01 bad argument.
        assertEquals("01 04 02 01 14", Hex.format(BoseStandbyTimer.set(20).bytes))
        assertEquals("01 04 02 01 00", Hex.format(BoseStandbyTimer.set(0).bytes))
    }
}

/** Battery and the prompt language. */
class BoseBatteryAndLanguageTest {
    @Test
    fun `the QC35 reports a level and says nothing about charging`() {
        // Null, not false: `02 05` CHARGER_DETECT is unsupported here.
        val b = BoseBattery.state(Hex.parse("02 02 03 01 64"))
        assertEquals(100, b?.percent)
        assertNull(b?.charging)
    }

    @Test
    fun `a level above 100 is refused rather than drawn`() {
        // 0xff is an absent reading on the QC45's battery frame; not 255%.
        assertNull(BoseBattery.state(Hex.parse("02 02 03 01 ff")))
    }

    @Test
    fun `battery is found inside a batched reply, not just at the front`() {
        // Glued behind another frame, as it arrived.
        val b = BoseBattery.state(Hex.parse("01 01 06 00 02 02 03 01 64"))
        assertEquals(100, b?.percent)
    }

    @Test
    fun `the language is the low five bits, and UK is one bit from US`() {
        // a1 is what this unit sends; Bose Connect shows "English (U.S.)".
        assertEquals(
            BoseVoicePromptLanguage.US_ENGLISH,
            BoseVoicePromptLanguage.of(Hex.parse("a1")),
        )
        // a0 is UK English, one off.
        assertEquals(
            BoseVoicePromptLanguage.UK_ENGLISH,
            BoseVoicePromptLanguage.of(Hex.parse("a0")),
        )
        // The enum stops at 21; five bits hold more.
        assertNull(BoseVoicePromptLanguage.of(Hex.parse("bf")))
    }

    @Test
    fun `the language comes out of GET_ALL alongside the switch`() {
        val all = BoseAllSettings.state(Hex.parse("01 03 03 05 a1 00 04 cf de"))
        assertEquals(true, all?.voicePrompts)
        assertEquals(BoseVoicePromptLanguage.US_ENGLISH, all?.promptLanguage)
    }
}

/**
 * The writes, against the frames Bose Connect sent. Sidetone (`01 0b`) takes a
 * two-byte payload, not the one byte its neighbours suggest.
 */
class BoseWritesTest {
    @Test
    fun `self voice sends persist AND level, which is two payload bytes`() {
        // 01 0b 02 02 01 03: what the vendor app sent for Medium -> Low.
        assertEquals(
            "01 0b 02 02 01 03",
            Hex.format(BoseWrites.sidetone(0x01, SidetoneLevel.LOW).bytes),
        )
        assertEquals(
            "01 0b 02 02 01 02",
            Hex.format(BoseWrites.sidetone(0x01, SidetoneLevel.MEDIUM).bytes),
        )
    }

    @Test
    fun `the voice-prompt write carries the language in the same byte`() {
        // 21 = on, US English; 01 = off, US English. Both captured.
        assertEquals(
            "01 03 02 01 21",
            Hex.format(
                BoseWrites.voicePrompts(0x21, true, BoseVoicePromptLanguage.US_ENGLISH).bytes,
            ),
        )
        assertEquals(
            "01 03 02 01 01",
            Hex.format(
                BoseWrites.voicePrompts(0x21, false, BoseVoicePromptLanguage.US_ENGLISH).bytes,
            ),
        )
    }

    @Test
    fun `turning prompts on does not silently reset the language`() {
        // The language must be carried: a bare 0x20 for "on" would be language 00, UK English.
        val french = BoseWrites.voicePrompts(0x00, true, BoseVoicePromptLanguage.FRENCH)
        assertEquals("01 03 02 01 22", Hex.format(french.bytes))
        assertNotEquals("01 03 02 01 20", Hex.format(french.bytes))
    }

    @Test
    fun `the undecoded high bits are carried rather than dropped`() {
        // The high bits are carried. The device restores bit 7 itself but not bit 6: a QC45
        // read e1 before any write here and a1 after one. Whether carrying it would have kept
        // it cannot be tested (the bit cannot be set from zero); this only asserts the write
        // no longer drops an unknown field.
        assertEquals(
            "01 03 02 01 c1",
            Hex.format(
                BoseWrites
                    .voicePrompts(
                        0xe1.toByte(),
                        false,
                        BoseVoicePromptLanguage.US_ENGLISH,
                    ).bytes,
            ),
        )
        // Writing back the current state is byte-for-byte a no-op, so the driver skips it
        // (BoseVoicePrompts.set).
        assertEquals(
            "01 03 02 01 e1",
            Hex.format(
                BoseWrites
                    .voicePrompts(
                        0xe1.toByte(),
                        true,
                        BoseVoicePromptLanguage.US_ENGLISH,
                    ).bytes,
            ),
        )
    }

    @Test
    fun `the supported languages are the device's thirteen, not the enum's twenty-two`() {
        // 00 04 cf de, as this unit answers.
        val all = BoseAllSettings.state(Hex.parse("01 03 03 05 a1 00 04 cf de"))
        val got = all?.supportedLanguages.orEmpty()
        assertEquals(13, got.size)
        // US present, UK absent.
        assertTrue(BoseVoicePromptLanguage.US_ENGLISH in got)
        assertFalse(BoseVoicePromptLanguage.UK_ENGLISH in got)
        assertTrue(BoseVoicePromptLanguage.MEXICAN_SPANISH in got)
        assertFalse(BoseVoicePromptLanguage.EUROPEAN_SPANISH in got)
    }
}

/**
 * The paired list; byte 0 is a bitmask, not a count. BD_ADDRs are redacted to `aa...`
 * and `dd...` (public repo; they were the phone's and the Mac's).
 */
class BoseDevicesTest {
    @Test
    fun `one paired device makes a count and a bitmask indistinguishable`() {
        // With one entry, a count of 1 and bit 0 set are the same byte.
        val one = BoseDevices.state(Hex.parse("04 04 03 07 01 aa aa aa aa aa aa"))
        assertEquals(1, one.size)
        assertTrue(one[0].connected)
    }

    @Test
    fun `two devices prove byte zero is a bitmask, not a count`() {
        // A count would read 02 here; it reads 03.
        val both =
            BoseDevices.state(Hex.parse("04 04 03 0d 03 aa aa aa aa aa aa dd dd dd dd dd dd"))
        assertEquals(2, both.size)
        assertTrue(both[0].connected)
        assertTrue(both[1].connected)
    }

    @Test
    fun `disconnecting one leaves it in the list and clears only its bit`() {
        // Same list, one disconnected: byte 0 falls 03 -> 01.
        val after =
            BoseDevices.state(Hex.parse("04 04 03 0d 01 aa aa aa aa aa aa dd dd dd dd dd dd"))
        assertEquals(2, after.size)
        assertTrue(after[0].connected)
        assertFalse(after[1].connected)
    }

    @Test
    fun `the name comes out of INFO past its three status bytes`() {
        // 04 05 reply: <6 address bytes> <3 status> <utf-8 name>
        val n =
            BoseDevices.name(
                Hex.parse("04 05 03 10 aa aa aa aa aa aa 03 02 03 50 69 78 65 6c 20 39"),
            )
        assertEquals("Pixel 9", n)
    }

    @Test
    fun `INFO is keyed by the address, which is what the frame carries`() {
        assertEquals(
            "04 05 01 06 aa aa aa aa aa aa",
            Hex.format(BoseDevices.info(Hex.parse("aa aa aa aa aa aa")).bytes),
        )
    }

    @Test
    fun `pairing mode is a START transaction and its reply is a RESULT`() {
        // Captured from Bose Connect's CONNECT NEW (a Set would have been 04 08 02 01 01).
        assertEquals("04 08 05 01 01", Hex.format(BosePairing.enter().bytes))
        // A RESULT, not a STATUS.
        assertEquals(true, BosePairing.on(Hex.parse("04 08 06 02 01 01")))
        assertEquals(false, BosePairing.on(Hex.parse("04 08 06 02 00 01")))
    }
}

/**
 * Forgetting a device, and the refusal that makes it safe: `04 03` on a connected
 * device also disconnects it (the headphones answered with `04 02` frames), so
 * connected entries are refused, which protects the phone's own link without knowing
 * its address.
 */
class BoseForgetTest {
    private fun replay(vararg pairs: Pair<String, String>) = Replay(*pairs)

    @Test
    fun `the write is a START carrying the address`() {
        assertEquals(
            "04 03 05 06 dd dd dd dd dd dd",
            Hex.format(BoseForget.frame(Hex.parse("dd dd dd dd dd dd")).bytes),
        )
    }

    @Test
    fun `a connected device is refused, and nothing is sent`() {
        // Two entries, both connected (mask 03). The second is the target.
        val t =
            replay(
                "04 04 01 00" to "04 04 03 0d 03 aa aa aa aa aa aa dd dd dd dd dd dd",
                // Length 0f = 6 address + 3 status + 6 name.
                "04 05 01 06 dd dd dd dd dd dd" to
                    "04 05 03 0f dd dd dd dd dd dd 01 01 01 4c 61 70 74 6f 70",
            )
        val out = Drivers.BoseQc35.forget(t, BoseAddress("dd dd dd dd dd dd"))
        assertEquals(Forget.Connected("Laptop"), out)
        // No 04 03 was sent.
        assertTrue(t.sent.none { it.startsWith("04 03") })
    }

    @Test
    fun `a disconnected device is forgotten and confirmed by re-reading`() {
        // Three exchanges: list, write, list again. Only the fresh list counts: the Result
        // echo repeats the address either way.
        val t =
            replay(
                "04 04 01 00" to "04 04 03 0d 01 aa aa aa aa aa aa dd dd dd dd dd dd",
                "04 03 05 06 dd dd dd dd dd dd" to "04 03 06 06 dd dd dd dd dd dd",
                "04 04 01 00" to "04 04 03 07 01 aa aa aa aa aa aa",
            )
        assertEquals(Forget.Forgot, Drivers.BoseQc35.forget(t, BoseAddress("dd dd dd dd dd dd")))
        assertTrue(t.sent.any { it.startsWith("04 03") })
    }

    @Test
    fun `a device the headphones still list is reported, not assumed gone`() {
        // The device answered the write and kept the entry.
        val t =
            replay(
                "04 04 01 00" to "04 04 03 0d 01 aa aa aa aa aa aa dd dd dd dd dd dd",
                "04 03 05 06 dd dd dd dd dd dd" to "04 03 06 06 dd dd dd dd dd dd",
                "04 04 01 00" to "04 04 03 0d 01 aa aa aa aa aa aa dd dd dd dd dd dd",
            )
        assertEquals(
            Forget.StillThere,
            Drivers.BoseQc35.forget(t, BoseAddress("dd dd dd dd dd dd")),
        )
    }

    @Test
    fun `an address that is not in the list is never sent`() {
        val t = replay("04 04 01 00" to "04 04 03 07 01 aa aa aa aa aa aa")
        assertEquals(
            Forget.Unverifiable,
            Drivers.BoseQc35.forget(t, BoseAddress("dd dd dd dd dd dd")),
        )
        assertTrue(t.sent.none { it.startsWith("04 03") })
    }
}

/**
 * When a read may stop because the protocol says it is finished, instead of after 400 ms
 * of quiet. These cases are about not stopping early: a truncated reply decodes as a
 * missing setting.
 */
class BoseTerminatesTest {
    @Test
    fun `a GET ends at its STATUS`() {
        assertTrue(BoseFrame.terminates(Hex.parse("01 04 01 00"), Hex.parse("01 04 03 01 3c")))
    }

    @Test
    fun `a GET answered with RESULT ends too`() {
        // 04 08 PAIRING_MODE answers a GET with 06 RESULT, not 03 STATUS.
        assertTrue(BoseFrame.terminates(Hex.parse("04 08 01 00"), Hex.parse("04 08 06 02 00 03")))
    }

    @Test
    fun `a GET also ends at an ERROR, because that is an answer`() {
        assertTrue(BoseFrame.terminates(Hex.parse("01 15 01 00"), Hex.parse("01 15 04 01 04")))
    }

    @Test
    fun `a START does NOT end at the Processing frame`() {
        // 01 01 GET_ALL starts with 07 PROCESSING and ends at 06 RESULT, eight frames later;
        // stopping on the first block/function match would return only the header.
        val sent = Hex.parse("01 01 05 00")
        assertFalse(BoseFrame.terminates(sent, Hex.parse("01 01 07 00")))
        assertFalse(
            BoseFrame.terminates(sent, Hex.parse("01 01 07 00 01 04 03 01 3c")),
        )
        assertTrue(
            BoseFrame.terminates(sent, Hex.parse("01 01 07 00 01 04 03 01 3c 01 01 06 00")),
        )
    }

    @Test
    fun `another function's reply does not end this exchange`() {
        // Devices volunteer frames (05 01 SOURCE arrived unasked); another function's status
        // must not end our read.
        assertFalse(
            BoseFrame.terminates(Hex.parse("01 04 01 00"), Hex.parse("05 01 03 02 00 02")),
        )
    }

    @Test
    fun `an unknown operator falls back to the timeout rather than guessing`() {
        // False: 01 07 and 01 08 answer nothing here, and an empty buffer is not "finished".
        assertFalse(BoseFrame.terminates(Hex.parse("01 04 03 00"), Hex.parse("01 04 03 01 3c")))
        assertFalse(BoseFrame.terminates(Hex.parse("01 04 01 00"), ByteArray(0)))
    }
}

/**
 * Renaming. The read reply starts with a byte that is not part of the name; the write
 * does not have it. A setter mirroring the reply would prepend a NUL to the name.
 */
class BoseNameTest {
    @Test
    fun `the write carries the name and no leading byte`() {
        // Captured from Bose Connect renaming to "BoseTest1" and back.
        assertEquals(
            "01 02 02 09 42 6f 73 65 54 65 73 74 31",
            Hex.format(BoseName.set("BoseTest1")!!.bytes),
        )
    }

    @Test
    fun `the read skips the byte the write never sends`() {
        // Same name both ways: reply length 0a, write length 09.
        val t = Replay("01 02 01 00" to "01 02 03 0a 00 42 6f 73 65 54 65 73 74 31")
        assertEquals("BoseTest1", Drivers.BoseQc35.name(t))
    }

    @Test
    fun `writing then reading round-trips the exact name`() {
        // Confirmed by a separate read, not the SET_GET echo.
        val t =
            Replay(
                "01 02 02 09 42 6f 73 65 54 65 73 74 31" to
                    "01 02 03 0a 00 42 6f 73 65 54 65 73 74 31",
                "01 02 01 00" to "01 02 03 0a 00 42 6f 73 65 54 65 73 74 31",
            )
        assertEquals(Confirmation.Confirmed, Drivers.BoseQc35.setName(t, "BoseTest1"))
    }

    @Test
    fun `an empty name is refused rather than sent`() {
        // A zero-length payload is a frame the device has never been sent.
        assertNull(BoseName.set(""))
    }

    @Test
    fun `a name too long for the length byte is refused, not truncated`() {
        // Truncating would rename the headphones to something nobody typed.
        assertNull(BoseName.set("x".repeat(256)))
        assertNotNull(BoseName.set("x".repeat(255)))
    }

    @Test
    fun `multi-byte characters are counted in BYTES, not characters`() {
        // The length is in bytes; "é" is two in UTF-8.
        assertEquals("01 02 02 02 c3 a9", Hex.format(BoseName.set("é")!!.bytes))
    }

    /** The frame that was sent and dropped the link (ACL 1 -> 0), address redacted. */
    @Test
    fun `disconnect is a start carrying the address, like forget`() {
        val addr = Hex.parse("aa bb cc dd ee ff")
        assertEquals(
            Hex.parse("04 02 05 06 aa bb cc dd ee ff").toList(),
            BoseDisconnect.frame(addr).bytes.toList(),
        )
    }

    @Test
    fun `disconnect is function 02 and not its destructive neighbours`() {
        // 03 is REMOVE_DEVICE and 07 CLEAR_DEVICE_LIST: this pins "drop the link" (02).
        assertEquals(0x02, BoseDisconnect.FN.toInt())
    }

    /**
     * The exchange sent to a QC45 and restored: read `01`, write `00`, read `00`, write `01`, read
     * `01`.
     */
    @Test
    fun `cnc persistence writes the byte and reads it straight back`() {
        assertEquals(
            Hex.parse("01 0e 02 01 00").toList(),
            BoseCncPersistence.set(false).bytes.toList(),
        )
        assertEquals(
            Hex.parse("01 0e 02 01 01").toList(),
            BoseCncPersistence.set(true).bytes.toList(),
        )
        assertEquals(true, BoseCncPersistence.state(Hex.parse("01 0e 03 01 01")))
        assertEquals(false, BoseCncPersistence.state(Hex.parse("01 0e 03 01 00")))
    }

    @Test
    fun `cnc persistence compares the whole byte, unlike multipoint's flags`() {
        // Unlike multipoint (06 off, 07 on, bit 0 masked), this compares the whole byte with 1,
        // as Bose Music's parser does. 03 has never been seen; this pins the difference.
        assertEquals(false, BoseCncPersistence.state(Hex.parse("01 0e 03 01 03")))
        assertEquals(true, BoseMultipoint.state(Hex.parse("01 0a 03 01 07")))
    }
}
