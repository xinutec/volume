package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The JBL's settings, replayed from the capture. Every hex string is a whole frame from
 * `tshark -e btatt.value` (the JBL is GATT, so `data.data` is empty). Times refer to the
 * timeline in `docs/captures.md`.
 */
class JblSettingsTest {
    // ---- auto power off ----------------------------------------------------

    /** 20:32:12 (off) and 20:38:39 (on), either side of a write from this code. */
    @Test
    fun `auto off is read`() {
        assertEquals(TimedOff(on = false, minutes = 30), JblAutoOff.state(bytes("aa220433001e00")))
        assertEquals(TimedOff(on = true, minutes = 30), JblAutoOff.state(bytes("aa220433011e00")))
    }

    /** 20:37:55 and 20:40:14: what this code sent, and it took. */
    @Test
    fun `auto off is written as the app writes it`() {
        assertEquals("aa3303011e00", hex(JblAutoOff.set(TimedOff(on = true, minutes = 30)).bytes))
        assertEquals("aa3303001e00", hex(JblAutoOff.set(TimedOff(on = false, minutes = 30)).bytes))
    }

    /**
     * The three values the app offers, each written and read back (`3c` and `78` took,
     * `1e` restored). Pins the trailer as a constant: a 16-bit little-endian timeout would
     * put its high byte there, and the two readings agree for every offered value.
     */
    @Test
    fun `every offered duration writes the byte and leaves the trailer alone`() {
        assertEquals(listOf(30, 60, 120), JBL_IDLE_MINUTES)
        assertEquals("aa3303003c00", hex(JblAutoOff.set(TimedOff(on = false, minutes = 60)).bytes))
        assertEquals("aa3303007800", hex(JblAutoOff.set(TimedOff(on = false, minutes = 120)).bytes))
        assertEquals("aa3303013c00", hex(JblAutoOff.set(TimedOff(on = true, minutes = 60)).bytes))
        assertEquals(TimedOff(on = false, minutes = 120), JblAutoOff.state(bytes("aa220433007800")))
    }

    /**
     * The field byte is checked: `aa 22 02 31 01` is ANC, and these arrive unsolicited,
     * so it must not decode as auto-off.
     */
    @Test
    fun `a status frame for another field is not auto off`() {
        assertNull(JblAutoOff.state(bytes("aa22023101")))
        assertNull(JblAutoOff.state(bytes("aa220433")))
    }

    /**
     * Both states of the switch, and the real reply with a battery frame glued on
     * (`aa 93 02 05 01 aa 25 0d ...`): reading to the end of the buffer would take `aa` as
     * the value.
     */
    @Test
    fun `voice prompts reads its switch and stops at the length byte`() {
        assertEquals(true, JblVoicePrompts.state(bytes("aa93020501")))
        assertEquals(false, JblVoicePrompts.state(bytes("aa93020500")))
        assertEquals(
            true,
            JblVoicePrompts.state(bytes("aa93020501aa250d0100003232ffffffffffffffff")),
        )
    }

    /** `aa 93 01 01` is a different sub-command that did not change when the switch did. */
    @Test
    fun `the other aa 93 sub-command is not the voice prompt switch`() {
        assertNull(JblVoicePrompts.state(bytes("aa93050201000008")))
    }

    /**
     * Customize ANC, read twice a week apart, identically. `a1` is the key to check: the
     * only one outside `01`-`08`, and last, so fixed offsets or contiguous key ranges lose
     * the ambient level.
     */
    @Test
    fun `customize anc decodes four sparse key value pairs`() {
        assertEquals(
            AdvancedAnc(
                tuning = AncTuning.ADAPTIVE,
                manualLevel = 7,
                ambientLevel = 7,
                leakageCompensation = 1,
            ),
            JblAdvancedAnc.state(bytes("aa910922010104070501a107")),
        )
    }

    /** A short frame is not read past its end: `0d` claims six pairs where three are present. */
    @Test
    fun `a customize anc frame that overclaims its length is refused`() {
        assertNull(JblAdvancedAnc.state(bytes("aa910d22010104070501")))
    }

    /**
     * The `aa 91` mode reply (fixed slots, sub-command `12`) shares the command byte and
     * must not decode as ANC tuning.
     */
    @Test
    fun `the anc mode reply is not customize anc`() {
        assertNull(JblAdvancedAnc.state(bytes("aa910712010002000300")))
    }

    /** Sent once, by agreement: the whole command, no payload. */
    @Test
    fun `power off is three bytes`() {
        assertEquals("aa9700", hex(JblPowerOff.off().bytes))
    }

    // ---- equaliser ---------------------------------------------------------

    /** 20:35:49: the answer to `aa a2 02 01 ff`, as found. */
    private val flat = bytes(JblFrames.FLAT)

    @Test
    fun `the flat curve decodes to the app's own axis`() {
        val c = JblEq.curve(flat)!!
        assertEquals(JBL_HZ, c.bands.map { it.hz })
        assertEquals(List(10) { 0f }, c.bands.map { it.gain })
        assertEquals(JblCurveTable(0), c.table)
    }

    @Test
    fun `jazz decodes to the gains the app drew`() {
        val c = JblEq.curve(bytes(JblFrames.JAZZ_ECHO))!!
        assertEquals(
            listOf(4f, 2f, 1f, 2.5f, -1.5f, -1.5f, 0f, 1f, 2f, 4f),
            c.bands.map { it.gain },
        )
        assertEquals(JblCurveTable(1), c.table)
    }

    /**
     * A write built from the flat curve the device reported, with the JAZZ gains, equals
     * the vendor app's frame byte for byte, including the thirteen undecoded bytes and the
     * trailing `01` the length does not count.
     */
    @Test
    fun `a write is byte-identical to the vendor app's`() {
        val jazz = JBL_CURVES.first { it.first == "Jazz" }.second
        assertEquals(
            JblFrames.JAZZ_SENT,
            hex(JblEq.set(flat, jazz.table, jazz.bands.map { it.gain })!!.bytes),
        )
    }

    /**
     * Writing flat over jazz reproduces the device's original frame from the table byte on;
     * only the operator differs (`00` write, `02` read).
     */
    @Test
    fun `writing flat back rebuilds the frame the device was found in`() {
        val built =
            hex(JblEq.set(bytes(JblFrames.JAZZ_ECHO), JblCurveTable(0), List(10) { 0f })!!.bytes)
        assertEquals(JblFrames.FLAT.drop(10), built.drop(10))
        assertEquals("00", built.substring(8, 10))
    }

    /**
     * The template must be a frame the device sent: [JblFrames.JAZZ_SENT] differs from the
     * echo only in its operator and is refused, so a write is never built from another
     * write.
     */
    @Test
    fun `a frame we sent is not a template for the next one`() {
        assertNull(JblEq.curve(bytes(JblFrames.JAZZ_SENT)))
        assertNull(JblEq.set(bytes(JblFrames.JAZZ_SENT), JblCurveTable(0), List(10) { 0f }))
    }

    /**
     * The 196-byte `c9` table is not a user curve, and is longer than one: a size check
     * alone would decode ten of its records as the equaliser. The length byte separates
     * them.
     */
    @Test
    fun `another aa a2 table is refused`() {
        assertNotNull(JblEq.curve(flat))
        assertNull(JblEq.curve(bytes(JblFrames.TABLE_C9)))
    }

    /**
     * A curve with a battery frame glued on is rejected
     * ([JblFrames.FEATURE_03_OFF_THEN_BATTERY] is such a frame): the declared length must
     * cover the whole buffer.
     */
    @Test
    fun `a curve with another frame glued on is not a curve`() {
        val glued = flat + bytes("aa250d0100004646ffffffffffffffff")
        assertEquals(0x74, glued[2].toInt() and 0xff)
        assertNotNull(JblEq.curve(flat))
        assertNull(JblEq.curve(glued))
    }

    /** A truncated read is rejected: the length says 116 while 96 bytes remain. */
    @Test
    fun `a truncated curve is not a curve`() {
        assertNull(JblEq.curve(flat.copyOf(100)))
    }

    /**
     * `04` is Rock, and no id is "User": `EnumEqPresetIdx` (another SDK) has `USER` at `04`;
     * `EQSettings2`, which this device's ids follow, does not.
     */
    @Test
    fun `the preset ids follow the enum this device answers in`() {
        assertEquals("Rock", JBL_EQ_PRESETS[JblCurveTable(0x04)])
        assertEquals("Studio", JBL_EQ_PRESETS[JblCurveTable(0x07)])
        assertEquals("Personi-Fi", JBL_EQ_PRESETS[JblCurveTable(0xc9)])
        assertNull(JBL_EQ_PRESETS.entries.firstOrNull { it.value == "User" })
    }

    @Test
    fun `a curve is not built from the wrong number of gains`() {
        assertNull(JblEq.set(flat, JblCurveTable(0), List(5) { 0f }))
        assertNull(JblEq.set(bytes("aa22023101"), JblCurveTable(0), List(10) { 0f }))
    }

    /** The named curves are the two whose bytes exist, and are those bytes. */
    @Test
    fun `the offered curves are the captured ones`() {
        assertEquals(listOf("Flat", "Jazz"), JBL_CURVES.map { it.first })
        assertEquals(JblEq.curve(flat), JBL_CURVES.first().second)
        assertEquals(JblEq.curve(bytes(JblFrames.JAZZ_ECHO)), JBL_CURVES[1].second)
    }

    // ---- max volume limiter -------------------------------------------------

    /**
     * 22:14:26, from the vendor app's connect sweep. Both payload bytes are `01`, so the
     * offset comes from `SafeSoundCmd` (checked against `SpeakToChatCmd`).
     */
    @Test
    fun `the volume limiter is read, and its offset is the SDK's`() {
        // Both frames are real (sent once, by agreement): in the off frame index 5 changes
        // and index 4 does not, which measures the SDK's offset.
        assertEquals(true, JblSafeSound.state(bytes("aaa503020101")))
        assertEquals(false, JblSafeSound.state(bytes("aaa503020100")))
        assertEquals("aaa50101", hex(JblSafeSound.get().bytes))
    }

    /** No writer, by design; see [JblSafeSound]. */
    @Test
    fun `a foreign frame is not a volume limit`() {
        assertNull(JblSafeSound.state(bytes("aaa00702010002640300")))
        assertNull(JblSafeSound.state(bytes("aaa50302")))
    }

    /** The preset names' indices match the ids the device sends. */
    @Test
    fun `the preset names are indexed by the id on the wire`() {
        assertEquals("Off", JBL_EQ_PRESETS[JblEq.curve(flat)!!.table])
        assertEquals("Jazz", JBL_EQ_PRESETS[JblEq.curve(bytes(JblFrames.JAZZ_ECHO))!!.table])
    }

    @Test
    fun `the feature keys read what the headphones answered`() {
        // Both off the wire, differing only in the value byte.
        val leAudio = bytes(JblFrames.FEATURE_LE_AUDIO_OFF)
        val auracast = bytes(JblFrames.FEATURE_AURACAST_ON)
        assertEquals(false, JblFeature.state(leAudio, JblFeature.Key.LE_AUDIO))
        assertEquals(true, JblFeature.state(auracast, JblFeature.Key.AURACAST))
    }

    /** Asking for the wrong key is null, not the other key's value. */
    @Test
    fun `a key that is not in the frame is unknown, not false`() {
        val leAudio = bytes(JblFrames.FEATURE_LE_AUDIO_OFF)
        val auracast = bytes(JblFrames.FEATURE_AURACAST_ON)
        assertNull(JblFeature.state(auracast, JblFeature.Key.LE_AUDIO))
        assertNull(JblFeature.state(leAudio, JblFeature.Key.AURACAST))
    }

    /**
     * The real glued reply decodes key `03` and ignores the battery frame after it. This
     * does not prove the length bound (without it, the battery's `0d` still fails the size
     * check); [a trailing frame that parses as a triple is still out of bounds] does.
     */
    @Test
    fun `a concatenated battery frame decodes as its first frame`() {
        val glued = bytes(JblFrames.FEATURE_03_OFF_THEN_BATTERY)
        assertEquals(false, JblFeature.state(glued, 0x03))
        assertNull(JblFeature.state(glued, 0x25))
    }

    /**
     * The length bound: `05 01 01` after a complete `aa b1` status is a valid triple. Read
     * to the end of the buffer and key `05` reads true; stop at the length and it is
     * unknown. Removing the bound fails only this test.
     */
    @Test
    fun `a trailing frame that parses as a triple is still out of bounds`() {
        val trap = bytes("aab10402010100050101")
        assertEquals(false, JblFeature.state(trap, JblFeature.Key.LE_AUDIO))
        assertNull(JblFeature.state(trap, 0x05))
    }

    @Test
    fun `the feature frames are the ones the vendor app builds`() {
        // Byte-identical to GetSetFeatureCmd.getLeAudioStatus / getAuracastStatus;
        // getLeAudioStatus was confirmed on the device.
        assertEquals("aab103000100", hex(JblFeature.get(JblFeature.Key.LE_AUDIO).bytes))
        assertEquals("aab103000200", hex(JblFeature.get(JblFeature.Key.AURACAST).bytes))
        // setLeAudioStatus(true): built, never sent ([JblFeature.set]).
        assertEquals("aab10401010101", hex(JblFeature.set(JblFeature.Key.LE_AUDIO, true).bytes))
        assertEquals("aab10401010100", hex(JblFeature.set(JblFeature.Key.LE_AUDIO, false).bytes))
    }

    // ---- spatial sound -----------------------------------------------------

    /** 11:11:28, :35, :43: three picks, three replies, one byte apart. */
    @Test
    fun `the spatial mode is read from the last byte`() {
        val movie = bytes(JblFrames.SPATIAL_MOVIE_ON)
        val game = bytes(JblFrames.SPATIAL_GAME_ON)
        val music = bytes(JblFrames.SPATIAL_MUSIC_ON)
        assertEquals(Spatial(on = true, mode = SpatialMode.MOVIE), JblSpatial.state(movie))
        assertEquals(Spatial(on = true, mode = SpatialMode.GAME), JblSpatial.state(game))
        assertEquals(Spatial(on = true, mode = SpatialMode.MUSIC), JblSpatial.state(music))
    }

    /** 11:11:53 and the 10:40:01 cold read, the same bytes. Off still carries a mode. */
    @Test
    fun `switched off still names a mode`() {
        assertEquals(
            Spatial(on = false, mode = SpatialMode.MUSIC),
            JblSpatial.state(bytes(JblFrames.SPATIAL_OFF_MUSIC)),
        )
    }

    /** Byte-identical to what the vendor app sent for each tile. */
    @Test
    fun `the spatial frames are the ones the vendor app builds`() {
        assertEquals("aa9d03000102", hex(JblSpatial.set(Spatial(true, SpatialMode.MOVIE)).bytes))
        assertEquals("aa9d03000103", hex(JblSpatial.set(Spatial(true, SpatialMode.GAME)).bytes))
        assertEquals("aa9d03000101", hex(JblSpatial.set(Spatial(true, SpatialMode.MUSIC)).bytes))
        assertEquals("aa9d03000001", hex(JblSpatial.set(Spatial(false, SpatialMode.MUSIC)).bytes))
        assertEquals("aa9d0101", hex(JblSpatial.get().bytes))
    }

    /**
     * A frame for another command is not read as spatial. Synthetic on purpose: Smart
     * Talk's real reply ends in a timeout that is never a valid mode, so the mode check
     * rejects it even without the command check. This frame (Smart Talk's command, a byte
     * that decodes as Music) isolates the command check.
     */
    @Test
    fun `another command with the same shape is refused`() {
        assertNull(JblSpatial.state(bytes("aa9f03020101")))
        // The real one, refused for a different reason.
        assertNull(JblSpatial.state(bytes("aa9f03020005")))
        // A set is not a reply.
        assertNull(JblSpatial.state(bytes("aa9d03000101")))
        // Truncated: no mode byte.
        assertNull(JblSpatial.state(bytes("aa9d030201")))
    }

    /** An unknown mode does not become Music. */
    @Test
    fun `a mode byte nobody has seen reads as null`() {
        assertNull(JblSpatial.state(bytes("aa9d03020104")))
        assertNull(JblSpatial.state(bytes("aa9d03020100")))
    }

    // ---- voiceaware --------------------------------------------------------

    @Test
    fun `the voiceaware level is read`() {
        val low = bytes(JblFrames.VOICEAWARE_LOW_ON)
        val high = bytes(JblFrames.VOICEAWARE_HIGH_ON)
        val mid = bytes(JblFrames.VOICEAWARE_MID_ON)
        assertEquals(VoiceAware(on = true, level = VoiceLevel.LOW), JblVoiceAware.state(low))
        assertEquals(VoiceAware(on = true, level = VoiceLevel.HIGH), JblVoiceAware.state(high))
        assertEquals(VoiceAware(on = true, level = VoiceLevel.MID), JblVoiceAware.state(mid))
    }

    /**
     * The cold-launch read. Its `02` (Mid) looks like a constant until the slider moves.
     */
    @Test
    fun `switched off still names a level`() {
        assertEquals(
            VoiceAware(on = false, level = VoiceLevel.MID),
            JblVoiceAware.state(bytes(JblFrames.VOICEAWARE_MID_OFF)),
        )
    }

    @Test
    fun `the voiceaware frames are the ones the vendor app builds`() {
        assertEquals("aa9803000101", hex(JblVoiceAware.set(VoiceAware(true, VoiceLevel.LOW)).bytes))
        assertEquals(
            "aa9803000301",
            hex(JblVoiceAware.set(VoiceAware(true, VoiceLevel.HIGH)).bytes),
        )
        assertEquals("aa9803000201", hex(JblVoiceAware.set(VoiceAware(true, VoiceLevel.MID)).bytes))
        assertEquals(
            "aa9803000200",
            hex(JblVoiceAware.set(VoiceAware(false, VoiceLevel.MID)).bytes),
        )
        assertEquals("aa980101", hex(JblVoiceAware.get().bytes))
    }

    /**
     * Synthetic for the same reason as the spatial test: Spatial's `aa 9d 03 02 01 01` has
     * the same length and operator and valid values, so only the command byte separates
     * them.
     */
    @Test
    fun `a spatial frame is not read as voiceaware`() {
        assertNull(JblVoiceAware.state(bytes("aa9d03020101")))
        assertNull(JblVoiceAware.state(bytes("aa9803000201")))
        assertNull(JblVoiceAware.state(bytes("aa98030202")))
    }

    /** `04` is not a level. */
    @Test
    fun `a level byte nobody has seen reads as null`() {
        assertNull(JblVoiceAware.state(bytes("aa9803020401")))
        assertNull(JblVoiceAware.state(bytes("aa9803020001")))
    }

    // ---- smart talk --------------------------------------------------------

    /**
     * The captured frame. Off still names a hold, as [JblFrames.SPATIAL_OFF_MUSIC] names a mode.
     */
    @Test
    fun `smart talk carries its hold while switched off`() {
        assertEquals(
            SmartTalk(on = false, timeout = TalkTimeout.SEC_5),
            JblSmartTalk.state(bytes(JblFrames.SMART_TALK_OFF_5S)),
        )
    }

    @Test
    fun `the smart talk frames are the ones the vendor app builds`() {
        assertEquals(
            "aa9f03000105",
            hex(JblSmartTalk.set(SmartTalk(true, TalkTimeout.SEC_5)).bytes),
        )
        assertEquals(
            "aa9f0300010f",
            hex(JblSmartTalk.set(SmartTalk(true, TalkTimeout.SEC_15)).bytes),
        )
        assertEquals(
            "aa9f03000114",
            hex(JblSmartTalk.set(SmartTalk(true, TalkTimeout.SEC_20)).bytes),
        )
        assertEquals(
            "aa9f03000005",
            hex(JblSmartTalk.set(SmartTalk(false, TalkTimeout.SEC_5)).bytes),
        )
        assertEquals("aa9f0101", hex(JblSmartTalk.get().bytes))
    }

    /**
     * Synthetic: VoiceAware's command in Smart Talk's shape with a valid hold, so only the
     * command check can reject it.
     */
    @Test
    fun `another command with the same shape is not read as smart talk`() {
        assertNull(JblSmartTalk.state(bytes("aa9803020105")))
        // A set is not a reply, and a truncated frame is not a short one.
        assertNull(JblSmartTalk.state(bytes("aa9f03000105")))
        assertNull(JblSmartTalk.state(bytes("aa9f030200")))
    }

    /** `0a` is not one of the device's three holds. */
    @Test
    fun `a hold nobody has seen reads as null`() {
        assertNull(JblSmartTalk.state(bytes("aa9f0302010a")))
        assertNull(JblSmartTalk.state(bytes("aa9f03020100")))
    }

    // ---- low volume dynamic eq ---------------------------------------------

    @Test
    fun `the low volume eq switch is read`() {
        assertEquals(true, JblLowVolumeEq.state(bytes("aa9e020201")))
        assertEquals(false, JblLowVolumeEq.state(bytes("aa9e020200")))
    }

    @Test
    fun `the low volume eq frames are the ones the vendor app builds`() {
        assertEquals("aa9e020001", hex(JblLowVolumeEq.set(on = true).bytes))
        assertEquals("aa9e020000", hex(JblLowVolumeEq.set(on = false).bytes))
        assertEquals("aa9e0101", hex(JblLowVolumeEq.get().bytes))
    }

    /**
     * `aa 9f 02 02 01` is Smart Talk's command in this shape; only the command check
     * rejects it. `aa 9e 03 02 01` tests the length check.
     */
    @Test
    fun `another command with the same shape is not read as low volume eq`() {
        assertNull(JblLowVolumeEq.state(bytes("aa9f020201")))
        assertNull(JblLowVolumeEq.state(bytes("aa9e030201")))
        assertNull(JblLowVolumeEq.state(bytes("aa9e020001")))
        assertNull(JblLowVolumeEq.state(bytes("aa9e0202")))
    }

    // ---- smart audio & video -----------------------------------------------

    /** The three frames the vendor app sends. */
    @Test
    fun `the smart av frames are the ones the vendor app builds`() {
        assertEquals("aa8108000135009600ffff", hex(JblSmartAv.set(SmartAv.AUDIO).bytes))
        assertEquals("aa8108c5002e005000ffff", hex(JblSmartAv.set(SmartAv.VIDEO).bytes))
        assertEquals("aa810800013500e600ffff", hex(JblSmartAv.set(SmartAv.OFF).bytes))
        assertEquals("aa8200", hex(JblSmartAv.get().bytes))
    }

    @Test
    fun `the smart av state is read from the whole payload`() {
        assertEquals(SmartAv.AUDIO, JblSmartAv.state(bytes("aa8308000135009600ffff")))
        assertEquals(SmartAv.VIDEO, JblSmartAv.state(bytes("aa8308c5002e005000ffff")))
        assertEquals(SmartAv.OFF, JblSmartAv.state(bytes("aa830800013500e600ffff")))
    }

    /**
     * Off and Audio differ in one byte (`e6` vs `96`), so the whole payload is compared.
     */
    @Test
    fun `off and audio are separated by their third value`() {
        assertEquals(SmartAv.OFF, JblSmartAv.state(bytes("aa830800013500e600ffff")))
        assertEquals(SmartAv.AUDIO, JblSmartAv.state(bytes("aa8308000135009600ffff")))
    }

    /**
     * An uncaptured payload is null, not the nearest match. `a0` was once predicted for
     * Video-off and never seen.
     */
    @Test
    fun `an unknown payload is not rounded to the nearest state`() {
        assertNull(JblSmartAv.state(bytes("aa830800013500a000ffff")))
        // The set command is not the status command.
        assertNull(JblSmartAv.state(bytes("aa8108000135009600ffff")))
        assertNull(JblSmartAv.state(bytes("aa83080001350096")))
    }

    private fun bytes(s: String) = Hex.parse(s)

    private fun hex(b: ByteArray) = Hex.format(b).replace(" ", "")
}
