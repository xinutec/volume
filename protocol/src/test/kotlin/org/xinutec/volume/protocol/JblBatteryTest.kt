package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `aa 25`, read from the M2 and volunteered by it. */
class JblBatteryTest {
    /** The answer to `aa 25 01 01` at 23:10, also the frame it volunteers. */
    private val sixty = "aa250d0100003c3cffffffffffffffff"

    @Test
    fun `the level is read, and the absent cells are not zeroes`() {
        assertEquals(Battery(percent = 60, charging = false), JblBattery.state(Hex.parse(sixty)))
        assertEquals("aa250101", Hex.format(JblBattery.get().bytes).replace(" ", ""))
    }

    /**
     * `ff` is no cell, not 255% or 0%: `BatteryInfoCmd` discards anything over 100 (the
     * trailing bytes, and the box slot on an over-ear).
     */
    @Test
    fun `a slot with no cell reads as null, not as a number`() {
        assertNull(JblBattery.state(Hex.parse("aa250d010000ffffffffffffffffffff")))
        // 0x65 = 101, one past the limit.
        assertNull(JblBattery.state(Hex.parse("aa250d0100006565ffffffffffffffff")))
        // 0x64 = 100 is a full charge.
        assertEquals(100, JblBattery.state(Hex.parse("aa250d0100006464ffffffffffffffff"))?.percent)
    }

    /** The top bit is charging, so a charging 60% is not 188%. */
    @Test
    fun `the charging bit is not part of the percentage`() {
        val charging = JblBattery.state(Hex.parse("aa250d010000bcbcffffffffffffffff"))
        assertEquals(60, charging?.percent)
        // Exact comparisons: the JBL always reports charging (it is in the level byte), even
        // though [Battery.charging] is nullable for the Bose.
        assertEquals(true, charging!!.charging)
        assertEquals(false, JblBattery.state(Hex.parse(sixty))!!.charging)
    }

    /**
     * The two cup slots have always been equal, so which is which is unknown;
     * [JblBattery.cupsDiffer] makes a disagreement visible.
     */
    @Test
    fun `the cups agreeing is a fact about the frame, not an assumption`() {
        assertEquals(false, JblBattery.cupsDiffer(Hex.parse(sixty)))
        assertEquals(true, JblBattery.cupsDiffer(Hex.parse("aa250d0100003c50ffffffffffffffff")))
        // Master is index 7 (parseBatteryInfo): 0x50 = 80, not the 0x3c beside it.
        assertEquals(80, JblBattery.state(Hex.parse("aa250d0100003c50ffffffffffffffff"))?.percent)
    }

    /** The level and whether the cups agree come from one frame. */
    @Test
    fun `the charge carries whether the cups agreed`() {
        val ok = JblBattery.charge(Hex.parse(sixty))
        assertEquals(Battery(percent = 60, charging = false), ok?.battery)
        assertFalse(ok!!.cupsDiffer)

        val split = JblBattery.charge(Hex.parse("aa250d0100003c50ffffffffffffffff"))
        assertEquals(80, split?.battery?.percent)
        assertTrue(split!!.cupsDiffer)
    }

    /** Not a battery frame: no charge at all. */
    @Test
    fun `a frame that is not a battery frame has no charge`() {
        assertNull(JblBattery.charge(Hex.parse("aa220d0100003c3cffffffffffffffff")))
        assertNull(JblBattery.charge(Hex.parse("aa250d010000ffffffffffffffffffff")))
    }

    /** The command byte is checked: this frame arrives unsolicited and glued to other replies. */
    @Test
    fun `another command is not read as a battery frame`() {
        assertNull(JblBattery.state(Hex.parse("aa220d0100003c3cffffffffffffffff")))
        // Sub-command 02 is not the levels frame.
        assertNull(JblBattery.state(Hex.parse("aa250d0200003c3cffffffffffffffff")))
        assertNull(JblBattery.state(Hex.parse("aa250d0100")))
    }
}
