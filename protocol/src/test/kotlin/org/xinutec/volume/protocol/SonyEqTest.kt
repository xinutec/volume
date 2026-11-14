package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Fixtures are real frames from the Sony Headphones Connect capture
 * (`docs/sony-settings.md`), payloads only (framing and acks stripped). Hand-written
 * fixtures have hidden bugs here before, so none are invented.
 */
class SonyEqTest {
    private fun bytes(hex: String) =
        hex
            .replace(" ", "")
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

    @Test
    fun `setting a preset is four bytes`() {
        assertEquals("5801a100", SonyEq.set(0xa1).bytes.joinToString("") { "%02x".format(it) })
    }

    /**
     * 18:57:24, the last frame of a band dragged back to +6 in Sony Headphones Connect. The
     * `ff` is the point: with the slot's own id there instead, the XM4 acks and drops the
     * write.
     */
    @Test
    fun `a levels write carries UNSPECIFIED, never the selected preset`() {
        val f = SonyEq.setLevels(listOf(3, 0, 0, 2, 4, 6)).bytes
        assertEquals("5801ff060d0a0a0c0e10", f.joinToString("") { "%02x".format(it) })
    }

    /** 11:01:41: preset `a1`, six levels, all flat. */
    @Test
    fun `a flat preset decodes to all zero dB`() {
        val s = SonyEq.state(bytes("5901a1060a0a0a0a0a0a"))!!
        assertEquals(0xa1, s.preset)
        assertEquals(listOf(0, 0, 0, 0, 0, 0), s.levels)
    }

    /**
     * 11:02:00, which pins the offset: raw `00 0e 0d 0b 0c 00` minus ten is -10, +4, +3,
     * +1, +2, -10.
     */
    @Test
    fun `levels are offset by ten, so the wire is unsigned and the domain is not`() {
        val s = SonyEq.state(bytes("59011706000e0d0b0c00"))!!
        assertEquals(0x17, s.preset)
        assertEquals(listOf(-10, 4, 3, 1, 2, -10), s.levels)
    }

    /** Six levels, not five: CLEAR BASS first, drawn separately by the app. */
    @Test
    fun `there are six levels for five drawn bands`() {
        assertEquals(6, SonyEq.state(bytes("5901a1060a0a0a0a0a0a"))!!.levels.size)
    }

    /** Frames that are not the reply decode to null. */
    @Test
    fun `frames that are not an EQ state decode to null`() {
        assertNull(SonyEq.state(bytes("6702010201000a"))) // an ANC state
        assertNull(SonyEq.state(bytes("5a016a"))) // the neighbouring opcode
        assertNull(SonyEq.state(bytes("5901"))) // truncated
        assertNull(SonyEq.state(bytes("5901a1060a0a"))) // short of its count
    }

    /**
     * 11:01:41. The frequencies match the app's axis labels, which were not read off this
     * frame. This is the unescaped payload ([SonyFrame.decodeAll]); the wire bytes end
     * `01 3d 2e 80` and read raw give 15662 for the top band ([SonyFrameTest]).
     */
    @Test
    fun `the capability frame carries the band centre frequencies`() {
        val f = SonyEq.bands(bytes("5b01061000010101900103e80109c401189c013e80"))
        assertEquals(listOf(400, 1000, 2500, 6300, 16000), f)
    }

    @Test
    fun `a frame that is not the capability yields nothing`() {
        assertEquals(emptyList<Int>(), SonyEq.bands(bytes("5901a1060a0a0a0a0a0a")))
    }
}

class SonyEqPresetsTest {
    /** The three presets the card offers are the user slots, not named curves. */
    @Test
    fun `the ids the card offers are Custom and the two user slots`() {
        assertEquals("Custom", SonyEqPresets.name(0xa0))
        assertEquals("User Setting 1", SonyEqPresets.name(0xa1))
        assertEquals("User Setting 2", SonyEqPresets.name(0xa2))
    }

    /** Sony's named curves are in their own range, apart from the user slots. */
    @Test
    fun `the named curves are known too`() {
        assertEquals("Bright", SonyEqPresets.name(0x10))
        assertEquals("Speech", SonyEqPresets.name(0x17))
        assertEquals("Rock", SonyEqPresets.name(0x01))
    }

    /** An unknown id is null, so the caller shows the number. */
    @Test
    fun `an id outside the table has no name`() {
        assertNull(SonyEqPresets.name(0x42))
        assertNull(SonyEqPresets.name(0xa9))
    }

    /** `ff` is the write-time "leave the selection alone" byte, not a slot. */
    @Test
    fun `the unspecified byte is not offered as a preset`() {
        assertNull(SonyEqPresets.name(0xff))
    }
}

/**
 * `50 01 01` -> `51 01 ...`, from the WH-1000XM4. The frame is real, but it came from a
 * one-shot `probe.sh send` that did not repeat (Sony needs an acked session), so the
 * decoder is tested on the bytes and the driver does the asking.
 */
class SonyEqCapabilityTest {
    private val xm4 = "5101 0615 0c 0000 1000 1100 1200 1300 1400 1500 1600 1700 a000 a100 a200"

    /** The twelve presets the XM4 reports; `0xa0`-`0xa2` are the three offered before. */
    @Test
    fun `the capability names every preset the device supports`() {
        assertEquals(
            listOf(0x00, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0xa0, 0xa1, 0xa2),
            SonyEqCapability.presets(Hex.parse(xm4)),
        )
    }

    /** A truncated or foreign frame yields null, never a short list. */
    @Test
    fun `a frame that is not a capability reply decodes to nothing`() {
        assertNull(SonyEqCapability.presets(Hex.parse("5701 a2 06 0d0a0a0c0e10")))
        assertNull(SonyEqCapability.presets(Hex.parse("5101 0615 0c 0000 1000")))
        assertNull(SonyEqCapability.presets(Hex.parse("5101")))
    }

    /** The request carries the display language: three bytes, not two. */
    @Test
    fun `the request asks in a language`() {
        assertEquals("50 01 01", Hex.format(SonyEqCapability.get().bytes))
    }
}
