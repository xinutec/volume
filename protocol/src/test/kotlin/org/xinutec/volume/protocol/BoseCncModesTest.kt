package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The QC45's mode table, against real replies from one sitting: the `1f 01 05 00`
 * transaction and the Status from an edit.
 */
class BoseCncModesTest {
    /**
     * The whole `1f 01` transaction as read: Processing, four slot records, Result, and the
     * frames the device volunteers with them.
     */
    private val transaction =
        Hex.parse(
            """
        1f 01 07 00 1f 02 03 06 02 02 00 00 00 09 1f 03 03 01 03 1f 05 03
        01 01 1f 06 07 00 1f 06 03 2f 00 00 01 00 00 01 51 75 69 65 74 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 1f 06 03 2f 01 00 02 00 00
        01 41 77 61 72 65 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 0a 00 00 00 00 1f 06
        03 2f 02 00 0a 01 01 01 48 6f 6d 65 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 09
        00 00 00 00 00 1f 06 03 2f 03 00 07 01 01 01 43 6f 6d 6d 75 74 65
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 09 07 00 00 00 00 1f 06 06 00 1f 08 03 02 04 0f
        1f 01 06 00
        """,
        )

    @Test
    fun `names come from the device, not from here`() {
        val modes = BoseCncModes.modes(transaction)
        assertEquals(listOf("Quiet", "Aware", "Home", "Commute"), modes.map { it.name })
        assertEquals(listOf(0, 1, 2, 3), modes.map { it.slot })
    }

    /**
     * `[2]` reads `01 02 0a 07` across the slots and `[42]` reads `00 0a 00 07`; they agree
     * only on Commute. Reading `01 05` with each mode selected gave `00 0a 00 07`, so `[42]`
     * is the level.
     */
    @Test
    fun `the level is byte 42, not the byte that agrees with it on one mode`() {
        val modes = BoseCncModes.modes(transaction)
        assertEquals(listOf(0, 10, 0, 7), modes.map { it.level })
        assertEquals(listOf(1, 2, 10, 7), modes.map { it.nameId })
    }

    /** Quiet and Aware are built in; the other two are the owner's. */
    @Test
    fun `only the user slots are editable`() {
        assertEquals(
            listOf(false, false, true, true),
            BoseCncModes.modes(transaction).map { it.editable },
        )
    }

    @Test
    fun `the active slot is read from 1f 03`() {
        assertEquals(3, BoseCncModes.activeSlot(transaction))
    }

    /** A full-length record with an empty name is an empty slot, not a mode called "". */
    @Test
    fun `an empty name is an empty slot, not a nameless mode`() {
        val empty =
            Hex.parse(
                """
            1f 06 03 2f 03 00 00 01 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            00 09 00 00 00 00 00
            """,
            )
        assertTrue(BoseCncModes.modes(empty).isEmpty())
    }

    /**
     * The write has the level at `[35]`, the read at `[42]`. The frame that was sent and obeyed.
     */
    @Test
    fun `setLevel builds the frame the device obeyed`() {
        val commute = BoseCncModes.modes(transaction).single { it.name == "Commute" }
        val frame = BoseCncModes.setLevel(commute, 3)
        assertEquals(
            "1f 06 02 27 03 00 07 43 6f 6d 6d 75 74 65 " +
                "00 00 00 00 00 00 00 00 00 00 00 00 00 00 " +
                "00 00 00 00 00 00 00 00 00 00 00 03 00 00 " +
                "00",
            frame.bytes.joinToString(" ") { "%02x".format(it) },
        )
    }

    /** Eleven points; the ends are the two built-in modes. */
    @Test
    fun `a level outside the scale is clamped rather than sent`() {
        val commute = BoseCncModes.modes(transaction).single { it.name == "Commute" }
        assertEquals(10, BoseCncModes.setLevel(commute, 99).bytes[39].toInt() and 0xff)
        assertEquals(0, BoseCncModes.setLevel(commute, -4).bytes[39].toInt() and 0xff)
    }

    @Test
    fun `selecting is a Start whose payload is slot then 01`() {
        assertEquals(
            "1f 03 05 02 02 01",
            BoseCncModes.select(2).bytes.joinToString(" ") { "%02x".format(it) },
        )
    }

    /** No `1f 03` in the buffer means no active slot, not slot zero. */
    @Test
    fun `no active frame reads as unknown`() {
        assertNull(BoseCncModes.activeSlot(Hex.parse("1f 08 03 02 04 0f")))
    }

    /**
     * The frames Bose Music sent for a real delete and create (from the snoop). Replayed
     * from this repo's socket, they left the table byte-identical to the baseline.
     */
    private val capturedDelete =
        Hex.parse(
            """
        1f 06 02 27 02 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 05 00 00 00
        """,
        )

    private val capturedCreate =
        Hex.parse(
            """
        1f 06 02 27 02 00 0a 48 6f 6d 65 00 00 00 00 00 00 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        """,
        )

    private val full = BoseCncModes.Slots(capacity = 4, occupied = 0x0f)

    @Test
    fun `1f 08 carries the capacity and the occupancy bitmask`() {
        val slots = BoseCncModes.slotsOf(transaction)
        assertEquals(BoseCncModes.Slots(4, 0x0f), slots)
        assertTrue(slots!!.holds(2))
    }

    @Test
    fun `deleting writes the blanked record Bose Music writes`() {
        val frames = BoseCncModes.delete(slot = 2, slots = full)
        assertEquals(capturedDelete.toList(), frames[0].bytes.toList())
    }

    @Test
    fun `deleting clears only its own occupancy bit`() {
        val frames = BoseCncModes.delete(slot = 2, slots = full)
        assertEquals(Hex.parse("1f 08 02 02 04 0b").toList(), frames[1].bytes.toList())
    }

    @Test
    fun `creating writes the record Bose Music writes`() {
        val frames =
            BoseCncModes.create(
                2,
                nameId = 0x0a,
                name = "Home",
                level = 0,
                slots = full.with(2, false),
            )
        assertEquals(capturedCreate.toList(), frames[0].bytes.toList())
    }

    @Test
    fun `creating sets its occupancy bit, because the record alone does not`() {
        val frames =
            BoseCncModes.create(
                2,
                nameId = 0x0a,
                name = "Home",
                level = 0,
                slots = full.with(2, false),
            )
        assertEquals(Hex.parse("1f 08 02 02 04 0f").toList(), frames[1].bytes.toList())
    }

    @Test
    fun `an empty name is refused, because that is a delete`() {
        val e =
            runCatching {
                BoseCncModes.create(2, nameId = 0x0a, name = "", level = 0, slots = full)
            }
        assertTrue(e.isFailure)
    }

    /**
     * The four names measured off a QC45's slot records before the decompile was read; the
     * decompiled table must agree with them.
     */
    @Test
    fun `the decompiled name table agrees with every byte measured on the wire`() {
        assertEquals("Quiet", BosePromptName.of(0x01)?.label)
        assertEquals("Aware", BosePromptName.of(0x02)?.label)
        assertEquals("Commute", BosePromptName.of(0x07)?.label)
        assertEquals("Home", BosePromptName.of(0x0a)?.label)
    }

    @Test
    fun `the name table is not alphabetical, which is what misread it once`() {
        // Commute 07 and Home 0a have Outdoor and Workout between them: the vendor picker is
        // sorted, the table is not.
        assertEquals("Outdoor", BosePromptName.of(0x08)?.label)
        assertEquals("Workout", BosePromptName.of(0x09)?.label)
        assertEquals(0x0d, BosePromptName.FOCUS.id)
    }

    @Test
    fun `an id the table does not have is null rather than a guess`() {
        assertNull(BosePromptName.of(0xff))
    }

    @Test
    fun `a free slot comes from the bitmask, not from the record list`() {
        // A deleted slot still has a full record, so `modes` lists four; only 1f 08 shows slot
        // 2 empty.
        val cnc =
            CncModes(
                modes = BoseCncModes.modes(transaction),
                active = 3,
                slots = BoseCncModes.Slots(capacity = 4, occupied = 0x0b),
            )
        assertEquals(2, cnc.free)
    }

    @Test
    fun `a full table offers no free slot`() {
        val cnc =
            CncModes(
                modes = BoseCncModes.modes(transaction),
                active = 3,
                slots = BoseCncModes.Slots(capacity = 4, occupied = 0x0f),
            )
        assertNull(cnc.free)
    }

    /**
     * Commute as returned with wind block on: `[46]`=01 and `[42]`=00 where it had been 07.
     * Read after writing `[38]`=01, then put back.
     */
    private val windBlockOn =
        Hex.parse(
            """
        1f 06 03 2f 03 00 07 01 01 01 43 6f 6d 6d 75 74 65 00 00 00 00 00
        00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
        00 09 00 00 00 00 01
        """,
        )

    @Test
    fun `wind block is read from byte 46`() {
        val m = BoseCncModes.modes(windBlockOn).single()
        assertTrue(m.windBlock)
    }

    @Test
    fun `turning wind block on took the level with it`() {
        // What the device did with level 07 written beside a wind-block enable.
        assertEquals(0, BoseCncModes.modes(windBlockOn).single().level)
    }

    @Test
    fun `wind block is mutable on the owner's modes and not on the built-ins`() {
        val modes = BoseCncModes.modes(transaction).associateBy { it.name }
        assertTrue(modes.getValue("Commute").windBlockMutable)
        assertTrue(modes.getValue("Home").windBlockMutable)
        assertEquals(false, modes.getValue("Quiet").windBlockMutable)
        assertEquals(false, modes.getValue("Aware").windBlockMutable)
    }

    @Test
    fun `the wind block write is the frame that was driven`() {
        val commute = BoseCncModes.modes(transaction).single { it.name == "Commute" }
        val expected =
            Hex.parse(
                """
                1f 06 02 27 03 00 07 43 6f 6d 6d 75 74 65 00 00 00 00 00 00 00 00
                00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 07 00 00 01
                """,
            )
        assertEquals(expected.toList(), BoseCncModes.setWindBlock(commute, true).bytes.toList())
    }

    @Test
    fun `setting a level keeps wind block where it was`() {
        val on = BoseCncModes.modes(windBlockOn).single()
        // setLevel keeps the rest of the record; building from scratch would turn wind block off.
        assertEquals(
            1,
            BoseCncModes
                .setLevel(on, 4)
                .bytes
                .last()
                .toInt(),
        )
    }
}
