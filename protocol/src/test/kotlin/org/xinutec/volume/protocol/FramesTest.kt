package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [Frames.describe] is read before a frame is sent, so these assert the words. Half pin
 * the fallback: an unknown command must read as unknown.
 */
class FramesTest {
    private fun bytes(hex: String) =
        hex
            .replace(" ", "")
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

    @Test
    fun `a gesture write reads as the binding it makes`() {
        // aa 77 03 <SET> <gesture> <action>: left button, double tap -> TalkThru.
        val g = Gesture.LEFT_DOUBLE_TAP.wire
        val a = GestureAction.entries.first { !it.volume && it != GestureAction.NONE }
        val hex = "aa 77 03 00 %02x %02x".format(g, a.wire)
        val said = Frames.describe(null, bytes(hex), SonyTable.TABLE_1)
        assertTrue(said, said.contains(Gesture.LEFT_DOUBLE_TAP.label))
        assertTrue(said, said.contains(a.label))
        assertTrue(said, said.contains("→"))
    }

    @Test
    fun `a gesture write that clears a binding says so`() {
        val hex = "aa 77 03 00 %02x 00".format(Gesture.LEFT_TAP.wire)
        val said = Frames.describe(null, bytes(hex), SonyTable.TABLE_1)
        assertTrue(said, said.contains(GestureAction.NONE.label))
    }

    @Test
    fun `a bose frame names its block function and operator`() {
        val said = Frames.describe(Channels.SPP, bytes("01 06 01 00"), SonyTable.TABLE_1)
        assertTrue(said, said.contains("01"))
        assertTrue(said, said.contains("06"))
        assertTrue(said, said.lowercase().contains("get"))
    }

    @Test
    fun `the bose operators are all named`() {
        val operators =
            listOf(
                "00" to "set",
                "01" to "get",
                "02" to "set",
                "03" to "status",
                "04" to "error",
                "05" to "start",
                "06" to "result",
                "07" to "processing",
            )
        for ((op, word) in operators) {
            val said =
                Frames
                    .describe(
                        Channels.SPP,
                        bytes("01 06 $op 00"),
                        SonyTable.TABLE_1,
                    ).lowercase()
            assertTrue("operator $op -> $said", said.contains(word))
        }
    }

    /** The unknown-command fallback: a guessed name would be trusted instead of the hex. */
    @Test
    fun `an unknown BES command is reported as unknown, not guessed`() {
        val said = Frames.describe(null, bytes("aa 42 01 01"), SonyTable.TABLE_1).lowercase()
        assertTrue(said, said.contains("42"))
        assertTrue(said, said.contains("unknown") || said.contains("undecoded"))
    }

    @Test
    fun `an empty payload says there is nothing to send`() {
        assertTrue(
            Frames.describe(null, ByteArray(0), SonyTable.TABLE_1).lowercase().contains("nothing"),
        )
    }

    @Test
    fun `a BES read and a BES write are told apart`() {
        val read = Frames.describe(null, bytes("aa 77 01 01"), SonyTable.TABLE_1).lowercase()
        val write = Frames.describe(null, bytes("aa 77 03 00 06 00"), SonyTable.TABLE_1).lowercase()
        assertEquals(true, read.contains("read"))
        assertEquals(true, write.contains("write") || write.contains("→"))
    }

    /**
     * Every command [Hazards] refuses has a name here, so the refusal is readable (`aa 95`
     * once printed "unknown command" while refused as a factory reset). These are
     * established, unlike the unknown commands above.
     */
    @Test
    fun `the commands the guard refuses are named, not printed as unknown`() {
        for (hex in listOf("aa 95 00", "aa 97 00", "aa 77 03 00 06 05")) {
            val said = Frames.describe(null, bytes(hex), SonyTable.TABLE_1)
            assertEquals("$hex must be named", false, said.contains("unknown command"))
        }
    }

    /** The pair a slip lands between must not read alike. */
    @Test
    fun `factory reset and power off do not read the same`() {
        val reset = Frames.describe(null, bytes("aa 95 00"), SonyTable.TABLE_1)
        val off = Frames.describe(null, bytes("aa 97 00"), SonyTable.TABLE_1)
        assertEquals(false, reset == off)
        assertEquals(true, reset.contains("FACTORY RESET"))
    }

    /**
     * A write is never described as a read: `JblAutoPlay.get()` (`aa 21 01 38`) and
     * `set(true)` (`aa 35 01 01`) have the same shape, so the command byte decides.
     */
    @Test
    fun `a BES write is not called a read`() {
        val write = Frames.describe(null, JblAutoPlay.set(true).bytes, SonyTable.TABLE_1)
        assertEquals(
            "`${hexOf(JblAutoPlay.set(true).bytes)}` must not claim to be a read: $write",
            false,
            write.contains("read"),
        )
    }

    /** A real getter still says so, or the rule above passes trivially. */
    @Test
    fun `a BES status get is still called a read`() {
        val read = Frames.describe(null, JblAutoPlay.get().bytes, SonyTable.TABLE_1)
        assertEquals(
            "`${hexOf(JblAutoPlay.get().bytes)}` should read as a read: $read",
            true,
            read.contains("read"),
        )
    }

    private fun hexOf(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    /**
     * Fail closed: `reads` gates the dry-run, so anything it cannot place is false (`06 01 00`
     * is the frame the QC45 re-framed into a SET).
     */
    @Test
    fun `a frame that cannot be placed is not treated as a read`() {
        assertEquals(false, Frames.reads(Channels.SPP, bytes("06 01 00")))
        assertEquals(false, Frames.reads(null, bytes("aa 35 01 01")))
        assertEquals(false, Frames.reads(null, bytes("aa 42 09 01")))
        assertEquals(false, Frames.reads(Channels.SONY, bytes("38 01 01")))
        assertEquals(false, Frames.reads(null, ByteArray(0)))
    }

    /** And the reads this app sends are recognised, so the probe stays usable. */
    @Test
    fun `the ordinary reads are still recognised as reads`() {
        assertEquals(true, Frames.reads(Channels.SPP, bytes("01 06 01 00")))
        assertEquals(true, Frames.reads(Channels.SPP, bytes("00 01 01 00")))
        assertEquals(true, Frames.reads(Channels.SPP, BoseEq.get().bytes))
        assertEquals(true, Frames.reads(null, JblAutoPlay.get().bytes))
    }

    /**
     * `JblGestures.get()` is a read that [Frames.reads] returns false for, deliberately: the
     * sub-command byte at index 3 means different things per command (`JblGestures` GET `01`
     * / SET `00`, another the inverse, a third `81`/`82`), so no generic rule is safe. A
     * missed read costs one flag.
     */
    @Test
    fun `a getter whose direction is not generically decidable is not guessed at`() {
        assertEquals(false, Frames.reads(null, JblGestures.get().bytes))
    }

    /** BMAP `02` SET_GET and `05` START are not reads. */
    @Test
    fun `a BMAP set, set-get or start is not a read`() {
        assertEquals(false, Frames.reads(Channels.SPP, bytes("01 03 00 01 21")))
        assertEquals(false, Frames.reads(Channels.SPP, bytes("01 03 02 01 21")))
        assertEquals(false, Frames.reads(Channels.SPP, bytes("01 01 05 00")))
        assertEquals(false, Frames.reads(Channels.SPP, bytes("04 07 02 00")))
    }
}
