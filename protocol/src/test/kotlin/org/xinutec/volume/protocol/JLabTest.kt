package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The JLab's protocol, against bytes the earbuds sent: reply fixtures are whole RFCOMM
 * payloads from four captures; request fixtures are this repo's frames, checked against
 * what `com.jlab.app` sent.
 */
class JLabTest {
    private fun bytes(hex: String) =
        hex
            .trim()
            .split(" ")
            .map { it.toInt(16).toByte() }
            .toByteArray()

    // ---- battery ---------------------------------------------------------------
    // Three readings from one capture, in order: two cells drifting apart pin the
    // offsets and the percent scale.

    private val battery90x90 = "00 ff 01 31 01 00 5a 5a 04 00 02 00 00 ea"
    private val battery90x80 = "00 ff 01 31 01 00 5a 50 04 00 02 00 00 e0"
    private val battery80x80 = "00 ff 01 31 01 00 50 50 04 00 02 00 00 d6"

    /** The same nine-byte body under `b1 = 03`: `b1` is not a length. */
    private val batteryB1Is3 = "00 ff 01 31 03 00 5a 5a 04 00 02 00 00 ec"

    /**
     * 70/60: left is byte 6 (the vendor app's `L` icon was the fuller, 34 px against 30).
     */
    private val battery70x60 = "00 ff 01 31 01 00 46 3c 04 00 02 00 00 b8"

    @Test
    fun `left is the earlier byte, as the vendor app's own icons showed`() {
        val b = JLabBattery.state(bytes(battery70x60))!!
        assertEquals(70, b.left.percent)
        assertEquals(60, b.right.percent)
    }

    @Test
    fun `battery reads both cells`() {
        val b = JLabBattery.state(bytes(battery90x80))
        assertNotNull(b)
        assertEquals(90, b!!.left.percent)
        assertEquals(80, b.right.percent)
    }

    @Test
    fun `battery follows the pair as they drift apart and back together`() {
        val seen =
            listOf(battery90x90, battery90x80, battery80x80).map {
                val b = JLabBattery.state(bytes(it))!!
                b.left.percent to b.right.percent
            }
        assertEquals(listOf(90 to 90, 90 to 80, 80 to 80), seen)
    }

    /**
     * Reading the byte after the command as a length would decode this fixture differently
     * from its `b1 = 01` twin, though the levels are identical.
     */
    @Test
    fun `the byte after the command is not a length`() {
        assertEquals(
            JLabBattery.state(bytes(battery90x90))!!.left.percent,
            JLabBattery.state(bytes(batteryB1Is3))!!.left.percent,
        )
    }

    @Test
    fun `charging is unknown rather than false`() {
        val b = JLabBattery.state(bytes(battery90x90))!!
        assertNull(b.left.charging)
        assertNull(b.right.charging)
    }

    // ---- spatial audio ---------------------------------------------------------
    // The same cold enumeration with the feature on and off: one byte of one frame differs.

    private val spatialOn = "00 ff 01 76 01 00 01 00 00 6b"
    private val spatialOff = "00 ff 01 76 01 00 00 00 00 6b"

    /** The `74` write's replies, which echo (unlike `53`'s, below). */
    private val spatialAckOn = "00 ff 01 75 01 00 01 00 00 6b"
    private val spatialAckOff = "00 ff 01 75 01 00 00 00 00 6b"

    @Test
    fun `spatial audio reads both ways`() {
        assertEquals(true, JLabSpatial.state(bytes(spatialOn)))
        assertEquals(false, JLabSpatial.state(bytes(spatialOff)))
    }

    /** `76` answers with its own id; a decoder expecting `77` reads nothing. */
    @Test
    fun `spatial audio reply keeps the request id`() {
        assertEquals(JLabSpatial.ASK, bytes(spatialOn)[3])
    }

    @Test
    fun `spatial audio writes the frame the vendor app sent`() {
        assertEquals("c0 ff 00 74 01 00 01 01 00 36", JLabSpatial.set(true).bytes.hex())
        assertEquals("c0 ff 00 74 01 00 00 01 00 35", JLabSpatial.set(false).bytes.hex())
    }

    /**
     * The two payloads as sent: `44`'s answer arrived 20 ms after its window, so the next
     * read (`76`) got both. Checking offset 3 would see `45` and drop the Spatial row.
     */
    @Test
    fun `a reply is found behind the previous read's late answer`() {
        val misaligned = bytes("00 ff 01 45 03 00 01 04 04 00 4f 00 " + spatialOn)
        assertEquals(true, JLabSpatial.state(misaligned))
    }

    /** The battery broadcast, every ten seconds unasked. */
    @Test
    fun `a reply is found behind an unsolicited battery broadcast`() {
        val misaligned = bytes("$battery80x80 ${spatialOff.substring(0)}")
        assertEquals(false, JLabSpatial.state(misaligned))
    }

    /** Absent stays absent: scanning must not invent a match. */
    @Test
    fun `a buffer without the wanted reply still reads null`() {
        assertNull(JLabSpatial.state(bytes(battery80x80)))
        assertNull(JLabEq.state(bytes(battery80x80)))
    }

    // ---- spatial mode ----------------------------------------------------------

    private val modeMusic = "00 ff 01 51 02 00 00 00 00 00 51"

    @Test
    fun `spatial mode reads Music`() {
        assertEquals(SpatialMode.MUSIC, JLabSpatialMode.state(bytes(modeMusic)))
    }

    @Test
    fun `spatial mode writes the frames the vendor app sent`() {
        assertEquals(
            "c0 ff 00 52 01 00 00 01 00 13",
            JLabSpatialMode.set(SpatialMode.MUSIC)!!.bytes.hex(),
        )
        assertEquals(
            "c0 ff 00 52 01 00 01 01 00 14",
            JLabSpatialMode.set(SpatialMode.MOVIE)!!.bytes.hex(),
        )
    }

    /** GAME is refused, not sent as Music. */
    @Test
    fun `spatial mode refuses a mode this device does not have`() {
        assertNull(JLabSpatialMode.set(SpatialMode.GAME))
        assertNull(JLabSpatialMode.of(0x02))
    }

    /** Not [SpatialMode]'s wire values: the JBL starts at 1. */
    @Test
    fun `spatial mode does not share the JBL table`() {
        assertEquals(SpatialMode.MUSIC, JLabSpatialMode.of(0x00))
        assertEquals(SpatialMode.MOVIE, JLabSpatialMode.of(0x01))
        assertEquals(0x01.toByte(), SpatialMode.MUSIC.wire)
    }

    // ---- safe hearing ----------------------------------------------------------
    // Cold enumerations at `Default` (twice) and at `85 dB Limit`: one byte differs.

    private val safeHearingDefault = "00 ff 01 67 01 00 00 00 00 66"
    private val safeHearing85 = "00 ff 01 67 01 00 02 00 00 68"

    @Test
    fun `safe hearing reads the two levels it was measured at`() {
        assertEquals(
            JLabSafeHearing.Level.DEFAULT,
            JLabSafeHearing.state(bytes(safeHearingDefault)),
        )
        assertEquals(JLabSafeHearing.Level.DB_85, JLabSafeHearing.state(bytes(safeHearing85)))
    }

    /** `02` is the most protective and `00` the least; pinned so it cannot be inverted. */
    @Test
    fun `a higher safe hearing value is a lower ceiling`() {
        assertTrue(
            JLabSafeHearing.Level.DB_85.wire > JLabSafeHearing.Level.DEFAULT.wire,
        )
        assertEquals(
            listOf(
                JLabSafeHearing.Level.DEFAULT,
                JLabSafeHearing.Level.DB_95,
                JLabSafeHearing.Level.DB_85,
            ),
            JLabSafeHearing.Level.entries.toList(),
        )
    }

    /** The three writes as the vendor app sent them. */
    @Test
    fun `safe hearing writes the frames the vendor app sent`() {
        assertEquals(
            "c0 ff 00 68 01 00 00 01 00 29",
            JLabSafeHearing.set(JLabSafeHearing.Level.DEFAULT).bytes.hex(),
        )
        assertEquals(
            "c0 ff 00 68 01 00 01 01 00 2a",
            JLabSafeHearing.set(JLabSafeHearing.Level.DB_95).bytes.hex(),
        )
        assertEquals(
            "c0 ff 00 68 01 00 02 01 00 2b",
            JLabSafeHearing.set(JLabSafeHearing.Level.DB_85).bytes.hex(),
        )
    }

    // ---- equaliser -------------------------------------------------------------

    private val eqCurrent = "00 ff 01 49 0b 00 03 78 78 5a 78 78 78 5a 78 78 78 06 00 d8"
    private val eqPresets =
        "00 ff 01 71 1e 00 " +
            "78 78 78 78 78 78 78 78 78 78 " +
            "78 78 78 78 78 78 78 78 78 78 " +
            "78 78 78 78 78 78 78 78 78 78 " +
            "78 78 5a 78 78 78 5a 78 78 78 00 00 7c"

    @Test
    fun `eq reads the live curve and its preset`() {
        val c = JLabEq.state(bytes(eqCurrent))
        assertNotNull(c)
        assertEquals(3, c!!.preset)
        assertEquals(listOf(120, 120, 90, 120, 120, 120, 90, 120, 120, 120), c.levels)
    }

    /**
     * `49` says preset 3, and preset 3 in `71` matches `49`'s curve, while the app showed
     * Custom (the fourth) selected.
     */
    @Test
    fun `the live curve is the preset the device names`() {
        val current = JLabEq.state(bytes(eqCurrent))!!
        val all = JLabEq.allPresets(bytes(eqPresets))
        assertNotNull(all)
        assertEquals(JLabEq.PRESETS, all!!.size)
        assertEquals(current.levels, all[current.preset])
    }

    /**
     * The other three are flat, so selecting one raises two bands. Read live too: `71` was
     * `[flat, flat, flat, cut]` around two preset writes.
     */
    @Test
    fun `the three stored presets are flat`() {
        val all = JLabEq.allPresets(bytes(eqPresets))!!
        for (p in 0 until 3) assertTrue(all[p].all { it == 120 })
    }

    @Test
    fun `eq names one frequency per band`() {
        assertEquals(JLabEq.BANDS, JLabEq.HZ.size)
    }

    // ---- the writer ------------------------------------------------------------
    // These pin the bytes; what the device does with them is in [JLabEq].

    /** The captured frame: one band dragged down in the vendor app (16k, `78` to `50`). */
    @Test
    fun `the write reproduces the captured band drag`() {
        val levels = listOf(0x78, 0x78, 0x5a, 0x78, 0x78, 0x78, 0x5a, 0x78, 0x78, 0x50)
        val f = JLabEq.set(preset = 3, levels = levels)
        assertNotNull(f)
        assertEquals(
            "c0 ff 00 4a 0b 00 03 78 78 5a 78 78 78 5a 78 78 50 01 00 64",
            f!!.toString(),
        )
    }

    /**
     * What an `eq 1` tap sends: slot 0's own stored curve, flat ([eqPresets]). The device
     * answered with the cut curve still in place; see [JLabEq].
     */
    @Test
    fun `selecting eq 1 sends slot zero's flat curve`() {
        val f = JLabEq.set(preset = 0, levels = List(JLabEq.BANDS) { 0x78 })
        assertNotNull(f)
        assertEquals(
            "c0 ff 00 4a 0b 00 00 78 78 78 78 78 78 78 78 78 78 01 00 c5",
            f!!.toString(),
        )
    }

    /** A short curve is refused, not padded. */
    @Test
    fun `a curve that is not ten bands is refused`() {
        assertNull(JLabEq.set(preset = 0, levels = List(JLabEq.BANDS - 1) { 0x78 }))
        assertNull(JLabEq.set(preset = 0, levels = List(JLabEq.BANDS + 1) { 0x78 }))
        assertNull(JLabEq.set(preset = 0, levels = List(JLabEq.BANDS) { 0x100 }))
    }

    // ---- touch map -------------------------------------------------------------

    private val touch =
        "00 ff 01 4d 1b 00 " +
            "01 01 03 01 02 02 01 03 01 01 04 0b 01 05 08 01 06 07 " +
            "02 01 03 02 02 02 02 03 01 02 04 0b 02 05 08 02 06 07 05 00 e2"

    @Test
    fun `touch map decodes twelve entries`() {
        val m = JLabTouch.state(bytes(touch))
        assertNotNull(m)
        assertEquals(JLabTouch.ENTRIES, m!!.size)
    }

    /** Row for row against the vendor app's Touch Controls screen. */
    @Test
    fun `touch map matches the screen it was read beside`() {
        val m = JLabTouch.state(bytes(touch))!!
        val expected =
            mapOf(
                JLabTouch.Tap.ONE_TAP to JLabTouch.Action.PLAY_PAUSE,
                JLabTouch.Tap.TWO_TAPS to JLabTouch.Action.NEXT_TRACK,
                JLabTouch.Tap.THREE_TAPS to JLabTouch.Action.LAST_TRACK,
                JLabTouch.Tap.LONG_PRESS to JLabTouch.Action.NOISE_CONTROL,
                JLabTouch.Tap.SWIPE_DOWN to JLabTouch.Action.VOLUME_DOWN,
                JLabTouch.Tap.SWIPE_UP to JLabTouch.Action.VOLUME_UP,
            )
        for (side in JLabTouch.Side.entries) {
            for ((tap, action) in expected) assertEquals(action, m[side to tap])
        }
    }

    /**
     * Both sides carry the same map, so neither is named left or right. If a capture ever
     * differs between sides, this fails and the sides can be named.
     */
    @Test
    fun `the two sides are indistinguishable in every capture so far`() {
        val m = JLabTouch.state(bytes(touch))!!
        for (tap in JLabTouch.Tap.entries) {
            assertEquals(m[JLabTouch.Side.FIRST to tap], m[JLabTouch.Side.SECOND to tap])
        }
    }

    /** An unknown action drops its entry, not the map. */
    @Test
    fun `an unrecognised action costs one entry`() {
        val corrupted = bytes(touch).copyOf().also { it[8] = 0x7f }
        assertEquals(JLabTouch.ENTRIES - 1, JLabTouch.state(corrupted)!!.size)
    }

    // ---- framing ---------------------------------------------------------------

    @Test
    fun `every read is the frame the vendor app sent`() {
        assertEquals("c0 ff 00 30 00 00 01 00 f0", JLabBattery.get().bytes.hex())
        assertEquals("c0 ff 00 48 00 00 01 00 08", JLabEq.get().bytes.hex())
        assertEquals("c0 ff 00 4c 00 00 01 00 0c", JLabTouch.get().bytes.hex())
        assertEquals("c0 ff 00 50 00 00 01 00 10", JLabSpatialMode.get().bytes.hex())
        assertEquals("c0 ff 00 70 00 00 01 00 30", JLabEq.presets().bytes.hex())
        assertEquals("c0 ff 00 76 00 00 01 00 36", JLabSpatial.get().bytes.hex())
    }

    /**
     * The request checksum rule: the app packs three requests into one payload, split here
     * by walking forward until the sum matches.
     */
    @Test
    fun `the request checksum splits a packed payload`() {
        val packed =
            bytes(
                "c0 ff 00 4c 00 00 01 00 0c c0 ff 00 48 00 00 01 00 08 c0 ff 00 76 00 00 01 00 36",
            )
        val frames = mutableListOf<ByteArray>()
        var i = 0
        while (i < packed.size) {
            val end =
                (i + 5..packed.size).first { e ->
                    packed
                        .copyOfRange(i, e - 1)
                        .fold(0) { a, b -> a + (b.toInt() and 0xff) }
                        .toByte() == packed[e - 1]
                }
            frames += packed.copyOfRange(i, end)
            i = end
        }
        assertEquals(3, frames.size)
        assertEquals(listOf(0x4c.toByte(), 0x48.toByte(), 0x76.toByte()), frames.map { it[3] })
    }

    /**
     * A reply's last byte is not a checksum: across six frames (`74` writes, `75` acks,
     * `76` states) whose payload byte takes both values, it is always `6b`.
     */
    @Test
    fun `the reply trailer does not vary with the payload`() {
        val tail =
            listOf(spatialOn, spatialOff, spatialAckOn, spatialAckOff).map { bytes(it).last() }
        assertEquals(listOf<Byte>(0x6b, 0x6b, 0x6b, 0x6b), tail)
    }

    /**
     * The reply's last byte has no rule; this records each command so nobody re-derives
     * it: seven close at sum-2, five at no offset over any prefix.
     */
    @Test
    fun `the reply checksum closes for some commands and not others`() {
        fun closes(hex: String): Boolean {
            val f = bytes(hex)
            return (5..f.size).any { e ->
                val sum = f.copyOfRange(0, e - 1).fold(0) { a, b -> a + (b.toInt() and 0xff) }
                ((sum - 2) and 0xff).toByte() == f[e - 1]
            }
        }
        assertTrue(closes(battery90x90))
        assertTrue(closes(modeMusic))
        assertTrue(!closes(spatialOn))
        assertTrue(!closes(eqCurrent))
        assertTrue(!closes(touch))
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }
}
